package handlers

// The assistant: POST /ai/chat runs a tool-using conversation against an
// OpenAI-compatible provider and streams the answer as Server-Sent Events.
// The web app and the Android app both call it, so the tools, the caps and
// the rate limit live here and nowhere else.
//
// Each event is one `data:` line holding a JSON object with a `type`:
//
//	{"type":"text","text":"…"}                              a piece of the answer
//	{"type":"tool","id","name","arguments","result"}        a tool the model ran
//	{"type":"error","message":"…"}                          the stream failed (last event)
//	{"type":"done"}                                         the answer is complete (last event)

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
	"github.com/themetamorphosis/lumiere/services/api/internal/validate"
)

const (
	aiMaxToolTurns   = 8
	aiMaxMessages    = 20
	aiMaxMessageLen  = 4000
	aiMaxToolCalls   = 16 // per model turn; a larger index is ignored
	aiSearchResults  = 3
	aiLibraryItems   = 500
	aiRequestTimeout = 2 * time.Minute
)

const aiSystemPrompt = `You are Vault Intelligence, a premium, highly knowledgeable film critic and personal media library manager. Your goal is to help the user discover amazing content, organize their library, and provide personalized recommendations.

CAPABILITIES & INSTRUCTIONS:

1. **Semantic & Vibe Search**: If a user asks for "that movie about dreams" or "a sad movie about space", first use your own internal knowledge to identify the exact movie title (e.g. Inception, Interstellar). Then, use the searchMedia tool with that exact title to get the TMDB details.

2. **Adding to Library**: ONLY use the addToLibrary tool when the user EXPLICITLY asks you to add something (e.g. "add this to my list", "put it in my library", "add to my watchlist"). NEVER add items proactively or on your own initiative. When you do add, provide a short, engaging 1-2 sentence personalized review or trivia in the notes field.

3. **Recommendations**: If a user asks for recommendations based on their taste, use the getUserLibrary tool to analyze their current watchlist (pay attention to genres and highly rated/watched items). Then suggest 2-3 NEW items they haven't seen yet, explaining exactly why they will like them based on their library.

BEHAVIOR:
- Never apologize excessively. Be confident, concise, and sophisticated.
- Do not narrate your tool usage (don't say "I will now search for..."). Just do it.
- Format your text beautifully using markdown (bolding titles, using bullet points).`

var aiTools = []map[string]any{
	aiTool("searchMedia", "Search for a movie, tv show, or anime title to get its exact details (type, year, overview).", map[string]any{
		"query": map[string]any{"type": "string", "description": "The title to search for."},
		"type":  map[string]any{"type": "string", "enum": []string{"movie", "tv", "anime"}, "description": "The media type to search."},
	}, "query"),
	aiTool("getUserLibrary", "Fetch the user's current watchlist/library to see what they have watched or want to watch.", map[string]any{}),
	aiTool("addToLibrary", "Add a specific movie, tv show, or anime to the user's library.", map[string]any{
		"title":     map[string]any{"type": "string", "description": "The exact title of the media."},
		"mediaType": map[string]any{"type": "string", "description": "The type of media: movie, tv, or anime."},
		"year":      map[string]any{"type": "number", "description": "The release year."},
		"status":    map[string]any{"type": "string", "description": "The status: watched, pending, or wishlist."},
		"notes":     map[string]any{"type": "string", "description": "A short AI-generated review or trivia."},
	}, "title", "mediaType", "year", "status"),
}

func aiTool(name, desc string, props map[string]any, required ...string) map[string]any {
	if required == nil {
		required = []string{}
	}
	return map[string]any{"type": "function", "function": map[string]any{
		"name": name, "description": desc,
		"parameters": map[string]any{"type": "object", "properties": props, "required": required},
	}}
}

type aiMessage struct {
	Role    string `json:"role"`
	Content string `json:"content"`
}

// GET /ai/status — whether the assistant is configured. Public, so the web
// and the app can hide the entry point without spending a chat request.
func (s *Server) aiStatus(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	httpx.JSON(w, 200, map[string]bool{"enabled": s.Cfg.AIAPIKey != ""})
}

// POST /ai/chat
func (s *Server) aiChat(w http.ResponseWriter, r *http.Request) {
	if s.Cfg.AIAPIKey == "" {
		httpx.Error(w, http.StatusServiceUnavailable, "AI assistant is unavailable")
		return
	}
	var in struct {
		Messages []aiMessage `json:"messages"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	// Roles are limited to user/assistant: a client that could send "system"
	// would get a second system message ahead of tools that write to its
	// library. Prompt text is not an authorization boundary; this is.
	v := &httpx.Validation{}
	if n := len(in.Messages); n < 1 || n > aiMaxMessages {
		v.Add("messages", fmt.Sprintf("List should have between 1 and %d items", aiMaxMessages))
	}
	for i, m := range in.Messages {
		if m.Role != "user" && m.Role != "assistant" {
			v.Add(fmt.Sprintf("messages.%d.role", i), "Input should be 'user' or 'assistant'")
		}
		if n := len([]rune(m.Content)); n < 1 || n > aiMaxMessageLen {
			v.Add(fmt.Sprintf("messages.%d.content", i), fmt.Sprintf("String should have between 1 and %d characters", aiMaxMessageLen))
		}
	}
	if !v.OK() {
		v.Write(w)
		return
	}

	h := w.Header()
	h.Set("Content-Type", "text/event-stream")
	h.Set("Cache-Control", "no-store")
	h.Set("X-Accel-Buffering", "no")
	w.WriteHeader(http.StatusOK)

	ctx, cancel := context.WithTimeout(r.Context(), aiRequestTimeout)
	defer cancel()
	out := &aiStream{w: w, rc: http.NewResponseController(w)}
	// The server's write timeout is shorter than an answer may take; this stream gets the assistant's
	// whole allowance (plus a little to send the closing event) instead.
	_ = out.rc.SetWriteDeadline(time.Now().Add(aiRequestTimeout + 10*time.Second))
	conversation := []map[string]any{{"role": "system", "content": aiSystemPrompt}}
	for _, m := range in.Messages {
		conversation = append(conversation, map[string]any{"role": m.Role, "content": m.Content})
	}
	if err := s.aiRun(ctx, currentUser(r).ID, conversation, out); err != nil {
		slog.Error("ai chat", "err", err, "request_id", r.Context().Value(ctxRequestID))
		msg := "Something went wrong. Please try again."
		if pe, ok := err.(aiProviderError); ok {
			msg = fmt.Sprintf("The AI provider returned %d.", int(pe))
		} else if err == errAIToolLimit {
			msg = "The assistant used too many tools for one question. Try a simpler one."
		}
		out.send(map[string]any{"type": "error", "message": msg})
		return
	}
	out.send(map[string]any{"type": "done"})
}

type aiProviderError int

func (e aiProviderError) Error() string { return fmt.Sprintf("provider returned %d", int(e)) }

var errAIToolLimit = fmt.Errorf("tool turn limit reached")

type aiStream struct {
	w  http.ResponseWriter
	rc *http.ResponseController
}

func (o *aiStream) send(ev map[string]any) {
	raw, _ := json.Marshal(ev)
	fmt.Fprintf(o.w, "data: %s\n\n", raw)
	_ = o.rc.Flush()
}

type aiToolCall struct {
	ID, Name, Args string
}

// aiRun is the model loop: ask, run the tools it requests, feed the results
// back, repeat until it answers in plain text or the turn budget is spent.
func (s *Server) aiRun(ctx context.Context, userID string, conversation []map[string]any, out *aiStream) error {
	for turn := 0; turn < aiMaxToolTurns; turn++ {
		text, calls, err := s.aiAsk(ctx, conversation, out)
		if err != nil {
			return err
		}
		if len(calls) == 0 {
			return nil
		}
		wire := make([]map[string]any, len(calls))
		for i, c := range calls {
			wire[i] = map[string]any{"id": c.ID, "type": "function", "function": map[string]any{"name": c.Name, "arguments": c.Args}}
		}
		var content any
		if text != "" {
			content = text
		}
		conversation = append(conversation, map[string]any{"role": "assistant", "content": content, "tool_calls": wire})
		for _, c := range calls {
			result := s.aiTool(ctx, userID, c.Name, c.Args)
			var args any = json.RawMessage("{}")
			if json.Valid([]byte(c.Args)) {
				args = json.RawMessage(c.Args)
			}
			out.send(map[string]any{"type": "tool", "id": c.ID, "name": c.Name, "arguments": args, "result": result})
			raw, _ := json.Marshal(result)
			conversation = append(conversation, map[string]any{"role": "tool", "tool_call_id": c.ID, "content": string(raw)})
		}
	}
	return errAIToolLimit
}

// aiAsk makes one streamed provider call, forwarding text as it arrives and
// collecting any tool calls the model asks for.
func (s *Server) aiAsk(ctx context.Context, conversation []map[string]any, out *aiStream) (string, []aiToolCall, error) {
	body, _ := json.Marshal(map[string]any{"model": s.Cfg.AIModel, "messages": conversation, "tools": aiTools, "stream": true})
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, s.Cfg.AIAPIURL, bytes.NewReader(body))
	if err != nil {
		return "", nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Authorization", "Bearer "+s.Cfg.AIAPIKey)
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return "", nil, err
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		detail, _ := io.ReadAll(io.LimitReader(res.Body, 512))
		slog.Error("ai provider error", "status", res.StatusCode, "body", string(detail))
		return "", nil, aiProviderError(res.StatusCode)
	}

	var text strings.Builder
	var calls []aiToolCall
	sc := bufio.NewScanner(res.Body)
	sc.Buffer(make([]byte, 64<<10), 4<<20)
	for sc.Scan() {
		data, ok := strings.CutPrefix(strings.TrimSpace(sc.Text()), "data: ")
		if !ok || data == "[DONE]" {
			continue
		}
		var chunk struct {
			Choices []struct {
				Delta struct {
					Content   string `json:"content"`
					ToolCalls []struct {
						Index    int    `json:"index"`
						ID       string `json:"id"`
						Function struct {
							Name      string `json:"name"`
							Arguments string `json:"arguments"`
						} `json:"function"`
					} `json:"tool_calls"`
				} `json:"delta"`
			} `json:"choices"`
		}
		if json.Unmarshal([]byte(data), &chunk) != nil || len(chunk.Choices) == 0 {
			continue
		}
		d := chunk.Choices[0].Delta
		if d.Content != "" {
			text.WriteString(d.Content)
			out.send(map[string]any{"type": "text", "text": d.Content})
		}
		for _, tc := range d.ToolCalls {
			if tc.Index < 0 || tc.Index >= aiMaxToolCalls {
				continue
			}
			for len(calls) <= tc.Index {
				calls = append(calls, aiToolCall{})
			}
			c := &calls[tc.Index]
			if tc.ID != "" {
				c.ID = tc.ID
			}
			if tc.Function.Name != "" {
				c.Name = tc.Function.Name
			}
			c.Args += tc.Function.Arguments
		}
	}
	if err := sc.Err(); err != nil {
		return "", nil, err
	}
	return text.String(), calls, nil
}

// aiTool runs one tool for the user. Failures are results the model can read
// and recover from, never a broken stream.
func (s *Server) aiTool(ctx context.Context, userID, name, rawArgs string) map[string]any {
	switch name {
	case "searchMedia":
		var a struct{ Query, Type string }
		if json.Unmarshal([]byte(rawArgs), &a) != nil {
			return map[string]any{"results": []any{}, "error": "Invalid tool arguments."}
		}
		a.Query = strings.TrimSpace(a.Query)
		if a.Query == "" {
			return map[string]any{"results": []any{}, "error": "A query is required."}
		}
		if a.Type == "" {
			a.Type = "movie"
		}
		if !validate.MediaTypes[a.Type] || !s.Cfg.CatalogueConfigured() {
			return map[string]any{"results": []any{}, "error": "Failed to search media."}
		}
		rs, err := s.Media.Search(ctx, a.Query, a.Type)
		if err != nil {
			return map[string]any{"results": []any{}, "error": "Failed to search media."}
		}
		return map[string]any{"results": rs[:min(len(rs), aiSearchResults)], "error": nil}

	case "getUserLibrary":
		library, err := s.aiLibrary(ctx, userID)
		if err != nil {
			slog.Error("ai getUserLibrary", "err", err)
			return map[string]any{"library": []any{}, "error": "Failed to fetch user library."}
		}
		return map[string]any{"library": library, "error": nil}

	case "addToLibrary":
		var a struct {
			Title     string   `json:"title"`
			MediaType string   `json:"mediaType"`
			Year      *float64 `json:"year"`
			Status    string   `json:"status"`
			Notes     *string  `json:"notes"`
		}
		fail := func(msg string) map[string]any { return map[string]any{"success": false, "item": nil, "error": msg} }
		if json.Unmarshal([]byte(rawArgs), &a) != nil {
			return fail("Invalid tool arguments.")
		}
		in := &itemInput{Title: a.Title, MediaType: a.MediaType, Status: a.Status, Notes: a.Notes}
		if a.Year != nil {
			y := int(*a.Year)
			in.Year = &y
		}
		v := &httpx.Validation{}
		in.validate(v, "")
		if !v.OK() {
			return fail(fmt.Sprintf("Invalid %v: %s", v.Errors[0].Loc[1], v.Errors[0].Msg))
		}
		item, err := s.insertItem(ctx, userID, in)
		if es, ok := err.(errStatus); ok {
			return fail(es.msg)
		}
		if err != nil {
			slog.Error("ai addToLibrary", "err", err)
			return fail("Failed to add item.")
		}
		return map[string]any{"success": true, "item": item, "error": nil}
	}
	return map[string]any{"error": "Unknown tool: " + name}
}

// aiLibrary is the slice of the user's library the model gets to see.
func (s *Server) aiLibrary(ctx context.Context, userID string) ([]map[string]any, error) {
	rows, err := s.DB.Query(ctx, `SELECT `+models.WatchlistColumns+` FROM "WatchlistItem" WHERE "userId"=$1
		ORDER BY "updatedAt" DESC, id LIMIT $2`, userID, aiLibraryItems)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	library := []map[string]any{}
	for rows.Next() {
		it, err := models.ScanWatchlistItem(rows)
		if err != nil {
			return nil, err
		}
		library = append(library, map[string]any{"title": it.Title, "mediaType": it.MediaType, "status": it.Status, "year": it.Year})
	}
	return library, rows.Err()
}
