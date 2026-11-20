#!/usr/bin/env bash
# TAMBAHAN (modul hanya meminta "catat waktu dari penghapusan sampai semua pod Ready").
# Mengukur waktu pemulihan Deployment musiwatch-api setelah semua pod dihapus.
#
# Kenapa tidak memakai `kubectl wait --for=condition=Ready`: tepat setelah `delete`,
# pod lama berstatus Terminating tetapi masih Ready, sehingga `wait` bisa selesai
# seketika dan memberi angka palsu mendekati 0. Skrip ini hanya menghitung pod yang
# TIDAK sedang dihapus (deletionTimestamp kosong) dan Ready = True.
#
# Pakai: scripts/p2_recovery.sh [jumlah_replika]   (bawaan 3)
set -euo pipefail
N="${1:-3}"
LABEL="app=musiwatch-api"
JSONPATH='{range .items[*]}{.metadata.name}{"|"}{.metadata.deletionTimestamp}{"|"}{.status.conditions[?(@.type=="Ready")].status}{"\n"}{end}'

echo "--- sebelum:"
kubectl get pods -l "$LABEL"

t0=$(date +%s.%N)
kubectl delete pod -l "$LABEL" --wait=false

while true; do
  ready=$(kubectl get pods -l "$LABEL" -o jsonpath="$JSONPATH" | grep -c '||True' || true)
  [ "$ready" -ge "$N" ] && break
  sleep 0.2
done
t1=$(date +%s.%N)

echo "--- sesudah:"
kubectl get pods -l "$LABEL"
awk -v a="$t0" -v b="$t1" 'BEGIN { printf "Waktu pemulihan: %.1f detik (resolusi sekitar 0,3 detik)\n", b - a }'
