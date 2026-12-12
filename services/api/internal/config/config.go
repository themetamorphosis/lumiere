// Package config reads the API's settings from the environment (and an
// optional .env file) and refuses to start with unsafe values.
package config

import (
	"bufio"
	"errors"
	"fmt"
	"net"
	"os"
	"strconv"
	"strings"
	"time"
)

const minSecretKeyLength = 32

// Substrings that mark a key as a placeholder. Matched as substrings: an
// exact-match list lets near-misses like "change-me-in-production" through.
var placeholderSecretMarkers = []string{
	"change", "secret-key", "example", "placeholder", "dummy", "insecure", "your-",
}

var hardenedEnvironments = map[string]bool{"production": true, "staging": true}

const generateHint = `generate one with: openssl rand -base64 48`

type Config struct {
	Environment string
	Addr        string
	APIPrefix   string
	FrontendURL string
	Origins     []string

	SecretKey           string
	AccessTokenTTL      time.Duration
	RefreshTokenTTL     time.Duration
	DatabaseURL         string
	RedisURL            string
	TMDBAPIKey          string
	UploadDir           string
	TrustedProxies      []*net.IPNet
	AdminEmails         map[string]bool
	SMTPHost            string
	SMTPPort            int
	SMTPFrom            string
	SMTPUsername        string
	SMTPPassword        string
	SMTPStartTLS        bool
	MaxEnrichmentQueue  int
	EnrichmentWorkers   int
	DisableRateLimiting bool

	// The assistant's model provider (an OpenAI-compatible chat API).
	AIAPIURL string
	AIModel  string
	AIAPIKey string
}

func (c *Config) Hardened() bool { return hardenedEnvironments[strings.ToLower(c.Environment)] }

// CatalogueConfigured reports whether TMDB calls can succeed.
func (c *Config) CatalogueConfigured() bool {
	switch strings.TrimSpace(c.TMDBAPIKey) {
	case "", "local-development-placeholder", "your_tmdb_api_key_here":
		return false
	}
	return true
}

// Load reads configuration. Values already in the environment win over .env.
func Load() (*Config, error) {
	loadDotEnv(".env")

	c := &Config{
		Environment:         get("ENVIRONMENT", "development"),
		Addr:                get("ADDR", ":8000"),
		APIPrefix:           "/api/v1",
		FrontendURL:         get("FRONTEND_URL", "http://localhost:3000"),
		SecretKey:           strings.TrimSpace(os.Getenv("SECRET_KEY")),
		DatabaseURL:         normalizeDatabaseURL(os.Getenv("DATABASE_URL")),
		RedisURL:            get("REDIS_URL", "redis://localhost:6379/0"),
		TMDBAPIKey:          os.Getenv("TMDB_API_KEY"),
		UploadDir:           os.Getenv("UPLOAD_DIR"),
		SMTPHost:            os.Getenv("SMTP_HOST"),
		SMTPFrom:            os.Getenv("SMTP_FROM"),
		SMTPUsername:        os.Getenv("SMTP_USERNAME"),
		SMTPPassword:        os.Getenv("SMTP_PASSWORD"),
		DisableRateLimiting: getBool("DISABLE_RATE_LIMITING", false),
		AIAPIURL:            get("AI_API_URL", "https://api.deepseek.com/chat/completions"),
		AIModel:             get("AI_MODEL", "deepseek-chat"),
		AIAPIKey:            strings.TrimSpace(os.Getenv("AI_API_KEY")),
		AdminEmails:         map[string]bool{},
	}
	var err error
	if c.AccessTokenTTL, err = getMinutes("ACCESS_TOKEN_EXPIRE_MINUTES", 60*24); err != nil {
		return nil, err
	}
	days, err := getInt("REFRESH_TOKEN_EXPIRE_DAYS", 7)
	if err != nil {
		return nil, err
	}
	c.RefreshTokenTTL = time.Duration(days) * 24 * time.Hour
	if c.SMTPPort, err = getInt("SMTP_PORT", 587); err != nil {
		return nil, err
	}
	c.SMTPStartTLS = getBool("SMTP_STARTTLS", true)
	if c.EnrichmentWorkers, err = getInt("ENRICHMENT_WORKERS", 4); err != nil {
		return nil, err
	}
	if c.MaxEnrichmentQueue, err = getInt("ENRICHMENT_QUEUE", 512); err != nil {
		return nil, err
	}
	if c.UploadDir == "" {
		wd, _ := os.Getwd()
		c.UploadDir = wd + string(os.PathSeparator) + "uploads"
	}
	for _, o := range strings.Split(c.FrontendURL, ",") {
		if o = strings.TrimSpace(o); o != "" {
			c.Origins = append(c.Origins, strings.TrimRight(o, "/"))
		}
	}
	for _, e := range strings.Split(os.Getenv("ADMIN_EMAILS"), ",") {
		if e = strings.ToLower(strings.TrimSpace(e)); e != "" {
			c.AdminEmails[e] = true
		}
	}
	// TRUSTED_PROXY_IPS is the old name; both accept IPs or CIDRs.
	for _, key := range []string{"TRUSTED_PROXY_IPS", "TRUSTED_PROXY_CIDRS"} {
		for _, p := range strings.Split(os.Getenv(key), ",") {
			if p = strings.TrimSpace(p); p == "" {
				continue
			}
			if !strings.Contains(p, "/") {
				if strings.Contains(p, ":") {
					p += "/128"
				} else {
					p += "/32"
				}
			}
			_, n, err := net.ParseCIDR(p)
			if err != nil {
				return nil, fmt.Errorf("%s: invalid entry %q", key, p)
			}
			c.TrustedProxies = append(c.TrustedProxies, n)
		}
	}
	return c, c.validate()
}

func (c *Config) validate() error {
	if c.SecretKey == "" {
		return errors.New("SECRET_KEY must be set — " + generateHint)
	}
	if len(c.SecretKey) < minSecretKeyLength {
		return fmt.Errorf("SECRET_KEY must be at least %d characters (got %d) — %s",
			minSecretKeyLength, len(c.SecretKey), generateHint)
	}
	if c.DatabaseURL == "" {
		return errors.New("DATABASE_URL must be set")
	}
	if !c.Hardened() {
		return nil
	}
	if c.SMTPHost != "" && (!c.SMTPStartTLS || !strings.HasPrefix(c.FrontendURL, "https://")) {
		return errors.New("account recovery requires SMTP STARTTLS and an HTTPS FRONTEND_URL")
	}
	lowered := strings.ToLower(c.SecretKey)
	for _, m := range placeholderSecretMarkers {
		if strings.Contains(lowered, m) {
			return fmt.Errorf("SECRET_KEY looks like a placeholder (contains %q) and ENVIRONMENT is %q — %s",
				m, c.Environment, generateHint)
		}
	}
	return nil
}

// normalizeDatabaseURL accepts the SQLAlchemy-style URL the Python service
// used ("postgresql+asyncpg://") so existing .env files keep working.
func normalizeDatabaseURL(u string) string {
	for _, prefix := range []string{"postgresql+asyncpg://", "postgresql+psycopg://", "postgresql+psycopg2://"} {
		if strings.HasPrefix(u, prefix) {
			return "postgres://" + strings.TrimPrefix(u, prefix)
		}
	}
	return u
}

func get(key, def string) string {
	if v, ok := os.LookupEnv(key); ok && v != "" {
		return v
	}
	return def
}

func getInt(key string, def int) (int, error) {
	v := os.Getenv(key)
	if v == "" {
		return def, nil
	}
	n, err := strconv.Atoi(v)
	if err != nil {
		return 0, fmt.Errorf("%s must be an integer", key)
	}
	return n, nil
}

func getMinutes(key string, def int) (time.Duration, error) {
	n, err := getInt(key, def)
	return time.Duration(n) * time.Minute, err
}

func getBool(key string, def bool) bool {
	switch strings.ToLower(os.Getenv(key)) {
	case "1", "true", "yes", "on":
		return true
	case "0", "false", "no", "off":
		return false
	}
	return def
}

// loadDotEnv sets variables from a KEY=VALUE file without overriding ones
// already present in the environment.
func loadDotEnv(path string) {
	f, err := os.Open(path)
	if err != nil {
		return
	}
	defer f.Close()
	s := bufio.NewScanner(f)
	for s.Scan() {
		line := strings.TrimSpace(s.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		k, v, ok := strings.Cut(line, "=")
		if !ok {
			continue
		}
		k = strings.TrimSpace(k)
		v = strings.TrimSpace(v)
		if i := strings.Index(v, " #"); i >= 0 {
			v = strings.TrimSpace(v[:i])
		}
		v = strings.Trim(v, `"'`)
		if _, exists := os.LookupEnv(k); !exists {
			os.Setenv(k, v)
		}
	}
}
