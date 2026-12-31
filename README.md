# Hiono Launcher v3.2

Launcher Android bergaya iOS dengan antarmuka **Liquid Glass**, ikon squircle, folder, widget, dan layar kunci yang dibuat menggunakan **Kotlin + Jetpack Compose**.

## Fitur

- Layar utama dengan dock, folder, drawer aplikasi, dan efek Liquid Glass.
- Widget Android bawaan serta widget kustom Hiono.
- Layar kunci dengan jam, wallpaper, dan karakter latar depan.
- Editor layar kunci: tahan area kosong untuk masuk mode edit, geser posisi jam, ubah skala, dan pilih wallpaper.
- Efek animasi atmosfer saat gerakan membuka kunci.
- Panel pengisian daya bergaya Liquid Glass yang menampilkan persentase baterai dan status pengisian dengan animasi cahaya serta partikel.
- Perlindungan panel Recent Apps dan Quick Settings saat layar kunci aktif (bergantung pada batasan Android dan izin yang tersedia).

## Versi

| Item | Nilai |
|---|---|
| Nama aplikasi | Hiono Launcher |
| Versi | **3.2** |
| Version code | 23 |
| Minimum Android | Android 7.0 (API 24) |

## Build APK melalui GitHub Actions

1. Buka tab **Actions** pada repository.
2. Pilih workflow **Hiono Launcher v3.2**.
3. Jalankan workflow dengan **Run workflow** jika belum berjalan otomatis.
4. Jika build berhasil, buka halaman run yang berstatus hijau.
5. Unduh artifact **Hiono-v3.2-release-apk** untuk APK release.
6. Artifact **Hiono-v3.2-source-project** berisi arsip source project.

> Catatan: Artifact hanya tersedia jika tahap build dan upload berhasil. Jika workflow gagal, periksa log pada langkah **Build release APK**.

## Widget

Geser ke halaman widget (kiri dari layar utama), lalu pilih **＋ Tambah**. Halaman widget dapat digulir.

**Widget bawaan Android:** jam, cuaca, kalender, musik, dan widget lain yang disediakan aplikasi terpasang. Android dapat meminta izin saat widget pertama kali ditambahkan. Widget yang memiliki layar konfigurasi akan membukanya otomatis.

**Widget Hiono:** jam digital, jam analog, tanggal, baterai, penyimpanan dan RAM, daftar tugas, foto, serta catatan.

Tahan area widget atau ketuk **Edit** untuk memindahkan, mengubah ukuran, mengganti gaya, mengganti foto, atau menghapus widget.

## Layar kunci

- Tahan area kosong pada layar kunci untuk membuka editor.
- Seret jam untuk mengubah posisinya dan gunakan kontrol skala untuk menyesuaikan ukurannya.
- Pilih wallpaper dan atur tampilan karakter latar depan.
- Saat perangkat diisi daya, panel baterai Liquid Glass ditampilkan dengan status dan persentase baterai.

**Catatan kompatibilitas:** Android membatasi aplikasi biasa dalam menampilkan Activity di atas aplikasi lain dan mengendalikan panel sistem. Perilaku layar kunci dapat berbeda menurut versi Android, izin, dan kebijakan perangkat. Fitur ini bukan pengganti mekanisme keamanan layar kunci bawaan Android.

## Struktur proyek

| Berkas | Isi |
|---|---|
| `Ui.kt` | Layar utama, drawer, dock, popup, dan efek kaca |
| `Widgets.kt` | Pengelola widget sistem (AppWidgetHost), widget Hiono, dan pemilih widget |
| `Apps.kt` | Daftar aplikasi, cache ikon, dan pengaturan tersimpan |
| `SettingsUi.kt` | Layar pengaturan |
| `Panels.kt` | Pemantau layar dan tampilan layar kunci |
| `LockCharging.kt` | Panel pengisian daya Liquid Glass |

## Teknologi

- Kotlin
- Jetpack Compose
- Gradle
- Android SDK
