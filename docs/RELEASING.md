# Prosedur Rilis

## Langkah rilis
1. Pastikan `main` hijau di CI (test, build, staging) dan tidak ada secret di repo.
2. Perbarui CHANGELOG.md (versi, tanggal, Added/Changed/Fixed).
3. Buat tag beranotasi lalu dorong: `git tag -a vX.Y.Z -m "Rilis vX.Y.Z" && git push origin vX.Y.Z`.
4. Tunggu run yang dipicu tag selesai hijau.
5. Periksa image bertag SHA ada di GHCR dan SBOM-nya terbaca
   (`docker buildx imagetools inspect ghcr.io/m-prakarsa-al-islam/musiwatch-api:<sha> --format '{{ json .SBOM }}'`).

## Kriteria lulus staging
- `/health/ready` 200, `/v1/stations` tanpa token 401, rollout selesai < 180 detik.
- Gate Grype lulus: tidak ada kerentanan Critical yang sudah punya perbaikan.
- Job test hijau (ruff dan pytest).

## Prosedur rollback
- Kubernetes: `kubectl rollout undo deployment/musiwatch-api`, verifikasi dengan `rollout status` dan smoke test.
- Kode saja yang dikembalikan oleh `rollout undo`; skema database tidak ikut kembali, sebab itu migrasi harus kompatibel mundur (lihat bawah).
- Waktu pemulihan terukur saat latihan: 1 detik. Pod lama tidak pernah dimatikan karena pod versi rusak tidak pernah Ready, jadi layanan tetap melayani selama insiden.
- Catatan: setelah `rollout undo`, jalankan `kubectl apply` dengan manifest versi sebelumnya agar anotasi last-applied sinkron.

## Aturan migrasi database
- Expand-contract; tidak ada perubahan merusak (hapus/ganti nama/ubah tipe kolom) dalam satu rilis.
- Rilis N (expand): tambah kolom atau tabel baru yang boleh kosong; kode lama tetap berjalan.
- Rilis N+1: kode mulai memakai struktur baru, data lama diisi ulang.
- Rilis N+2 (contract): baru boleh menghapus struktur lama, setelah versi yang memakainya tidak ada lagi.
- Karena itu rollback kode satu versi ke belakang aman terhadap skema yang sudah berjalan.
