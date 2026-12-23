package com.pla.mastering

import com.pla.mastering.audio.PenulisFlac
import com.pla.mastering.audio.PenulisMp3
import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.dsp.EksporAudio
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PembacaWavAiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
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
    fun kustomKualitasMenyesuaikanFormat() {
        assertEquals(listOf("WAV", "MP3", "FLAC"), EksporAudio.FORMAT_KUSTOM)
        assertEquals("WAV", EksporAudio.FORMAT_BAWAAN)
        // MP3: pilihan kbps 320/128, sample rate otomatis 44,1 kHz.
        assertEquals(listOf("MP3 320 kbps", "MP3 128 kbps"),
            EksporAudio.kualitasUntuk("MP3").map { it.label })
        assertEquals(listOf(320, 128),
            EksporAudio.kualitasUntuk("MP3").map { it.bitrateKbps })
        assertTrue(EksporAudio.kualitasUntuk("MP3")
            .all { it.sampleRate == 44100 })
        // WAV: selalu 16-bit, 44.100 sampai 96.000 Hz.
        assertEquals(listOf(44100, 48000, 96000),
            EksporAudio.kualitasUntuk("WAV").map { it.sampleRate })
        assertTrue(EksporAudio.kualitasUntuk("WAV")
            .all { it.bitDepth == 16 })
        assertEquals(listOf("WAV 16-bit/44,1kHz", "WAV 16-bit/48kHz",
            "WAV 16-bit/96kHz"),
            EksporAudio.kualitasUntuk("WAV").map { it.label })
        // FLAC: 24-bit 48/96 kHz.
        assertEquals(listOf(48000, 96000),
            EksporAudio.kualitasUntuk("FLAC").map { it.sampleRate })
        assertTrue(EksporAudio.kualitasUntuk("FLAC")
            .all { it.bitDepth == 24 })
        assertEquals("16-bit/44,1kHz", EksporAudio.labelKualitas(16, 44100))
        assertEquals("MP3 128 kbps/44,1kHz", EksporAudio.keterangan(
            EksporAudio.pilihanKustom("MP3", 1,
                normalize = false, fastExport = false)))
        assertEquals(128, EksporAudio.pilihanKustom("MP3", 1,
            normalize = false, fastExport = false).bitrateKbps)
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
        for (k in EksporAudio.kualitasUntuk("WAV")) {
            val bit = k.bitDepth; val sr = k.sampleRate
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
        for (k in EksporAudio.kualitasUntuk("FLAC")) {
            val bit = k.bitDepth; val sr = k.sampleRate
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

    /** Berkas hasil ekspor harus berisi audio sungguhan, bukan
     *  0 byte: WAV 16-bit 44,1 kHz tertulis persis begitu,
     *  ukurannya utuh, dan bisa didekode kembali berbunyi. */
    @Test
    fun wav16Bit441BerkasUtuhBisaDidekodeKembali() {
        val sampel = nada(44100, 1.0)
        val berkas = File.createTempFile("ekspor-uji", ".wav")
        try {
            berkas.outputStream().use { out ->
                PenulisWav.tulis(out, sampel, 44100, 16)
            }
            assertEquals(44L + sampel.size * 2L, berkas.length())
            assertTrue("ukuran tidak nol", berkas.length() > 0)
            val baca = PembacaWavAiff.cobaBaca(berkas)
            assertTrue("hasil ekspor bisa didekode kembali", baca != null)
            assertEquals(44100, baca!!.sampleRate)
            assertEquals(sampel.size, baca.sampel.size)
            assertTrue("isi audio ada, bukan senyap",
                baca.sampel.any { abs(it) > 0.1f })
            println("EKSPOR WAV 16-bit/44,1kHz: ${berkas.length()} byte, " +
                "terdekode ${baca.sampel.size} sampel @ ${baca.sampleRate} Hz")
        } finally {
            berkas.delete()
        }
    }

    /** Rantai ekspor platform dan kustom penuh: proses
     *  mastering, resample, tulis berkas — hasil tidak nol,
     *  format sesuai pilihan, loudness sesuai target. */
    @Test
    fun eksporPlatformDanKustomBerkasBerisiSesuaiPilihan() {
        val masuk = nada(44100, 2.0)
        // Platform Spotify: MP3 320/44,1, normalize -14 LUFS.
        val pilihanSpotify = EksporAudio.pilihanPlatform(0)
        val pSpotify = MasterParams()
        EksporAudio.terapkanKeParams(pSpotify, pilihanSpotify)
        val hasilSpotify = MasterEngine.proses(masuk, 44100, pSpotify)
        val loudSpotify = MasterEngine.ukurLoudness(hasilSpotify, 44100)
        assertTrue("Spotify -14 LUFS: ${loudSpotify.integratedLufs}",
            abs(loudSpotify.integratedLufs - (-14f)) < 0.5f)
        val mp3 = ByteArrayOutputStream()
        PenulisMp3.tulis(mp3,
            EksporAudio.resample(hasilSpotify, 44100,
                EksporAudio.sampleRateTulis(pilihanSpotify)),
            EksporAudio.sampleRateTulis(pilihanSpotify), 320, "Uji", null)
        assertTrue("MP3 platform berisi: ${mp3.size()} byte",
            mp3.size() > 10000)

        // Kustom WAV 16-bit/48 kHz dengan Normalize dicentang.
        val pilihanKustom = EksporAudio.pilihanKustom(
            "WAV", 1, normalize = true, fastExport = false)
        val pKustom = MasterParams()
        EksporAudio.terapkanKeParams(pKustom, pilihanKustom)
        val hasilKustom = MasterEngine.proses(masuk, 44100, pKustom)
        val siapKustom = EksporAudio.resample(hasilKustom, 44100,
            EksporAudio.sampleRateTulis(pilihanKustom))
        val berkas = File.createTempFile("ekspor-kustom", ".wav")
        try {
            berkas.outputStream().use { out ->
                PenulisWav.tulis(out, siapKustom,
                    EksporAudio.sampleRateTulis(pilihanKustom),
                    pilihanKustom.bitDepth)
            }
            assertEquals(44L + siapKustom.size * 2L, berkas.length())
            val baca = PembacaWavAiff.cobaBaca(berkas)
            assertTrue(baca != null)
            assertEquals(48000, baca!!.sampleRate)
            assertTrue(baca.sampel.any { abs(it) > 0.05f })
            println("EKSPOR kustom WAV 16-bit/48kHz: " +
                "${berkas.length()} byte, terdekode @ ${baca.sampleRate} Hz; " +
                "MP3 Spotify ${mp3.size()} byte, " +
                "LUFS ${loudSpotify.integratedLufs}")
        } finally {
            berkas.delete()
        }

        // Kustom FLAC 24-bit/48 kHz (Tidal) berisi dan berformat FLAC.
        val pilihanTidal = EksporAudio.pilihanPlatform(4)
        val flac = ByteArrayOutputStream()
        PenulisFlac.tulis(flac,
            EksporAudio.resample(hasilSpotify, 44100,
                EksporAudio.sampleRateTulis(pilihanTidal)),
            EksporAudio.sampleRateTulis(pilihanTidal),
            pilihanTidal.bitDepth)
        val fb = flac.toByteArray()
        assertTrue("FLAC Tidal berisi: ${fb.size} byte", fb.size > 10000)
        assertEquals("fLaC", String(fb, 0, 4, Charsets.US_ASCII))
    }

    /** MP3 128 kbps benar lebih kecil dari 320 kbps untuk lagu
     *  yang sama, dan bass DJ hasil ekspor WAV tidak pecah. */
    @Test
    fun mp3BitratePilihanDanBassDjEksporTidakPecah() {
        val sr = 44100
        val n = sr * 2
        val lagu = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (0.30 * sin(2 * PI * 42.0 * i / sr) +
                0.20 * sin(2 * PI * 90.0 * i / sr) +
                0.20 * sin(2 * PI * 1000.0 * i / sr)).toFloat()
            lagu[i * 2] = v; lagu[i * 2 + 1] = v
        }
        val pDj = com.pla.mastering.dsp.GenreMastering
            .paramsGenre("DJ")!!
        val hasil = MasterEngine.proses(lagu, sr, pDj)
        val puncak = hasil.maxOf { abs(it) }
        assertTrue("Bass DJ ekspor puncak $puncak tidak pecah",
            puncak <= 0.90f)
        val mp3_320 = ByteArrayOutputStream()
        PenulisMp3.tulis(mp3_320, hasil, sr, 320, "Uji DJ", null)
        val mp3_128 = ByteArrayOutputStream()
        PenulisMp3.tulis(mp3_128, hasil, sr, 128, "Uji DJ", null)
        assertTrue("MP3 320 berisi ${mp3_320.size()}",
            mp3_320.size() > 20000)
        assertTrue("MP3 128 ${mp3_128.size()} lebih kecil dari " +
            "320 ${mp3_320.size()}",
            mp3_128.size() < mp3_320.size() * 2 / 3)
        val wav = ByteArrayOutputStream()
        PenulisWav.tulis(wav, hasil, sr, 16)
        assertEquals(44 + hasil.size * 2, wav.size())
        println("BASS DJ EKSPOR: puncak $puncak, MP3 320 " +
            "${mp3_320.size()} byte, MP3 128 ${mp3_128.size()} byte, " +
            "WAV 16-bit/44,1kHz ${wav.size()} byte")
    }
}
