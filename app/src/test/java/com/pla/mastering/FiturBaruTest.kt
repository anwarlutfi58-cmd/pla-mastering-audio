package com.pla.mastering

import com.pla.mastering.audio.PenulisFlac
import com.pla.mastering.audio.PenulisMp3
import com.pla.mastering.audio.Suno
import com.pla.mastering.audio.TautanYouTube
import com.pla.mastering.audio.resampleStereo
import com.pla.mastering.dsp.AsistenMastering
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class FiturBaruTest {
    private val sr = 44100

    private fun nada(frek: Double, detik: Double, amp: Float,
                     kananBeda: Boolean = false): FloatArray {
        val n = (sr * detik).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            out[i * 2] = (amp * sin(2 * PI * frek * i / sr)).toFloat()
            out[i * 2 + 1] = if (kananBeda)
                (amp * sin(2 * PI * frek * 1.5 * i / sr)).toFloat()
            else out[i * 2]
        }
        return out
    }

    @Test fun flacAsliDanLossless() {
        val masuk = nada(440.0, 0.5, 0.5f, kananBeda = true)
        for (bit in listOf(16, 24)) {
            val out = ByteArrayOutputStream()
            PenulisFlac.tulis(out, masuk, sr, bit)
            val b = out.toByteArray()
            assertEquals("fLaC", String(b, 0, 4))
            // STREAMINFO: blok terakhir tipe 0, panjang 34
            assertEquals(0x80, b[4].toInt() and 0xFF)
            val panjangInfo = ((b[5].toInt() and 0xFF) shl 16) or
                ((b[6].toInt() and 0xFF) shl 8) or (b[7].toInt() and 0xFF)
            assertEquals(34, panjangInfo)
            // Sample rate 20 bit pertama setelah min/max blok dan ukuran frame
            val awalInfo = 8
            val srBaca = ((b[awalInfo + 10].toInt() and 0xFF) shl 12) or
                ((b[awalInfo + 11].toInt() and 0xFF) shl 4) or
                ((b[awalInfo + 12].toInt() and 0xF0) shr 4)
            assertEquals(sr, srBaca)
            // Frame pertama: sync FLAC dan CRC benar, sampel verbatim
            // sama persis dengan masukan terkuantisasi (lossless).
            var pos = 8 + 34
            var frameKe = 0
            var sampelTerbaca = 0
            val skala = if (bit == 16) 32767f else 8388607f
            while (pos < b.size) {
                assertEquals(0xFF, b[pos].toInt() and 0xFF)
                assertEquals(0xF8, b[pos + 1].toInt() and 0xFF)
                // lewati kepala: 4 byte + nomor frame utf8 + 2 byte ukuran blok
                var p = pos + 4
                val bytePertama = b[p].toInt() and 0xFF
                val panjangNomor = when {
                    bytePertama < 0x80 -> 1
                    bytePertama and 0xE0 == 0xC0 -> 2
                    bytePertama and 0xF0 == 0xE0 -> 3
                    else -> 4
                }
                p += panjangNomor
                val jumlah = (((b[p].toInt() and 0xFF) shl 8) or
                    (b[p + 1].toInt() and 0xFF)) + 1
                p += 2
                val crcKepala = b[p].toInt() and 0xFF
                assertEquals("CRC8 frame $frameKe",
                    PenulisFlac.crc8(b.copyOfRange(pos, p)), crcKepala)
                p++
                val bytePer = bit / 8
                for (kanal in 0..1) {
                    assertEquals("subframe verbatim", 0x02, b[p].toInt() and 0xFF)
                    p++
                    for (i in 0 until jumlah) {
                        var v = 0
                        for (k in 0 until bytePer) {
                            v = (v shl 8) or (b[p].toInt() and 0xFF); p++
                        }
                        if (bit == 16 && v >= 0x8000) v -= 0x10000
                        if (bit == 24 && v >= 0x800000) v -= 0x1000000
                        val harap = (masuk[(sampelTerbaca + i) * 2 + kanal]
                            .coerceIn(-1f, 1f) * skala).toInt()
                        assertTrue("sampel lossless frame $frameKe kanal $kanal i $i: " +
                            "$v vs $harap", abs(v - harap) <= 1)
                    }
                }
                val crcFrame = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)
                assertEquals("CRC16 frame $frameKe",
                    PenulisFlac.crc16(b.copyOfRange(pos, p)), crcFrame)
                p += 2
                sampelTerbaca += jumlah
                pos = p
                frameKe++
            }
            assertEquals(masuk.size / 2, sampelTerbaca)
            println("FLAC $bit-bit: ${b.size} byte, $frameKe frame, lossless terbukti")
        }
    }

    @Test fun mp3Asli320Kbps() {
        val masuk = nada(440.0, 2.0, 0.5f, kananBeda = true)
        val out = ByteArrayOutputStream()
        PenulisMp3.tulis(out, masuk, sr, 320, "Judul Uji", "Artis Uji")
        val b = out.toByteArray()
        assertEquals("ID3", String(b, 0, 3))
        val ukuranTag = ((b[6].toInt() and 0x7F) shl 21) or
            ((b[7].toInt() and 0x7F) shl 14) or ((b[8].toInt() and 0x7F) shl 7) or
            (b[9].toInt() and 0x7F)
        var pos = 10 + ukuranTag
        var frame = 0
        // Tabel bitrate MPEG-1 Layer III dan sample rate
        val bitrateTabel = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112,
            128, 160, 192, 224, 256, 320)
        val srTabel = intArrayOf(44100, 48000, 32000)
        while (pos + 4 <= b.size) {
            val h = ((b[pos].toInt() and 0xFF) shl 24) or
                ((b[pos + 1].toInt() and 0xFF) shl 16) or
                ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
            assertEquals("sync frame $frame", 0x7FF, (h ushr 21) and 0x7FF)
            assertEquals("MPEG-1", 3, (h ushr 19) and 3)
            assertEquals("Layer III", 1, (h ushr 17) and 3)
            val indeksBitrate = (h ushr 12) and 0xF
            val indeksSr = (h ushr 10) and 3
            val padding = (h ushr 9) and 1
            assertEquals("bitrate 320", 320, bitrateTabel[indeksBitrate])
            assertEquals(sr, srTabel[indeksSr])
            val panjangFrame = 144 * bitrateTabel[indeksBitrate] * 1000 / sr + padding
            pos += panjangFrame
            frame++
            if (frame > 1000) break
        }
        println("MP3: ${b.size} byte, $frame frame 320 kbps, sisa ${b.size - pos} byte")
        assertTrue("banyak frame", frame >= 70)
        assertTrue("ukuran dekat 2 detik 320 kbps (80 KB)",
            b.size in 60000..110000)
        assertTrue("frame pas sampai akhir berkas", abs(b.size - pos) < 2000)
    }

    @Test fun parserTautanSuno() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        assertEquals(id, Suno.ambilId("https://suno.com/song/$id"))
        assertEquals(id, Suno.ambilId("dengar ini https://suno.com/song/$id?sh=abc ya"))
        assertEquals(id, Suno.ambilId(id.uppercase()))
        assertEquals(id, Suno.ambilId("https://cdn1.suno.ai/$id.mp3"))
        assertNull(Suno.ambilId("https://suno.com/s/AbC123xYz"))
        assertEquals("https://suno.com/s/AbC123xYz",
            Suno.tautanPendek("https://suno.com/s/AbC123xYz?ref=share"))
        assertNull(Suno.ambilId("https://example.com/lagu"))
        assertEquals("https://cdn1.suno.ai/$id.mp3", Suno.kandidatAudio(id)[0])
    }

    @Test fun uraikanHalamanSunoPublik() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        val html = """
            <html><head>
            <meta property="og:title" content="Lagu Uji &amp; Kawan | Suno">
            <meta property="og:image" content="https://cdn2.suno.ai/image_$id.jpeg">
            <meta property="og:video" content="https://cdn1.suno.ai/$id.mp4">
            </head><body>
            <script>{"display_name":"Lutfi Anwar","audio_url":"https:\/\/cdn1.suno.ai\/$id.m4a","lain":"https://example.com/jahat.mp3"}</script>
            </body></html>
        """.trimIndent()
        val info = Suno.uraikanHalaman(id, Suno.halamanDariId(id), html)
        assertEquals("Lagu Uji & Kawan", info.judul)
        assertEquals("Lutfi Anwar", info.artis)
        assertEquals("https://cdn1.suno.ai/$id.m4a", info.audioUrl)
        assertTrue(info.sampulUrl!!.contains(id))
        assertTrue(info.metadataTeks().contains("Lagu Uji"))
        assertTrue(info.metadataJson().contains("\"idSuno\": \"$id\""))
        // Host asing tidak boleh dipilih sebagai audio
        assertNull(Suno.pilihAudio(id, "<a href=\"https://example.com/x.mp3\">"))
        assertEquals("mp3", Suno.deteksiFormat(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0, 0)))
        assertEquals("m4a", Suno.deteksiFormat(
            byteArrayOf(0, 0, 0, 24) + "ftypM4A ".toByteArray()))
        assertEquals("jpg", Suno.deteksiFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test fun presetBanyakBernama() {
        val folder = Files.createTempDirectory("preset-uji").toFile()
        try {
            val store = PresetStore(folder)
            for (i in 1..25) {
                val p = MasterParams()
                p.eqGainDb[0] = i.toFloat()
                p.lebarPersen = 100f + i
                store.simpan("Preset Nomor $i", p)
            }
            store.simpan("Dangdut / Koplo: Spesial!", MasterParams().apply {
                eqGainDb[4] = 7.5f
            })
            assertEquals(26, store.daftar().size)
            assertEquals(7f, store.muat("Preset Nomor 7")!!.eqGainDb[0], 0.001f)
            assertEquals(125f, store.muat("Preset Nomor 25")!!.lebarPersen, 0.001f)
            assertEquals(7.5f, store.muat("Dangdut / Koplo: Spesial!")!!.eqGainDb[4], 0.001f)
            // Menimpa nama yang sama hanya mengubah preset itu
            store.simpan("Preset Nomor 7", MasterParams().apply { eqGainDb[0] = -3f })
            assertEquals(26, store.daftar().size)
            assertEquals(-3f, store.muat("Preset Nomor 7")!!.eqGainDb[0], 0.001f)
            assertEquals(8f, store.muat("Preset Nomor 8")!!.eqGainDb[0], 0.001f)
            assertTrue(store.hapus("Preset Nomor 7"))
            assertEquals(25, store.daftar().size)
            assertNull(store.muat("Preset Nomor 7"))
            println("Preset bernama: 26 tersimpan, muat/hapus terbukti")
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun asistenMemberiSaranKonkret() {
        // Lagu gelap, pelan, nyaris mono
        val n = sr * 3
        val gelap = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (0.08 * sin(2 * PI * 80.0 * i / sr) +
                0.05 * sin(2 * PI * 300.0 * i / sr)).toFloat()
            gelap[i * 2] = v; gelap[i * 2 + 1] = v
        }
        val saran = AsistenMastering.analisis(gelap, sr, "Umum", true)
        println(saran.penjelasan.joinToString("\n"))
        assertTrue("penjelasan banyak dan berangka", saran.penjelasan.size >= 5)
        assertTrue(saran.penjelasan.all { it.any { c -> c.isDigit() } })
        assertEquals(-0.3f, saran.params.limiterCeilingDb, 0.001f)
        assertEquals(-0.3f, saran.params.limiterThresholdDb, 0.001f)
        assertTrue("EQ saran diaktifkan", saran.params.eqAktif)
        assertTrue("treble lagu gelap dinaikkan", saran.params.eqGainDb[4] > 0f)
        assertTrue("mono dilebarkan", saran.params.lebarPersen >= 120f)
        assertTrue("stereo imager diaktifkan", saran.params.stereoAktif)
        assertTrue(saran.params.normalizeAktif)
        // Lagu sangat lebar anti-fase harus disempitkan
        val lebar = nada(440.0, 2.0, 0.4f)
        for (i in 0 until lebar.size / 2) lebar[i * 2 + 1] = -lebar[i * 2]
        val saran2 = AsistenMastering.analisis(lebar, sr, "Elektronik", true)
        assertTrue("anti-fase disempitkan", saran2.params.lebarPersen <= 90f)
        assertTrue(AsistenMastering.korelasiFase(lebar) < -0.9f)
    }

    @Test fun parserYouTubeDanResample() {
        assertEquals("dQw4w9WgXcQ",
            TautanYouTube.ambilId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10"))
        assertEquals("dQw4w9WgXcQ",
            TautanYouTube.ambilId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("abcDEF123_-",
            TautanYouTube.ambilId("https://youtube.com/shorts/abcDEF123_-"))
        assertNull(TautanYouTube.ambilId("https://suno.com/song/abc"))
        val masuk = nada(440.0, 1.0, 0.5f)
        val keluar = resampleStereo(masuk, sr, 48000)
        assertEquals(48000, keluar.size / 2)
        assertTrue(keluar.maxOf { abs(it) } > 0.4f)
    }

    @Test fun id3DenganSampul() {
        val sampul = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        val id3 = PenulisMp3.buatId3("Judul", "Artis", sampul, "image/jpeg")
        val teks = String(id3, Charsets.ISO_8859_1)
        assertTrue(teks.startsWith("ID3"))
        assertTrue(teks.contains("TIT2"))
        assertTrue(teks.contains("TPE1"))
        assertTrue(teks.contains("APIC"))
        assertNotNull(id3)
    }
}
