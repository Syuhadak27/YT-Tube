# YT Tube — Rekomendasi Fitur

**YT Tube** (`com.yttube`, versi awal **0.0.1**) adalah client YouTube untuk HP/Android tablet
yang dibangun dari `MASTER/` (SyTube/NewTube — port HP dari SmartTube, MIT © yuliskov &
kontributor SyTube). Folder `MASTER/` tetap ada sebagai referensi dan **tidak ikut di-build**.

Prinsip: jangan menulis ulang yang sudah terbukti di MASTER. Fokus YT Tube adalah
menyempurnakan tiga hal: **(1) YT Music audio-only, (2) background player, (3) login + sync
dua arah** — plus jalur update sendiri.

## 1. Yang sudah ada di MASTER (dipakai apa adanya)

| Fitur | Bukti di kode |
|---|---|
| Home, Subscriptions, History, Search, Channel, Playlist. Tanpa Shorts. | `smarttubetv/src/stmobile/java/com/newtube/mobile/ui/browse/` |
| Player Media3: 1080p default (s/d 4K), subtitle + auto-translate, speed 0.25–2x, chapters, gesture sentuh, PiP, mini-player yang bisa di-drag | `ui/playback/MobilePlaybackActivity.java` |
| Download offline s/d 1080p + **audio-only `.m4a`**, tab Downloads | `ui/downloads/`, lihat `docs/mobile-port/STATUS.md` "Downloads" |
| Background playback: foreground service `mediaPlayback`, media notification, lockscreen/headset control, sleep timer | `ui/playback/MobilePlaybackService.java`, `BackgroundModePolicy.java` |
| Layar Music dengan shelf musik | `ui/music/MobileMusicActivity.java` — **tapi tap lagu membuka video player biasa**, belum audio-only |
| Login device-code (gaya TV, tanpa microG/GMS/root), QR, multi-akun | `ui/signin/MobileSignInActivity.java` (backend `YTSignInPresenter` tidak diubah) |
| Sync akun: history + rekomendasi per akun | `ui/sync/AccountSyncManager.java` + `AccountSyncStore.java` |
| SponsorBlock, DeArrow, Return YouTube Dislike | bawaan engine SmartTube |
| Cast ke SyTube/SmartTube di TV (remote code) + Chromecast | `ui/casting/` |
| In-app updater: cek → sheet → download ber-progress → installer sistem | `update/AppUpdates.java` |
| Settings versi HP, berhalaman pendek, bisa dicari | `ui/settings/` |

## 2. P0 — Penyempurnaan utama YT Tube

### A. YT Music: musik saja, tanpa video

Gap terbesar dari MASTER: tab Musik sudah ada, tetapi lagu tetap memutar **video**.
Rancangan mode Musik YT Tube:

1. Tap lagu dari tab Musik → player masuk **mode MUSIC**: track video dimatikan total
   (`TrackSelector` menonaktifkan tipe video / manifest hanya memakai rendition audio),
   permukaan video diganti artwork besar. Bukan sekadar menyembunyikan gambar —
   **track video tidak diunduh sama sekali**, jadi hemat data & baterai terukur.
2. Jangan pernah masuk PiP dalam mode ini (aturan `BackgroundModePolicy` "Only audio"
   sudah begitu; pertahankan).
3. Queue musik: next lagu dari shelf/playlist yang sama, tombol like, tambah ke playlist,
   radio lagu mirip, sleep timer. Shuffle hanya per-queue sesaat (`QueuePlaybackMode`),
   bukan setting persisten.
4. Fallback aman: video yang hanya punya format gabungan tetap diputar, surface disembunyikan.
5. Role now-playing bar di tab Musik sudah ada (`MiniPlayerBridge`) — tinggal arahkan tap-nya
   ke flag audio-only di atas.

Rekomendasi: satu flag per-video yang di-set `MobileMusicActivity` dan dikonsumsi
`MobilePlaybackActivity` saat memilih format. Jangan buat Activity player kedua.

### B. Background player "sempurna"

Arsitektur MASTER sudah benar dan **jangan diubah strukturnya**: satu ExoPlayer dimiliki
Activity, `MobilePlaybackService` hanya menumpang (service tidak membuat player kedua),
startForeground pertama selalu dari foreground (syarat API 31+).

Checklist penyempurnaan (uji satu per satu di HP asli, semua API level):

- Layar mati / pindah app / PiP → audio lanjut; "Only audio" vs PiP mengikuti pilihan user.
- MediaSession aktif: lockscreen, headset/bluetooth, earbud double-tap, prev/next di notifikasi.
- Audio focus: duck saat notifikasi bernada/navigasi, pause saat telepon, resume setelahnya.
- Permission Android 13+ (`POST_NOTIFICATIONS`) dan pengecualian baterai: beri petunjuk di Settings.
- Sleep timer, kecepatan putar, dan resume posisi setelah proses dimatikan sistem.
- Opsi lanjutan bila ada waktu uji perangkat: migrasi `MediaSessionCompat` →
  `androidx.media3.session` (risiko regresi, kerjakan terakhir).

### C. Login & sync ke/dari akun

Login tetap **device-code gaya TV** (password hanya diketik di halaman Google, token disimpan
di HP, bisa di-revoke di myaccount.google.com). Tanpa microG, GmsCore, root, atau patch.

| Arah | Item | Status MASTER → target YT Tube |
|---|---|---|
| Dari akun (down) | Subscriptions, History, Watch Later, Liked, playlist saya, rekomendasi personal | History + For You sudah disync per-akun → perluas ke Liked & Watch Later |
| Ke akun (up) | History ditonton (ping), like/dislike, subscribe, simpan ke playlist, komentar | Sudah live saat aksi → tambah **antrean offline** (aksi saat offline disimpan & dikirim ulang saat online; sekarang gagal = hilang) |
| Sesi | Multi-akun + switcher, deteksi token revoked → CTA login ulang | Sudah ada multi-akun → tambah CTA saat `LOGIN_REQUIRED` |

Verifikasi sync minimal: tonton 1 video → muncul di `youtube.com/history`; like → tampil di
tab Liked akun yang sama; subscribe dari YT Tube → muncul di Subscriptions YouTube.

### D. Jalur update (sudah benar, tinggal pindah rumah)

Alur MASTER dipertahankan: app membaca `yttube.json` (manifest kecil per-ABI: URL APK +
ukuran + changelog), user menekan Update → download ber-progress (dengan service agar tidak
terputus) → serahkan ke installer Android. Tidak ada auto-download diam-diam, tidak di jaringan
metered tanpa izin.

Yang wajib dilakukan pemilik repo sebelum rilis pertama:

1. Repo GitHub pemilik sudah ditulis (`Syuhadak27/YT-Tube`) di 4 tempat:
   `common/src/main/res/values/update_urls.xml`, `AppUpdates.java` (kanal dev),
   `tools/update_manifest.py` (`REPO`), `tools/dev_manifest.py` (`BASE`).
   Tinggal buat repo publik tersebut dan terbitkan rilis/tag pertamanya.
   **Jangan arahkan ke repo SyTube** — versionCode SyTube lebih besar dan paketnya
   beda (`com.sytube`), update akan salah sasaran.
2. Keystore **baru khusus YT Tube** sudah dibuat dan SENGAJA di-commit (repo publik):
   file `yttube-release.jks`, alias `yttube`, fingerprint sertifikat SHA-256
   `02:5F:37:1B:76:3D:5E:CF:7D:A6:F8:8F:D6:E4:30:94:F5:53:B9:F9:38:7F:7B:EE:15:B4:77:1D:B0:78:9F:03`.
   Password + alias disimpan di **GitHub Secrets** repo ini (`KEYSTORE_BASE64`,
   `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`) — GitHub push protection menolak
   commit password/file `.jks` ke repo publik, jadi keduanya di-ignore git dan hanya
   ditulis CI menjadi file signing sebelum build. Repo publik dengan demikian tidak
   mengandung kredensial yang bisa dipakai orang lain untuk menandatangani APK.
   **Keystore SyTube di `MASTER/` tidak dipakai dan tidak disalin.** `build.sh`
   lokal hanya membuat keystore baru bila file-nya belum ada DAN env `KEYSTORE_PASSWORD` di-set — jangan pernah
   membuat ulang keystore yang sudah terpakai merilis APK (fingerprint baru =
   instalasi lama tidak bisa di-update).
3. CI `.github/workflows/release.yml` sudah direbrand (`YTTube_*.apk`, `yttube.json`) —
   aktifkan setelah repo publik dibuat; keystore ikut ter-checkout dari repo, jadi
   tidak perlu secret signing terpisah. Tanpa GitHub pun bisa: cukup host `yttube.json` + APK di URL mana pun.
4. Skema versi wajib konsisten: `versionCode = major*10000 + minor*100 + patch`
   (0.0.1 → 1, 0.1.0 → 100, 1.0.0 → 10000), sama dengan `version_code()` di
   `tools/update_manifest.py`. Kanal dev terpisah: `com.yttube.dev` — jangan dicampur.
5. Cantumkan SHA-256 tiap APK + fingerprint sertifikat di release notes (pola MASTER).

### E. Identitas 0.0.1 yang sudah diubah

`com.yttube` / label **YT Tube** / `versionName 0.0.1` (`versionCode 1`) di `sytube.properties`,
prefix APK `YTTube_0.0.1_<abi>.apk`, string updater & About berbahasa YT Tube, workflow CI direbrand.

Sengaja **belum** diubah (tidak terlihat pengguna, risiko pecah build): package internal Java
`com.newtube.mobile.*`, namespace `com.liskovsoft.smartyoutubetv2.tv`, nama file
`sytube.properties`, string cast "SyTube di TV" (pasangan TV-nya memang SyTube/SmartTube),
serta `docs/` & `website/` historis MASTER.

### F. Ikon aplikasi

`icon.png` di root (192×192) → generate mipmap semua densitas + adaptive icon (foreground/background).
Untuk 0.0.1 launcher masih memakai ikon bawaan MASTER.

## 3. P1 / P2 (setelah P0 stabil)

- **P1:** Android Auto (`MediaLibraryService`) untuk mode Musik; unduh audio-only 1-tap dari
  tab Musik; gapless/crossfade antar-lagu; lirik sinkron dari track subtitle; widget now-playing.
- **P2:** `values-in` untuk layar HP (MASTER baru EN/ES; string engine sudah ~45 bahasa);
  warna tema dari thumbnail lagu; statistik dengar lokal (tanpa analytics); dynamic color.

## 4. Build

```bash
bash build.sh            # release  -> apk_output/YTTube_0.0.1_<abi>.apk (+ universal)
bash build.sh debug      # debug (applicationId ".debug", bisa berdampingan dengan release)
bash build.sh clean      # hapus cache build, mulai dari nol
```

Syarat: JDK 17, Android SDK 37, NDK `21.0.6113669` (`sdkmanager "ndk;21.0.6113669"`),
`local.properties` berisi `sdk.dir` atau env `ANDROID_HOME`. Signing: CI menulis
`yttube-release.jks` + `keystore.properties` dari GitHub Secrets (`KEYSTORE_*`) dan
menginjeksi API key Innertube dari `YT_API_KEY_1..3` ke placeholder
`__YT_API_KEY_N__` di source MediaServiceCore (nilai asli tidak di-commit)
sebelum build; lokal pakai file yang sama (sudah ada di-ignore git) atau set env
`KEYSTORE_*` yang sama. Keduanya ikut ter-sync ke folder kerja build.
Folder `MASTER/` otomatis dikecualikan dari sync build.

## 5. Catatan hukum

MASTER berlisensi MIT (SmartTube © yuliskov & kontributor). YT Tube wajib menyertakan
`LICENSE` + `THIRD_PARTY_NOTICES.md` dan kredit tersebut. Proyek tidak resmi, tidak berafiliasi
dengan Google/YouTube/SmartTube, dan tidak meng-host konten. Unduh hanya yang diizinkan hukum & ToS.
