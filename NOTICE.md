# NOTICE — YT Tube

YT Tube adalah proyek **berdikari**: seluruh kode aplikasi di repo ini
(Gradle build, client Innertube, UI Jetpack Compose, player Media3, service,
downloader, updater) ditulis sendiri untuk proyek ini. Proyek
SyTube/SmartTube (folder referensi sebelumnya) hanya dipakai sebagai
**referensi daftar fitur** saat perancangan — tidak ada kode dari proyek
tersebut yang disalin ke basis kode ini.

## Library pihak ketiga

| Library | Lisensi |
|---|---|
| Kotlin & Kotlinx Coroutines | Apache-2.0 |
| AndroidX (Compose, Activity, Core, Lifecycle) | Apache-2.0 |
| AndroidX Media3 (ExoPlayer, Session, UI) | Apache-2.0 |
| OkHttp | Apache-2.0 |

## Protokol & layanan

YT Tube berbicara dengan endpoint publik `youtubei/v1` (Innertube) yang
juga dipakai aplikasi/klien web YouTube. Ini adalah interoperabilitas
protokol, bukan kerja sama resmi: YT Tube adalah proyek independen, tidak
berafiliasi dengan atau didukung oleh Google LLC, YouTube, SyTube, maupun
SmartTube. YouTube dan Android adalah merek dagang Google LLC.

## Lisensi

Kode YT Tube dilisensikan di bawah MIT — lihat `LICENSE`.
