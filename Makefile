# Everything runs in containers, so the only host requirement is Docker.
GO_IMAGE   := golang:1.27.4-bookworm
NODE_IMAGE := node:24.22.3-bookworm-slim
UID_GID    := $(shell id -u):$(shell id -g)
GO_RUN     := docker run --rm -u $(UID_GID) -e HOME=/tmp -e GOCACHE=/tmp/gocache -e GOMODCACHE=/tmp/gomod -v lumiere-go-cache:/tmp -v $(CURDIR)/services/api:/src -w /src
NODE_RUN   := docker run --rm -u $(UID_GID) -e HOME=/tmp -e PUPPETEER_SKIP_DOWNLOAD=true -v $(CURDIR)/apps/web:/app -w /app

# The Android toolchain image is built from infra/android/Dockerfile and tagged
# by that file's hash, so changing the pinned SDK rebuilds it.
ANDROID_IMAGE := lumiere-android:$(shell sha256sum infra/android/Dockerfile | cut -c1-12)
ANDROID_RUN   := docker run --rm -u $(UID_GID) -e HOME=/repo/.cache/home -e GRADLE_USER_HOME=/repo/.cache/gradle -v $(CURDIR):/repo -w /repo/android
GRADLE        := $(ANDROID_RUN) $(ANDROID_IMAGE) ./gradlew --no-daemon --console=plain

.PHONY: up down logs test test-api test-web lint promote-admin \
	android-cache android-image android-lint android-test android-build android-apk android-release android-jank \
	no-pragmas verify verify-android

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
		$(GO_IMAGE) sh -c 'go vet ./... && go test -p 1 -count=1 -race ./...'; \
		status=$$?; docker rm -f lumiere-test-pg lumiere-test-redis >/dev/null; exit $$status

test-web:      ## Typecheck, lint and unit tests for the Next.js app
	$(NODE_RUN) $(NODE_IMAGE) sh -c 'npm ci --no-audit --no-fund && npm run typecheck && npm run lint && npm test'

# ---------- Android (android/) ----------

android-cache:
	@mkdir -p .cache/home .cache/gradle

android-image: ## Build the pinned Android toolchain image if it is missing
	@docker image inspect $(ANDROID_IMAGE) >/dev/null 2>&1 || docker build -t $(ANDROID_IMAGE) infra/android

android-lint: android-cache android-image ## ktlint and Android Lint (warnings are errors)
	$(GRADLE) ktlintCheck :app:lintDebug

android-test: android-cache android-image ## Unit and Robolectric UI tests with the 100% coverage gate
	$(GRADLE) :core:koverVerify :app:koverVerifyDebug

android-build: android-cache android-image ## Unsigned release APK (minified), as CI builds it
	$(GRADLE) :app:assembleRelease

android-apk: android-cache android-image ## Debug APK: make android-apk [API=https://…/api/v1] [WEB=web.host] (API defaults to the local stack)
	$(GRADLE) :app:assembleDebug $(if $(API),-Plumiere.apiBaseUrl=$(API)) $(if $(WEB),-Plumiere.webHost=$(WEB))
	@echo "APK: android/app/build/outputs/apk/debug/app-debug.apk"

# A signed, minified APK to install on a phone. Set ANDROID_KEYSTORE (a path under
# .cache/) with LUMIERE_KEYSTORE_PASSWORD, LUMIERE_KEY_ALIAS and LUMIERE_KEY_PASSWORD
# to sign with your release key. Without it, a throwaway key made once in
# .cache/signing is used: good for testing on your own phone, never for a release.
android-release: android-cache android-image ## Signed release APK: lumiere-<version>.apk
	@version=$$(sh scripts/android-version.sh) && set -- $$version && \
	$(ANDROID_RUN) -e LUMIERE_VERSION_NAME=$$1 -e LUMIERE_VERSION_CODE=$$2 -e ANDROID_KEYSTORE=$(ANDROID_KEYSTORE) -e LUMIERE_KEYSTORE_PASSWORD -e LUMIERE_KEY_ALIAS -e LUMIERE_KEY_PASSWORD \
		$(ANDROID_IMAGE) sh ../scripts/android-release.sh

android-keygen: android-image ## Once, by the owner: make the release key and put it in GitHub secrets
	@ANDROID_IMAGE=$(ANDROID_IMAGE) sh scripts/android-keygen.sh

android-jank: ##Frame times on the connected phone: make android-jank [PKG=com.lumiere.app]
	sh scripts/android-jank.sh $(PKG)

# ---------- Gate ----------

no-pragmas: ## Fail on coverage-ignore or lint-disable comments
	sh scripts/check-no-ignore-pragmas.sh

verify-android: android-lint android-test android-build

verify: no-pragmas test-api test-web verify-android ## Everything that must pass before a push
	@echo "verify: OK"

promote-admin: ## make promote-admin EMAIL=you@example.com
	docker compose exec api /app/api promote-admin $(EMAIL)
