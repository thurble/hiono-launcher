# Hiono Launcher

Launcher Android bergaya iOS (liquid glass, squircle, folder, widget di layar utama) dibuat dengan Jetpack Compose.

## Build lewat GitHub Actions

1. Buat repository baru di GitHub, lalu unggah **isi** folder ini (bukan zip-nya) ke branch `main`.
2. Buka tab **Actions** → workflow **Build APK** berjalan otomatis (atau jalankan manual lewat *Run workflow*).
3. Setelah hijau, unduh **Hiono-release-apk** dari bagian *Artifacts* di halaman run tersebut.
4. Pasang APK, lalu jadikan Hiono sebagai launcher default.

APK release sudah ditandatangani dengan `app/hiono.p12`, jadi bisa langsung dipasang dan diperbarui di atasnya.

## Widget

Geser ke halaman widget (kiri dari layar utama) → **＋ Tambah**. Halaman widget bisa digulir ke bawah.

**Widget bawaan HP dan aplikasi** (jam, cuaca, kalender, musik, dll.): dipilih dari daftar, bisa dicari, ukuran sel ditampilkan.
Android akan meminta izin sekali saat pertama kali memasang widget dari sebuah aplikasi. Widget yang punya layar
konfigurasi akan membukanya otomatis, dan tombol ⚙ di mode Edit membukanya lagi (Android 9+).

**Widget Hiono (custom):** Jam digital, Jam analog, Tanggal, Baterai, Penyimpanan & RAM, Daftar tugas, Foto, Catatan.

Tahan layar widget atau ketuk **Edit** untuk memindah (seret), mengubah ukuran (↘), mengganti gaya (✎: warna teks dan kepekatan latar),
mengganti foto (🖼), atau menghapus (✕).

## Struktur

| Berkas | Isi |
|--------|-----|
| `Ui.kt` | Layar utama, drawer, dock, popup, efek kaca |
| `Widgets.kt` | Pengelola widget sistem (AppWidgetHost), widget Hiono, pemilih widget |
| `Apps.kt` | Daftar aplikasi, cache ikon, pengaturan tersimpan |
| `SettingsUi.kt` | Layar pengaturan |
