SHELL := /bin/bash
.DEFAULT_GOAL := help

.PHONY: help bootstrap up down logs verify-fast test-hooks verify contract-gen contract-check

help: ## Show targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-14s %s\n", $$1, $$2}'

bootstrap: ## Install JS deps and prepare local tooling (M0 skeleton)
	pnpm install --if-present

up: ## Start local dependencies (PostgreSQL, Redis, RocketMQ, Nacos)
	docker compose up -d

down: ## Stop local dependencies
	docker compose down

logs: ## Tail local dependency logs
	docker compose logs -f --tail=100

verify-fast: ## Fast checks on changed files
	./scripts/verify-fast.sh

test-hooks: ## Smoke-test project hooks
	./scripts/hooks/test-hooks.sh

verify: verify-fast test-hooks ## Fast checks + hook smoke tests (full CI grows in M1)
	@echo "verify: M0 — repo hygiene + hook smoke pass; M1 adds backend/frontend/contract checks"

contract-gen: ## Generate API client + MSW handlers from OpenAPI contracts (M1)
	pnpm run contract:gen

contract-check: ## Lint and diff OpenAPI contracts (M1)
	pnpm run contract:check
