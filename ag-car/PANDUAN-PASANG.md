# Panduan pasang AG Car Launcher

**Premium Night-Map Car Dashboard UI**: papan pemuka kereta dengan peta malam penuh skrin, kaca gelap, jam,
cuaca, waktu solat, muzik, navigasi dan dock aplikasi.

<p>
  <img src="../releases/screenshots/AG-Car-Launcher-v1.0-malam.png" width="49%" alt="Papan pemuka dalam mod Malam">
  <img src="../releases/screenshots/AG-Car-Launcher-v1.0-auto-siang.png" width="49%" alt="Papan pemuka dalam mod Auto, waktu siang">
</p>

> Gambar langkah dalam panduan ini diambil pada emulator Android 10 berbahasa Inggeris, skrin 1280x720.
> Pada head unit anda, susunan menu, nama butang dan bahasa mungkin berbeza sedikit mengikut jenama, tetapi
> langkahnya sama.

## Apa yang anda perlukan

- Head unit Android **8 atau lebih baharu** (contohnya firmware "Android 13 / V13"), skrin landskap.
  Ia direka untuk 1280x720 dan RAM 2 GB, tetapi berfungsi pada saiz skrin lain juga.
- Fail **`AG-Car-Launcher-v1.1.apk`** (kira-kira 140 KB), dari halaman
  [Release v1.1](https://github.com/dausghzl18/AG-Car-Launcher/releases/tag/v1.1).
- Pemacu USB, **atau** internet pada head unit untuk memuat turun terus.

Aplikasi ini **tidak** menukar tetapan kereta, tidak menyentuh MCU, CAN bus, radio, kamera undur atau butang
stereng, dan tidak membuang apa-apa aplikasi. Pelancar asal kereta kekal seperti biasa.

## 1. Dapatkan fail APK

**Cara A: pemacu USB**
1. Di komputer, muat turun `AG-Car-Launcher-v1.1.apk` dari halaman Release v1.1.
2. Salin fail itu ke pemacu USB.
3. Cucuk pemacu USB pada port USB head unit.

**Cara B: muat turun terus**
1. Pada head unit, buka pelayar web dan muat turun fail APK dari halaman Release v1.1.
   Repositori ini peribadi, jadi anda perlu log masuk ke GitHub dahulu.

## 2. Benarkan pemasangan dari pengurus fail

Android hanya memasang APK dari aplikasi yang anda benarkan. Kali pertama, ia akan bertanya:

1. Buka **Tetapan → Aplikasi → Akses aplikasi khas → Pasang aplikasi tidak diketahui**
   (dalam bahasa Inggeris: *Settings → Apps → Special app access → Install unknown apps*).
2. Pilih aplikasi yang akan membuka APK: **Fail / File Manager** (Cara A) atau **pelayar web** (Cara B).
3. Hidupkan **Benarkan dari sumber ini** (*Allow from this source*).

Pada sesetengah head unit, skrin ini terus keluar bila anda membuka APK. Tekan **Tetapan**, hidupkan
**Benarkan**, kemudian tekan kembali. Selepas siap memasang, anda boleh matikan semula kebenaran ini.

## 3. Pasang aplikasi

1. Buka **Fail / File Manager**, pergi ke pemacu USB atau folder **Downloads**, dan tekan
   **AG-Car-Launcher-v1.1.apk**.
2. Jika keluar amaran tentang aplikasi tidak diketahui, tekan **Teruskan** (*Continue*).

   <img src="docs/panduan/02-amaran.png" width="70%" alt="Amaran keselamatan sebelum memasang">

3. Pastikan nama aplikasinya **Premium Night-Map Car Dashboard UI**, kemudian tekan **Pasang** (*Install*).

   <img src="docs/panduan/03-pasang.png" width="70%" alt="Dialog pasang Premium Night-Map Car Dashboard UI">

4. Bila keluar **Aplikasi dipasang** (*App installed*), tekan **Buka** (*Open*).

   <img src="docs/panduan/04-siap.png" width="70%" alt="Aplikasi sudah dipasang">

**Sudah ada v1.0?** Pasang v1.1 terus di atasnya; tidak perlu membuang v1.0 dahulu. Tetapan, dock dan
pilihan anda kekal.

## 4. Benarkan lokasi

Lokasi diperlukan untuk peta, kelajuan GPS, cuaca dan waktu solat. Ia dibaca hanya semasa papan pemuka berada
di depan.

1. Kali pertama dibuka, kad-kad akan meminta lokasi. Tekan pil di kanan atas
   (**Tekan untuk benarkan lokasi**).

   <img src="docs/panduan/05-pertama.png" width="70%" alt="Kali pertama dibuka, sebelum lokasi dibenarkan">

2. Pilih **Benarkan hanya semasa menggunakan apl** (*Allow only while using the app*).

   <img src="docs/panduan/06-lokasi.png" width="70%" alt="Dialog kebenaran lokasi">

3. Tunggu isyarat GPS. Peta, cuaca dan waktu solat akan muncul. Di dalam bangunan, GPS mungkin lambat;
   bawa kereta ke kawasan terbuka.

   <img src="docs/panduan/07-papan.png" width="70%" alt="Papan pemuka selepas lokasi dibenarkan">

## 5. Tunjuk lagu dan arah navigasi (pilihan)

Dengan **akses notifikasi**, kad muzik menunjukkan lagu yang sedang dimainkan dan kad navigasi menunjukkan
belokan seterusnya dari Google Maps atau Waze. Tanpanya, semua yang lain tetap berfungsi.

1. Tekan **Tekan untuk benarkan akses notifikasi** pada kad muzik atau kad navigasi.
2. Dalam senarai **Akses notifikasi**, tekan **Premium Night-Map Car Dashboard UI**.

   <img src="docs/panduan/08-notifikasi.png" width="70%" alt="Senarai akses notifikasi">

3. Tekan **Benarkan** (*Allow*). Aplikasi hanya menyimpan notifikasi navigasi, dan mengabaikan notifikasi lain.

   <img src="docs/panduan/09-notifikasi-benar.png" width="70%" alt="Pengesahan akses notifikasi">

4. Tekan kembali. Kad muzik kini menunjukkan **Tiada lagu dimainkan** sehingga lagu dimainkan.

   <img src="docs/panduan/11-akses.png" width="70%" alt="Papan pemuka selepas akses notifikasi dibenarkan">

Arah navigasi hanya keluar selepas anda tekan **Mula** (*Start*) dalam Google Maps atau Waze.

## 6. Jadikan skrin utama (pilihan)

Aplikasi ini tidak pernah menjadikan dirinya skrin utama. Jika anda mahu ia muncul bila menekan Home:

1. Buka **Tetapan → Aplikasi → Aplikasi lalai → Aplikasi skrin utama**
   (*Settings → Apps → Default apps → Home app*).
2. Pilih **Premium Night-Map Car Dashboard UI**.

   <img src="docs/panduan/10-home.png" width="70%" alt="Pilih aplikasi skrin utama">

Untuk kembali ke skrin asal kereta, pilih semula pelancar asal kereta di halaman yang sama. Butang **Home**
biru pada papan pemuka juga sentiasa membuka pelancar asal kereta.

## Cara guna

| Bahagian | Tekan | Tekan lama |
|---|---|---|
| **Home** (biru) | Buka pelancar asal kereta | Pilih pelancar asal kereta |
| Slot dock (Maps, Waze, Spotify, Bluetooth, Tambah) | Buka aplikasi | Tukar, alih atau buang |
| **Apl** / **Tetapan** | Semua aplikasi / Tetapan Android | |
| Kad muzik | Buka aplikasi muzik; ⏮ ⏯ ⏭ kawal lagu | Pilih aplikasi muzik |
| Kad navigasi | Buka aplikasi navigasi | Pilih aplikasi navigasi |
| Kad cuaca | Ambil cuaca semula | |
| Kad waktu solat | Jadual penuh Imsak hingga Isyak | |
| Ikon Bluetooth / Wi-Fi | Tetapan Bluetooth / Wi-Fi | |
| Peta | Seret untuk melihat sekeliling; ◎ kembali ke kereta | Menu peta dan **Maklumat peta** |
| Butang arah peta | Utara di atas, atau peta berpusing ikut kereta | |
| **Auto / Malam** | Auto ikut jam (siang 7:00 hingga 19:00); Malam atau Siang kekal | |

Maps, Waze atau Spotify yang belum dipasang ditunjukkan dengan ikon ringkas; tekan untuk membuka halamannya
di Play Store.

## Apa yang hanya muncul jika head unit menyokongnya

- **Nama tempat** di bawah tarikh: perlu servis geocoder pada head unit.
- **Ikon Bluetooth**: tersembunyi pada head unit tanpa Bluetooth.
- **Voltan bateri** (contoh 13.8V): dibaca dari Android, bukan dari MCU. Ia muncul hanya jika head unit
  melaporkan voltan antara 9 hingga 16 V yang berubah-ubah. Banyak head unit tidak melaporkannya, jadi ia
  mungkin tidak muncul langsung.
- **Kelajuan** ialah kelajuan GPS. Ia mungkin berbeza sedikit dari meter kelajuan kereta.

## Membuang aplikasi

**Tetapan → Aplikasi → Premium Night-Map Car Dashboard UI → Nyahpasang** (*Uninstall*). Tiada apa-apa lain
pada head unit berubah. Jika ia skrin utama, Android akan kembali ke pelancar asal kereta.

## Masalah biasa

| Masalah | Penyelesaian |
|---|---|
| "Aplikasi tidak dipasang" | Pastikan head unit Android 8 atau lebih baharu. v1.1 dipasang terus di atas v1.0; jika masih gagal, buang versi lama dahulu kemudian pasang semula. |
| APK tidak boleh dibuka | Benarkan pengurus fail memasang aplikasi (langkah 2). |
| Peta kosong atau "Menunggu GPS…" | Pastikan lokasi dihidupkan dan kereta di kawasan terbuka. Peta perlu internet untuk kawasan yang belum pernah dilalui. |
| "Peta gagal: tiada internet" | Sambung Wi-Fi atau hotspot telefon, kemudian tekan pil status untuk cuba lagi. Tekan lama peta → **Maklumat peta** menunjukkan ralat terakhir. |
| "Tarikh & masa unit salah" atau "Peta gagal: sambungan selamat" | Tekan pil status dan betulkan tarikh dan masa head unit. |
| "Peta gagal: pelayan peta menolak" | Peta bertukar sendiri ke pelayan kedua. Jika mesej kekal, tekan pil status untuk cuba lagi kemudian. |
| "Memuatkan peta…" | Jalan raya sedang dimuat turun; grid samar bergerak di bawah kereta sehingga ia siap. |
| Cuaca "tiada internet" | Sambung Wi-Fi atau hotspot telefon, kemudian tekan kad cuaca. |
| Lagu atau arah tidak keluar | Benarkan akses notifikasi (langkah 5). Arah hanya keluar selepas **Mula** ditekan dalam aplikasi navigasi. |
| Aplikasi terhenti | Buka semula. Ralat akan dipaparkan pada skrin supaya boleh difoto dan dilaporkan. |
