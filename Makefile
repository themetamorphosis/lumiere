# Everything runs in containers, so the only host requirement is Docker.
GO_IMAGE   := golang:1.27.4-bookworm
NODE_IMAGE := node:24.22.3-bookworm-slim
UID_GID    := $(shell id -u):$(shell id -g)
GO_RUN     := docker run --rm -u $(UID_GID) -e HOME=/tmp -e GOCACHE=/tmp/gocache -e GOMODCACHE=/tmp/gomod -v lumiere-go-cache:/tmp -v $(CURDIR)/services/api:/src -w /src
NODE_RUN   := docker run --rm -u $(UID_GID) -e HOME=/tmp -e PUPPETEER_SKIP_DOWNLOAD=true -v $(CURDIR)/apps/web:/app -w /app

.PHONY: up down logs test test-api test-web lint promote-admin

up:            ## Build and start the full stack
	docker compose up --build -d
	@echo "web http://localhost:3000  api http://localhost:8000"

down:          ## Stop the stack (data volumes are kept)
	docker compose down

logs:
	docker compose logs -f api web

test: test-api test-web

test-api:      ## Go vet + unit + integration tests against throwaway Postgres/Redis
	docker network create lumiere-test >/dev/null 2>&1 || true
	docker run -d --rm --name lumiere-test-pg --network lumiere-test -e POSTGRES_USER=lumiere -e POSTGRES_PASSWORD=lumiere -e POSTGRES_DB=lumiere_test postgres:17.12 >/dev/null
	docker run -d --rm --name lumiere-test-redis --network lumiere-test redis:8.12.0 >/dev/null
	sleep 5
	$(GO_RUN) --network lumiere-test \
		-e TEST_DATABASE_URL=postgres://lumiere:lumiere@lumiere-test-pg:5432/lumiere_test \
		-e TEST_REDIS_URL=redis://lumiere-test-redis:6379/15 \
		$(GO_IMAGE) sh -c 'go vet ./... && go test -p 1 -count=1 ./...'; \
		status=$$?; docker rm -f lumiere-test-pg lumiere-test-redis >/dev/null; exit $$status

test-web:      ## Typecheck, lint and unit tests for the Next.js app
	$(NODE_RUN) $(NODE_IMAGE) sh -c 'npm ci --no-audit --no-fund && npm run typecheck && npm run lint && npm test'

promote-admin: ## make promote-admin EMAIL=you@example.com
	docker compose exec api /app/api promote-admin $(EMAIL)
