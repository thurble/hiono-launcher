# Hiono Launcher

<p align="center">
  <strong>Pengalaman launcher Android bergaya iOS dengan sentuhan Liquid Glass.</strong>
  <br />
  Antarmuka modern, widget fleksibel, dan layar kunci yang dapat dikustomisasi.
</p>

<p align="center">
  <img alt="Android" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white" />
  <img alt="Version" src="https://img.shields.io/badge/Version-3.2-64748b" />
  <img alt="Version code" src="https://img.shields.io/badge/Version%20Code-23-0f766e" />
</p>

<p align="center">
  <a href="https://github.com/thurble/hiono-launcher/actions">GitHub Actions</a>
  ·
  <a href="https://github.com/thurble/hiono-launcher/issues">Laporkan masalah</a>
  ·
  <a href="https://github.com/thurble/hiono-launcher/pulls">Kontribusi</a>
</p>

---

## Tentang Hiono

**Hiono Launcher** adalah proyek launcher Android yang dibuat dengan Kotlin dan Jetpack Compose. Desainnya menggabungkan tampilan minimalis, ikon squircle, panel transparan, serta efek **Liquid Glass**.

## Fitur utama

| Area | Fitur |
| --- | --- |
| **Home screen** | Dock, folder aplikasi, app drawer, popup, dan panel bergaya kaca |
| **Widget** | Widget Android bawaan dan widget kustom Hiono |
| **Personalisasi** | Pengaturan tampilan, ikon, wallpaper, dan tata letak |
| **Lock screen** | Jam yang dapat dipindahkan dan diubah skalanya, wallpaper, serta karakter foreground |
| **Charging UI** | Panel baterai Liquid Glass dengan persentase, status pengisian, cahaya, dan partikel animasi |
| **Motion** | Animasi atmosfer yang merespons gestur membuka layar kunci |

### Widget yang tersedia

- **Widget sistem Android:** widget dari aplikasi yang terpasang, termasuk widget yang menyediakan konfigurasi sendiri.
- **Widget Hiono:** jam digital dan analog, tanggal, baterai, penyimpanan/RAM, daftar tugas, foto, dan catatan.

Tampilan dan dukungan widget sistem dapat berbeda menurut aplikasi penyedia dan versi Android.

## Informasi versi

| Properti | Nilai |
| --- | --- |
| Aplikasi | Hiono Launcher |
| Versi | **3.2** |
| Version code | **23** |
| Minimum Android | **Android 7.0 (API 24)** |
| Bahasa utama | Kotlin |
| UI toolkit | Jetpack Compose |
| Build | Gradle |

## Memulai

### Persyaratan

- Android Studio versi yang mendukung proyek Android Gradle Plugin yang digunakan.
- JDK 17.
- Android SDK dengan platform/build tools yang sesuai.
- Perangkat atau emulator Android 7.0 (API 24) atau lebih baru untuk pengujian.

### Build dari source

1. Clone repository:

   ```bash
   git clone https://github.com/thurble/hiono-launcher.git
   cd hiono-launcher
   ```

2. Buka proyek di Android Studio dan tunggu Gradle melakukan sinkronisasi.
3. Jalankan build release:

   ```bash
   gradle assembleRelease
   ```

4. APK release, jika build berhasil, berada di:

   ```
   app/build/outputs/apk/release/
   ```

> **Catatan signing:** konfigurasi signing release bergantung pada konfigurasi proyek dan kunci yang tersedia. Jangan memasukkan password, private key, atau file signing pribadi ke commit publik.

## Build otomatis melalui GitHub Actions

Workflow **Hiono Launcher v3.2** tersedia di tab Actions.

1. Buka [GitHub Actions](https://github.com/thurble/hiono-launcher/actions).
2. Pilih workflow **Hiono Launcher v3.2**.
3. Jalankan **Run workflow** jika diperlukan.
4. Buka workflow run setelah selesai.
5. Jika berhasil, unduh artifact yang sesuai:

| Artifact | Isi |
| --- | --- |
| `Hiono-v3.2-release-apk` | APK release |
| `Hiono-v3.2-source-project` | Arsip source project |

Artifact hanya tersedia jika proses build dan upload selesai dengan sukses. Jika workflow gagal, buka log job untuk melihat tahap yang bermasalah.

## Personalisasi layar kunci

- Tahan area kosong untuk membuka editor layar kunci.
- Geser jam untuk mengatur posisinya.
- Atur skala jam sesuai kebutuhan.
- Pilih wallpaper dan gambar karakter PNG transparan.
- Saat perangkat diisi daya, panel charging menampilkan status dan persentase baterai.

**Batasan Android:** aplikasi launcher biasa tidak memiliki kendali penuh atas layar kunci sistem, Recent Apps, atau Quick Settings. Pemblokiran dan perilaku panel sistem bergantung pada versi Android, izin, produsen perangkat, serta mode pengelolaan perangkat. Hiono bukan pengganti mekanisme keamanan layar kunci bawaan Android.

## Struktur source

```
app/src/main/
├── AndroidManifest.xml
├── java/com/hiono/launcher/
│   ├── Apps.kt
│   ├── LauncherApplication.kt
│   ├── LockCharging.kt
│   ├── LockGuard.kt
│   ├── MainActivity.kt
│   ├── Notifs.kt
│   ├── Panels.kt
│   ├── SettingsUi.kt
│   ├── Symbols.kt
│   ├── Ui.kt
│   └── Widgets.kt
└── res/
```

| File | Tanggung jawab |
| --- | --- |
| `MainActivity.kt` | Activity utama aplikasi |
| `Ui.kt` | Antarmuka home screen, dock, drawer, dan panel |
| `Widgets.kt` | Widget sistem dan widget kustom |
| `Apps.kt` | Daftar aplikasi dan data terkait |
| `SettingsUi.kt` | Antarmuka pengaturan |
| `Panels.kt` | Layar kunci, editor, dan pemantauan layar |
| `LockCharging.kt` | Panel animasi pengisian daya |
| `LockGuard.kt` | Komponen pendukung proteksi layar kunci |

## Teknologi

- [Kotlin](https://kotlinlang.org/)
- [Jetpack Compose](https://developer.android.com/compose)
- [Android SDK](https://developer.android.com/)
- [Gradle](https://gradle.org/)
- [GitHub Actions](https://github.com/features/actions)

## Kontribusi dan pelaporan bug

Bug report dan usulan fitur dapat dikirim melalui [GitHub Issues](https://github.com/thurble/hiono-launcher/issues). Sertakan versi aplikasi, versi Android, model perangkat, langkah reproduksi, dan log yang relevan jika tersedia.

## Lisensi

Periksa file lisensi repository sebelum menggunakan, memodifikasi, atau mendistribusikan ulang proyek ini.
