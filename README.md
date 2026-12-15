# YT Tube

Client YouTube untuk HP dan tablet Android yang dibangun **berdikari dari nol** —
Kotlin, Jetpack Compose, Media3. Bukan fork: proyek lama hanya menjadi referensi
daftar fitur (lihat `NOTICE.md`).

- Package: `com.yttube` · Android 8.0+ (API 26+)
- Beranda, pencarian, dan tab Musik (shelf lagu)
- Pemutar video dengan kualitas adaptif, kecepatan, sleep timer, PiP — dan **mode Musik saja** (audio-only, video tidak diunduh)
- Background playback lewat MediaSession: notifikasi, lockscreen, headset, mini-player
- Koleksi lokal tanpa akun: suka, riwayat, langganan channel, unduhan audio/video ke Music/Movies/YTube
- Pembaruan in-app dari GitHub Releases repo ini

> Login akun Google + sync (subscriptions, history, like, playlist) direncanakan
> sebagai tahap berikutnya — lihat roadmap di bawah.

## Cara kerja pemutar

`InnertubeClient.player()` meminta stream lewat beberapa klien berurutan
(ANDROID_VR → ANDROID → TV → TV embedded → iOS/HLS) dan menguji tiap hasil
dengan request range kecil; klien yang ditolak googlevideo (403) dilewati.
`YoutubeChunkedDataSource` membaca stream per potongan 4 MB (range terbatas)
sambil melaporkan panjang file penuh ke ExoPlayer. Bila pemutaran gagal,
`VideoScreen` otomatis berganti ke klien berikutnya dan lanjut dari posisi terakhir.

## Roadmap

- [ ] Login akun (device-code OAuth) + sync dua arah: subscriptions, history,
      liked videos, Watch Later, playlist
- [ ] Komentar dan live chat
- [ ] Subtitle (track bahasa + auto-translate)
- [ ] SponsorBlock / DeArrow / Return YouTube Dislike
- [ ] Unduhan playlist & bentukan antrean musik yang lebih kaya (radio lagu)

## Build

Build resmi lewat GitHub Actions (push tag `v*` → rilis APK + `yttube.json`).
Sekali di Actions, build lokal:

```bash
export YT_API_KEY=...        # kunci Innertube (opsional; tanpa kunci request dikirim tanpa parameter key)
bash build.sh                # release -> apk_output/
bash build.sh debug          # debug
bash build.sh clean          # cache build dari nol
```

Prasyarat: JDK 17, Android SDK 35. Signing release membaca
`keystore.properties` + `yttube-release.jks` di root bila ada (di CI file itu
ditulis dari GitHub Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
`KEY_PASSWORD`, `KEY_ALIAS`, `YT_API_KEY_1`). Keduanya tidak pernah
di-commit — repo ini publik.

## Struktur

```
app/src/main/java/com/yttube/
  MainActivity.kt        PiP saat keluar, deep-link youtube.com/youtu.be
  data/                  Models, InnertubeClient, LibraryStore, Downloader, UpdateChecker
  player/                PlaybackEngine (satu ExoPlayer), PlaybackService (MediaSession)
  ui/                    YTubeApp (tema+navigasi), HomeScreens, VideoScreen, LibrarySettings
.github/workflows/       Build & Release (tag v* -> GitHub Release)
tools/make_manifest.py   Generator yttube.json untuk update checker
```

## Lisensi

MIT — lihat `LICENSE` dan `NOTICE.md`. Proyek independen, tidak berafiliasi
dengan Google/YouTube maupun SmartTube/SyTube.
