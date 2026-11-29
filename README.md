# ChessBot

[![Build APK](https://github.com/nanasmuda121/chessbot/actions/workflows/build.yml/badge.svg)](https://github.com/nanasmuda121/chessbot/actions/workflows/build.yml)

**Unduh APK:** [Releases](https://github.com/nanasmuda121/chessbot/releases/latest)

Bot catur Android yang membaca papan lewat **screenshot aksesibilitas**, menghitung langkah dengan **Stockfish 11 (C++)**, lalu **mengetuk layar** untuk menggerakkan bidak. Semua langkah dan saran ditampilkan real-time lewat **overlay di atas aplikasi lain**.

> Gunakan hanya untuk latihan/analisis pribadi dan patuhi aturan layanan aplikasi catur yang kamu pakai.

## Fitur

- **Stockfish 11 C++** dikompilasi dengan Android NDK, dikirim sebagai `libstockfish.so` dan dijalankan sebagai proses UCI.
- **Izin tampil di atas aplikasi lain** (`SYSTEM_ALERT_WINDOW`) untuk HUD, panah langkah, dan kalibrasi.
- **Izin aksesibilitas** untuk `takeScreenshot()` dan `dispatchGesture()` (ketuk layar).
- **Pembacaan papan real-time** tanpa root: screenshot -> sampling 64 kotak -> pencocokan template bidak -> inferensi langkah lawan dengan legal move generator.
- **Target akurasi 70-79%** (default 75%): Stockfish dijalankan MultiPV 5, lalu bot memilih langkah terbaik dengan probabilitas target dan langkah alternatif terdekat untuk sisanya. Rasio langkah terbaik diarahkan agar mendekati rentang 70-79%.
- **Kekuatan engine bisa diatur** (Skill Level 1-20, default 10) supaya tidak terlalu tangguh.
- **Overlay real-time**: status, langkah terakhir, saran langkah, evaluasi, akurasi, daftar notasi, dan FEN.
- **Build APK otomatis** lewat GitHub Actions (tanpa perlu Android Studio/Gradle lokal).

## Kebutuhan

- Android 11+ (API 30) karena memakai `AccessibilityService.takeScreenshot()`.
- Perangkat **arm64-v8a** (mayoritas HP modern). Build juga menyertakan **x86_64** untuk emulator.
- Izin:
  1. Tampil di atas aplikasi lain.
  2. Layanan aksesibilitas ChessBot (lihat layar + kirim sentuhan).

## Cara pakai

1. Install APK dari artifact GitHub Actions (atau Release).
2. Buka **ChessBot**.
3. Tekan **Izin tampil di atas aplikasi lain** -> aktifkan.
4. Tekan **Aktifkan layanan aksesibilitas** -> pilih **ChessBot Screen & Touch** -> aktifkan.
   - Di Android 13+, APK sideload bisa diblokir "pengaturan terbatas". Buka **Info aplikasi ChessBot > menu titik tiga > Izinkan pengaturan terbatas**, lalu ulangi langkah ini.
5. Buka aplikasi catur (Lichess/chess.com) dengan **papan di posisi awal**.
6. Kembali ke ChessBot, atur:
   - **Main sebagai Hitam** (opsional),
   - **Papan terbalik** (biasanya otomatis saat main Hitam),
   - **Target akurasi** 70-79%,
   - **Kekuatan engine** 1-20.
7. Tekan **Kalibrasi 4 pojok papan**. Dalam 5 detik buka aplikasi catur, lalu ketuk berurutan:
   - pojok **kiri atas** area 8x8,
   - pojok **kanan atas**,
   - pojok **kanan bawah**,
   - pojok **kiri bawah**.
   Kalibrasi disimpan dan hanya perlu diulang jika resolusi/orientasi layar berubah.
8. Tekan **Mulai Bot**. Dalam 5 detik buka aplikasi catur. Bot akan:
   - menunggu lawan (jika main Hitam),
   - membaca papan tiap ~1 detik,
   - menampilkan panah saran langkah,
   - mengetuk bidak asal lalu bidak tujuan,
   - memperbarui daftar langkah di overlay.
9. Tekan **Stop** di ChessBot untuk berhenti.

## Cara kerja akurasi

Stockfish diminta 5 kandidat langkah terbaik (`MultiPV=5`). Setiap langkah bot:

- memilih kandidat #1 dengan probabilitas target (default 75%),
- jika tidak, memilih kandidat #2-#5 dengan bobot yang menurun sesuai selisih centipawn,
- dikoreksi agar rasio kandidat #1 kumulatif mendekati **70-79%** (langkah wajib tidak dihitung).

Akurasi yang ditampilkan adalah persentase langkah bot yang sama dengan pilihan terbaik engine. Setelah 4 langkah, nilainya mulai ditampilkan; sebelum itu ditampilkan target.

Kekuatan engine juga dibatasi lewat `Skill Level` (default 10/20) dan waktu pikir 600 ms, jadi permainannya tidak sekuat Stockfish penuh.

## Build lewat GitHub Actions

Workflow: `.github/workflows/build.yml`

Setiap push ke `main`, pull request, atau `workflow_dispatch` akan:

1. Install JDK 17, Android SDK 34, build-tools 34, dan NDK bawaan runner.
2. Clone Stockfish `sf_11`, kompilasi untuk `arm64-v8a` dan `x86_64` menjadi `app/src/main/jniLibs/<abi>/libstockfish.so`.
3. Menjalankan `./gradlew assembleDebug`.
4. Mengunggah `app-debug.apk` sebagai artifact **chessbot-debug-apk**.

Untuk membuat Release otomatis, push tag:

```bash
git tag v1.0.0
git push origin v1.0.0
```

APK akan dilampirkan ke GitHub Release.

### Build lokal (opsional)

Butuh Android SDK 34, NDK, dan JDK 17:

```bash
bash scripts/build-stockfish.sh
./gradlew assembleDebug
```

`jniLibs` sengaja di-ignore dari git; script di atas yang mengisinya.

## Struktur penting

```
app/src/main/java/com/chessbot/app/
  MainActivity.kt              UI izin, pengaturan, start/stop
  BotAccessibilityService.kt   screenshot, gesture, kalibrasi, lifecycle bot
  BotRunner.kt                 loop permainan, deteksi langkah lawan, pemilihan langkah
  BoardRecognizer.kt           geometri papan, sampling, template bidak
  OverlayController.kt         HUD + panah + overlay kalibrasi
  StockfishEngine.kt           proses UCI Stockfish
  chess/                       legal move generator, FEN, SAN
scripts/build-stockfish.sh     kompilasi Stockfish untuk Android
.github/workflows/build.yml    CI build APK
```

## Batasan & tips

- **Mulai dari posisi awal.** Template bidak diambil dari papan saat tombol Mulai ditekan. Kalau papan sudah berjalan, pembacaan bisa salah.
- **Jangan ubah tema, ukuran papan, zoom, atau orientasi** setelah kalibrasi. Kalau berubah, kalibrasi ulang.
- **Animasi bidak** bisa membuat satu frame terbaca setengah jalan; bot menunggu dua pembacaan yang konsisten sebelum menerima langkah lawan.
- **Promosi**: bot mengetuk kotak tujuan dua kali (asumsi pilihan queen muncul di kotak tujuan). Sebagian aplikasi otomatis mempromosikan ke queen saat drag/tap ke baris terakhir.
- **Papan harus terlihat penuh** dan tidak tertutup dialog/iklan.
- Kalau muncul "Sinkronisasi papan gagal", tekan Stop, kalibrasi ulang, lalu mulai lagi dari posisi awal.
- Di MIUI/Android modifikasi, matikan **optimasi baterai** untuk ChessBot agar layanan aksesibilitas tidak dimatikan saat kamu pindah ke aplikasi catur.
- Overlay dan aksesibilitas adalah fitur resmi Android. Aplikasi ini tidak menyembunyikan diri dari deteksi; gunakan secara bertanggung jawab.

## Lisensi

MIT
