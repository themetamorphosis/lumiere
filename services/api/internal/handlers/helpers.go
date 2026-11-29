package handlers

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"strconv"
	"strings"

	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
)

// errStatus lets a transaction body abort with a specific HTTP answer.
type errStatus struct {
	code int
	msg  string
}

func (e errStatus) Error() string { return e.msg }

func itoa(n int) string { return strconv.Itoa(n) }

func (s *Server) internal(w http.ResponseWriter, r *http.Request, err error) {
	id, _ := r.Context().Value(ctxRequestID).(string)
	slog.Error("internal error", "err", err, "path", r.URL.Path, "request_id", id)
	httpx.JSON(w, 500, map[string]string{"detail": "Internal server error", "request_id": id})
}

// decodeOptional decodes a JSON body that may be absent or "null".
func decodeOptional(r *http.Request, dst any) error {
	b, err := io.ReadAll(r.Body)
	if err != nil {
		return err
	}
	t := strings.TrimSpace(string(b))
	if t == "" || t == "null" {
		return nil
	}
	return json.Unmarshal(b, dst)
}

// queryInt parses an optional integer query parameter with bounds. On error
// it records a validation failure and returns def.
func queryInt(r *http.Request, v *httpx.Validation, name string, def, min, max int) int {
	raw := r.URL.Query().Get(name)
	if raw == "" {
		return def
	}
	n, err := strconv.Atoi(raw)
	if err != nil {
		v.AddQuery(name, "Input should be a valid integer")
		return def
	}
	if n < min || (max >= 0 && n > max) {
		if max >= 0 {
			v.AddQuery(name, "Input should be between "+itoa(min)+" and "+itoa(max))
		} else {
			v.AddQuery(name, "Input should be greater than or equal to "+itoa(min))
		}
		return def
	}
	return n
}

func queryOptInt(r *http.Request, v *httpx.Validation, name string) *int {
	raw := r.URL.Query().Get(name)
	if raw == "" {
		return nil
	}
	n, err := strconv.Atoi(raw)
	if err != nil {
		v.AddQuery(name, "Input should be a valid integer")
		return nil
	}
	return &n
}

func oneOf(val string, allowed ...string) bool {
	for _, a := range allowed {
		if val == a {
			return true
		}
	}
	return false
}
