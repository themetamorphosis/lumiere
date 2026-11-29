package handlers

import (
	"bytes"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
)

const (
	avatarsSubdir   = "avatars"
	snapshotsSubdir = "snapshots"
	maxAvatarBytes  = 10 << 20
	maxSnapshotSize = 5 << 20
)

var allowedUploadTypes = map[string]bool{"image/jpeg": true, "image/png": true, "image/webp": true, "image/gif": true}

// DetectImage returns the extension implied by the file's magic bytes. The
// stored extension comes from the bytes, never the client's filename: the
// file server picks Content-Type from the extension, so "evil.html" with a
// GIF header would otherwise be served as HTML from our origin.
func DetectImage(b []byte) (ext string, ok bool) {
	switch {
	case bytes.HasPrefix(b, []byte("\xff\xd8\xff")):
		return "jpg", true
	case bytes.HasPrefix(b, []byte("\x89PNG\r\n\x1a\n")):
		return "png", true
	case len(b) >= 12 && bytes.HasPrefix(b, []byte("RIFF")) && string(b[8:12]) == "WEBP":
		return "webp", true
	case bytes.HasPrefix(b, []byte("GIF87a")), bytes.HasPrefix(b, []byte("GIF89a")):
		return "gif", true
	}
	return "", false
}

// readImage reads the "file" part, aborting as soon as it exceeds max.
func readImage(w http.ResponseWriter, r *http.Request, max int64) ([]byte, string, bool) {
	r.Body = http.MaxBytesReader(w, r.Body, max+(1<<20))
	mr, err := r.MultipartReader()
	if err != nil {
		httpx.Invalid(w, "file", "Field required")
		return nil, "", false
	}
	tooLarge := fmt.Sprintf("File too large. Max %dMB.", max>>20)
	for {
		part, err := mr.NextPart()
		if errors.Is(err, io.EOF) {
			httpx.Invalid(w, "file", "Field required")
			return nil, "", false
		}
		if err != nil {
			var mbe *http.MaxBytesError
			if errors.As(err, &mbe) {
				httpx.Error(w, 413, tooLarge)
			} else {
				httpx.Error(w, 400, "Malformed upload")
			}
			return nil, "", false
		}
		if part.FormName() != "file" {
			part.Close()
			continue
		}
		data, err := io.ReadAll(io.LimitReader(part, max+1))
		part.Close()
		if err != nil {
			httpx.Error(w, 413, tooLarge)
			return nil, "", false
		}
		if int64(len(data)) > max {
			httpx.Error(w, 413, tooLarge)
			return nil, "", false
		}
		if ct := strings.ToLower(strings.TrimSpace(strings.Split(part.Header.Get("Content-Type"), ";")[0])); !allowedUploadTypes[ct] {
			httpx.Error(w, 400, "Invalid file type. Use JPEG, PNG, WebP, or GIF.")
			return nil, "", false
		}
		ext, ok := DetectImage(data)
		if !ok {
			httpx.Error(w, 400, "File content does not match an allowed image format.")
			return nil, "", false
		}
		return data, ext, true
	}
}

func (s *Server) store(subdir, name string, data []byte) (string, error) {
	dir, err := s.uploadSubdir(subdir)
	if err != nil {
		return "", err
	}
	if err := os.WriteFile(filepath.Join(dir, name), data, 0o644); err != nil {
		return "", err
	}
	return publicURL(subdir, name), nil
}

// localPathFor maps one of our own upload URLs back to a file inside subdir,
// or "" for anything else (external URLs, traversal attempts).
func (s *Server) localPathFor(url *string, subdir string) string {
	if url == nil {
		return ""
	}
	prefix := "/uploads/" + subdir + "/"
	if !strings.HasPrefix(*url, prefix) {
		return ""
	}
	name := strings.TrimPrefix(*url, prefix)
	if name == "" || strings.ContainsAny(name, `/\`) || name == "." || name == ".." {
		return ""
	}
	root, _ := filepath.Abs(filepath.Join(s.Cfg.UploadDir, subdir))
	cand, _ := filepath.Abs(filepath.Join(root, name))
	if filepath.Dir(cand) != root {
		return ""
	}
	return cand
}

// POST /upload — replaces the avatar and deletes the superseded file.
func (s *Server) uploadAvatar(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r)
	data, ext, ok := readImage(w, r, maxAvatarBytes)
	if !ok {
		return
	}
	url, err := s.store(avatarsSubdir, fmt.Sprintf("%s-%d.%s", u.ID, time.Now().UnixMilli(), ext), data)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	var previous *string
	if err := s.DB.QueryRow(r.Context(), `UPDATE "User" u SET image=$1, "updatedAt"=now()
		FROM (SELECT image FROM "User" WHERE id=$2 FOR UPDATE) old WHERE u.id=$2 RETURNING old.image`,
		url, u.ID).Scan(&previous); err != nil {
		s.internal(w, r, err)
		return
	}
	if previous != nil && *previous != url {
		if p := s.localPathFor(previous, avatarsSubdir); p != "" {
			if err := os.Remove(p); err != nil && !os.IsNotExist(err) {
				slog.Warn("could not remove superseded avatar", "path", p, "err", err)
			}
		}
	}
	httpx.JSON(w, 200, map[string]any{"success": true, "imageUrl": url})
}

// POST /snapshots — dashboard share images.
func (s *Server) uploadSnapshot(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r)
	data, ext, ok := readImage(w, r, maxSnapshotSize)
	if !ok {
		return
	}
	url, err := s.store(snapshotsSubdir, fmt.Sprintf("dash-%s-%d.%s", u.ID, time.Now().UnixMilli(), ext), data)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]any{"success": true, "imageUrl": url})
}
