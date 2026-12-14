// Package models holds row types and their JSON shapes. Nullable columns are
// pointers and never use omitempty: the frontend's zod schemas expect an
// explicit null, as Pydantic sent.
package models

import (
	"time"

	"github.com/jackc/pgx/v5"
)

const (
	RoleUser  = "user"
	RoleAdmin = "admin"
)

type User struct {
	ID            string     `json:"id"`
	Email         string     `json:"email"`
	Name          *string    `json:"name"`
	Image         *string    `json:"image"`
	Handle        *string    `json:"handle"`
	Role          string     `json:"role"`
	EmailVerified *time.Time `json:"emailVerified"`
	CreatedAt     *time.Time `json:"createdAt"`
	UpdatedAt     *time.Time `json:"updatedAt"`

	Password            *string    `json:"-"`
	TokenFamily         *string    `json:"-"`
	AuthVersion         *string    `json:"-"`
	DisabledAt          *time.Time `json:"-"`
	LastLoginAt         *time.Time `json:"-"`
	ResetTokenExpiresAt *time.Time `json:"-"`
}

func (u *User) IsAdmin() bool    { return u.Role == RoleAdmin }
func (u *User) IsDisabled() bool { return u.DisabledAt != nil }

const UserColumns = `id, email, name, image, handle, role, "emailVerified", "createdAt", "updatedAt",
	password, token_family, auth_version, "disabledAt", "lastLoginAt", reset_token_expires_at`

func ScanUser(row pgx.Row) (*User, error) {
	u := &User{}
	err := row.Scan(&u.ID, &u.Email, &u.Name, &u.Image, &u.Handle, &u.Role, &u.EmailVerified,
		&u.CreatedAt, &u.UpdatedAt, &u.Password, &u.TokenFamily, &u.AuthVersion, &u.DisabledAt,
		&u.LastLoginAt, &u.ResetTokenExpiresAt)
	if err != nil {
		return nil, err
	}
	return u, nil
}

// PublicUser is how one user appears to another. Never carries an email.
type PublicUser struct {
	ID     string  `json:"id"`
	Handle *string `json:"handle"`
	Name   *string `json:"name"`
	Image  *string `json:"image"`
}

func (u *User) Public() PublicUser {
	return PublicUser{ID: u.ID, Handle: u.Handle, Name: u.Name, Image: u.Image}
}

type WatchlistItem struct {
	ID          string     `json:"id"`
	UserID      string     `json:"userId"`
	Title       string     `json:"title"`
	MediaType   string     `json:"mediaType"`
	TmdbID      *int64     `json:"tmdbId"`
	Status      string     `json:"status"`
	Favorite    bool       `json:"favorite"`
	Genres      []string   `json:"genres"`
	Notes       *string    `json:"notes"`
	Description *string    `json:"description"`
	Year        *int       `json:"year"`
	EndYear     *int       `json:"endYear"`
	Running     bool       `json:"running"`
	CoverURL    *string    `json:"coverUrl"`
	Runtime     *int       `json:"runtime"`
	CreatedAt   *time.Time `json:"createdAt"`
	UpdatedAt   *time.Time `json:"updatedAt"`
	TvmazeID    *int64     `json:"tvmazeId"`
	MalID       *int64     `json:"malId"`
	// Episodes per season, for a show typed by hand.
	Seasons []int `json:"seasons"`
	// When a film was watched, in epoch milliseconds.
	WatchedAt []int64 `json:"watchedAt"`
	// A show's ticks; filled in by the handlers that answer with them.
	Episodes []Tick `json:"episodes"`
}

// Tick is one watched episode: season, number, plays and when last, in milliseconds.
type Tick []int64

const WatchlistColumns = `id, "userId", title, "mediaType", "tmdbId", status, COALESCE(favorite, false),
	COALESCE(genres, '{}'), notes, description, year, "endYear", COALESCE(running, false), "coverUrl",
	runtime, "createdAt", "updatedAt", "tvmazeId", "malId", seasons, "watchedAt"`

func ScanWatchlistItem(row pgx.Row) (*WatchlistItem, error) {
	i := &WatchlistItem{}
	err := row.Scan(&i.ID, &i.UserID, &i.Title, &i.MediaType, &i.TmdbID, &i.Status, &i.Favorite,
		&i.Genres, &i.Notes, &i.Description, &i.Year, &i.EndYear, &i.Running, &i.CoverURL,
		&i.Runtime, &i.CreatedAt, &i.UpdatedAt, &i.TvmazeID, &i.MalID, &i.Seasons, &i.WatchedAt)
	if err != nil {
		return nil, err
	}
	if i.Genres == nil {
		i.Genres = []string{}
	}
	if i.Episodes == nil {
		i.Episodes = []Tick{}
	}
	return i, nil
}

// PublicWatchlistItem omits notes and userId by design: notes are private and
// the user id would let a visitor correlate links.
type PublicWatchlistItem struct {
	ID          string     `json:"id"`
	Title       string     `json:"title"`
	MediaType   string     `json:"mediaType"`
	Status      string     `json:"status"`
	Favorite    bool       `json:"favorite"`
	Genres      []string   `json:"genres"`
	Description *string    `json:"description"`
	Year        *int       `json:"year"`
	EndYear     *int       `json:"endYear"`
	Running     bool       `json:"running"`
	CoverURL    *string    `json:"coverUrl"`
	Runtime     *int       `json:"runtime"`
	CreatedAt   *time.Time `json:"createdAt"`
	UpdatedAt   *time.Time `json:"updatedAt"`
	// Progress through a show; never which day, and never a note.
	EpisodesWatched int          `json:"episodesWatched"`
	LastEpisode     *LastEpisode `json:"lastEpisode"`
}

// LastEpisode is the furthest episode ticked.
type LastEpisode struct {
	Season int64 `json:"season"`
	Number int64 `json:"number"`
}

func (i *WatchlistItem) Public() PublicWatchlistItem {
	out := PublicWatchlistItem{ID: i.ID, Title: i.Title, MediaType: i.MediaType, Status: i.Status,
		Favorite: i.Favorite, Genres: i.Genres, Description: i.Description, Year: i.Year,
		EndYear: i.EndYear, Running: i.Running, CoverURL: i.CoverURL, Runtime: i.Runtime,
		CreatedAt: i.CreatedAt, UpdatedAt: i.UpdatedAt}
	// Ticks are in order, so the last is the furthest. Specials never count.
	for _, t := range i.Episodes {
		if t[0] > 0 {
			out.EpisodesWatched++
			out.LastEpisode = &LastEpisode{t[0], t[1]}
		}
	}
	return out
}

type ShareLink struct {
	ID            string     `json:"id"`
	UserID        string     `json:"-"`
	Slug          string     `json:"slug"`
	Label         *string    `json:"label"`
	Statuses      []string   `json:"statuses"`
	MediaTypes    []string   `json:"mediaTypes"`
	FavoritesOnly bool       `json:"favoritesOnly"`
	CreatedAt     *time.Time `json:"createdAt"`
	UpdatedAt     *time.Time `json:"updatedAt"`
}

const ShareLinkColumns = `id, "userId", slug, label, COALESCE(statuses, '{}'), COALESCE("mediaTypes", '{}'),
	COALESCE("favoritesOnly", false), "createdAt", "updatedAt"`

func ScanShareLink(row pgx.Row) (*ShareLink, error) {
	l := &ShareLink{}
	if err := row.Scan(&l.ID, &l.UserID, &l.Slug, &l.Label, &l.Statuses, &l.MediaTypes,
		&l.FavoritesOnly, &l.CreatedAt, &l.UpdatedAt); err != nil {
		return nil, err
	}
	if l.Statuses == nil {
		l.Statuses = []string{}
	}
	if l.MediaTypes == nil {
		l.MediaTypes = []string{}
	}
	return l, nil
}

type MessageAttachment struct {
	Title     string  `json:"title"`
	MediaType string  `json:"mediaType"`
	Year      *int    `json:"year"`
	CoverURL  *string `json:"coverUrl"`
}

type Message struct {
	ID          string             `json:"id"`
	SenderID    string             `json:"senderId"`
	RecipientID string             `json:"recipientId"`
	Body        *string            `json:"body"`
	Attachment  *MessageAttachment `json:"attachment"`
	ReadAt      *time.Time         `json:"readAt"`
	CreatedAt   *time.Time         `json:"createdAt"`
}

const MessageColumns = `id, "senderId", "recipientId", body, "itemTitle", "itemMediaType", "itemYear",
	"itemCoverUrl", "readAt", "createdAt"`

func ScanMessage(row pgx.Row) (*Message, error) {
	m := &Message{}
	var title, mediaType, cover *string
	var year *int
	if err := row.Scan(&m.ID, &m.SenderID, &m.RecipientID, &m.Body, &title, &mediaType, &year,
		&cover, &m.ReadAt, &m.CreatedAt); err != nil {
		return nil, err
	}
	// itemTitle is the presence flag: the four are written together or not at all.
	if title != nil && *title != "" {
		mt := ""
		if mediaType != nil {
			mt = *mediaType
		}
		m.Attachment = &MessageAttachment{Title: *title, MediaType: mt, Year: year, CoverURL: cover}
	}
	return m, nil
}

type MediaCache struct {
	ID          string     `json:"id"`
	Title       string     `json:"title"`
	MediaType   string     `json:"mediaType"`
	Year        *int       `json:"year"`
	CoverURL    *string    `json:"coverUrl"`
	Genres      []string   `json:"genres"`
	Description *string    `json:"description"`
	Runtime     *int       `json:"runtime"`
	TmdbID      *int64     `json:"tmdbId"`
	CreatedAt   *time.Time `json:"createdAt"`
	UpdatedAt   *time.Time `json:"updatedAt"`
}

const MediaCacheColumns = `id, title, "mediaType", year, "coverUrl", COALESCE(genres, '{}'), description,
	runtime, "tmdbId", "createdAt", "updatedAt"`

func ScanMediaCache(row pgx.Row) (*MediaCache, error) {
	m := &MediaCache{}
	var tmdb *int32
	if err := row.Scan(&m.ID, &m.Title, &m.MediaType, &m.Year, &m.CoverURL, &m.Genres,
		&m.Description, &m.Runtime, &tmdb, &m.CreatedAt, &m.UpdatedAt); err != nil {
		return nil, err
	}
	if tmdb != nil {
		v := int64(*tmdb)
		m.TmdbID = &v
	}
	if m.Genres == nil {
		m.Genres = []string{}
	}
	return m, nil
}
