# PLA Mastering Audio

Aplikasi mastering audio Android milik Lutfi Anwar. Tanpa login
Google, tanpa batas harian — pemrosesan mastering lokal di HP.
Internet hanya dipakai bila pengguna sendiri mengimpor/mengunduh
lagu Suno publik.

Alat: EQ parametrik 20 Hz–20 kHz, kompresor multiband 5 pita
(LOW, LOW-MID, MID, HIGH-MID, HIGH), kompresor HF, Vintage Drive
(12AX7/EL84), simulator AD/DA 9 karakter, lebar stereo 0–200% +
korelasi fase, M/S, gain loudness, limiter ceiling bawaan
−1,0 dBTP (−12..0), normalisasi target LUFS platform (Spotify,
Apple Music, YouTube, Tidal, SoundCloud, CD, Klub, Siaran), meter
loudness BS.1770/EBU R128, preset genre, saran otomatis, Asisten
AI Lokal (analisis spektrum/loudness/dinamika/stereo dengan saran
konkret berangka yang bisa langsung diterapkan, tanpa kredit),
preset kustom bernama tanpa batas jumlah, trek referensi dari
berkas (A/B cuplikan 1–30 detik sinkron, loop, tumpuk spektrum,
samakan loudness, salin kurva EQ), ekspor WAV 16/24/32-bit float,
MP3 320 kbps (encoder LAME port Java murni, LGPL), FLAC lossless
16/24-bit, bulk mastering 10 trek menjadi ZIP.

Suno: impor lagu Suno publik (suno.com/song/... dan tautan pendek
suno.com/s/...) langsung untuk dimastering, plus Suno Downloader
gratis tanpa daftar: unduh sebagai M4A, WAV 24-bit, MP3 320 kbps
(dengan judul, artis, dan sampul tertanam), serta sampul dan
metadata sebagai ZIP. Hanya lagu publik; lagu pribadi tidak
ditembus.

Trek referensi dari tautan YouTube: YouTube tidak menyediakan
unduhan audio publik untuk aplikasi pihak ketiga dan audionya
dilindungi, jadi aplikasi menyatakan itu apa adanya dan tidak
menembusnya. Referensi dari berkas milik pengguna bekerja penuh.

Build lewat GitHub Actions, varian 64-bit dan 32-bit berlabel
jelas, kunci penandatanganan PLA yang sama. Belum masuk PLA Store;
Lutfi menguji dulu.
