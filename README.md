# YT Tube

Client YouTube untuk HP dan tablet Android — unofficial, open source, berdasarkan
SyTube/SmartTube di folder [`MASTER/`](MASTER) (folder referensi, tidak ikut di-build).

- Package: `com.yttube` · Versi awal: **0.0.1** (`versionCode 1`)
- Login dengan kode (gaya TV) — tanpa microG/GMS/root; subscriptions, history, playlist dari akun kamu
- Background player, PiP, mini-player, download offline s/d 1080p + audio-only
- Tab Musik dengan mode audio-only (musik saja, tanpa video) — lihat roadmap
- SponsorBlock, DeArrow, Return YouTube Dislike; tanpa Shorts

**Rekomendasi fitur, rencana mode Musik, checklist background player, login/sync, dan jalur update:**
[`docs/YT-TUBE-FITUR.md`](docs/YT-TUBE-FITUR.md)

## Build

```bash
bash build.sh            # release -> apk_output/YTTube_0.0.1_<abi>.apk
bash build.sh debug      # debug, bisa berdampingan dengan release
bash build.sh clean      # mulai dari nol
```

Syarat: JDK 17, Android SDK 37, NDK 21.0.6113669. Signing memakai keystore YT Tube
sendiri di root repo (`yttube-release.jks`, alias `yttube`; kredensial disimpan di GitHub Secrets repo ini (`KEYSTORE_*`),
repo publik tidak mengandung password). Fingerprint sertifikat
SHA-256: `02:5F:37:1B:76:3D:5E:CF:7D:A6:F8:8F:D6:E4:30:94:F5:53:B9:F9:38:7F:7B:EE:15:B4:77:1D:B0:78:9F:03`
(verifikasi: `apksigner verify --print-certs <apk>`).

## Lisensi & kredit

MIT — lihat [`LICENSE`](LICENSE) dan [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
Engine dari [SmartTube](https://github.com/yuliskov/SmartTube) (MIT, © yuliskov dan kontributor)
dan port HP SyTube. YT Tube adalah proyek independen, tidak berafiliasi dengan Google, YouTube,
maupun SmartTube/SyTube.
