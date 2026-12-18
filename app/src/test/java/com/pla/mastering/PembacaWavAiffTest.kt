package com.pla.mastering

import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.PembacaWavAiff
import com.pla.mastering.dsp.PratinjauRealTime
import com.pla.mastering.dsp.PresetMastering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Bukti unggah berkas nyata WAV/AIFF berhasil dimuat.
 *
 *  Dekoder Android tidak mendukung AIFF dan sering menolak
 *  WAV 24-bit/float/extensible; pembaca sendiri harus memuat
 *  semuanya: judul jalur unggah, sampel bunyi, diputar blok
 *  demi blok sambil mengubah kontrol, lalu diekspor. */
class PembacaWavAiffTest {

    private fun berkasSementara(isi: ByteArray, akhiran: String): File {
        val f = File.createTempFile("uji-unggah", akhiran)
        f.writeBytes(isi)
        f.deleteOnExit()
        return f
    }

    private fun rms(s: FloatArray): Double {
        var j = 0.0
        for (v in s) j += v * v
        return sqrt(j / maxOf(1, s.size))
    }

    private fun chunkWav(id: String, isi: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(8 + isi.size + (isi.size and 1))
            .order(ByteOrder.LITTLE_ENDIAN)
        b.put(id.toByteArray(Charsets.US_ASCII))
        b.putInt(isi.size)
        b.put(isi)
        return b.array()
    }

    private fun fmtWav(format: Int, kanal: Int, sr: Int, bit: Int,
                       extensible: Boolean = false): ByteArray {
        val bytePerSampel = (bit + 7) / 8
        val ukuran = if (extensible) 40 else 16
        val b = ByteBuffer.allocate(ukuran).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort((if (extensible) 0xFFFE else format).toShort())
        b.putShort(kanal.toShort())
        b.putInt(sr)
        b.putInt(sr * kanal * bytePerSampel)
        b.putShort((kanal * bytePerSampel).toShort())
        b.putShort(bit.toShort())
        if (extensible) {
            b.putShort(22)               // cbSize
            b.putShort(bit.toShort())    // valid bits
            b.putInt(3)                  // channel mask L+R
            b.putShort(format.toShort()) // SubFormat GUID awal
            b.put(byteArrayOf(0, 0, 0, 0, 0x10, 0, -128, 0, 0, -86, 0, 0x38, -101, 0x71))
        }
        return b.array()
    }

    private fun wav(format: Int, kanal: Int, sr: Int, bit: Int,
                    data: ByteArray, extensible: Boolean = false,
                    chunkTambahan: Boolean = false,
                    dataDulu: Boolean = false): ByteArray {
        val fmt = chunkWav("fmt ", fmtWav(format, kanal, sr, bit, extensible))
        val dat = chunkWav("data", data)
        val list = if (chunkTambahan)
            chunkWav("LIST", "INFOINAMJudul Uji".toByteArray()) else ByteArray(0)
        val badan = if (dataDulu) dat + list + fmt else fmt + list + dat
        val kepala = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        kepala.put("RIFF".toByteArray()); kepala.putInt(4 + badan.size)
        kepala.put("WAVE".toByteArray())
        return kepala.array() + badan
    }

    private fun pcm16(kanal: Int, frame: Int, sr: Int): ByteArray {
        val b = ByteBuffer.allocate(frame * kanal * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frame) {
            val v = (0.5 * sin(2 * PI * 440.0 * i / sr) * 32767).toInt()
            repeat(kanal) { b.putShort(v.toShort()) }
        }
        return b.array()
    }

    private fun pcm24(kanal: Int, frame: Int, sr: Int): ByteArray {
        val out = ByteArrayOutputStream()
        for (i in 0 until frame) {
            val v = (0.5 * sin(2 * PI * 440.0 * i / sr) * 8388607).toInt()
            repeat(kanal) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun pcmFloat(kanal: Int, frame: Int, sr: Int): ByteArray {
        val b = ByteBuffer.allocate(frame * kanal * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frame) {
            val v = (0.5 * sin(2 * PI * 440.0 * i / sr)).toFloat()
            repeat(kanal) { b.putFloat(v) }
        }
        return b.array()
    }

    private fun putarDanEkspor(sampel: FloatArray, sr: Int, nama: String) {
        assertTrue("$nama bunyi ada", rms(sampel) > 0.1)
        val pratinjau = PratinjauRealTime(sr)
        pratinjau.aturRiwayat(sampel, 0)
        var params = PresetMastering.presetBawaan("Default")
        var posisi = 0
        var blokKe = 0
        var energi = 0.0
        while (posisi < sampel.size) {
            val n = minOf(4096, sampel.size - posisi)
            if (blokKe == 3) params.loudnessGainDb = 6f
            if (blokKe == 6) params = PresetMastering.presetBawaan("Warm")
            val hasil = pratinjau.prosesBlok(
                sampel.copyOfRange(posisi, posisi + n), params)
            assertEquals("$nama blok $blokKe", n, hasil.size)
            for (v in hasil) energi += v * v
            posisi += n; blokKe++
        }
        assertTrue("$nama hasil bunyi", energi > 0.0)
        val penuh = MasterEngine.proses(sampel, sr, params)
        assertEquals("$nama ekspor", sampel.size, penuh.size)
    }

    @Test
    fun wavSemuaVarianTermuatBerbunyi() {
        val kasus = listOf(
            Triple("WAV 16-bit stereo", wav(1, 2, 44100, 16,
                pcm16(2, 44100, 44100)), 44100),
            Triple("WAV 24-bit stereo", wav(1, 2, 48000, 24,
                pcm24(2, 48000, 48000)), 48000),
            Triple("WAV float 32 stereo", wav(3, 2, 44100, 32,
                pcmFloat(2, 44100, 44100)), 44100),
            Triple("WAV extensible 24-bit", wav(1, 2, 96000, 24,
                pcm24(2, 96000, 96000), extensible = true), 96000),
            Triple("WAV mono chunk tambahan", wav(1, 1, 22050, 16,
                pcm16(1, 22050, 22050), chunkTambahan = true), 22050),
            Triple("WAV data sebelum fmt", wav(1, 2, 44100, 16,
                pcm16(2, 44100, 44100), dataDulu = true), 44100)
        )
        for ((nama, isi, sr) in kasus) {
            val hasil = PembacaWavAiff.cobaBaca(berkasSementara(isi, ".wav"))
            assertNotNull("$nama termuat", hasil)
            assertEquals("$nama sample rate", sr, hasil!!.sampleRate)
            assertEquals("$nama sampel stereo", sr * 2, hasil.sampel.size)
            // Mono digandakan kiri=kanan.
            assertEquals("$nama kiri kanan", hasil.sampel[100],
                hasil.sampel[101], 0.0001f)
            putarDanEkspor(hasil.sampel, sr, nama)
        }
    }

    @Test
    fun wavBesarTigaMenitTermuat() {
        // Berkas besar nyata: 3 menit WAV 16-bit stereo ~31 MB,
        // ditulis potongan demi potongan seperti lagu sungguhan.
        val sr = 44100
        val frame = sr * 180
        val f = File.createTempFile("uji-besar", ".wav")
        f.deleteOnExit()
        f.outputStream().buffered().use { out ->
            val dataUkuran = frame * 2 * 2
            val kepala = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            kepala.put("RIFF".toByteArray()); kepala.putInt(4 + 24 + 8 + dataUkuran)
            kepala.put("WAVE".toByteArray())
            out.write(kepala.array())
            out.write(chunkWav("fmt ", fmtWav(1, 2, sr, 16)))
            val datKepala = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            datKepala.put("data".toByteArray()); datKepala.putInt(dataUkuran)
            out.write(datKepala.array())
            var sisa = frame
            var posisi = 0
            while (sisa > 0) {
                val ambil = minOf(sisa, sr)
                val b = ByteBuffer.allocate(ambil * 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until ambil) {
                    val v = (0.5 * sin(2 * PI * 440.0 * (posisi + i) / sr)
                        * 32767).toInt().toShort()
                    b.putShort(v); b.putShort(v)
                }
                out.write(b.array())
                posisi += ambil; sisa -= ambil
            }
        }
        assertTrue("berkas besar", f.length() > 30_000_000)
        val hasil = PembacaWavAiff.cobaBaca(f)
        assertNotNull(hasil)
        assertEquals(frame * 2, hasil!!.sampel.size)
        putarDanEkspor(hasil.sampel, sr, "WAV 3 menit")
    }

    private fun extended80(nilai: Double): ByteArray {
        // Sample rate umum ditulis persis seperti berkas AIFF nyata.
        val tabel = mapOf(
            22050.0 to byteArrayOf(0x40, 0x0D, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0),
            44100.0 to byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0),
            48000.0 to byteArrayOf(0x40, 0x0E, 0xBB.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0)
        )
        return tabel.getValue(nilai)
    }

    private fun aiff(kanal: Int, sr: Double, bit: Int, data: ByteArray,
                     kompresi: String? = null): ByteArray {
        val frame = data.size / (kanal * ((bit + 7) / 8))
        val comm = ByteBuffer.allocate(if (kompresi == null) 18 else 22)
            .order(ByteOrder.BIG_ENDIAN)
        comm.putShort(kanal.toShort()); comm.putInt(frame)
        comm.putShort(bit.toShort()); comm.put(extended80(sr))
        if (kompresi != null) comm.put(kompresi.toByteArray(Charsets.US_ASCII))
        fun chunk(id: String, isi: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(8 + isi.size + (isi.size and 1))
                .order(ByteOrder.BIG_ENDIAN)
            b.put(id.toByteArray(Charsets.US_ASCII)); b.putInt(isi.size); b.put(isi)
            return b.array()
        }
        val ssndIsi = ByteBuffer.allocate(8 + data.size)
            .order(ByteOrder.BIG_ENDIAN)
        ssndIsi.putInt(0); ssndIsi.putInt(0); ssndIsi.put(data)
        val badan = chunk("COMM", comm.array()) + chunk("SSND", ssndIsi.array())
        val kepala = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        kepala.put("FORM".toByteArray()); kepala.putInt(4 + badan.size)
        kepala.put((if (kompresi == null) "AIFF" else "AIFC").toByteArray())
        return kepala.array() + badan
    }

    @Test
    fun aiffDanAifcTermuatBerbunyi() {
        // AIFF 16-bit big-endian stereo 44,1 kHz.
        val dataBe = ByteBuffer.allocate(44100 * 2 * 2)
            .order(ByteOrder.BIG_ENDIAN)
        for (i in 0 until 44100) {
            val v = (0.5 * sin(2 * PI * 440.0 * i / 44100) * 32767)
                .toInt().toShort()
            dataBe.putShort(v); dataBe.putShort(v)
        }
        val hasil = PembacaWavAiff.cobaBaca(
            berkasSementara(aiff(2, 44100.0, 16, dataBe.array()), ".aiff"))
        assertNotNull("AIFF termuat", hasil)
        assertEquals(44100, hasil!!.sampleRate)
        assertEquals(44100 * 2, hasil.sampel.size)
        putarDanEkspor(hasil.sampel, 44100, "AIFF")

        // AIFC sowt (little-endian) mono 48 kHz.
        val hasil2 = PembacaWavAiff.cobaBaca(berkasSementara(
            aiff(1, 48000.0, 16, pcm16(1, 48000, 48000), "sowt"), ".aifc"))
        assertNotNull("AIFC sowt termuat", hasil2)
        assertEquals(48000, hasil2!!.sampleRate)
        assertEquals(48000 * 2, hasil2.sampel.size)
        putarDanEkspor(hasil2.sampel, 48000, "AIFC sowt")
    }

    @Test
    fun bukanWavAiffDikembalikanNullDanRusakJelasSebabnya() {
        // MP3 dan berkas lain: null, lanjut ke dekoder Android.
        val mp3 = berkasSementara(
            byteArrayOf(0x49, 0x44, 0x33, 3, 0, 0, 0, 0, 0, 0, 0, 0), ".mp3")
        assertNull(PembacaWavAiff.cobaBaca(mp3))
        // WAV rusak: sebab jelas berbahasa Indonesia, bukan diam.
        val rusak = berkasSementara(
            "RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray(), ".wav")
        try {
            PembacaWavAiff.cobaBaca(rusak)
            fail("WAV rusak harus melempar sebab")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("WAV"))
        }
    }
}
