package config

import (
	"strings"
	"testing"
)

func TestLoadReadsAssistantProvider(t *testing.T) {
	t.Chdir(t.TempDir())
	t.Setenv("SECRET_KEY", strings.Repeat("k", 40))
	t.Setenv("DATABASE_URL", "postgres://x")
	t.Setenv("AI_API_URL", "")
	t.Setenv("AI_MODEL", "")
	t.Setenv("AI_API_KEY", "  ")
	c, err := Load()
	if err != nil {
		t.Fatal(err)
	}
	if c.AIAPIURL != "https://api.deepseek.com/chat/completions" || c.AIModel != "deepseek-chat" || c.AIAPIKey != "" {
		t.Fatalf("defaults: %+v", c)
	}
	t.Setenv("AI_API_URL", "http://provider/v1/chat")
	t.Setenv("AI_MODEL", "m")
	t.Setenv("AI_API_KEY", " k ")
	c, err = Load()
	if err != nil {
		t.Fatal(err)
	}
	if c.AIAPIURL != "http://provider/v1/chat" || c.AIModel != "m" || c.AIAPIKey != "k" {
		t.Fatalf("set: %+v", c)
	}
}
