FROM golang:1.27.4-bookworm AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
ARG VERSION=dev
RUN CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -X github.com/themetamorphosis/lumiere/services/api/internal/handlers.Version=${VERSION}" -o /out/api ./cmd/api
# Created here so the named volume mounted over it inherits non-root ownership.
RUN mkdir -p /out/uploads

# Distroless: no shell, no package manager, runs as non-root.
FROM gcr.io/distroless/static-debian12:nonroot
WORKDIR /app
COPY --from=build /out/api /app/api
COPY --from=build --chown=65532:65532 /out/uploads /app/uploads
ENV ADDR=:8000 UPLOAD_DIR=/app/uploads
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 CMD ["/app/api", "healthcheck"]
ENTRYPOINT ["/app/api"]
