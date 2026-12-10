#!/usr/bin/env bash
set -euo pipefail

BASE="http://localhost:8000"
ID=$(python3 -c 'import uuid; print(uuid.uuid4())')

body() {
  printf '{"changes":[{"id":"%s","base_version":%s,"station_id":"S-001","officer_id":"u-118","ph":%s,"measured_at":"2026-11-10T08:00:00Z","deleted":%s}]}' \
    "$ID" "$1" "$2" "$3"
}

push() {
  curl -sS -X POST "$BASE/v1/sync/push" \
    -H "Content-Type: application/json" \
    -d "$1"
  echo
}

echo "1. Membuat data baru"
push "$(body null 7.2 false)"

echo "2. Mengirim ulang data"
push "$(body null 7.2 false)"

echo "3. Memperbarui data"
push "$(body 1 7.4 false)"

echo "4. Menguji konflik versi"
push "$(body 1 7.5 false)"

echo "5. Mengirim tombstone"
push "$(body 2 7.4 true)"

echo "6. Mengambil perubahan"
curl -sS "$BASE/v1/sync/pull?since=0" | python3 -m json.tool
