# P4b — Observability dan Uji Beban (P4.2)

Praktik ini mengukur endpoint `/v1/stations/{id}/summary` yang sengaja dibuat lambat, menemukan bottleneck dari data, memperbaikinya, lalu membuktikan perbaikan dengan uji yang sama. Semua angka di bawah berasal dari hasil nyata: `e1.json`, `e2.json`, `e3.json` (ringkasan k6), `explain-e1.txt`, `explain-e2.txt`, `docker stats`, dan tangkapan layar di folder `bukti 4b/`.

Lingkungan: API FastAPI + PostgreSQL 16 + Caddy (TLS :8443) + Prometheus v2.54.1 + Grafana 11.2.0 via Docker Compose. Beban k6: ramp 1 menit ke 20 VU, tahan 3 menit, turun 30 detik (total ±4m30s), jeda `sleep(1)` per iterasi, 300.000 baris data sintetis, 5 stasiun dipilih acak, `days=30`.

---

## 1. Observability dan Request ID

### 1.1 Log JSON terstruktur dan request ID

Middleware di `api/app/observability.py` membaca header `x-request-id` (atau membuat UUID bila tidak ada), mengembalikannya di header respons, dan mencatat satu baris JSON per request. Pengujian dengan tiga request:

```powershell
1..3 | % { curl.exe -i --ssl-no-revoke -H "x-request-id: uji-4b-$_" https://localhost:8443/health/live }
docker compose -f deploy/docker-compose.yml logs api | Select-String "uji-4b"
```

Tiga baris log JSON dengan `rid` yang sama dengan header respons `X-Request-Id`:

```
{"rid": "uji-4b-1", "method": "GET", "path": "/health/live", "status": 200, "duration_ms": 1.4}
{"rid": "uji-4b-2", "method": "GET", "path": "/health/live", "status": 200, "duration_ms": 1.1}
{"rid": "uji-4b-3", "method": "GET", "path": "/health/live", "status": 200, "duration_ms": 1.2}
```

Header respons untuk request pertama: `X-Request-Id: uji-4b-1` (juga `-2` dan `-3` untuk request berikutnya).

![Header X-Request-Id pada respons curl](bukti%204b/bukti-request-id-curl.png)

![Log API berisi rid yang sama](bukti%204b/bukti-log-request-id.png)

Dengan ID ini, satu request dapat ditelusuri dari klien sampai log server, dan log berformat JSON mudah dicari serta diparsing.

### 1.2 Metrik Prometheus dan dashboard RED

API mengekspos `/metrics` lewat `prometheus-fastapi-instrumentator`. Caddy menjawab 404 untuk `/metrics` dari luar, sehingga endpoint ini hanya dapat dijangkau dari jaringan Compose. Prometheus men-scrape `http://api:8000/metrics` setiap 5 detik dan target berstatus **UP** (scrape duration ±5 ms).

![Target Prometheus UP](bukti%204b/prometheus-target.png)

Dashboard Grafana **MusiWatch Observability** memiliki tiga panel RED:

| Panel | Query PromQL |
|---|---|
| Rate (throughput) | `sum by (handler) (rate(http_requests_total[1m]))` |
| Error ratio | `(sum(rate(http_requests_total{status="5xx"}[1m])) or vector(0)) / sum(rate(http_requests_total[1m]))` |
| p95 latency | `histogram_quantile(0.95, sum by (le, handler) (rate(http_request_duration_seconds_bucket[1m])))` |

![Panel p95 dan error ratio](bukti%204b/grafana-p95.png)

![Panel request rate](bukti%204b/grafana-throughput.png)

Catatan pembacaan: rentang pada tangkapan layar adalah 15 menit di luar jendela uji k6, jadi yang tampak hanya trafik scrape `/metrics` (±0,2 req/s, sesuai interval scrape 5 detik) dengan error ratio 0. Nilai p95 yang datar di sekitar 0,1 detik berasal dari interpolasi bucket histogram untuk request `/metrics` yang sangat cepat (±5 ms), bukan latensi `/summary`. Angka latensi dan throughput `/summary` yang sebenarnya diambil dari k6 pada Bagian 2.

---

## 2. Tabel Hasil E1, E2, E3

Tiga eksperimen memakai skrip dan beban k6 yang sama (`loadtest/summary.js`, threshold `p(95)<800 ms` dan `http_req_failed<1%`):

- **E1:** kondisi awal, satu query per hari (N+1, 30 query per permintaan), tanpa index.
- **E2:** index `idx_meas_station_time` dibuat ulang.
- **E3:** endpoint diubah menjadi satu query `GROUP BY`.

| Pengujian | Throughput | p50 | p95 | p99 | Error rate | CPU DB (docker stats) | Threshold k6 |
|---|---|---|---|---|---|---|---|
| E1 | 7,22 req/s (1952 req) | 1393,1 ms | 1696,9 ms | 1826,1 ms | 0,00 % | ±1459–1494 % | **GAGAL** (p95 > 800 ms) |
| E2 | 15,66 req/s (4228 req) | 34,2 ms | 292,1 ms | 595,5 ms | 0,00 % | ±16–25 % | LULUS |
| E3 | 16,50 req/s (4464 req) | 11,7 ms | 19,2 ms | 25,6 ms | 0,00 % | ±1,5–3,7 % | LULUS |

Data pendukung:

| Pengujian | avg | max | Durasi iterasi (avg) | Memori DB | PID DB |
|---|---|---|---|---|---|
| E1 | 1323,8 ms | 1961,6 ms | 2324,5 ms | ±123–130 MiB | 21–23 |
| E2 | 69,0 ms | 749,4 ms | 1070,1 ms | ±111–112 MiB | 16 |
| E3 | 12,3 ms | 83,0 ms | 1013,4 ms | ±97 MiB | 10 |

Semua request pada ketiga uji berstatus 200 (`checks` 100 %; `http_req_failed` 0 %). Durasi uji ±270 detik untuk masing-masing.

Catatan CPU: nilai berasal dari `docker stats` container `deploy-db-1` dan dihitung per core, sehingga bisa melebihi 100 %. Angka ±1470 % berarti database memakai setara ±15 core. Pada E2 ada satu sampel awal 144,98 % (saat ramp-up) sebelum stabil di kisaran 16–25 %.

Bukti CPU:

![CPU DB E1](bukti%204b/cpu-e1.png)

![CPU DB E2](bukti%204b/cpu-e2.png)

![CPU DB E3](bukti%204b/cpu-e3.png)

Data mentah: [`e1.json`](e1.json), [`e2.json`](e2.json), [`e3.json`](e3.json).

---

## 3. Analisis CPU dan Throughput

**Throughput ditentukan oleh latensi.** k6 berjalan *closed-loop*: tiap VU mengirim request, menunggu respons, lalu tidur 1 detik. Rata-rata VU yang aktif = throughput × durasi iterasi, dan pada ketiga uji hasilnya hampir sama:

| Pengujian | Throughput × durasi iterasi | VU rata-rata |
|---|---|---|
| E1 | 7,218 × 2,325 s | ±16,8 |
| E2 | 15,659 × 1,070 s | ±16,8 |
| E3 | 16,498 × 1,013 s | ±16,7 |

Jumlah VU efektif sama (kurang dari 20 karena ada fase ramp-up dan ramp-down), jadi perbedaan throughput murni akibat waktu respons: makin lambat respons, makin sedikit request yang bisa dikirim 20 VU. Pada E3 durasi iterasi (1013 ms) sudah hampir sama dengan `sleep(1)`, artinya server tidak lagi menjadi penghambat dan throughput 16,50 req/s mendekati batas atas skenario ini.

**CPU database.**

- **E1:** ±1470 % CPU. Setiap request menjalankan 30 query, dan tiap query adalah Parallel Seq Scan dengan 2 worker (Bagian 4). Dengan ±217 query/detik (7,22 req/s × 30), CPU database jenuh. Inilah penyebab latensi 1,4–1,7 detik dan threshold gagal.
- **E2:** CPU turun menjadi ±16–25 % (turun sekitar 98 %) karena Index Scan hanya menyentuh beberapa baris dan tidak memakai worker paralel. Throughput naik 2,2x.
- **E3:** CPU ±1,5–3,7 %. Satu query agregat per request membuat database nyaris idle meski throughput tertinggi (16,50 req/s).

Ringkasan: dari E1 ke E3, throughput naik ±2,3x, p95 turun ±88,6x (1696,9 → 19,2 ms), p99 turun ±71x, dan CPU database turun lebih dari 99 %.

---

## 4. Hasil EXPLAIN dan Perbandingan N+1 dengan GROUP BY

### 4.1 EXPLAIN ANALYZE untuk satu query sehari

**Sebelum index (E1):**

```
Finalize Aggregate (actual time=18.355..20.395 rows=1 loops=1)
  -> Gather (Workers Planned: 2, Workers Launched: 2)
     -> Partial Aggregate
        -> Parallel Seq Scan on measurements (actual time=9.464..15.140 rows=1 loops=3)
           Filter: station_id = 'S-001' AND measured_at >= ... AND measured_at < ...
           Rows Removed by Filter: 99999
Planning Time: 0.855 ms
Execution Time: 20.491 ms
```

**Sesudah index (E2):**

```
Aggregate (actual time=0.031..0.032 rows=1 loops=1)
  -> Index Scan using idx_meas_station_time on measurements (actual time=0.021..0.023 rows=3 loops=1)
     Index Cond: station_id = 'S-001' AND measured_at >= ... AND measured_at < ...
Planning Time: 0.926 ms
Execution Time: 0.091 ms
```

| Aspek | E1 (Seq Scan) | E2 (Index Scan) |
|---|---|---|
| Execution time | 20,491 ms | 0,091 ms (±225x lebih cepat) |
| Cost estimasi | 9628,24 | 16,53 |
| Worker paralel | 2 | 0 |
| Baris dibuang oleh filter | 99.999 per loop | 0 |
| Baris yang cocok | 3 | 3 |

**Diagnosis E1.** Tidak ada index yang cocok, jadi PostgreSQL membaca seluruh tabel (300.000 baris) lalu membuang hampir semuanya hanya untuk mendapat 3 baris. Planner mengaktifkan dua worker paralel, yang menjelaskan CPU database mencapai ±1470 %. Karena endpoint menjalankan 30 query seperti ini per permintaan, waktu database saja kira-kira 30 × 20,5 ms ≈ 615 ms per permintaan pada kondisi sepi. Di bawah beban 20 VU, antrean di CPU yang jenuh membuat p50 naik menjadi 1393 ms.

### 4.2 Jumlah query per permintaan (N+1 vs GROUP BY)

| Pengujian | Query per permintaan | Total query selama uji | Waktu DB per permintaan (perkiraan, kondisi sepi) |
|---|---|---|---|
| E1 | 30 (Seq Scan) | 1952 × 30 = 58.560 | ±615 ms |
| E2 | 30 (Index Scan) | 4228 × 30 = 126.840 | ±2,7 ms |
| E3 | 1 (GROUP BY) | 4464 × 1 = 4.464 | satu query agregat |

Pada E2, waktu database murni hanya ±2,7 ms per permintaan, tetapi p50 yang terukur 34,2 ms. Selisihnya berasal dari overhead 30 kali round-trip (kirim query, parse, serialisasi hasil, koneksi dari pool) dan pemrosesan Python. Pada E3, dengan satu round-trip, p50 turun ke 11,7 ms. Selisih 22,6 ms dibagi 29 round-trip yang dihilangkan memberi ±0,78 ms overhead per query tambahan.

Pola N+1 dikalikan jumlah hari (`days=30`), dan kerugiannya terlihat pada ekor latensi: p99 turun dari 595,5 ms (E2) ke 25,6 ms (E3). Satu query `GROUP BY` menghitung agregat semua hari dalam satu kali lewat, sehingga biaya tidak lagi dikalikan jumlah hari.

### 4.3 Perbaikan yang paling berpengaruh

| Tahap | p95 | Perubahan p95 | CPU DB |
|---|---|---|---|
| E1 → E2 (tambah index) | 1696,9 → 292,1 ms | −1404,8 ms (−82,8 %) | ±1470 % → ±16–25 % |
| E2 → E3 (GROUP BY) | 292,1 → 19,2 ms | −272,9 ms (−93,4 %) | ±16–25 % → ±1,5–3,7 % |

**Index adalah perbaikan paling berpengaruh**: ia menghilangkan bottleneck utama (full table scan, CPU jenuh), memberi penurunan p95 terbesar secara absolut, dan satu-satunya langkah yang mengubah threshold dari GAGAL menjadi LULUS. **GROUP BY** adalah perbaikan lanjutan yang paling besar secara relatif pada ekor latensi dan paling efisien pada CPU. Keduanya saling melengkapi: index membuat tiap query murah, GROUP BY mengurangi jumlah query dari 30 menjadi 1.

---

## 5. SLO dan Alert

### 5.1 Usulan SLO untuk `/summary`

| Elemen | Isi |
|---|---|
| SLI latensi | Proporsi request `/summary` dengan durasi < 800 ms |
| SLO latensi | ≥ 95 % request < 800 ms (p95 < 800 ms) |
| SLI ketersediaan | Proporsi request yang tidak berstatus 5xx |
| SLO ketersediaan | ≥ 99 % |
| Periode | 30 hari bergulir |

Error budget 1 % dari 30 hari = 0,01 × 43.200 menit = **432 menit (7,2 jam)** ketidaktersediaan.

Evaluasi terhadap hasil uji: E1 melanggar SLO latensi (p95 1696,9 ms > 800 ms); E2 (292,1 ms) dan E3 (19,2 ms) memenuhi. Ketersediaan terpenuhi pada ketiganya (error rate 0 %).

### 5.2 Aturan alert berbasis gejala

Alert dipicu oleh gejala yang dirasakan pengguna (error), bukan oleh penyebab internal seperti CPU:

```yaml
groups:
  - name: musiwatch-alerts
    rules:
      - alert: HighErrorRatio
        expr: |
          (sum(rate(http_requests_total{status="5xx"}[1m])) or vector(0))
          / sum(rate(http_requests_total[1m])) > 0.01
        for: 5m
        labels:
          severity: critical
        annotations:
          summary: "Error ratio di atas 1% selama 5 menit"
```

Ekspresi sama dengan panel Error Ratio di Grafana, sehingga yang terlihat di dashboard konsisten dengan kondisi alert. Klausa `or vector(0)` mencegah hasil kosong ketika belum ada error 5xx. Aturan ini merupakan rancangan; belum dipasang sebagai `rule_files` di Prometheus pada praktik ini.

---

## 6. Health Check dan Recovery

API memiliki dua endpoint:

- `/health/live`: proses API hidup, tidak memeriksa dependensi.
- `/health/ready`: menjalankan `SELECT 1` ke database lewat connection pool; gagal berarti 503.

### 6.1 Saat container database dihentikan

```powershell
docker compose -f deploy/docker-compose.yml stop db
curl.exe -i --ssl-no-revoke https://localhost:8443/health/live
curl.exe -i --ssl-no-revoke https://localhost:8443/health/ready
```

| Endpoint | Hasil |
|---|---|
| `/health/live` | **200 OK**, `{"status":"alive"}` |
| `/health/ready` | **503 Service Unavailable**, `{"status":"not-ready"}` |

Perilaku sesuai desain: proses API tetap hidup (tidak perlu di-restart oleh liveness probe), tetapi menyatakan belum siap sehingga trafik tidak boleh diarahkan ke sana.

![Health check saat DB dihentikan](bukti%204b/bukti-health-recovery-gagal.png)

### 6.2 Recovery

Setelah `docker compose ... start db`, database berstatus *healthy* dalam ±10 detik. Pemeriksaan `/health/ready` tepat setelahnya (pukul 16:00:55 GMT) masih **503**. Log API pada saat itu mencatat `discarding closed connection: <psycopg.Connection [BAD]>`, yaitu connection pool masih memegang koneksi lama yang sudah putus dan membuangnya. Saya kemudian me-restart API:

```powershell
docker compose -f deploy/docker-compose.yml restart api
Start-Sleep 10
curl.exe -i --ssl-no-revoke https://localhost:8443/health/ready
```

Hasil: `HTTP/1.1 200 OK`, `{"status":"ready"}`.

![Health check setelah recovery](bukti%204b/bukti-health-recovery-berhasil.png)

Interpretasi: request pertama setelah database kembali gagal karena koneksi di pool sudah basi. Karena saya langsung me-restart API, saya belum menguji apakah pool pulih sendiri pada request berikutnya tanpa restart. Perbaikan yang disarankan: `check` koneksi pada pool (mis. `ConnectionPool.check_connection`) agar koneksi basi dibuang sebelum dipakai, serta `restart` policy dan `healthcheck` pada service API.

---

## 7. Sumber Modul Praktikum dan Bantuan AI

**Sumber modul:** *Modul Praktikum FSK4110 Komputasi Bergerak dan Awan, Revisi 2* (12 Oktober 2026), Program Studi Sistem Komputer, Fakultas Ilmu Komputer, Universitas Sriwijaya, bagian Praktik 4b (paket kode `p4b-observability`).

**Kode dan paket pihak ketiga:** `prometheus-fastapi-instrumentator` (metrik), FastAPI/Uvicorn, psycopg 3 dan `psycopg_pool`, PostgreSQL 16, Caddy 2.8, Prometheus v2.54.1, Grafana 11.2.0, k6 (skrip `loadtest/summary.js` dan `handleSummary()` dari modul). Kode `observability.py`, endpoint `summary`, dan skrip SQL (`seed_300k.sql`, `e2_create_index.sql`, `explain_one_day.sql`) mengikuti modul.

**Bantuan AI generatif:** Saya memakai asisten AI (Claude, Anthropic) untuk membantu menyusun kerangka laporan, merapikan tabel dari `e1.json`–`e3.json` dan hasil EXPLAIN, serta membantu merumuskan analisis. Seluruh pengujian (E1–E3, EXPLAIN, health check, tangkapan layar) saya jalankan sendiri di laptop, dan semua angka dalam laporan berasal dari hasil tersebut. Saya sudah memeriksa isi laporan terhadap data mentah dan dapat menjelaskannya.