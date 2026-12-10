#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
set -a; source deploy/.env; set +a
docker run --rm --network host \
  -v "$PWD/api:/app" -v musiwatch-pipcache:/root/.cache/pip -w /app \
  -e PYTHONDONTWRITEBYTECODE=1 \
  -e DATABASE_URL="postgresql://musiwatch:${DB_PASSWORD}@127.0.0.1:5432/musiwatch" \
  python:3.12-slim \
  sh -c "pip install -q -r requirements.txt -r requirements-dev.txt && pytest -q -p no:cacheprovider"
