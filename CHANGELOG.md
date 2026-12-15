# Changelog YT Tube

## 0.2.1 — 2026-12-15

### Fixed

- **Perbaikan pemutar (HTTP 403)** — stream googlevideo kini diminta dengan range terbatas mengikuti panjang format, sehingga video dan mode musik benar-benar bisa diputar.
- **Pemulihan error pemutar** — tombol putar kini mencoba lagi dari awal bila stream sebelumnya gagal.

## 0.2.0 — 2026-12-15

### Added

- **Login dengan kode TV** — masuk akun Google lewat device-code seperti YouTube di TV/Android TV, dari tab Saya.
- **Sinkron akun** — subscriptions, yang disukai, Tonton nanti, playlist saya, dan riwayat ditarik dari akun setelah login.
- **Aksi akun** — suka/tidak suka, berlangganan channel, dan simpan ke playlist langsung dari layar video saat sudah login.

### Fixed

- **Perbaikan Beranda** — feed beranda yang sebelumnya gagal HTTP 400 kini termuat (browseId yang benar + cadangan pencarian topik untuk pengguna tanpa login).
- **Perbaikan unduhan** — import MediaStore dan konstanta muxer diperbaiki.

## 0.1.0 — 2026-12-15

### Added

- **Basis kode berdikari pertama** — ditulis dari nol (Kotlin + Jetpack Compose + Media3); SyTube/SmartTube hanya menjadi referensi daftar fitur.
- **Beranda, pencarian, dan musik** — memuat feed, hasil pencarian, dan shelf lagu dari Innertube.
- **Pemutar video & musik saja** — track video/audio adaptif, mode musik audio-only, kualitas, kecepatan, sleep timer, PiP.
- **Background playback** — service media session dengan notifikasi, lockscreen, dan kontrol headset; mini-player saat menjelajah.
- **Koleksi lokal** — suka, riwayat, langganan channel, dan unduhan audio/video tersimpan di HP (tanpa akun).
- **Pembaruan in-app** — memeriksa rilis terbaru di repo ini lalu mengunduh dan memasang APK.
