#!/usr/bin/env bash
set -euo pipefail
CA="$(mkcert -CAROOT)/rootCA.pem"
BASE=${BASE:-https://localhost:8443}
TOKEN=${TOKEN:-$(bash "$(dirname "$0")/login.sh")}
ID=$(python3 -c 'import uuid; print(uuid.uuid4())')
H1='content-type: application/json'
H2="Authorization: Bearer $TOKEN"
body() { # $1 = base_version (null|angka), $2 = ph, $3 = deleted
  printf '{"changes":[{"id":"%s","base_version":%s,"station_id":"S-001","ph":%s,"measured_at":"2026-11-10T08:00:00Z","deleted":%s}]}' "$ID" "$1" "$2" "$3"
}
push() { curl -s --cacert "$CA" -X POST "$BASE/v1/sync/push" -H "$H1" -H "$H2" -d "$1"; echo; }

echo "1) baru -> created";            push "$(body null 7.2 false)"
echo "2) kirim ulang -> duplicate";   push "$(body null 7.2 false)"
echo "3) ubah v1 -> updated";         push "$(body 1 7.4 false)"
echo "4) ubah v1 lagi -> conflict";   push "$(body 1 7.5 false)"
echo "5) hapus v2 -> updated (tombstone)"; push "$(body 2 7.4 true)"
echo "6) pull -> baris deleted=true"
curl -s --cacert "$CA" -H "$H2" "$BASE/v1/sync/pull?since=0" | python3 -m json.tool | grep -E '"(id|version|deleted|change_seq)"' | tail -4
