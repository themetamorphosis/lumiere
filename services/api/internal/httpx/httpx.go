// Package httpx holds JSON response helpers. Error bodies keep the FastAPI
// shape the frontend already parses: {"detail": "..."} for ordinary errors and
// {"detail": [{"loc": [...], "msg": "...", "type": "..."}]} for validation.
package httpx

import (
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"strings"
)

func JSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		slog.Debug("write response", "err", err)
	}
}

func Error(w http.ResponseWriter, status int, detail any) {
	JSON(w, status, map[string]any{"detail": detail})
}

type FieldError struct {
	Loc  []any  `json:"loc"`
	Msg  string `json:"msg"`
	Type string `json:"type"`
}

// Validation collects field errors and writes them as one 422.
type Validation struct{ Errors []FieldError }

func (v *Validation) Add(field, msg string) {
	v.Errors = append(v.Errors, FieldError{Loc: []any{"body", field}, Msg: msg, Type: "value_error"})
}

func (v *Validation) AddQuery(field, msg string) {
	v.Errors = append(v.Errors, FieldError{Loc: []any{"query", field}, Msg: msg, Type: "value_error"})
}

func (v *Validation) OK() bool { return len(v.Errors) == 0 }

func (v *Validation) Write(w http.ResponseWriter) {
	Error(w, http.StatusUnprocessableEntity, v.Errors)
}

func Invalid(w http.ResponseWriter, field, msg string) {
	v := &Validation{}
	v.Add(field, msg)
	v.Write(w)
}

const maxJSONBody = 1 << 20 // 1 MiB

// Decode reads a JSON body into dst. On failure it writes a 422 and returns
// false. Unknown fields are ignored, as Pydantic does by default.
func Decode(w http.ResponseWriter, r *http.Request, dst any) bool {
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxJSONBody))
	if err != nil {
		var mbe *http.MaxBytesError
		if errors.As(err, &mbe) {
			Error(w, http.StatusRequestEntityTooLarge, "Request body too large")
		} else {
			Error(w, http.StatusBadRequest, "Could not read request body")
		}
		return false
	}
	if len(strings.TrimSpace(string(body))) == 0 {
		Invalid(w, "body", "Field required")
		return false
	}
	if err := json.Unmarshal(body, dst); err != nil {
		var te *json.UnmarshalTypeError
		if errors.As(err, &te) {
			Invalid(w, te.Field, "Invalid value type, expected "+te.Type.String())
		} else {
			Invalid(w, "body", "JSON decode error")
		}
		return false
	}
	return true
}

// Patch is a JSON object decoded lazily so a handler can distinguish an absent
// field ("leave alone") from an explicit null ("clear it").
type Patch map[string]json.RawMessage

func (p Patch) Has(k string) bool { _, ok := p[k]; return ok }

func (p Patch) IsNull(k string) bool {
	v, ok := p[k]
	return ok && strings.TrimSpace(string(v)) == "null"
}

// Get unmarshals field k into dst. Returns (present, error).
func (p Patch) Get(k string, dst any) (bool, error) {
	v, ok := p[k]
	if !ok {
		return false, nil
	}
	return true, json.Unmarshal(v, dst)
}
