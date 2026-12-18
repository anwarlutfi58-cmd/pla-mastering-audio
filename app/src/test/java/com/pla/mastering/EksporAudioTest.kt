package com.pla.mastering

import com.pla.mastering.audio.PenulisFlac
import com.pla.mastering.audio.PenulisMp3
import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.dsp.EksporAudio
import com.pla.mastering.dsp.MasterParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.sin

/** Bukti dialog Export Audio persis aslinya dan ekspor sungguhan
 *  mendukung sample rate 44,1/48/96/192 kHz serta bit depth-nya,
 *  teruji tertulis di kepala berkas hasil. */
class EksporAudioTest {

    private fun nada(sr: Int, detik: Double = 0.25): FloatArray {
        val frame = (sr * detik).toInt()
        val out = FloatArray(frame * 2)
        for (i in 0 until frame) {
            val v = (0.4 * sin(2 * PI * 440.0 * i / sr)).toFloat()
            out[i * 2] = v; out[i * 2 + 1] = v
        }
        return out
    }

    @Test
    fun platformUrutanDanKeteranganPersisAslinya() {
        val harap = listOf(
            "Spotify" to "MP3 320kbps/44.1kHz",
            "Apple Music" to "MP3 320/44.1",
            "iTunes" to "MP3 320/44.1",
            "YouTube" to "MP3 320/44.1",
            "Tidal" to "FLAC Lossless/48kHz",
            "SoundCloud" to "MP3 320/44.1",
            "CD" to "WAV 16-bit/48kHz",
            "Club / Loud" to "WAV 24-bit/48kHz")
        assertEquals(harap, EksporAudio.PLATFORM.map { it.nama to it.keterangan })
        // Satu klik platform = format + normalisasi loudness platform.
        EksporAudio.PLATFORM.indices.forEach { i ->
            val pilihan = EksporAudio.pilihanPlatform(i)
            assertTrue(pilihan.normalize)
            assertFalse(pilihan.fastExport)
            val p = MasterParams()
            EksporAudio.terapkanKeParams(p, pilihan)
            assertTrue(p.normalizeAktif)
        }
        val spotify = MasterParams()
        EksporAudio.terapkanKeParams(spotify, EksporAudio.pilihanPlatform(0))
        assertEquals(-14f, spotify.targetLufs, 0.001f)
        val apple = MasterParams()
        EksporAudio.terapkanKeParams(apple, EksporAudio.pilihanPlatform(1))
        assertEquals(-16f, apple.targetLufs, 0.001f)
        val klub = MasterParams()
        EksporAudio.terapkanKeParams(klub, EksporAudio.pilihanPlatform(7))
        assertEquals(-8f, klub.targetLufs, 0.001f)
    }

    @Test
    fun kustomBawaanDanKualitasPersisAslinya() {
        assertEquals(listOf("WAV", "MP3", "FLAC"), EksporAudio.FORMAT_KUSTOM)
        assertEquals("WAV", EksporAudio.FORMAT_BAWAAN)
        assertEquals(
            listOf(16 to 48000, 24 to 48000, 24 to 96000, 24 to 192000),
            EksporAudio.KUALITAS)
        assertEquals("16-bit/48kHz", EksporAudio.labelKualitas(16, 48000))
        assertEquals("24-bit/192kHz", EksporAudio.labelKualitas(24, 192000))
        // Centang bawaan kosong: normalize/fast mati bila tak dicentang.
        val p = MasterParams()
        EksporAudio.terapkanKeParams(p,
            EksporAudio.pilihanKustom("WAV", 1, normalize = false, fastExport = false))
        assertFalse(p.normalizeAktif)
        val cepat = MasterParams()
        EksporAudio.terapkanKeParams(cepat,
            EksporAudio.pilihanKustom("WAV", 1, normalize = true, fastExport = true))
        assertTrue(cepat.normalizeAktif)
        assertEquals(0, cepat.qualityMode)
        assertFalse(cepat.addaAktif)
    }

    @Test
    fun resampleKeSemuaSampleRateEkspor() {
        val asal = nada(44100, 1.0)
        for (sr in listOf(44100, 48000, 96000, 192000)) {
            val hasil = EksporAudio.resample(asal, 44100, sr)
            assertEquals(sr * 2, hasil.size)
            assertTrue(hasil.any { it != 0f })
        }
    }

    @Test
    fun wavTertulisSampleRateDanBitDepthPilihan() {
        for ((bit, sr) in EksporAudio.KUALITAS) {
            val sampel = EksporAudio.resample(nada(44100), 44100, sr)
            val out = ByteArrayOutputStream()
            PenulisWav.tulis(out, sampel, sr, bit)
            val b = out.toByteArray()
            assertEquals("RIFF", String(b, 0, 4, Charsets.US_ASCII))
            val srTulis = (b[24].toInt() and 0xFF) or
                ((b[25].toInt() and 0xFF) shl 8) or
                ((b[26].toInt() and 0xFF) shl 16) or
                ((b[27].toInt() and 0xFF) shl 24)
            val bitTulis = (b[34].toInt() and 0xFF) or
                ((b[35].toInt() and 0xFF) shl 8)
            assertEquals(sr, srTulis)
            assertEquals(bit, bitTulis)
            assertEquals(44 + sampel.size * (bit / 8), b.size)
        }
    }

    @Test
    fun flacTertulisSampleRateDanBitDepthPilihan() {
        for ((bit, sr) in EksporAudio.KUALITAS) {
            val sampel = EksporAudio.resample(nada(44100), 44100, sr)
            val out = ByteArrayOutputStream()
            PenulisFlac.tulis(out, sampel, sr, bit)
            val b = out.toByteArray()
            assertEquals("fLaC", String(b, 0, 4, Charsets.US_ASCII))
            // STREAMINFO mulai byte 8; sample rate 20 bit di byte 18..20.
            val srTulis = ((b[18].toInt() and 0xFF) shl 12) or
                ((b[19].toInt() and 0xFF) shl 4) or
                ((b[20].toInt() and 0xFF) shr 4)
            val bitTulis = (((b[20].toInt() and 0x01) shl 4) or
                ((b[21].toInt() and 0xFF) shr 4)) + 1
            assertEquals(sr, srTulis)
            assertEquals(bit, bitTulis)
        }
    }

    @Test
    fun mp3Platform441Tertulis() {
        val pilihan = EksporAudio.pilihanPlatform(0) // Spotify MP3 44,1 kHz
        assertEquals(44100, EksporAudio.sampleRateTulis(pilihan))
        val out = ByteArrayOutputStream()
        PenulisMp3.tulis(out, nada(44100, 0.5), 44100, 320, "Uji", null)
        val b = out.toByteArray()
        assertTrue(b.size > 1000)
        // Sesudah tag ID3 ada frame MPEG sync 0xFF 0xFB (Layer III).
        var adaSync = false
        for (i in 0 until b.size - 1) {
            if (b[i] == 0xFF.toByte() && (b[i + 1].toInt() and 0xE0) == 0xE0) {
                adaSync = true; break
            }
        }
        assertTrue(adaSync)
    }
}
