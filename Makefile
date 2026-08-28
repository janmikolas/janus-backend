.DEFAULT_GOAL := help

GRADLE ?= ./gradlew
COMPOSE ?= docker compose
DOCKER ?= docker
BACKEND_IMAGE ?= janus-backend:dev
DOCKER_SOCKET ?= /var/run/docker.sock
DOCKER_SOCKET_GID ?= $(shell stat -c '%g' $(DOCKER_SOCKET) 2>/dev/null)
GRADLE_CONTAINER_ARGS ?= --no-daemon --no-configuration-cache --console=plain --project-cache-dir /tmp/janus-gradle-project-cache
BACKEND_RUN = $(COMPOSE) run --rm --no-deps --build --env JANUS_EXECUTION_ENABLED=false --volume /workspace/build janus-backend

.PHONY: help deps-up dev up up-build down ps logs test integration-test lint format check build quarkus-build image

help:
	@echo "Janus backend commands"
	@echo "  make deps-up           Start PostgreSQL, MongoDB, Redis, and OpenTelemetry"
	@echo "  make dev               Build and run the backend stack in the foreground"
	@echo "  make up                Start the complete backend stack in Docker"
	@echo "  make up-build          Build and start the complete backend stack"
	@echo "  make down              Stop the stack (data volumes stay intact)"
	@echo "  make ps                Show Compose services"
	@echo "  make logs              Follow backend service logs"
	@echo "  make test              Run regular tests in Docker"
	@echo "  make integration-test  Run Testcontainers integration tests in Docker"
	@echo "  make lint              Run Detekt and ktlint checks in Docker"
	@echo "  make format            Apply ktlint formatting in Docker"
	@echo "  make check             Run static checks and regular tests in Docker"
	@echo "  make build             Run the standard Gradle build in Docker"
	@echo "  make quarkus-build     Build the Quarkus application in Docker"
	@echo "  make image             Build the packaged backend image"

deps-up:
	$(COMPOSE) up -d janus-postgresql janus-mongodb janus-redis janus-otel-collector

dev:
	$(COMPOSE) up --build janus-backend

up:
	$(COMPOSE) up -d

up-build:
	$(COMPOSE) up -d --build

down:
	$(COMPOSE) down

ps:
	$(COMPOSE) ps

logs:
	$(COMPOSE) logs --follow janus-backend

test:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) test

integration-test:
	$(COMPOSE) build janus-backend
	$(DOCKER) run --rm --group-add $(DOCKER_SOCKET_GID) --env JANUS_EXECUTION_ENABLED=false --volume $(DOCKER_SOCKET):$(DOCKER_SOCKET) --volume $(CURDIR):/workspace --volume /workspace/build --workdir /workspace $(BACKEND_IMAGE) $(GRADLE) $(GRADLE_CONTAINER_ARGS) integrationTest

lint:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) detekt ktlintCheck

format:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) ktlintFormat

check:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) detekt ktlintCheck test

build:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) build

quarkus-build:
	$(BACKEND_RUN) $(GRADLE) $(GRADLE_CONTAINER_ARGS) quarkusBuild

image:
	$(DOCKER) build --file src/main/docker/Dockerfile.jvm --tag $(BACKEND_IMAGE) .
