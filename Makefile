SHELL := /bin/bash
.DEFAULT_GOAL := help

.PHONY: help bootstrap up down logs backend-up backend-down verify-fast test-hooks verify contract-gen contract-check e2e

help: ## Show targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-14s %s\n", $$1, $$2}'

bootstrap: ## Install JS deps and generate the API client from OpenAPI contracts
	pnpm install
	pnpm contract:gen

up: ## Start local dependencies (PostgreSQL, Redis, RocketMQ, Nacos)
	docker compose up -d

down: ## Stop local dependencies
	docker compose down

logs: ## Tail local dependency logs
	docker compose logs -f --tail=100

backend-up: ## Build and start all five backend services (requires deps up)
	./scripts/backend-up.sh

backend-down: ## Stop backend services started by backend-up
	./scripts/backend-down.sh

verify-fast: ## Fast checks on changed files
	./scripts/verify-fast.sh

test-hooks: ## Smoke-test project hooks
	./scripts/hooks/test-hooks.sh

verify: verify-fast test-hooks ## Full local verification (CI equivalent)
	@echo "verify: repo hygiene, hooks, contracts, backend and frontend checks passed"

contract-gen: ## Generate API client + MSW handlers from OpenAPI contracts (M1)
	pnpm run contract:gen

contract-check: ## Lint and diff OpenAPI contracts (M1)
	pnpm run contract:check

e2e: ## Run Playwright E2E smoke flow (memory backend + Vite dev servers)
	./scripts/e2e.sh
