// Package mail sends the password reset email.
package mail

import (
	"crypto/tls"
	"fmt"
	"net"
	"net/smtp"
	"net/url"
	"strings"
	"time"

	"github.com/themetamorphosis/lumiere/services/api/internal/config"
)

func Enabled(c *config.Config) bool { return c.SMTPHost != "" && c.SMTPFrom != "" }

// SendReset delivers a reset link. The token travels in the URL fragment so it
// never reaches server logs or Referer headers.
func SendReset(c *config.Config, recipient, token string) error {
	link := strings.TrimRight(strings.Split(c.FrontendURL, ",")[0], "/") +
		"/reset-password#" + url.Values{"token": {token}}.Encode()
	body := "Use this link to choose a new password:\r\n\r\n" + link + "\r\n\r\n" +
		"This link expires in 30 minutes and works once. " +
		"You can ignore this message if you did not request it.\r\n"
	msg := strings.Join([]string{
		"From: " + c.SMTPFrom,
		"To: " + recipient,
		"Subject: Reset your Lumière password",
		"MIME-Version: 1.0",
		"Content-Type: text/plain; charset=utf-8",
		"Date: " + time.Now().UTC().Format(time.RFC1123Z),
		"", body,
	}, "\r\n")

	addr := net.JoinHostPort(c.SMTPHost, fmt.Sprint(c.SMTPPort))
	conn, err := net.DialTimeout("tcp", addr, 10*time.Second)
	if err != nil {
		return err
	}
	conn.SetDeadline(time.Now().Add(30 * time.Second))
	client, err := smtp.NewClient(conn, c.SMTPHost)
	if err != nil {
		conn.Close()
		return err
	}
	defer client.Close()
	if c.SMTPStartTLS {
		if err := client.StartTLS(&tls.Config{ServerName: c.SMTPHost, MinVersion: tls.VersionTLS12}); err != nil {
			return err
		}
	}
	if c.SMTPUsername != "" {
		if err := client.Auth(smtp.PlainAuth("", c.SMTPUsername, c.SMTPPassword, c.SMTPHost)); err != nil {
			return err
		}
	}
	if err := client.Mail(c.SMTPFrom); err != nil {
		return err
	}
	if err := client.Rcpt(recipient); err != nil {
		return err
	}
	w, err := client.Data()
	if err != nil {
		return err
	}
	if _, err := w.Write([]byte(msg)); err != nil {
		return err
	}
	if err := w.Close(); err != nil {
		return err
	}
	return client.Quit()
}
