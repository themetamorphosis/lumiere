// Package validate holds the input rules shared across handlers.
package validate

import (
	"errors"
	"fmt"
	"net/mail"
	"regexp"
	"strings"
	"unicode"
	"unicode/utf8"
)

var MediaTypes = map[string]bool{"movie": true, "tv": true, "anime": true}
var Statuses = map[string]bool{"watched": true, "pending": true, "wishlist": true}

const (
	HandleMin       = 3
	HandleMax       = 30
	SlugMin         = 3
	SlugMax         = 32
	MaxPasswordByte = 72
	MinPasswordLen  = 8
)

var handleRE = regexp.MustCompile(`^[a-z0-9_]+$`)
var slugRE = regexp.MustCompile(`^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$`)

// Handles that would impersonate the product or read as an official account.
var reservedHandles = set("admin", "administrator", "api", "everyone", "here", "lumiere", "mod",
	"moderator", "null", "official", "root", "staff", "support", "system", "undefined")

// Slugs that would collide with a frontend route or read as official.
var reservedSlugs = set("about", "admin", "ai", "api", "auth", "dashboard", "discovery", "help",
	"library", "login", "logout", "lumiere", "new", "null", "profile", "public", "register",
	"settings", "share", "social", "static", "support", "undefined", "watchlist", "wishlist")

func set(xs ...string) map[string]bool {
	m := make(map[string]bool, len(xs))
	for _, x := range xs {
		m[x] = true
	}
	return m
}

// Handle normalizes ("@Noor " → "noor") and checks a public handle.
func Handle(v string) (string, error) {
	h := strings.ToLower(strings.TrimLeft(strings.TrimSpace(v), "@"))
	if n := utf8.RuneCountInString(h); n < HandleMin || n > HandleMax {
		return "", fmt.Errorf("Handle must be between %d and %d characters", HandleMin, HandleMax)
	}
	if !handleRE.MatchString(h) {
		return "", errors.New("Handle may contain only lowercase letters, numbers and underscores")
	}
	if reservedHandles[h] {
		return "", fmt.Errorf("'%s' is reserved and cannot be used as a handle", h)
	}
	return h, nil
}

func NormalizeSlug(v string) string { return strings.ToLower(strings.TrimSpace(v)) }

func Slug(v string) (string, error) {
	s := NormalizeSlug(v)
	if n := utf8.RuneCountInString(s); n < SlugMin || n > SlugMax {
		return "", fmt.Errorf("Handle must be between %d and %d characters", SlugMin, SlugMax)
	}
	if !slugRE.MatchString(s) {
		return "", errors.New("Handle may contain only lowercase letters, numbers and hyphens, and must start and end with a letter or number")
	}
	if reservedSlugs[s] {
		return "", fmt.Errorf("'%s' is reserved and cannot be used as a handle", s)
	}
	return s, nil
}

func Password(v string) error {
	if utf8.RuneCountInString(v) < MinPasswordLen {
		return errors.New("String should have at least 8 characters")
	}
	if len(v) > MaxPasswordByte {
		return fmt.Errorf("Password must be at most %d bytes (non-ASCII characters count as more than one)", MaxPasswordByte)
	}
	for _, r := range v {
		if unicode.IsDigit(r) || !(unicode.IsLetter(r) || unicode.IsNumber(r)) {
			return nil
		}
	}
	return errors.New("Password must contain at least one digit or special character")
}

// Email validates an address and returns it with the domain lowercased, the
// normalization email-validator applied in the Python service.
func Email(v string) (string, error) {
	v = strings.TrimSpace(v)
	addr, err := mail.ParseAddress(v)
	if err != nil || addr.Address != v || addr.Name != "" {
		return "", errors.New("value is not a valid email address")
	}
	local, domain, ok := strings.Cut(v, "@")
	if !ok || local == "" || !strings.Contains(domain, ".") || strings.HasSuffix(domain, ".") ||
		strings.ContainsAny(v, " \t\r\n") || len(v) > 254 {
		return "", errors.New("value is not a valid email address")
	}
	return local + "@" + strings.ToLower(domain), nil
}

// Dedupe keeps the first occurrence of each value, preserving order.
func Dedupe(xs []string) []string {
	seen := map[string]bool{}
	out := make([]string, 0, len(xs))
	for _, x := range xs {
		if !seen[x] {
			seen[x] = true
			out = append(out, x)
		}
	}
	return out
}

func AllIn(xs []string, allowed map[string]bool) bool {
	for _, x := range xs {
		if !allowed[x] {
			return false
		}
	}
	return true
}

// EscapeLike neutralizes LIKE wildcards; use with ESCAPE '\'.
func EscapeLike(v string) string {
	r := strings.NewReplacer(`\`, `\\`, `%`, `\%`, `_`, `\_`)
	return r.Replace(v)
}
