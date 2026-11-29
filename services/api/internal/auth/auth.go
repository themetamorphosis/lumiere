// Package auth issues and verifies JWTs and hashes passwords. Claims match the
// Python service exactly (sub=email, type, family, auth_version), so sessions
// issued before the cutover stay valid.
package auth

import (
	"errors"
	"time"

	"github.com/golang-jwt/jwt/v5"
	"golang.org/x/crypto/bcrypt"
)

const (
	TypeAccess  = "access"
	TypeRefresh = "refresh"
	// bcrypt refuses inputs over 72 bytes rather than truncating them.
	MaxPasswordBytes = 72
	bcryptCost       = 12
)

type Claims struct {
	Type        string  `json:"type"`
	Family      string  `json:"family,omitempty"`
	AuthVersion *string `json:"auth_version,omitempty"`
	jwt.RegisteredClaims
}

type Issuer struct {
	key        []byte
	accessTTL  time.Duration
	refreshTTL time.Duration
}

func NewIssuer(secret string, accessTTL, refreshTTL time.Duration) *Issuer {
	return &Issuer{key: []byte(secret), accessTTL: accessTTL, refreshTTL: refreshTTL}
}

func (i *Issuer) sign(c Claims) (string, error) {
	return jwt.NewWithClaims(jwt.SigningMethodHS256, c).SignedString(i.key)
}

func (i *Issuer) Access(email string, authVersion *string) (string, error) {
	return i.sign(Claims{
		Type:             TypeAccess,
		AuthVersion:      authVersion,
		RegisteredClaims: jwt.RegisteredClaims{Subject: email, ExpiresAt: jwt.NewNumericDate(time.Now().Add(i.accessTTL))},
	})
}

func (i *Issuer) Refresh(email, family string, authVersion *string) (string, error) {
	return i.sign(Claims{
		Type:             TypeRefresh,
		Family:           family,
		AuthVersion:      authVersion,
		RegisteredClaims: jwt.RegisteredClaims{Subject: email, ExpiresAt: jwt.NewNumericDate(time.Now().Add(i.refreshTTL))},
	})
}

var ErrInvalidToken = errors.New("invalid token")

func (i *Issuer) Parse(token string) (*Claims, error) {
	c := &Claims{}
	t, err := jwt.ParseWithClaims(token, c, func(t *jwt.Token) (any, error) {
		return i.key, nil
	}, jwt.WithValidMethods([]string{"HS256"}), jwt.WithExpirationRequired())
	if err != nil || !t.Valid {
		return nil, ErrInvalidToken
	}
	return c, nil
}

type TokenPair struct {
	AccessToken  string `json:"access_token"`
	RefreshToken string `json:"refresh_token"`
	TokenType    string `json:"token_type"`
}

func (i *Issuer) Pair(email, family string, authVersion *string) (TokenPair, error) {
	a, err := i.Access(email, authVersion)
	if err != nil {
		return TokenPair{}, err
	}
	r, err := i.Refresh(email, family, authVersion)
	if err != nil {
		return TokenPair{}, err
	}
	return TokenPair{AccessToken: a, RefreshToken: r, TokenType: "bearer"}, nil
}

func HashPassword(pw string) (string, error) {
	b, err := bcrypt.GenerateFromPassword([]byte(pw), bcryptCost)
	return string(b), err
}

// CheckPassword treats an over-long candidate as a failed match: no hash we
// ever produced could have come from one.
func CheckPassword(pw, hash string) bool {
	if len(pw) > MaxPasswordBytes {
		return false
	}
	return bcrypt.CompareHashAndPassword([]byte(hash), []byte(pw)) == nil
}

// DummyHash is compared against when an account doesn't exist, so the miss
// path costs the same as the hit path and timing can't enumerate emails.
var DummyHash = func() string {
	h, _ := bcrypt.GenerateFromPassword([]byte("not-a-real-password-placeholder"), bcryptCost)
	return string(h)
}()
