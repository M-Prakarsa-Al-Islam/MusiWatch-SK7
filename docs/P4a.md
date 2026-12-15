# Lembar Kerja Praktik 4a - Keamanan: JWT, Otorisasi Objek, TLS, dan Secret

Nama/NIM:
- M. Prakarsa Al Islam (09011282328043)
- Aulia Putri Raffliana (09011182328004)
- Aisyah Putri Ramadhani Rafael (09011182328013)
- Dzakiy Erlang Hersiando (09011282328028)
- Dzaky Almer Antoriq (09011282328103)

Tag Git: p4a-final

Titik awal: tag `p3-final`. Riwayat commit P4a:

1. `bf82ef7` tes keamanan (gagal sebelum perbaikan)
2. `842941b` JWT RS256, otorisasi wilayah, sync dibatasi per wilayah
3. `63aede2` TLS (Caddy), secret JWT ke kontainer, skrip bukti
4. `59c5b8c` klien Android: HTTPS, login, token di Keystore, interceptor

## 1. Threat model STRIDE

Komponen: `POST /v1/sync/push`, `GET /v1/sync/pull`, `GET /v1/stations/{id}/measurements`. Batas kepercayaan: aplikasi di ponsel (tidak tepercaya) <-> Internet/WiFi <-> Caddy (TLS) <-> API <-> PostgreSQL.

| Kategori | Ancaman konkret | Kontrol yang diterapkan |
|---|---|---|
| Spoofing | Token curian atau token palsu (`alg: none`) dipakai untuk memanggil API | JWT RS256 dengan `algorithms=["RS256"]` eksplisit; `iss`, `aud`, `exp` diperiksa; access token 15 menit; token di perangkat terenkripsi (Keystore) |
| Tampering | Nilai pH diubah di jaringan; petugas mengubah `officer_id` di body | TLS 1.3 di Caddy; `ph` divalidasi `0..14` oleh Pydantic; `officer_id` diisi server dari klaim `sub`, field dari klien diabaikan |
| Repudiation | Petugas menyangkal telah mengirim data | Setiap baris menyimpan `officer_id` dari token, bukan dari klien; JWT punya `jti` dan `iat`. Sisa risiko: belum ada log audit terpisah |
| Information disclosure | Petugas wilayah A membaca atau mengubah data wilayah B (BOLA) | `require_station_access` di endpoint pengukuran; `pull` difilter ke wilayah pengguna; `push` memeriksa wilayah stasiun **dan** wilayah baris yang sudah ada (lihat bagian 7) |
| Denial of service | Batch sangat besar; banjir permintaan | `PushBatch` maksimal 500 item, `limit` dibatasi 500; `/metrics` ditutup di Caddy. Sisa risiko: belum ada rate limit login |
| Elevation of privilege | Petugas mengaku admin atau memanggil data admin | Peran diambil dari klaim token yang sudah diverifikasi tanda tangannya, dicek di server; tombol di aplikasi tidak dipercaya |

## 2. Hasil `pytest` sebelum dan sesudah perbaikan

7 tes di `api/tests/test_security.py`, dijalankan di container `python:3.12-slim` lewat `scripts/run_tests.sh`.

| Tes | Sebelum | Sesudah |
|---|---|---|
| tanpa token -> 401 | gagal (404) | lulus |
| wilayah lain -> 403 | gagal (404) | lulus |
| wilayah sendiri -> 200 | gagal (404) | lulus |
| `alg: none` ditolak | gagal (200) | lulus |
| audiens salah ditolak | gagal (200) | lulus |
| token kedaluwarsa ditolak | gagal (200) | lulus |
| push ke wilayah lain -> `forbidden` | gagal (422) | lulus |

Ringkasan: sebelum `7 failed`, sesudah `7 passed`. Bukti lengkap: `docs/evidence/p4a_before.txt` dan `docs/evidence/p4a_after.txt`.

## 3. Bukti TLS

`docs/evidence/p4a_bukti.txt` (dihasilkan `scripts/p4a_bukti.sh`):

- Handshake `TLSv1.3 / TLS_AES_128_GCM_SHA256`, HTTP/2, sertifikat mkcert untuk `localhost`, `127.0.0.1`, `10.0.2.2`.
- `curl http://localhost:8000` dari host gagal: port 8000 tidak dipublikasikan, API hanya dijangkau lewat Caddy di `:8443`.
- Tanpa token: 401. Token `petugas.ib` ke S-001: 200. Ke S-002 (wilayah lain): 403. `/metrics` lewat Caddy: 404.
- `docs/evidence/p4a_sync.txt`: protokol sync (`created`, `duplicate`, `updated`, `conflict`, `updated` tombstone) tetap berjalan melalui HTTPS dengan token.

## 4. Bukti secret

- `deploy/secrets/` (kunci JWT), `deploy/certs/` (TLS), dan `deploy/.env` ada di `.gitignore`; `git log --all -- deploy/secrets deploy/certs` kosong (bagian 7 di `docs/evidence/p4a_bukti.txt`).
- Kunci JWT dibuat lokal oleh `scripts/gen_keys.sh`, di-mount ke kontainer API sebagai volume baca-saja `./secrets:/run/secrets/jwt:ro`, path-nya lewat `JWT_PRIVATE_KEY_FILE` dan `JWT_PUBLIC_KEY_FILE`. `chmod 644` hanya untuk lab (UID `appuser` di kontainer berbeda); di produksi kunci diberikan lewat secret manager.
- Kata sandi database ada di `deploy/.env` (tidak di-commit); kata sandi pengguna disimpan sebagai hash bcrypt (`pgcrypto`), dan login memberi pesan galat yang sama untuk username atau kata sandi salah.

## 5. Pemetaan MASVS

| Kategori | Kontrol | Implementasi |
|---|---|---|
| MASVS-STORAGE | Token tidak disimpan sebagai teks biasa; tidak ikut backup | `TokenStore.kt`: AES-GCM 256-bit, kunci di Android Keystore; `allowBackup="false"`; token tidak dicetak ke Logcat |
| MASVS-NETWORK | Semua lalu lintas lewat TLS; tidak ada cleartext | `BASE_URL = https://10.0.2.2:8443`; `cleartextTrafficPermitted="false"`; `debug-overrides` hanya mempercayai CA pengguna (mkcert) pada build debug |
| MASVS-AUTH | Autentikasi dan otorisasi di server; sesi dapat berakhir | Login -> JWT RS256 15 menit; `AuthInterceptor` menyisipkan `Authorization`; 401 menghapus token dan kembali ke layar login tanpa menghapus data outbox; otorisasi wilayah dan peran di server |

Risiko yang masih tersisa: (1) `/v1/auth/login` menerima username dan kata sandi langsung dari aplikasi, setara pola ROPC yang dilarang RFC 9700; produksi memakai identity provider dengan Authorization Code + PKCE (S256). (2) Belum ada refresh token, sehingga petugas yang offline lebih dari 15 menit harus login ulang. (3) Belum ada rate limit dan penguncian akun pada login. (4) Belum ada certificate pinning. (5) Tantangan opsional (refresh token dirotasi dan dapat dicabut) tidak dikerjakan.

## 6. Bukti aplikasi Android

| Layar login | Status `SYNCED` (S-001) | Status `REJECTED` (S-002) |
|---|---|---|
| ![login](img/android_login.png) | ![synced](img/android_synced.png) | ![rejected](img/android_rejected.png) |

Verifikasi sisi server:

- `docs/evidence/p4a_android_pull.txt`: data dari aplikasi tersimpan dengan `officer_id` = `u-ib-1`; tidak ada data S-002.
- `docs/evidence/p4a_officer_spoof.txt`: `officer_id` palsu (`u-adm-1`) pada body `push` diabaikan; server mencatat `u-ib-1` dari klaim token.

## 7. Temuan tambahan di luar modul

1. **Celah `push` lintas wilayah lewat `id` baris yang sudah ada.** Jika hanya `station_id` pada body yang diperiksa, petugas wilayah A dapat mengirim perubahan dengan `id` milik baris wilayah B dan `station_id` wilayah A sendiri, sehingga `UPDATE` mengubah baris wilayah B (UPDATE tidak mengganti `station_id`). Perbaikan: `push` membaca `station_id` baris yang sudah ada dan menolaknya (`forbidden`) bila bukan wilayah pengguna (`api/app/sync.py`, fungsi `_boleh`).
2. `officer_id` dibuat opsional pada model `Change` dan selalu diisi dari token.
3. Status baru `REJECTED` di klien agar item yang ditolak server (`forbidden`, `invalid_station`) tidak dikirim ulang terus-menerus.
4. `docker compose` memakai `restart: unless-stopped` agar layanan hidup kembali setelah VM direstart.

## 8. Sumber dan bantuan

- Kode P1 sampai P3 berasal dari repositori kelompok `M-Prakarsa-Al-Islam/MusiWatch-SK7`; P4a dikerjakan di atasnya (branch `p4a-security`).
- Kode dan konfigurasi dasar mengikuti Modul Praktikum FSK4110 Revisi 2 (Praktik 4a).
- Bantuan AI generatif (Claude, Anthropic) dipakai untuk menyusun kode (tes keamanan, `auth.py`, `sync.py`, `measurements.py`, klien Android `TokenStore`/`AuthInterceptor`/layar login), konfigurasi Caddy dan Compose, panduan pengerjaan, dan draf lembar kerja ini. Semua hasil dijalankan dan diuji sendiri; bukti ada di folder `docs/evidence/` dan `docs/img/`.
- Pustaka: PyJWT, bcrypt, FastAPI, psycopg, pytest, OkHttp, Room, WorkManager; mkcert untuk sertifikat lokal; Caddy sebagai reverse proxy TLS.
