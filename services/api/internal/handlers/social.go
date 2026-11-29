package handlers

import (
	"context"
	"net/http"
	"sort"
	"strings"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"

	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
	"github.com/themetamorphosis/lumiere/services/api/internal/validate"
)

const (
	statusPending  = "pending"
	statusAccepted = "accepted"
	maxMessageLen  = 2000
)

// A Friendship row is stored once per pair with the requester kept forever,
// so every lookup must consider both orderings. This is the only place that
// builds that predicate.
const pairClause = `(("requesterId"=$1 AND "addresseeId"=$2) OR ("requesterId"=$2 AND "addresseeId"=$1))`

type friendship struct {
	ID, RequesterID, AddresseeID, Status string
	CreatedAt, UpdatedAt                 *time.Time
}

func (s *Server) friendshipBetween(ctx context.Context, a, b string) (*friendship, error) {
	f := &friendship{}
	err := s.DB.QueryRow(ctx, `SELECT id, "requesterId", "addresseeId", status, "createdAt", "updatedAt"
		FROM "Friendship" WHERE `+pairClause, a, b).Scan(&f.ID, &f.RequesterID, &f.AddresseeID, &f.Status, &f.CreatedAt, &f.UpdatedAt)
	if db.IsNoRows(err) {
		return nil, nil
	}
	return f, err
}

// areFriends is true only for an accepted friendship with an active account.
func (s *Server) areFriends(ctx context.Context, a, b string) (bool, error) {
	var ok bool
	err := s.DB.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM "Friendship" f JOIN "User" u ON u.id=$2
		WHERE ((f."requesterId"=$1 AND f."addresseeId"=$2) OR (f."requesterId"=$2 AND f."addresseeId"=$1))
		AND f.status='accepted' AND u."disabledAt" IS NULL)`, a, b).Scan(&ok)
	return ok, err
}

type friendSummary struct {
	User         models.PublicUser `json:"user"`
	FriendshipID string            `json:"friendshipId"`
	Since        *time.Time        `json:"since"`
	Unread       int               `json:"unread"`
}

type requestSummary struct {
	ID        string            `json:"id"`
	User      models.PublicUser `json:"user"`
	CreatedAt *time.Time        `json:"createdAt"`
}

func (s *Server) unreadBySender(ctx context.Context, userID string) (map[string]int, error) {
	rows, err := s.DB.Query(ctx, `SELECT "senderId", count(*) FROM "Message"
		WHERE "recipientId"=$1 AND "readAt" IS NULL GROUP BY "senderId"`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := map[string]int{}
	for rows.Next() {
		var id string
		var n int
		if err := rows.Scan(&id, &n); err != nil {
			return nil, err
		}
		out[id] = n
	}
	return out, rows.Err()
}

// GET /friends — friends, requests to me, requests from me.
func (s *Server) getFriends(w http.ResponseWriter, r *http.Request) {
	me := currentUser(r)
	rows, err := s.DB.Query(r.Context(), `SELECT f.id, f."requesterId", f."addresseeId", f.status, f."createdAt", f."updatedAt",
		u.id, u.handle, u.name, u.image
		FROM "Friendship" f
		JOIN "User" u ON u.id = CASE WHEN f."requesterId"=$1 THEN f."addresseeId" ELSE f."requesterId" END
		WHERE (f."requesterId"=$1 OR f."addresseeId"=$1) AND u."disabledAt" IS NULL
		ORDER BY f."createdAt" DESC`, me.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	type row struct {
		f     friendship
		other models.PublicUser
	}
	var all []row
	for rows.Next() {
		var x row
		if err := rows.Scan(&x.f.ID, &x.f.RequesterID, &x.f.AddresseeID, &x.f.Status, &x.f.CreatedAt, &x.f.UpdatedAt,
			&x.other.ID, &x.other.Handle, &x.other.Name, &x.other.Image); err != nil {
			rows.Close()
			s.internal(w, r, err)
			return
		}
		all = append(all, x)
	}
	rows.Close()
	unread, err := s.unreadBySender(r.Context(), me.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	friends, incoming, outgoing := []friendSummary{}, []requestSummary{}, []requestSummary{}
	for _, x := range all {
		switch {
		case x.f.Status == statusAccepted:
			since := x.f.UpdatedAt
			if since == nil {
				since = x.f.CreatedAt
			}
			friends = append(friends, friendSummary{User: x.other, FriendshipID: x.f.ID, Since: since, Unread: unread[x.other.ID]})
		case x.f.AddresseeID == me.ID:
			incoming = append(incoming, requestSummary{ID: x.f.ID, User: x.other, CreatedAt: x.f.CreatedAt})
		default:
			outgoing = append(outgoing, requestSummary{ID: x.f.ID, User: x.other, CreatedAt: x.f.CreatedAt})
		}
	}
	// Unread first so a waiting conversation is at the top.
	sort.SliceStable(friends, func(i, j int) bool {
		if friends[i].Unread != friends[j].Unread {
			return friends[i].Unread > friends[j].Unread
		}
		return deref(friends[i].User.Handle) < deref(friends[j].User.Handle)
	})
	httpx.JSON(w, 200, map[string]any{"friends": friends, "incoming": incoming, "outgoing": outgoing})
}

func deref(p *string) string {
	if p == nil {
		return ""
	}
	return *p
}

// GET /friends/search?q= — prefix search over handles only, capped, so the
// endpoint can't be used as a user directory.
func (s *Server) searchUsers(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query().Get("q")
	if n := len([]rune(q)); n < 2 || n > 31 {
		v := &httpx.Validation{}
		v.AddQuery("q", "String should have between 2 and 31 characters")
		v.Write(w)
		return
	}
	prefix := strings.ToLower(strings.TrimLeft(strings.TrimSpace(q), "@"))
	if len([]rune(prefix)) < 2 {
		httpx.JSON(w, 200, map[string]any{"results": []any{}})
		return
	}
	me := currentUser(r)
	rows, err := s.DB.Query(r.Context(), `SELECT u.id, u.handle, u.name, u.image,
		CASE WHEN u.id=$2 THEN 'self'
		     WHEN f.status='accepted' THEN 'friends'
		     WHEN f."addresseeId"=$2 THEN 'incoming'
		     WHEN f."requesterId"=$2 THEN 'outgoing'
		     ELSE 'none' END
		FROM "User" u
		LEFT JOIN "Friendship" f ON (f."requesterId"=$2 AND f."addresseeId"=u.id) OR (f."addresseeId"=$2 AND f."requesterId"=u.id)
		WHERE u.handle IS NOT NULL AND u.handle LIKE $1 ESCAPE '\' AND u."disabledAt" IS NULL
		ORDER BY u.handle LIMIT 10`, validate.EscapeLike(prefix)+"%", me.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	type result struct {
		models.PublicUser
		Relationship string `json:"relationship"`
	}
	out := []result{}
	for rows.Next() {
		var x result
		if err := rows.Scan(&x.ID, &x.Handle, &x.Name, &x.Image, &x.Relationship); err != nil {
			s.internal(w, r, err)
			return
		}
		out = append(out, x)
	}
	httpx.JSON(w, 200, map[string]any{"results": out})
}

// POST /friends/requests {handle}
func (s *Server) sendFriendRequest(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Handle *string `json:"handle"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	if in.Handle == nil || len([]rune(*in.Handle)) < 1 || len([]rune(*in.Handle)) > 31 {
		httpx.Invalid(w, "handle", "String should have between 1 and 31 characters")
		return
	}
	handle := strings.ToLower(strings.TrimLeft(strings.TrimSpace(*in.Handle), "@"))
	me := currentUser(r)
	target, err := models.ScanUser(s.DB.QueryRow(r.Context(), `SELECT `+models.UserColumns+` FROM "User"
		WHERE handle=$1 AND "disabledAt" IS NULL`, handle))
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "No user with the handle @"+handle)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if target.ID == me.ID {
		httpx.Error(w, 400, "You cannot add yourself")
		return
	}
	existing, err := s.friendshipBetween(r.Context(), me.ID, target.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if existing != nil {
		if existing.Status == statusAccepted {
			httpx.Error(w, 409, "You and @"+handle+" are already friends")
			return
		}
		if existing.RequesterID == me.ID {
			httpx.Error(w, 409, "You already have a request to @"+handle)
			return
		}
		// They asked me and I'm asking them: mutual consent, so accept.
		if _, err := s.DB.Exec(r.Context(), `UPDATE "Friendship" SET status='accepted', "updatedAt"=now() WHERE id=$1`, existing.ID); err != nil {
			s.internal(w, r, err)
			return
		}
		httpx.JSON(w, 201, requestSummary{ID: existing.ID, User: target.Public(), CreatedAt: existing.CreatedAt})
		return
	}
	id := uuid.NewString()
	var created *time.Time
	err = s.DB.QueryRow(r.Context(), `INSERT INTO "Friendship" (id, "requesterId", "addresseeId", status)
		VALUES ($1,$2,$3,'pending') RETURNING "createdAt"`, id, me.ID, target.ID).Scan(&created)
	if db.IsUniqueViolation(err) {
		httpx.Error(w, 409, "A request already exists")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 201, requestSummary{ID: id, User: target.Public(), CreatedAt: created})
}

// friendshipForMe returns a row I'm part of, or nil — 404 rather than 403 so
// ids don't confirm that two other people are connected.
func (s *Server) friendshipForMe(r *http.Request) (*friendship, error) {
	f := &friendship{}
	me := currentUser(r).ID
	err := s.DB.QueryRow(r.Context(), `SELECT id, "requesterId", "addresseeId", status, "createdAt", "updatedAt"
		FROM "Friendship" WHERE id=$1 AND ("requesterId"=$2 OR "addresseeId"=$2)`, chi.URLParam(r, "id"), me).
		Scan(&f.ID, &f.RequesterID, &f.AddresseeID, &f.Status, &f.CreatedAt, &f.UpdatedAt)
	if db.IsNoRows(err) {
		return nil, nil
	}
	return f, err
}

// POST /friends/requests/{id}/accept
func (s *Server) acceptFriendRequest(w http.ResponseWriter, r *http.Request) {
	f, err := s.friendshipForMe(r)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if f == nil {
		httpx.Error(w, 404, "Request not found")
		return
	}
	if f.AddresseeID != currentUser(r).ID {
		httpx.Error(w, 400, "You cannot accept a request you sent")
		return
	}
	if f.Status == statusAccepted {
		httpx.Error(w, 409, "Already friends")
		return
	}
	var since *time.Time
	if err := s.DB.QueryRow(r.Context(), `UPDATE "Friendship" SET status='accepted', "updatedAt"=now() WHERE id=$1 RETURNING "updatedAt"`, f.ID).Scan(&since); err != nil {
		s.internal(w, r, err)
		return
	}
	other, err := s.userByID(r.Context(), f.RequesterID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, friendSummary{User: other.Public(), FriendshipID: f.ID, Since: since, Unread: 0})
}

// DELETE /friends/requests/{id} — decline or cancel; the row just disappears.
func (s *Server) declineFriendRequest(w http.ResponseWriter, r *http.Request) {
	f, err := s.friendshipForMe(r)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if f == nil {
		httpx.Error(w, 404, "Request not found")
		return
	}
	if f.Status == statusAccepted {
		httpx.Error(w, 400, "Already friends — remove the friend instead")
		return
	}
	if _, err := s.DB.Exec(r.Context(), `DELETE FROM "Friendship" WHERE id=$1`, f.ID); err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// DELETE /friends/{userId} — unfriend. Messages are left alone.
func (s *Server) removeFriend(w http.ResponseWriter, r *http.Request) {
	tag, err := s.DB.Exec(r.Context(), `DELETE FROM "Friendship" WHERE `+pairClause+` AND status='accepted'`,
		currentUser(r).ID, chi.URLParam(r, "userId"))
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 404, "Friend not found")
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// ─── messages ────────────────────────────────────────────────────────────

func unreadKey(userID string) string { return "unread:" + userID }

func (s *Server) requireFriend(w http.ResponseWriter, r *http.Request, friendID string) bool {
	ok, err := s.areFriends(r.Context(), currentUser(r).ID, friendID)
	if err != nil {
		s.internal(w, r, err)
		return false
	}
	if !ok {
		// 404, not 403: whether someone exists and has messaged you is private.
		httpx.Error(w, 404, "Conversation not found")
		return false
	}
	return true
}

// GET /messages/unread — the nav badge; polled, so cached in Redis.
func (s *Server) unreadTotal(w http.ResponseWriter, r *http.Request) {
	me := currentUser(r)
	if n, ok := s.Cache.GetInt(r.Context(), unreadKey(me.ID)); ok {
		httpx.JSON(w, 200, map[string]int64{"unread": n})
		return
	}
	var n int64
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "Message" WHERE "recipientId"=$1 AND "readAt" IS NULL`, me.ID).Scan(&n); err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.SetInt(r.Context(), unreadKey(me.ID), n, time.Minute)
	httpx.JSON(w, 200, map[string]int64{"unread": n})
}

// GET /messages — every friend with the last message and unread count.
func (s *Server) listConversations(w http.ResponseWriter, r *http.Request) {
	me := currentUser(r)
	rows, err := s.DB.Query(r.Context(), `WITH friends AS (
			SELECT u.id, u.handle, u.name, u.image FROM "Friendship" f
			JOIN "User" u ON u.id = CASE WHEN f."requesterId"=$1 THEN f."addresseeId" ELSE f."requesterId" END
			WHERE f.status='accepted' AND (f."requesterId"=$1 OR f."addresseeId"=$1) AND u."disabledAt" IS NULL
		)
		SELECT fr.id, fr.handle, fr.name, fr.image,
			m.id, m."senderId", m."recipientId", m.body, m."itemTitle", m."itemMediaType", m."itemYear", m."itemCoverUrl", m."readAt", m."createdAt",
			(SELECT count(*) FROM "Message" x WHERE x."recipientId"=$1 AND x."senderId"=fr.id AND x."readAt" IS NULL)
		FROM friends fr
		LEFT JOIN LATERAL (
			SELECT * FROM "Message" m
			WHERE (m."senderId"=$1 AND m."recipientId"=fr.id) OR (m."senderId"=fr.id AND m."recipientId"=$1)
			ORDER BY m."createdAt" DESC LIMIT 1
		) m ON true
		ORDER BY m."createdAt" DESC NULLS LAST`, me.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	type conv struct {
		User        models.PublicUser `json:"user"`
		LastMessage *models.Message   `json:"lastMessage"`
		Unread      int               `json:"unread"`
	}
	out := []conv{}
	for rows.Next() {
		var c conv
		var mid, sender, recipient, body, title, mt, cover *string
		var year *int
		var readAt, createdAt *time.Time
		if err := rows.Scan(&c.User.ID, &c.User.Handle, &c.User.Name, &c.User.Image,
			&mid, &sender, &recipient, &body, &title, &mt, &year, &cover, &readAt, &createdAt, &c.Unread); err != nil {
			s.internal(w, r, err)
			return
		}
		if mid != nil {
			m := &models.Message{ID: *mid, SenderID: deref(sender), RecipientID: deref(recipient), Body: body, ReadAt: readAt, CreatedAt: createdAt}
			if title != nil && *title != "" {
				m.Attachment = &models.MessageAttachment{Title: *title, MediaType: deref(mt), Year: year, CoverURL: cover}
			}
			c.LastMessage = m
		}
		out = append(out, c)
	}
	httpx.JSON(w, 200, map[string]any{"conversations": out})
}

const conversationClause = `(("senderId"=$1 AND "recipientId"=$2) OR ("senderId"=$2 AND "recipientId"=$1))`

// GET /messages/{friendId}?limit=&before=&since= — oldest-first. `before`
// pages back through history; `since` is the poller's "what's new?".
func (s *Server) getConversation(w http.ResponseWriter, r *http.Request) {
	friendID := chi.URLParam(r, "friendId")
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 50, 1, 200)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireFriend(w, r, friendID) {
		return
	}
	me := currentUser(r).ID
	anchor := func(id string) (*time.Time, bool) {
		var t *time.Time
		// Anchors must belong to this conversation, so an id from someone
		// else's thread can't be used to probe its timestamps.
		err := s.DB.QueryRow(r.Context(), `SELECT "createdAt" FROM "Message" WHERE id=$3 AND `+conversationClause,
			me, friendID, id).Scan(&t)
		return t, err == nil && t != nil
	}
	collect := func(q string, args ...any) ([]*models.Message, error) {
		rows, err := s.DB.Query(r.Context(), q, args...)
		if err != nil {
			return nil, err
		}
		defer rows.Close()
		out := []*models.Message{}
		for rows.Next() {
			m, err := models.ScanMessage(rows)
			if err != nil {
				return nil, err
			}
			out = append(out, m)
		}
		return out, rows.Err()
	}
	base := `SELECT ` + models.MessageColumns + ` FROM "Message" WHERE ` + conversationClause

	if since := r.URL.Query().Get("since"); since != "" {
		t, ok := anchor(since)
		if !ok {
			httpx.Error(w, 400, "Unknown `since` message")
			return
		}
		msgs, err := collect(base+` AND "createdAt" > $3 ORDER BY "createdAt" ASC, id LIMIT $4`, me, friendID, t, limit)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		httpx.JSON(w, 200, map[string]any{"messages": msgs, "has_more": false})
		return
	}
	q, args := base, []any{me, friendID}
	if before := r.URL.Query().Get("before"); before != "" {
		t, ok := anchor(before)
		if !ok {
			httpx.Error(w, 400, "Unknown `before` message")
			return
		}
		q += ` AND "createdAt" < $3`
		args = append(args, t)
	}
	args = append(args, limit+1)
	msgs, err := collect(q+` ORDER BY "createdAt" DESC, id DESC LIMIT $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	hasMore := len(msgs) > limit
	if hasMore {
		msgs = msgs[:limit]
	}
	for i, j := 0, len(msgs)-1; i < j; i, j = i+1, j-1 {
		msgs[i], msgs[j] = msgs[j], msgs[i]
	}
	httpx.JSON(w, 200, map[string]any{"messages": msgs, "has_more": hasMore})
}

// POST /messages/{friendId} {body?, attachment?}
func (s *Server) sendMessage(w http.ResponseWriter, r *http.Request) {
	friendID := chi.URLParam(r, "friendId")
	var in struct {
		Body       *string                   `json:"body"`
		Attachment *models.MessageAttachment `json:"attachment"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	v := &httpx.Validation{}
	if in.Body != nil && len([]rune(*in.Body)) > maxMessageLen {
		v.Add("body", "String should have at most 2000 characters")
	}
	if a := in.Attachment; a != nil {
		if n := len([]rune(a.Title)); n < 1 || n > 500 {
			v.Add("attachment.title", "String should have between 1 and 500 characters")
		}
		if !validate.MediaTypes[a.MediaType] {
			v.Add("attachment.mediaType", "Input should be 'movie', 'tv' or 'anime'")
		}
	}
	hasBody := in.Body != nil && strings.TrimSpace(*in.Body) != ""
	if v.OK() && !hasBody && in.Attachment == nil {
		v.Add("body", "A message needs text, an attachment, or both")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	var body *string
	if hasBody {
		b := strings.TrimSpace(*in.Body)
		body = &b
	}
	if !s.requireFriend(w, r, friendID) {
		return
	}
	var title, mt, cover *string
	var year *int
	if a := in.Attachment; a != nil {
		title, mt, year, cover = &a.Title, &a.MediaType, a.Year, a.CoverURL
	}
	m, err := models.ScanMessage(s.DB.QueryRow(r.Context(), `INSERT INTO "Message"
		(id, "senderId", "recipientId", body, "itemTitle", "itemMediaType", "itemYear", "itemCoverUrl")
		VALUES ($1,$2,$3,$4,$5,$6,$7,$8) RETURNING `+models.MessageColumns,
		uuid.NewString(), currentUser(r).ID, friendID, body, title, mt, year, cover))
	if err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.Del(r.Context(), unreadKey(friendID))
	httpx.JSON(w, 201, m)
}

// POST /messages/{friendId}/read — marks everything they sent me as read.
func (s *Server) markRead(w http.ResponseWriter, r *http.Request) {
	friendID := chi.URLParam(r, "friendId")
	if !s.requireFriend(w, r, friendID) {
		return
	}
	me := currentUser(r).ID
	tag, err := s.DB.Exec(r.Context(), `UPDATE "Message" SET "readAt"=now(), "updatedAt"=now()
		WHERE "recipientId"=$1 AND "senderId"=$2 AND "readAt" IS NULL`, me, friendID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.Del(r.Context(), unreadKey(me))
	httpx.JSON(w, 200, map[string]any{"ok": true, "marked": tag.RowsAffected()})
}
