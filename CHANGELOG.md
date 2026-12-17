# Changelog

Format: versi, tanggal, lalu Added / Changed / Fixed. Versi mengikuti Semantic Versioning.

## [0.5.0] - 2026-12-17
### Added
- Pipeline CI/CD: test, build image bertag SHA, staging sementara di kind dengan smoke test.
- Gate pemindaian kerentanan (Grype) sebelum image didorong ke registry.
- SBOM dan provenance pada image yang didorong ke GHCR.
- Semua action dikunci ke SHA commit, izin token per job, dan Dependabot mingguan.
- `api/ruff.toml` dengan himpunan aturan lint yang ditulis eksplisit.
- Skrip `scripts/rollback_demo.sh` untuk latihan rollback di kind lokal.
### Changed
- Versi pyjwt dinaikkan dari 2.9.0 ke 2.15.1.
### Fixed
- Kerentanan Critical GHSA-ffc3-869f-jxw9 pada pyjwt 2.9.0, yang ditahan oleh gate Grype.
