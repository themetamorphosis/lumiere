// Package cache wraps Redis. Everything stored here can be recomputed, so
// every method degrades to "miss" / "allowed" when Redis is unavailable rather
// than failing the request.
package cache

import (
	"context"
	"encoding/json"
	"fmt"
	"log/slog"
	"strings"
	"sync/atomic"
	"time"

	"github.com/redis/go-redis/v9"
)

type Cache struct {
	rdb *redis.Client
	// Rate-limit the "redis is down" log so an outage doesn't flood logs.
	lastWarn atomic.Int64
}

func New(url string) (*Cache, error) {
	opt, err := redis.ParseURL(url)
	if err != nil {
		return nil, fmt.Errorf("parse REDIS_URL: %w", err)
	}
	opt.DialTimeout = 2 * time.Second
	opt.ReadTimeout = 500 * time.Millisecond
	opt.WriteTimeout = 500 * time.Millisecond
	return &Cache{rdb: redis.NewClient(opt)}, nil
}

func (c *Cache) Close() error { return c.rdb.Close() }

func (c *Cache) Ping(ctx context.Context) error { return c.rdb.Ping(ctx).Err() }

func (c *Cache) warn(op string, err error) {
	now := time.Now().Unix()
	if last := c.lastWarn.Load(); now-last >= 30 && c.lastWarn.CompareAndSwap(last, now) {
		slog.Warn("redis unavailable, degrading", "op", op, "err", err)
	}
}

// GetJSON loads key into dst. It returns false on a miss or any error.
func (c *Cache) GetJSON(ctx context.Context, key string, dst any) bool {
	b, err := c.rdb.Get(ctx, key).Bytes()
	if err != nil {
		if err != redis.Nil {
			c.warn("get", err)
		}
		return false
	}
	return json.Unmarshal(b, dst) == nil
}

func (c *Cache) SetJSON(ctx context.Context, key string, v any, ttl time.Duration) {
	b, err := json.Marshal(v)
	if err != nil {
		return
	}
	if err := c.rdb.Set(ctx, key, b, ttl).Err(); err != nil {
		c.warn("set", err)
	}
}

func (c *Cache) GetInt(ctx context.Context, key string) (int64, bool) {
	n, err := c.rdb.Get(ctx, key).Int64()
	if err != nil {
		if err != redis.Nil {
			c.warn("get", err)
		}
		return 0, false
	}
	return n, true
}

func (c *Cache) SetInt(ctx context.Context, key string, v int64, ttl time.Duration) {
	if err := c.rdb.Set(ctx, key, v, ttl).Err(); err != nil {
		c.warn("set", err)
	}
}

func (c *Cache) Del(ctx context.Context, keys ...string) {
	if len(keys) == 0 {
		return
	}
	if err := c.rdb.Del(ctx, keys...).Err(); err != nil {
		c.warn("del", err)
	}
}

// DeletePrefix removes every key starting with prefix. Uses SCAN, never KEYS.
func (c *Cache) DeletePrefix(ctx context.Context, prefix string) (int, error) {
	var cursor uint64
	deleted := 0
	for {
		keys, next, err := c.rdb.Scan(ctx, cursor, prefix+"*", 500).Result()
		if err != nil {
			return deleted, err
		}
		if len(keys) > 0 {
			n, err := c.rdb.Del(ctx, keys...).Result()
			if err != nil {
				return deleted, err
			}
			deleted += int(n)
		}
		if next == 0 {
			return deleted, nil
		}
		cursor = next
	}
}

var incrWithExpiry = redis.NewScript(`
local n = redis.call('INCR', KEYS[1])
if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
return {n, redis.call('PTTL', KEYS[1])}
`)

// Allow implements a fixed-window counter: at most limit hits per window for
// key. It fails open — a Redis outage must not lock everyone out.
func (c *Cache) Allow(ctx context.Context, key string, limit int, window time.Duration) (ok bool, retryAfter time.Duration) {
	bucket := time.Now().UnixMilli() / window.Milliseconds()
	full := fmt.Sprintf("rl:%s:%d", key, bucket)
	res, err := incrWithExpiry.Run(ctx, c.rdb, []string{full}, window.Milliseconds()).Int64Slice()
	if err != nil || len(res) != 2 {
		c.warn("ratelimit", err)
		return true, 0
	}
	if res[0] > int64(limit) {
		ttl := time.Duration(res[1]) * time.Millisecond
		if ttl <= 0 {
			ttl = window
		}
		return false, ttl
	}
	return true, 0
}

// Info returns a few INFO fields for the admin system page.
func (c *Cache) Info(ctx context.Context) map[string]string {
	out := map[string]string{}
	raw, err := c.rdb.Info(ctx, "server", "memory", "clients", "keyspace", "stats").Result()
	if err != nil {
		return out
	}
	want := map[string]bool{
		"redis_version": true, "used_memory_human": true, "connected_clients": true,
		"uptime_in_seconds": true, "keyspace_hits": true, "keyspace_misses": true, "db0": true,
	}
	for _, line := range strings.Split(raw, "\n") {
		k, v, ok := strings.Cut(strings.TrimSpace(line), ":")
		if ok && want[k] {
			out[k] = v
		}
	}
	return out
}
