package com.pla.mastering.audio

import net.sourceforge.lame.mp3.Lame
import net.sourceforge.lame.mp3.MPEGMode
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/** Encoder FLAC sungguhan (subframe verbatim sesuai spesifikasi FLAC:
 *  lossless persis, CRC-8 header dan CRC-16 frame benar). Berkas bisa
 *  dibuka pemutar FLAC mana pun; ukurannya memang tidak menyusut
 *  seperti FLAC terkompresi, tetapi isinya FLAC asli, bukan WAV
 *  diganti nama. */
object PenulisFlac {
    private const val UKURAN_BLOK = 4096

    fun tulis(out: OutputStream, sampel: FloatArray, sr: Int, bitDepth: Int) {
        require(bitDepth == 16 || bitDepth == 24) { "FLAC hanya 16 atau 24-bit" }
        val totalFrame = sampel.size / 2
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        // Blok metadata STREAMINFO (34 byte), blok terakhir.
        val info = ByteArrayOutputStream()
        val blokTerakhir = if (totalFrame == 0) 0 else ((totalFrame - 1) % UKURAN_BLOK) + 1
        val minBlok = if (totalFrame <= UKURAN_BLOK) maxOf(16, totalFrame)
            else minOf(UKURAN_BLOK, blokTerakhir).coerceAtLeast(16)
        tulisU16(info, minBlok)
        tulisU16(info, UKURAN_BLOK)
        tulisU24(info, 0) // ukuran frame minimum tidak diketahui
        tulisU24(info, 0) // ukuran frame maksimum tidak diketahui
        // 20 bit sample rate, 3 bit kanal-1, 5 bit bps-1, 36 bit total sampel
        val bit = PenulisBit()
        bit.tulis(sr.toLong(), 20)
        bit.tulis(1, 3)               // 2 kanal
        bit.tulis((bitDepth - 1).toLong(), 5)
        bit.tulis(totalFrame.toLong(), 36)
        info.write(bit.selesai())
        info.write(ByteArray(16))     // MD5 tidak dihitung (nol = tidak diketahui)
        val infoByte = info.toByteArray()
        out.write(0x80)               // blok metadata terakhir, tipe 0 STREAMINFO
        out.write((infoByte.size shr 16) and 0xFF)
        out.write((infoByte.size shr 8) and 0xFF)
        out.write(infoByte.size and 0xFF)
        out.write(infoByte)

        var posisi = 0
        var nomorFrame = 0
        while (posisi < totalFrame) {
            val jumlah = minOf(UKURAN_BLOK, totalFrame - posisi)
            out.write(buatFrame(sampel, posisi, jumlah, bitDepth, nomorFrame))
            posisi += jumlah
            nomorFrame++
        }
        out.flush()
    }

    private fun buatFrame(sampel: FloatArray, awal: Int, jumlah: Int,
                          bitDepth: Int, nomorFrame: Int): ByteArray {
        val frame = ByteArrayOutputStream()
        // Kepala frame: sync 14 bit, reserved, strategi blocking tetap (0)
        frame.write(0xFF); frame.write(0xF8)
        // kode ukuran blok 0111 (16-bit menyusul), kode sample rate 0000
        // (dari STREAMINFO)
        frame.write(0x70)
        // penugasan kanal 0001 (stereo mandiri), ukuran sampel, reserved
        val kodeBps = if (bitDepth == 16) 0b100 else 0b110
        frame.write((1 shl 4) or (kodeBps shl 1))
        frame.write(kodeUtf8Flac(nomorFrame))
        tulisU16(frame, jumlah - 1)
        val kepala = frame.toByteArray()
        frame.write(crc8(kepala))
        // Dua subframe verbatim (kiri lalu kanan)
        val skala = if (bitDepth == 16) 32767f else 8388607f
        val bytePer = bitDepth / 8
        for (kanal in 0..1) {
            frame.write(0x02) // padding 0, tipe 000001 verbatim, wasted-bits 0
            for (i in 0 until jumlah) {
                val v = (sampel[(awal + i) * 2 + kanal].coerceIn(-1f, 1f) * skala)
                    .roundToInt()
                for (b in bytePer - 1 downTo 0) frame.write((v shr (b * 8)) and 0xFF)
            }
        }
        val isi = frame.toByteArray()
        val crc = crc16(isi)
        frame.write((crc shr 8) and 0xFF)
        frame.write(crc and 0xFF)
        return frame.toByteArray()
    }

    /** Nomor frame dikodekan gaya UTF-8 FLAC (sampai 36 bit). */
    fun kodeUtf8Flac(nilai: Int): ByteArray {
        val v = nilai.toLong()
        return when {
            v < 0x80 -> byteArrayOf(v.toByte())
            v < 0x800 -> byteArrayOf(
                (0xC0 or (v shr 6)).toByte(), (0x80 or (v and 0x3F)).toByte())
            v < 0x10000 -> byteArrayOf(
                (0xE0 or (v shr 12)).toByte(), (0x80 or ((v shr 6) and 0x3F)).toByte(),
                (0x80 or (v and 0x3F)).toByte())
            v < 0x200000 -> byteArrayOf(
                (0xF0 or (v shr 18)).toByte(), (0x80 or ((v shr 12) and 0x3F)).toByte(),
                (0x80 or ((v shr 6) and 0x3F)).toByte(), (0x80 or (v and 0x3F)).toByte())
            else -> byteArrayOf(
                (0xF8 or (v shr 24)).toByte(), (0x80 or ((v shr 18) and 0x3F)).toByte(),
                (0x80 or ((v shr 12) and 0x3F)).toByte(),
                (0x80 or ((v shr 6) and 0x3F)).toByte(), (0x80 or (v and 0x3F)).toByte())
        }
    }

    fun crc8(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) { crc = if (crc and 0x80 != 0) (crc shl 1) xor 0x07 else crc shl 1 }
            crc = crc and 0xFF
        }
        return crc
    }

    fun crc16(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x8005 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }

    private fun tulisU16(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }
    private fun tulisU24(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 16) and 0xFF); out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }

    private class PenulisBit {
        private val out = ByteArrayOutputStream()
        private var sisa = 0L
        private var jumlahBit = 0
        fun tulis(nilai: Long, bit: Int) {
            sisa = (sisa shl bit) or (nilai and ((1L shl bit) - 1))
            jumlahBit += bit
            while (jumlahBit >= 8) {
                jumlahBit -= 8
                out.write(((sisa shr jumlahBit) and 0xFF).toInt())
            }
            sisa = if (jumlahBit == 0) 0 else sisa and ((1L shl jumlahBit) - 1)
        }
        fun selesai(): ByteArray {
            if (jumlahBit > 0) out.write(((sisa shl (8 - jumlahBit)) and 0xFF).toInt())
            return out.toByteArray()
        }
    }
}

/** Encoder MP3 sungguhan memakai inti LAME port Java murni
 *  (jump3r/java-lame, LGPL) langsung, tanpa pembungkus javax.sound
 *  yang tidak ada di Android. Bitrate tetap (CBR) sesuai pilihan,
 *  320 kbps untuk unduhan Suno. */
object PenulisMp3 {
    fun tulis(out: OutputStream, sampel: FloatArray, sr: Int, kbps: Int = 320,
              judul: String? = null, artis: String? = null,
              sampul: ByteArray? = null, mimeSampul: String = "image/jpeg") {
        if (!judul.isNullOrBlank() || !artis.isNullOrBlank() || sampul != null) {
            out.write(buatId3(judul, artis, sampul, mimeSampul))
        }
        val lame = Lame()
        try {
            val flags = lame.flags
            flags.setInNumChannels(2)
            flags.setInSampleRate(sr)
            // MPEG-1 Layer III 320 kbps hanya untuk 32/44,1/48 kHz;
            // di luar itu LAME me-resample ke rate keluaran terdekat.
            when {
                sr < 32000 -> flags.setOutSampleRate(44100)
                sr > 48000 -> flags.setOutSampleRate(48000)
            }
            flags.setMode(MPEGMode.STEREO)
            flags.setBitRate(kbps)
            flags.setQuality(Lame.QUALITY_HIGH)
            lame.id3.init(flags)
            flags.setWriteId3tagAutomatic(false)
            flags.setFindReplayGain(true)
            val rc = lame.initParams()
            require(rc >= 0) { "Encoder MP3 menolak setelan sample rate $sr Hz" }
            val total = sampel.size / 2
            val potong = 4096
            val kiri = FloatArray(potong)
            val kanan = FloatArray(potong)
            val keluar = ByteArray(32768)
            var posisi = 0
            while (posisi < total) {
                val jumlah = minOf(potong, total - posisi)
                for (i in 0 until jumlah) {
                    // Skala yang sama persis dengan jalur PCM 16-bit
                    // pembungkus resmi java-lame: nilai int16 digeser 16 bit.
                    kiri[i] = ((sampel[(posisi + i) * 2].coerceIn(-1f, 1f) * 32767f)
                        .roundToInt() shl 16).toFloat()
                    kanan[i] = ((sampel[(posisi + i) * 2 + 1].coerceIn(-1f, 1f) * 32767f)
                        .roundToInt() shl 16).toFloat()
                }
                val tertulis = lame.encodeBuffer(kiri, kanan, jumlah, keluar)
                require(tertulis >= 0) { "Encoder MP3 gagal di tengah jalan" }
                if (tertulis > 0) out.write(keluar, 0, tertulis)
                posisi += jumlah
            }
            val sisa = lame.encodeFlush(keluar)
            if (sisa > 0) out.write(keluar, 0, sisa)
        } finally {
            try { lame.close() } catch (_: Exception) {}
        }
        out.flush()
    }

    /** Tag ID3v2.3: judul, artis, dan sampul (APIC) bila ada. */
    fun buatId3(judul: String?, artis: String?, sampul: ByteArray?,
                mimeSampul: String): ByteArray {
        val frame = ByteArrayOutputStream()
        fun frameTeks(id: String, teks: String) {
            val isi = ByteArrayOutputStream()
            isi.write(3) // UTF-8
            isi.write(teks.toByteArray(Charsets.UTF_8))
            tulisFrame(frame, id, isi.toByteArray())
        }
        if (!judul.isNullOrBlank()) frameTeks("TIT2", judul)
        if (!artis.isNullOrBlank()) frameTeks("TPE1", artis)
        if (sampul != null && sampul.isNotEmpty()) {
            val isi = ByteArrayOutputStream()
            isi.write(3)
            isi.write(mimeSampul.toByteArray(Charsets.US_ASCII)); isi.write(0)
            isi.write(3) // sampul depan
            isi.write(0) // keterangan kosong
            isi.write(sampul)
            tulisFrame(frame, "APIC", isi.toByteArray())
        }
        val isiFrame = frame.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray(Charsets.US_ASCII))
        out.write(3); out.write(0); out.write(0)
        // Ukuran synchsafe 7 bit per byte
        out.write((isiFrame.size shr 21) and 0x7F)
        out.write((isiFrame.size shr 14) and 0x7F)
        out.write((isiFrame.size shr 7) and 0x7F)
        out.write(isiFrame.size and 0x7F)
        out.write(isiFrame)
        return out.toByteArray()
    }

    private fun tulisFrame(out: ByteArrayOutputStream, id: String, isi: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        out.write((isi.size shr 24) and 0xFF); out.write((isi.size shr 16) and 0xFF)
        out.write((isi.size shr 8) and 0xFF); out.write(isi.size and 0xFF)
        out.write(0); out.write(0)
        out.write(isi)
    }
}

/** Resample linear stereo untuk encoder yang hanya menerima rate
 *  tertentu (AAC/M4A). */
fun resampleStereo(sampel: FloatArray, srAsal: Int, srTujuan: Int): FloatArray {
    if (srAsal == srTujuan) return sampel
    val frameAsal = sampel.size / 2
    val frameTujuan = (frameAsal.toLong() * srTujuan / srAsal).toInt()
    val out = FloatArray(frameTujuan * 2)
    for (i in 0 until frameTujuan) {
        val posisi = i.toDouble() * srAsal / srTujuan
        val a = posisi.toInt().coerceIn(0, frameAsal - 1)
        val b = minOf(a + 1, frameAsal - 1)
        val f = (posisi - a).toFloat()
        for (ch in 0..1) {
            out[i * 2 + ch] = sampel[a * 2 + ch] * (1f - f) + sampel[b * 2 + ch] * f
        }
    }
    return out
}
