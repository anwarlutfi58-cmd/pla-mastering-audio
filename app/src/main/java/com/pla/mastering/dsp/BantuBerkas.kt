package com.pla.mastering.dsp

/** Penampung sampel stereo yang tumbuh dengan FloatArray biasa.
 *
 *  Cara lama memakai ArrayList<Float>: setiap sampel lagu menjadi
 *  objek Float tersendiri. Lagu 4 menit 44,1 kHz stereo berarti
 *  sekitar 21 juta objek — memori HP habis (OutOfMemoryError),
 *  unggah tidak memuat apa-apa dan aplikasi terhenti saat Play.
 *  Penampung ini menyimpan sampel langsung di FloatArray yang
 *  digandakan bila penuh, tanpa objek per sampel. */
class PenampungSampel(kapasitasAwal: Int = 1 shl 16) {
    private var buf = FloatArray(maxOf(1024, kapasitasAwal))
    var ukuran = 0
        private set

    private fun pastikan(tambah: Int) {
        if (ukuran + tambah <= buf.size) return
        var baru = buf.size
        while (baru < ukuran + tambah) baru += maxOf(1024, baru / 2)
        buf = buf.copyOf(baru)
    }

    /** Tambah satu frame stereo. */
    fun tambahFrame(kiri: Float, kanan: Float) {
        pastikan(2)
        buf[ukuran++] = kiri
        buf[ukuran++] = kanan
    }

    /** Tambah blok PCM 16-bit interleaved [kanal] kanal menjadi
     *  stereo. Kanal lebih dari 2: diambil dua kanal pertama. */
    fun tambahPcm16(pcm: ShortArray, jumlahSampel: Int, kanal: Int) {
        val k = maxOf(1, kanal)
        val frame = jumlahSampel / k
        pastikan(frame * 2)
        var i = 0
        repeat(frame) {
            val l = pcm[i] / 32768f
            val r = if (k >= 2) pcm[i + 1] / 32768f else l
            buf[ukuran++] = l
            buf[ukuran++] = r
            i += k
        }
    }

    /** Tambah blok PCM float interleaved [kanal] kanal menjadi stereo. */
    fun tambahPcmFloat(pcm: FloatArray, jumlahSampel: Int, kanal: Int) {
        val k = maxOf(1, kanal)
        val frame = jumlahSampel / k
        pastikan(frame * 2)
        var i = 0
        repeat(frame) {
            val l = pcm[i]
            val r = if (k >= 2) pcm[i + 1] else l
            buf[ukuran++] = l
            buf[ukuran++] = r
            i += k
        }
    }

    /** Tambah blok sampel stereo jadi sekaligus. */
    fun tambahBlok(sumber: FloatArray, jumlah: Int) {
        pastikan(jumlah)
        sumber.copyInto(buf, ukuran, 0, jumlah)
        ukuran += jumlah
    }

    fun hasil(): FloatArray = buf.copyOf(ukuran)
}

/** Judul terbaca dari nama berkas pemilih Android: buang jalur,
 *  buang akhiran format, ganti garis bawah/strip jadi spasi.
 *  Nama kosong menjadi "Lagu tanpa judul" supaya TalkBack selalu
 *  punya judul untuk dibaca. */
fun judulDariNamaBerkas(nama: String?): String {
    var t = nama?.trim().orEmpty()
    t = t.substringAfterLast('/').substringAfterLast('\\')
    // Nama dari URI kadang ter-encode persen.
    t = try {
        java.net.URLDecoder.decode(t, "UTF-8")
    } catch (_: Exception) { t }
    val titik = t.lastIndexOf('.')
    if (titik >= 0) t = t.substring(0, titik)
    t = t.replace('_', ' ').replace('-', ' ')
        .replace(Regex("\\s+"), " ").trim()
    return t.ifBlank { "Lagu tanpa judul" }
}

/** Tombol Mastering, Play, dan Export hanya aktif sesudah berkas
 *  benar-benar termuat dan judulnya terbaca. Sebelum unggah
 *  semuanya nonaktif, seperti aslinya. */
fun tombolMasteringAktif(trekTermuat: Boolean, judul: String?): Boolean =
    trekTermuat && !judul.isNullOrBlank()
