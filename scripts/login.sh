#!/usr/bin/env bash
# Pemakaian: scripts/login.sh [username] [password]  (default: petugas.ib)
set -euo pipefail
USER_NAME=${1:-petugas.ib}
PASS=${2:-musiwatch-lab-1}
curl -s --cacert "$(mkcert -CAROOT)/rootCA.pem" -X POST https://localhost:8443/v1/auth/login \
  -H 'content-type: application/json' \
  -d "{\"username\":\"${USER_NAME}\",\"password\":\"${PASS}\"}" \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["access_token"])'
