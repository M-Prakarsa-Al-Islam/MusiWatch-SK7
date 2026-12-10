#!/usr/bin/env bash
set -euo pipefail
docker compose -f deploy/docker-compose.yml exec -T db \
  psql -U musiwatch -d musiwatch < api/db/002_users.sql
