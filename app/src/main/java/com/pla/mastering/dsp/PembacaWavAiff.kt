package com.pla.mastering.dsp

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.pow

/** Hasil baca berkas mentah: sampel stereo float + sample rate. */
class AudioMentah(val sampel: FloatArray, val sampleRate: Int)

/** Pembaca WAV dan AIFF buatan sendiri, tanpa dekoder Android.
 *
 *  Sebabnya: MediaExtractor Android tidak mendukung AIFF sama
 *  sekali, dan WAV 24-bit/float/extensible sering ditolak di
 *  sebagian HP — unggah berkas seperti itu gagal diam-diam.
 *  Pembaca ini menangani sendiri:
 *  - WAV RIFF/RIFX/RF64: PCM 8/16/24/32-bit, float 32/64,
 *    a-law, mu-law, WAVE_FORMAT_EXTENSIBLE, chunk tambahan
 *    (LIST/fact/ds64) di mana pun, data sebelum fmt.
 *  - AIFF/AIFC: PCM 8/16/24/32-bit big-endian, sowt
 *    little-endian, fl32/fl64, alaw/ulaw.
 *  Sampel dibaca potongan demi potongan dari berkas (tidak
 *  memuat seluruh berkas ke memori) menjadi stereo float;
 *  mono digandakan, kanal lebih dari 2 diambil dua pertama. */
object PembacaWavAiff {

    private const val MAKS_FRAME = 60_000_000L

    /** Kembalikan null bila berkas bukan WAV/AIFF (caller lanjut
     *  ke dekoder Android). Lempar IllegalArgumentException
     *  berbahasa Indonesia bila WAV/AIFF tapi rusak/tidak
     *  didukung, supaya sebabnya jelas terbaca. */
    fun cobaBaca(berkas: File): AudioMentah? {
        if (!berkas.isFile || berkas.length() < 12) return null
        RandomAccessFile(berkas, "r").use { raf ->
            val kepala = ByteArray(12)
            raf.readFully(kepala)
            val magic = String(kepala, 0, 4, Charsets.US_ASCII)
            val bentuk = String(kepala, 8, 4, Charsets.US_ASCII)
            return when {
                (magic == "RIFF" || magic == "RIFX" || magic == "RF64") &&
                    bentuk == "WAVE" -> bacaWav(raf, bigEndian = magic == "RIFX")
                magic == "FORM" && (bentuk == "AIFF" || bentuk == "AIFC") ->
                    bacaAiff(raf, aifc = bentuk == "AIFC")
                else -> null
            }
        }
    }

    // ---------- WAV ----------
    private fun bacaWav(raf: RandomAccessFile, bigEndian: Boolean): AudioMentah {
        var format = -1
        var kanal = 0
        var sampleRate = 0
        var bit = 0
        var dataOffset = -1L
        var dataUkuran = -1L
        var ds64DataUkuran = -1L
        raf.seek(12)
        while (raf.filePointer + 8 <= raf.length()) {
            val id = bacaId(raf)
            val ukuran = bacaU32(raf, bigEndian)
            val awal = raf.filePointer
            when (id) {
                "fmt " -> {
                    val isi = ByteArray(minOf(ukuran, 40L).toInt())
                    raf.readFully(isi)
                    format = u16(isi, 0, bigEndian)
                    kanal = u16(isi, 2, bigEndian)
                    sampleRate = u32(isi, 4, bigEndian).toInt()
                    bit = u16(isi, 14, bigEndian)
                    // WAVE_FORMAT_EXTENSIBLE: format asli ada di
                    // dua byte pertama SubFormat GUID (offset 24).
                    if (format == 0xFFFE && isi.size >= 26)
                        format = u16(isi, 24, bigEndian)
                }
                "ds64" -> {
                    val isi = ByteArray(minOf(ukuran, 28L).toInt())
                    raf.readFully(isi)
                    if (isi.size >= 28) ds64DataUkuran = u64(isi, 8, bigEndian)
                }
                "data" -> {
                    dataOffset = awal
                    dataUkuran = if (ukuran == 0xFFFF_FFFFL &&
                        ds64DataUkuran > 0) ds64DataUkuran else ukuran
                }
            }
            if (dataOffset >= 0 && format >= 0) break
            // Chunk ganjil diakhiri satu byte pengisi.
            raf.seek(awal + ukuran + (ukuran and 1L))
        }
        require(format >= 0) { "Berkas WAV rusak: bagian fmt tidak ditemukan" }
        require(dataOffset >= 0) { "Berkas WAV rusak: data suara tidak ditemukan" }
        require(kanal in 1..8) { "Berkas WAV: jumlah kanal $kanal tidak wajar" }
        require(sampleRate in 4000..384000) {
            "Berkas WAV: sample rate $sampleRate tidak wajar"
        }
        val bytePerSampel = when (format) {
            1 -> when (bit) { 8 -> 1; 16 -> 2; 24 -> 3; 32 -> 4
                else -> throw IllegalArgumentException(
                    "Berkas WAV PCM $bit-bit tidak didukung") }
            3 -> when (bit) { 32 -> 4; 64 -> 8
                else -> throw IllegalArgumentException(
                    "Berkas WAV float $bit-bit tidak didukung") }
            6, 7 -> 1
            else -> throw IllegalArgumentException(
                "Berkas WAV format kode $format tidak didukung Android maupun aplikasi ini; " +
                "ubah dulu ke WAV PCM, MP3, atau FLAC")
        }
        val tersedia = raf.length() - dataOffset
        val ukuranData = minOf(dataUkuran, tersedia)
        return ubahKeStereo(raf, dataOffset, ukuranData, kanal,
            bytePerSampel, sampleRate) { buf, posisi ->
            when (format) {
                1 -> when (bit) {
                    8 -> (buf[posisi].toInt() and 0xFF) / 127.5f - 1f
                    16 -> i16(buf, posisi, bigEndian) / 32768f
                    24 -> i24(buf, posisi, bigEndian) / 8388608f
                    else -> i32(buf, posisi, bigEndian) / 2147483648f
                }
                3 -> if (bit == 32)
                    java.lang.Float.intBitsToFloat(i32(buf, posisi, bigEndian))
                else java.lang.Double.longBitsToDouble(
                    i64(buf, posisi, bigEndian)).toFloat()
                6 -> alawKeFloat(buf[posisi])
                else -> mulawKeFloat(buf[posisi])
            }
        }
    }

    // ---------- AIFF ----------
    private fun bacaAiff(raf: RandomAccessFile, aifc: Boolean): AudioMentah {
        var kanal = 0
        var frame = -1L
        var bit = 0
        var sampleRate = 0
        var kompresi = "NONE"
        var dataOffset = -1L
        var dataUkuran = -1L
        raf.seek(12)
        while (raf.filePointer + 8 <= raf.length()) {
            val id = bacaId(raf)
            val ukuran = bacaU32(raf, bigEndian = true)
            val awal = raf.filePointer
            when (id) {
                "COMM" -> {
                    val isi = ByteArray(minOf(ukuran, 22L).toInt())
                    raf.readFully(isi)
                    kanal = i16(isi, 0, true)
                    frame = u32(isi, 2, true)
                    bit = i16(isi, 6, true)
                    sampleRate = extended80(isi, 8).toInt()
                    if (aifc && isi.size >= 22)
                        kompresi = String(isi, 18, 4, Charsets.US_ASCII)
                }
                "SSND" -> {
                    val isi = ByteArray(8)
                    raf.readFully(isi)
                    val geser = u32(isi, 0, true)
                    dataOffset = awal + 8 + geser
                    dataUkuran = ukuran - 8 - geser
                }
            }
            if (dataOffset >= 0 && kanal > 0) break
            raf.seek(awal + ukuran + (ukuran and 1L))
        }
        require(kanal in 1..8) { "Berkas AIFF rusak: kanal $kanal tidak wajar" }
        require(dataOffset >= 0) { "Berkas AIFF rusak: data suara tidak ditemukan" }
        require(sampleRate in 4000..384000) {
            "Berkas AIFF: sample rate $sampleRate tidak wajar"
        }
        val littleEndian = kompresi == "sowt"
        val bytePerSampel = when (kompresi) {
            "NONE", "sowt", "in24", "in32" -> when (bit) {
                8 -> 1; 16 -> 2; 24 -> 3; 32 -> 4
                else -> throw IllegalArgumentException(
                    "Berkas AIFF $bit-bit tidak didukung")
            }
            "fl32" -> 4
            "fl64" -> 8
            "alaw", "ulaw" -> 1
            else -> throw IllegalArgumentException(
                "Berkas AIFF kompresi $kompresi tidak didukung; " +
                "ubah dulu ke WAV PCM, MP3, atau FLAC")
        }
        var ukuranData = minOf(dataUkuran, raf.length() - dataOffset)
        if (frame > 0) ukuranData = minOf(ukuranData,
            frame * kanal * bytePerSampel)
        return ubahKeStereo(raf, dataOffset, ukuranData, kanal,
            bytePerSampel, sampleRate) { buf, posisi ->
            when (kompresi) {
                "fl32" -> java.lang.Float.intBitsToFloat(
                    i32(buf, posisi, true))
                "fl64" -> java.lang.Double.longBitsToDouble(
                    i64(buf, posisi, true)).toFloat()
                "alaw" -> alawKeFloat(buf[posisi])
                "ulaw" -> mulawKeFloat(buf[posisi])
                else -> when (bit) {
                    // AIFF 8-bit bertanda, beda dengan WAV.
                    8 -> buf[posisi] / 128f
                    16 -> i16(buf, posisi, !littleEndian) / 32768f
                    24 -> i24(buf, posisi, !littleEndian) / 8388608f
                    else -> i32(buf, posisi, !littleEndian) / 2147483648f
                }
            }
        }
    }

    // ---------- bersama ----------
    private fun ubahKeStereo(
        raf: RandomAccessFile, offset: Long, ukuranData: Long,
        kanal: Int, bytePerSampel: Int, sampleRate: Int,
        nilai: (ByteArray, Int) -> Float
    ): AudioMentah {
        val frameUkuran = kanal * bytePerSampel
        val jumlahFrame = ukuranData / frameUkuran
        require(jumlahFrame > 0) { "Berkas audio kosong atau rusak" }
        require(jumlahFrame <= MAKS_FRAME) {
            "Berkas terlalu panjang untuk dimuat ke memori; " +
            "potong dulu lagunya, maksimal sekitar " +
            "${MAKS_FRAME / sampleRate / 60} menit pada sample rate ini"
        }
        val penampung = PenampungSampel(
            minOf(jumlahFrame * 2, 1L shl 22).toInt())
        raf.seek(offset)
        val blokFrame = 65536
        val buf = ByteArray(blokFrame * frameUkuran)
        val keluar = FloatArray(blokFrame * 2)
        var sisa = jumlahFrame
        while (sisa > 0) {
            val ambil = minOf(sisa, blokFrame.toLong()).toInt()
            raf.readFully(buf, 0, ambil * frameUkuran)
            var p = 0
            for (f in 0 until ambil) {
                val kiri = nilai(buf, p)
                val kanan = if (kanal >= 2) nilai(buf, p + bytePerSampel)
                    else kiri
                keluar[f * 2] = kiri
                keluar[f * 2 + 1] = kanan
                p += frameUkuran
            }
            penampung.tambahBlok(keluar, ambil * 2)
            sisa -= ambil
        }
        return AudioMentah(penampung.hasil(), sampleRate)
    }

    private fun bacaId(raf: RandomAccessFile): String {
        val b = ByteArray(4); raf.readFully(b)
        return String(b, Charsets.US_ASCII)
    }

    private fun bacaU32(raf: RandomAccessFile, bigEndian: Boolean): Long {
        val b = ByteArray(4); raf.readFully(b)
        return u32(b, 0, bigEndian)
    }

    private fun u16(b: ByteArray, o: Int, be: Boolean): Int =
        if (be) ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        else (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun i16(b: ByteArray, o: Int, be: Boolean): Int =
        u16(b, o, be).toShort().toInt()

    private fun i24(b: ByteArray, o: Int, be: Boolean): Int {
        val v = if (be)
            ((b[o].toInt() and 0xFF) shl 16) or
                ((b[o + 1].toInt() and 0xFF) shl 8) or
                (b[o + 2].toInt() and 0xFF)
        else (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16)
        return if (v and 0x800000 != 0) v - 0x1000000 else v
    }

    private fun u32(b: ByteArray, o: Int, be: Boolean): Long =
        if (be) ((b[o].toLong() and 0xFF) shl 24) or
            ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or
            (b[o + 3].toLong() and 0xFF)
        else (b[o].toLong() and 0xFF) or
            ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or
            ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun i32(b: ByteArray, o: Int, be: Boolean): Int =
        u32(b, o, be).toInt()

    private fun i64(b: ByteArray, o: Int, be: Boolean): Long {
        var v = 0L
        if (be) for (i in 0..7) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        else for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }

    private fun u64(b: ByteArray, o: Int, be: Boolean): Long = i64(b, o, be)

    /** Angka 80-bit extended IEEE 754 (sample rate AIFF). */
    private fun extended80(b: ByteArray, o: Int): Double {
        val tanda = if (b[o].toInt() and 0x80 != 0) -1.0 else 1.0
        val eksponen = ((b[o].toInt() and 0x7F) shl 8) or
            (b[o + 1].toInt() and 0xFF)
        var mantissa = 0.0
        for (i in 0..7) {
            mantissa = mantissa * 256.0 + (b[o + 2 + i].toInt() and 0xFF)
        }
        if (eksponen == 0 && mantissa == 0.0) return 0.0
        return tanda * mantissa / 2.0.pow(63.0) *
            2.0.pow((eksponen - 16383).toDouble())
    }

    private fun alawKeFloat(byte: Byte): Float {
        var a = byte.toInt() xor 0x55
        val tanda = if (a and 0x80 != 0) 1 else -1
        a = a and 0x7F
        val nilai = if (a < 16) (a shl 4) + 8
            else ((a and 0x0F) shl 4) + 0x108 shl ((a shr 4) - 1)
        return tanda * nilai / 32768f
    }

    private fun mulawKeFloat(byte: Byte): Float {
        val u = byte.toInt().inv() and 0xFF
        val tanda = if (u and 0x80 != 0) -1 else 1
        val nilai = (((u and 0x0F) shl 3) + 0x84) shl ((u shr 4) and 7)
        return tanda * (nilai - 0x84) / 32768f
    }
}
