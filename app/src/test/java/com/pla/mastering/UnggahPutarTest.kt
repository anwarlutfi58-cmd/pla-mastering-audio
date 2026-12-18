package com.pla.mastering

import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PenampungSampel
import com.pla.mastering.dsp.PratinjauRealTime
import com.pla.mastering.dsp.PresetMastering
import com.pla.mastering.dsp.judulDariNamaBerkas
import com.pla.mastering.dsp.tombolMasteringAktif
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Bukti jalur unggah -> putar tidak terhenti.
 *
 *  Sebab crash lama: dekode memakai ArrayList<Float> sehingga
 *  lagu biasa menjadi puluhan juta objek dan memori habis.
 *  Uji ini menjalankan penampung baru dengan potongan PCM seperti
 *  keluaran dekoder format nyata (MP3/WAV/FLAC/M4A/OGG: sample
 *  rate dan jumlah kanal berbeda-beda), lalu memutar hasilnya
 *  blok demi blok lewat pratinjau real time sambil mengubah
 *  kontrol dan mengganti preset — tanpa crash, bunyi keluar. */
class UnggahPutarTest {

    private fun pcm16(sr: Int, kanal: Int, detik: Double): ShortArray {
        val frame = (sr * detik).toInt()
        val out = ShortArray(frame * kanal)
        for (i in 0 until frame) {
            val v = (0.5 * sin(2 * PI * 440.0 * i / sr) * 32767)
                .toInt().toShort()
            for (k in 0 until kanal) out[i * kanal + k] = v
        }
        return out
    }

    private fun dekodePotongan(sr: Int, kanal: Int, detik: Double,
                               potongSampel: Int): FloatArray {
        val pcm = pcm16(sr, kanal, detik)
        val penampung = PenampungSampel()
        var i = 0
        while (i < pcm.size) {
            val n = minOf(potongSampel, pcm.size - i)
            penampung.tambahPcm16(pcm.copyOfRange(i, i + n), n, kanal)
            i += n
        }
        return penampung.hasil()
    }

    private fun rms(s: FloatArray): Double {
        var jumlah = 0.0
        for (v in s) jumlah += v * v
        return sqrt(jumlah / maxOf(1, s.size))
    }

    @Test
    fun formatNyataTerdekodeDanBerbunyiTanpaTerhenti() {
        // MP3 44,1k stereo, WAV 48k stereo, FLAC 96k stereo,
        // M4A 44,1k mono, OGG 48k stereo, WAV 22,05k mono.
        val format = listOf(
            Triple(44100, 2, "MP3"), Triple(48000, 2, "WAV"),
            Triple(96000, 2, "FLAC"), Triple(44100, 1, "M4A"),
            Triple(48000, 2, "OGG"), Triple(22050, 1, "WAV mono"))
        for ((sr, kanal, nama) in format) {
            val sampel = dekodePotongan(sr, kanal, 2.0, 4096)
            assertEquals("$nama jumlah sampel", sr * 2 * 2, sampel.size)
            assertTrue("$nama bunyi ada", rms(sampel) > 0.1)

            // Putar blok demi blok, ubah kontrol + ganti preset
            // di tengah aliran seperti Bos menekan Play lalu
            // menggeser alat.
            val pratinjau = PratinjauRealTime(sr)
            pratinjau.aturRiwayat(sampel, 0)
            var params: MasterParams =
                PresetMastering.presetBawaan("Default")
            var totalKeluar = 0
            var energi = 0.0
            var posisi = 0
            var blokKe = 0
            while (posisi < sampel.size) {
                val n = minOf(2048 * 2, sampel.size - posisi)
                val blok = sampel.copyOfRange(posisi, posisi + n)
                if (blokKe == 5) params.limiterCeilingDb = -3f
                if (blokKe == 10)
                    params = PresetMastering.presetBawaan("Loud")
                val hasil = pratinjau.prosesBlok(blok, params)
                assertEquals("$nama blok $blokKe ukuran",
                    blok.size, hasil.size)
                for (v in hasil) energi += v * v
                totalKeluar += hasil.size
                posisi += n
                blokKe++
            }
            assertEquals("$nama total keluar", sampel.size, totalKeluar)
            assertTrue("$nama bunyi hasil ada", energi > 0.0)

            // Ekspor: proses seluruh trek tidak crash.
            val hasilPenuh = MasterEngine.proses(sampel, sr, params)
            assertEquals("$nama ekspor ukuran", sampel.size,
                hasilPenuh.size)
            val loud = MasterEngine.ukurLoudness(hasilPenuh, sr)
            assertTrue("$nama loudness wajar",
                loud.integratedLufs > -60f)
        }
    }

    @Test
    fun laguPanjangTidakMeledakkanMemoriPenampung() {
        // 4 menit stereo 44,1 kHz: jalur lama membuat ~21 juta
        // objek Float. Penampung baru: satu FloatArray.
        val sampel = dekodePotongan(44100, 2, 240.0, 8192)
        assertEquals(44100 * 240 * 2, sampel.size)
        assertTrue(rms(sampel) > 0.1)
    }

    @Test
    fun judulTerbacaDariNamaBerkas() {
        assertEquals("Lagu Bos Mastered",
            judulDariNamaBerkas("Lagu_Bos-Mastered.mp3"))
        assertEquals("rekaman 01",
            judulDariNamaBerkas("/storage/emulated/0/Music/rekaman 01.wav"))
        assertEquals("Judul Lagu",
            judulDariNamaBerkas("Judul%20Lagu.flac"))
        assertEquals("Lagu tanpa judul", judulDariNamaBerkas(null))
        assertEquals("Lagu tanpa judul", judulDariNamaBerkas(""))
        assertEquals("Lagu tanpa judul", judulDariNamaBerkas(".mp3"))
    }

    @Test
    fun tombolNonaktifSebelumUnggahAktifSesudahJudulTerbaca() {
        // Sebelum unggah: Mastering/Play/Export nonaktif.
        assertTrue(!tombolMasteringAktif(false, null))
        assertTrue(!tombolMasteringAktif(false, "Lagu Bos"))
        // Berkas termuat tapi judul belum terbaca: tetap nonaktif.
        assertTrue(!tombolMasteringAktif(true, null))
        assertTrue(!tombolMasteringAktif(true, ""))
        // Berkas termuat dan judul terbaca: aktif.
        assertTrue(tombolMasteringAktif(true, "Lagu Bos"))
    }
}

/** Ekspor semua format benar-benar tertulis dan terbaca lagi. */
class EksporFormatTest {
    @Test
    fun wavMp3FlacTertulisDanTerbaca() {
        val sr = 44100
        val masuk = FloatArray(sr * 2 * 2) { i ->
            (0.5 * sin(2 * PI * 440.0 * (i / 2) / sr)).toFloat()
        }
        for (bit in listOf(16, 24, 32)) {
            val out = java.io.ByteArrayOutputStream()
            com.pla.mastering.audio.PenulisWav.tulis(out, masuk, sr, bit)
            val b = out.toByteArray()
            assertTrue("WAV $bit ukuran", b.size > 44)
            assertEquals("RIFF", String(b.copyOfRange(0, 4)))
        }
        val mp3 = java.io.ByteArrayOutputStream()
        com.pla.mastering.audio.PenulisMp3.tulis(mp3, masuk, sr, 320, "Uji", null)
        assertTrue("MP3 tertulis", mp3.size() > 1000)
        for (bit in listOf(16, 24)) {
            val flac = java.io.ByteArrayOutputStream()
            com.pla.mastering.audio.PenulisFlac.tulis(flac, masuk, sr, bit)
            assertTrue("FLAC $bit tertulis", flac.size() > 1000)
            assertEquals("fLaC", String(flac.toByteArray().copyOfRange(0, 4)))
        }
        // Multiband lagu 4 menit: jalur hemat memori tetap bunyi.
        val panjang = FloatArray(44100 * 240 * 2) { i ->
            (0.4 * sin(2 * PI * 220.0 * (i / 2) / 44100)).toFloat()
        }
        val hasil = MasterEngine.proses(panjang, 44100,
            PresetMastering.presetBawaan("Default"))
        assertEquals(panjang.size, hasil.size)
        var energi = 0.0
        for (v in hasil) energi += v * v
        assertTrue("multiband panjang bunyi", energi > 0.0)
    }
}
