#!/usr/bin/env bash
set -uo pipefail
cd "$(dirname "$0")/.."
CA="$(mkcert -CAROOT)/rootCA.pem"
B=https://localhost:8443
TOKEN=$(bash scripts/login.sh)
code() { curl -s -o /dev/null -w '%{http_code}' --cacert "$CA" "$@"; }

echo "== 1. Handshake TLS =="
curl -sv --cacert "$CA" "$B/health/live" 2>&1 | grep -E "SSL connection|subject:|issuer:|HTTP/"
echo; echo "== 2. HTTP polos ke port 8000 dari host (harus gagal) =="
curl -sS -m 3 http://localhost:8000/health/live 2>&1 || echo "(gagal terhubung = benar)"
echo; echo "== 3. Tanpa token ke /v1/stations (harus 401): $(code $B/v1/stations)"
echo "== 4. Token petugas.ib, stasiun S-001 sendiri (harus 200): $(code -H "Authorization: Bearer $TOKEN" $B/v1/stations/S-001/measurements)"
echo "== 5. Token petugas.ib, stasiun S-002 wilayah lain (harus 403): $(code -H "Authorization: Bearer $TOKEN" $B/v1/stations/S-002/measurements)"
echo "== 6. /metrics lewat Caddy (harus 404): $(code $B/metrics)"
echo; echo "== 7. Riwayat Git untuk deploy/secrets dan deploy/certs (harus kosong) =="
git log --all --oneline -- deploy/secrets deploy/certs
echo "(selesai)"
