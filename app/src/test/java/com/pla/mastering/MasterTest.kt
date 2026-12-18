package com.pla.mastering

import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetMastering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class MasterTest {
    private val sr = 48000

    private fun nada(frek: Double, detik: Double, amp: Float,
                     kanan: Float = 1f, fase: Double = 0.0): FloatArray {
        val n = (sr * detik).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (amp * sin(2 * PI * frek * i / sr + fase)).toFloat()
            out[i * 2] = v
            out[i * 2 + 1] = v * kanan
        }
        return out
    }

    private fun campuran(vararg bagian: Pair<Double, Float>, detik: Double = 3.0,
                         kananBeda: Boolean = false): FloatArray {
        val n = (sr * detik).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            var v = 0f; var w = 0f
            for ((f, a) in bagian) {
                v += (a * sin(2 * PI * f * i / sr)).toFloat()
                w += (a * sin(2 * PI * f * 1.003 * i / sr + 0.7)).toFloat()
            }
            out[i * 2] = v
            out[i * 2 + 1] = if (kananBeda) w else v
        }
        return out
    }

    private fun rms(buf: FloatArray, dari: Int = 0, sampai: Int = buf.size): Double {
        var j = 0.0; var c = 0
        for (i in dari until minOf(sampai, buf.size)) { j += buf[i] * buf[i]; c++ }
        return sqrt(j / maxOf(1, c))
    }

    private fun puncak(buf: FloatArray): Float = buf.maxOf { abs(it) }

    /** Beda relatif RMS antara dua hasil: 0 = sama persis. */
    private fun bedaRel(a: FloatArray, b: FloatArray): Double {
        var j = 0.0; var k = 0.0
        for (i in a.indices) { val d = a[i] - b[i]; j += d * d; k += a[i] * a[i] }
        return sqrt(j / maxOf(k, 1e-12))
    }

    private fun energi(buf: FloatArray, frek: Double): Double {
        var re = 0.0; var im = 0.0
        val n = buf.size / 2
        for (i in 0 until n) {
            val sudut = 2 * PI * frek * i / sr
            re += buf[i * 2] * cos(sudut)
            im -= buf[i * 2] * sin(sudut)
        }
        return sqrt(re * re + im * im) / n
    }

    /** Params dengan semua tahap mati, untuk menguji satu alat saja. */
    private fun netral(): MasterParams {
        val p = MasterParams()
        p.addaAktif = false; p.mbAktif = false; p.driveAktif = false
        p.limiterAktif = false; p.normalizeAktif = false
        p.dcOffsetAktif = false
        return p
    }

    @Test fun nilaiBawaanPersisSpesifikasi() {
        val p = MasterParams()
        assertEquals(0f, p.inputGainDb, 0f)
        assertTrue(p.dcOffsetAktif); assertEquals(15f, p.dcFreqHz, 0f)
        assertEquals(0f, p.outputGainDb, 0f)
        assertEquals(-14f, p.targetLufs, 0f)
        assertTrue(p.normalizeAktif)
        assertEquals(1, p.qualityMode)
        assertEquals("Custom", p.platform)
        assertTrue(p.addaAktif); assertEquals(44100, p.addaSampleRate)
        assertEquals(0, p.addaKarakter)
        assertEquals(1.00f, p.msSideGain, 0f); assertFalse(p.msAktif)
        assertTrue(p.addaAdc); assertTrue(p.addaDac)
        assertEquals(24, p.addaBitDepth)
        assertTrue(p.loudnessGainAktif); assertEquals(0f, p.loudnessGainDb, 0f)
        assertFalse(p.eqAktif)
        assertEquals(listOf(60f, 250f, 1000f, 4000f, 12000f), p.eqFreqHz)
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f), p.eqGainDb)
        assertTrue(p.mbAktif)
        assertTrue(p.mbCrossover.contentEquals(floatArrayOf(150f, 800f, 3000f, 10000f)))
        assertTrue(p.mbAmbangDb.contentEquals(floatArrayOf(-20f, -18f, -16f, -17f, -15f)))
        assertTrue(p.mbRasio.contentEquals(floatArrayOf(3.0f, 3.5f, 3.0f, 3.0f, 2.5f)))
        assertTrue(p.mbGainDb.contentEquals(floatArrayOf(0f, 0f, 0f, 0f, 0f)))
        assertTrue(p.mbBypass.contentEquals(
            booleanArrayOf(false, false, false, false, false)))
        assertTrue(p.mbLink)
        assertTrue(p.driveAktif); assertFalse(p.driveBypass)
        assertEquals(0, p.driveTabung)
        assertEquals(1f, p.driveJumlah, 0f); assertEquals(2f, p.driveDensity, 0f)
        assertFalse(p.compAktif)
        assertEquals(-18f, p.compThreshDb, 0f); assertEquals(4f, p.compRatio, 0f)
        assertEquals(10f, p.compAttackMs, 0f); assertEquals(100f, p.compReleaseMs, 0f)
        assertEquals(0f, p.compOutputDb, 0f)
        assertFalse(p.hfAktif)
        assertEquals(-18f, p.hfAmbangDb, 0f); assertEquals(1.4f, p.hfRasio, 0f)
        assertEquals(12000f, p.hfFrekuensi, 0f); assertEquals(120f, p.hfLepasMs, 0f)
        assertTrue(p.limiterAktif)
        assertEquals(-0.3f, p.limiterThresholdDb, 0f)
        assertEquals(-0.3f, p.limiterCeilingDb, 0f)
        assertEquals(50f, p.limiterReleaseMs, 0f)
        assertFalse(p.stereoAktif); assertEquals(100f, p.lebarPersen, 0f)
        assertTrue(p.screwsAktif); assertTrue(p.temaGelap)
        assertEquals(0, p.fadeInMs); assertEquals(0, p.fadeOutMs)
        assertFalse(p.monoCheck); assertTrue(p.masterAktif); assertFalse(p.loopAktif)
    }

    @Test fun daftarPresetPlatformKarakterPersis() {
        assertEquals(listOf("LOW", "LOW-MID", "MID", "HIGH-MID", "HIGH"),
            PresetMastering.NAMA_PITA.toList())
        assertEquals(20f..150f, PresetMastering.RENTANG_PITA[0])
        assertEquals(150f..800f, PresetMastering.RENTANG_PITA[1])
        assertEquals(800f..3000f, PresetMastering.RENTANG_PITA[2])
        assertEquals(3000f..10000f, PresetMastering.RENTANG_PITA[3])
        assertEquals(10000f..20000f, PresetMastering.RENTANG_PITA[4])
        assertEquals(listOf("Transparent — Neutral Reference",
            "Pure Reference", "Urban Punch"),
            PresetMastering.KARAKTER_ADDA.toList())
        assertEquals(listOf(
            Triple("Custom", -14f, -0.3f), Triple("Spotify", -14f, -0.3f),
            Triple("Apple Music", -16f, -0.3f), Triple("iTunes", -16f, -0.3f),
            Triple("YouTube", -14f, -0.3f), Triple("Tidal", -14f, -0.3f),
            Triple("SoundCloud", -14f, -0.3f), Triple("CD Medium", -9f, -0.3f),
            Triple("Club/Loud", -8f, -0.3f)), PresetMastering.PLATFORM)
        assertEquals(listOf("Default", "Mastering", "Loud", "Warm", "Bright",
            "Vintage", "Punchy", "Smooth", "Aggressive", "Clean", "Deep",
            "Crisp", "Wide", "Intimate", "Epic", "Modern", "Rock",
            "Electronic", "Acoustic", "Cinematic"), PresetMastering.PRESET_BAWAAN)
        // Platform mengubah target dan ceiling
        val p = MasterParams()
        assertTrue(PresetMastering.terapkanPlatform(p, "Apple Music"))
        assertEquals("Apple Music", p.platform)
        assertEquals(-16f, p.targetLufs, 0f)
        assertEquals(-0.3f, p.limiterCeilingDb, 0f)
        assertFalse(PresetMastering.terapkanPlatform(p, "Tidak Ada"))
    }

    @Test fun salinDanTeksSemuaField() {
        val p = MasterParams()
        p.inputGainDb = 3f; p.dcOffsetAktif = false; p.dcFreqHz = 20f
        p.outputGainDb = -2f; p.targetLufs = -11f; p.normalizeAktif = false
        p.qualityMode = 2; p.platform = "Club/Loud"
        p.addaAktif = false; p.addaSampleRate = 96000; p.addaKarakter = 2
        p.msSideGain = 1.4f; p.msAktif = true; p.addaAdc = false
        p.addaBitDepth = 16; p.addaDither = false; p.addaNoiseShaping = true
        p.addaBitcrush = 30f; p.addaDownsample = 4
        p.loudnessGainAktif = false; p.loudnessGainDb = 5f
        p.eqAktif = true; p.eqGainDb[0] = 4.5f
        p.eqFreqHz.add(300f); p.eqGainDb.add(-3f)  // titik EQ tambahan
        p.mbAktif = false; p.mbCrossover[0] = 200f; p.mbAmbangDb[1] = -22f
        p.mbRasio[2] = 5f; p.mbGainDb[3] = 2f; p.mbBypass[4] = true
        p.mbLink = false
        p.driveAktif = false; p.driveBypass = true; p.driveTabung = 1
        p.driveJumlah = 3.5f; p.driveDensity = 6f; p.driveHarmonik = 0.8f
        p.compAktif = true; p.compThreshDb = -24f; p.compRatio = 6f
        p.compAttackMs = 25f; p.compReleaseMs = 250f; p.compOutputDb = 2f
        p.hfAktif = true; p.hfAmbangDb = -22f; p.hfRasio = 2.5f
        p.hfFrekuensi = 9000f; p.hfLepasMs = 200f
        p.limiterAktif = false; p.limiterThresholdDb = -2f
        p.limiterCeilingDb = -1f; p.limiterReleaseMs = 120f
        p.stereoAktif = true; p.lebarPersen = 180f
        p.screwsAktif = false; p.temaGelap = false
        p.fadeInMs = 500; p.fadeOutMs = 750
        p.monoCheck = true; p.masterAktif = false; p.loopAktif = true

        val salinan = p.salin()
        assertEquals(p.keTeks(), salinan.keTeks())
        salinan.eqFreqHz.add(500f); salinan.eqGainDb.add(1f)
        salinan.mbAmbangDb[0] = -99f
        assertEquals(6, p.eqFreqHz.size)  // salinan bebas dari aslinya
        assertEquals(-20f, p.mbAmbangDb[0], 0f)

        val q = MasterParams.dariTeks(p.keTeks())
        assertEquals(p.keTeks(), q.keTeks())
        assertEquals(6, q.eqFreqHz.size)
        assertEquals(300f, q.eqFreqHz[5], 0f)
        assertEquals(-3f, q.eqGainDb[5], 0f)
        assertEquals("Club/Loud", q.platform)
        assertEquals(96000, q.addaSampleRate)
        assertTrue(q.mbBypass[4]); assertFalse(q.mbLink)
        assertEquals(750, q.fadeOutMs); assertTrue(q.loopAktif)

        // Format lama tetap terbaca
        val lama = MasterParams.dariTeks(
            "eqAktif=true\neq0=3.0\neq4=-2.0\ndriveKepadatan=0.5\n" +
            "msGainSideDb=6.0\ntargetLufsAktif=false\nplatform=Spotify\n")
        assertEquals(3f, lama.eqGainDb[0], 0.001f)
        assertEquals(-2f, lama.eqGainDb[4], 0.001f)
        assertEquals(4f, lama.driveDensity, 0.001f)
        assertEquals(1.995f, lama.msSideGain, 0.01f)
        assertFalse(lama.normalizeAktif)
    }

    @Test fun inputGainDanDcOffset() {
        val masuk = nada(1000.0, 0.5, 0.2f)
        val pNaik = netral(); pNaik.inputGainDb = 6f
        val rasioNaik = rms(MasterEngine.proses(masuk, sr, pNaik)) / rms(masuk)
        println("input gain +6 dB rasio=$rasioNaik")
        assertTrue("input +6 dB menggandakan", rasioNaik in 1.9..2.1)
        val pTurun = netral(); pTurun.inputGainDb = -6f
        val rasioTurun = rms(MasterEngine.proses(masuk, sr, pTurun)) / rms(masuk)
        assertTrue("input -6 dB separuh", rasioTurun in 0.45..0.55)
        val pKeluar = netral(); pKeluar.outputGainDb = -6f
        val rasioKeluar = rms(MasterEngine.proses(masuk, sr, pKeluar)) / rms(masuk)
        assertTrue("output -6 dB separuh", rasioKeluar in 0.45..0.55)

        // DC offset murni hilang sesudah high-pass 15 Hz
        val dc = FloatArray(sr * 2) { 0.5f }
        val pDc = netral(); pDc.dcOffsetAktif = true; pDc.dcFreqHz = 15f
        val hasilDc = MasterEngine.proses(dc, sr, pDc)
        var rata = 0.0
        for (i in hasilDc.size / 2 until hasilDc.size) rata += hasilDc[i]
        rata /= hasilDc.size / 2
        println("DC rata-rata paruh akhir=$rata")
        assertTrue("DC hilang", abs(rata) < 0.001)
        assertTrue("sisa DC kecil", rms(hasilDc, hasilDc.size / 2) < 0.001)
        val tanpaDc = MasterEngine.proses(dc, sr, netral())
        assertTrue("tanpa DC filter DC tetap", rms(tanpaDc) > 0.49)
    }

    @Test fun addaKarakterSampleRateDanMs() {
        val masuk = campuran(60.0 to 0.3f, 1000.0 to 0.2f, 12000.0 to 0.15f,
            detik = 1.0)
        val hasilKarakter = (0..2).map { k ->
            val p = MasterParams(); p.addaKarakter = k
            MasterEngine.simulatorAdda(masuk, sr, p)
        }
        for (a in 0..2) for (b in a + 1..2) {
            val beda = bedaRel(hasilKarakter[a], hasilKarakter[b])
            println("AD/DA karakter $a vs $b bedaRel=$beda")
            assertTrue("karakter $a dan $b berbeda terukur", beda > 0.01)
        }
        // Sample rate: 44100 memotong wilayah 19 kHz, 192000 tidak
        val tinggi = nada(19000.0, 0.5, 0.4f)
        fun rmsRate(rate: Int): Double {
            val p = MasterParams(); p.addaSampleRate = rate
            return rms(MasterEngine.simulatorAdda(tinggi, sr, p))
        }
        val r44 = rmsRate(44100); val r192 = rmsRate(192000)
        println("AD/DA 19kHz rms 44100=$r44 192000=$r192")
        assertTrue("44100 meredam 19 kHz jauh di bawah 192000", r44 < r192 * 0.75)
        val p48 = MasterParams(); p48.addaSampleRate = 48000
        val p96 = MasterParams(); p96.addaSampleRate = 96000
        val bedaRate = bedaRel(MasterEngine.simulatorAdda(masuk, sr, p48),
            MasterEngine.simulatorAdda(masuk, sr, p96))
        println("AD/DA 48000 vs 96000 bedaRel=$bedaRate")
        assertTrue("sample rate berbeda hasil berbeda", bedaRate > 0.0005)

        // M/S: side gain 0 membuat kedua kanal sama, 2 melebarkan
        val stereo = campuran(440.0 to 0.3f, detik = 0.5, kananBeda = true)
        val pMs0 = MasterParams(); pMs0.msAktif = true; pMs0.msSideGain = 0f
        val ms0 = MasterEngine.simulatorAdda(stereo, sr, pMs0)
        var selisih = 0f; var i = 0
        while (i + 1 < ms0.size) {
            selisih = maxOf(selisih, abs(ms0[i] - ms0[i + 1])); i += 2
        }
        assertTrue("msSideGain 0 = mono", selisih < 0.001f)
        val pMs2 = MasterParams(); pMs2.msAktif = true; pMs2.msSideGain = 2f
        val pMs1 = MasterParams(); pMs1.msAktif = true; pMs1.msSideGain = 1f
        assertTrue("msSideGain 2 lebih lebar dari 1",
            bedaRel(MasterEngine.simulatorAdda(stereo, sr, pMs2),
                MasterEngine.simulatorAdda(stereo, sr, pMs1)) > 0.05)
    }

    @Test fun loudnessGainLimiterOtomatis() {
        val masuk = nada(1000.0, 1.0, 0.5f)
        val p = netral()
        p.loudnessGainDb = 12f
        p.limiterAktif = false  // limiter tahap akhir mati
        val hasil = MasterEngine.proses(masuk, sr, p)
        println("loudness +12 puncak=${puncak(hasil)} rms=${rms(hasil)}")
        assertTrue("limiter otomatis menahan puncak di ceiling -0,3",
            puncak(hasil) <= 0.967f)
        assertTrue("tetap jauh lebih keras", rms(hasil) > rms(masuk) * 1.7)
        val p0 = netral()
        val hasil0 = MasterEngine.proses(masuk, sr, p0)
        assertTrue("loudness 0 tidak mengubah", abs(rms(hasil0) - rms(masuk)) < 0.001)
    }

    @Test fun eqTitikTambahHapusDanWilayah() {
        val rendah = nada(60.0, 1.0, 0.3f)
        val tinggi = nada(12000.0, 1.0, 0.3f)
        val p = MasterParams(); p.eqAktif = true; p.eqGainDb[0] = 12f
        val rNaik = rms(MasterEngine.eqParametrik(rendah, sr, p)) / rms(rendah)
        val tTetap = rms(MasterEngine.eqParametrik(tinggi, sr, p)) / rms(tinggi)
        println("EQ 60Hz+12: rendah x$rNaik tinggi x$tTetap")
        assertTrue("rendah naik besar", rNaik > 1.7)
        assertTrue("tinggi nyaris tetap", tTetap < 1.3)
        val p2 = MasterParams(); p2.eqAktif = true; p2.eqGainDb[4] = 12f
        val tNaik = rms(MasterEngine.eqParametrik(tinggi, sr, p2)) / rms(tinggi)
        assertTrue("EQ 12000Hz+12 menaikkan tinggi", tNaik > 1.7)

        // Tambah titik baru 300 Hz, lalu hapus lagi
        val tengah = nada(300.0, 1.0, 0.3f)
        val p3 = MasterParams(); p3.eqAktif = true
        val sebelum = rms(MasterEngine.eqParametrik(tengah, sr, p3)) / rms(tengah)
        assertTrue("sebelum titik ditambah nyaris tetap", sebelum in 0.95..1.05)
        p3.eqFreqHz.add(300f); p3.eqGainDb.add(12f)
        val sesudah = rms(MasterEngine.eqParametrik(tengah, sr, p3)) / rms(tengah)
        println("EQ titik tambahan 300Hz x$sesudah")
        assertTrue("titik tambahan bekerja", sesudah > 2.5)
        p3.eqFreqHz.removeAt(p3.eqFreqHz.size - 1)
        p3.eqGainDb.removeAt(p3.eqGainDb.size - 1)
        val dihapus = rms(MasterEngine.eqParametrik(tengah, sr, p3)) / rms(tengah)
        assertTrue("titik dihapus kembali tetap", dihapus in 0.95..1.05)
    }

    @Test fun multibandBypassDanLink() {
        val masuk = campuran(60.0 to 0.8f, 1000.0 to 0.2f, detik = 2.0)
        fun paramsMb(bypass: Boolean, link: Boolean = true): MasterParams {
            val p = MasterParams()
            p.mbAmbangDb.fill(0f); p.mbRasio.fill(1f)
            p.mbAmbangDb[0] = -30f; p.mbRasio[0] = 10f
            p.mbBypass[0] = bypass; p.mbLink = link
            return p
        }
        val aktif = MasterEngine.kompresorMultiband(masuk, sr, paramsMb(false))
        val bypass = MasterEngine.kompresorMultiband(masuk, sr, paramsMb(true))
        val spekMasuk = MasterEngine.analisisSpektrum(masuk, sr)
        val spekAktif = MasterEngine.analisisSpektrum(aktif, sr)
        val spekBypass = MasterEngine.analisisSpektrum(bypass, sr)
        println("multiband sub masuk=${spekMasuk[0]} aktif=${spekAktif[0]} " +
            "bypass=${spekBypass[0]}")
        assertTrue("pita LOW ditekan", spekAktif[0] < spekMasuk[0] - 4f)
        assertTrue("bypass LOW tidak ditekan",
            abs(spekBypass[0] - spekMasuk[0]) < 1f)
        assertTrue("wilayah menengah nyaris sama aktif vs bypass",
            abs(spekAktif[2] - spekBypass[2]) < 1.5f)

        // Link: kanal kanan pelan ikut ditekan detektor kiri keras
        val timpang = FloatArray(sr * 2)
        for (j in 0 until sr) {
            val v = (0.8 * sin(2 * PI * 60 * j / sr)).toFloat()
            timpang[j * 2] = v; timpang[j * 2 + 1] = v * 0.05f
        }
        fun rmsKanan(b: FloatArray): Double {
            var s = 0.0; var c = 0; var j = 1
            while (j < b.size) { s += b[j] * b[j]; c++; j += 2 }
            return sqrt(s / c)
        }
        val link = MasterEngine.kompresorMultiband(timpang, sr, paramsMb(false, true))
        val tanpaLink = MasterEngine.kompresorMultiband(timpang, sr, paramsMb(false, false))
        println("multiband link kanan=${rmsKanan(link)} tanpa=${rmsKanan(tanpaLink)}")
        assertTrue("link menekan kanan mengikuti kiri",
            rmsKanan(link) < rmsKanan(tanpaLink) * 0.5)
    }

    @Test fun driveTabungDensityDanBypass() {
        val masuk = nada(200.0, 1.0, 0.5f)
        fun drive(tabung: Int, jumlah: Float, density: Float): FloatArray {
            val p = MasterParams()
            p.driveTabung = tabung; p.driveJumlah = jumlah; p.driveDensity = density
            return MasterEngine.vintageDrive(masuk, p)
        }
        val ax7 = drive(0, 1f, 2f)
        val el84 = drive(1, 1f, 2f)
        val bedaTabung = bedaRel(ax7, el84)
        println("drive 12AX7 vs EL84 bedaRel=$bedaTabung " +
            "h2 ax7=${energi(ax7, 400.0)} el84=${energi(el84, 400.0)}")
        assertTrue("12AX7 dan EL84 berbeda terukur", bedaTabung > 0.03)
        assertTrue("12AX7 harmonik genap lebih besar",
            energi(ax7, 400.0) > energi(el84, 400.0) * 1.5)
        // Density dan jumlah menaikkan harmonik
        val h3D0 = energi(drive(0, 3f, 0f), 600.0)
        val h3D2 = energi(drive(0, 3f, 2f), 600.0)
        val h3D8 = energi(drive(0, 3f, 8f), 600.0)
        println("drive harmonik3 density 0/2/8 = $h3D0/$h3D2/$h3D8")
        assertTrue("density menaikkan harmonik", h3D0 < h3D2 && h3D2 < h3D8)
        assertTrue("jumlah menaikkan harmonik",
            energi(drive(0, 4f, 2f), 600.0) > energi(drive(0, 0.5f, 2f), 600.0))
        assertTrue("level terjaga kompensasi",
            abs(rms(ax7) - rms(masuk)) < rms(masuk) * 0.1)
        // Bypass di dalam rantai
        val pBypass = netral()
        pBypass.driveAktif = true; pBypass.driveBypass = true
        pBypass.driveJumlah = 4f
        val pAktif = netral()
        pAktif.driveAktif = true; pAktif.driveBypass = false
        pAktif.driveJumlah = 4f
        assertTrue("drive bypass = tanpa drive",
            bedaRel(MasterEngine.proses(masuk, sr, pBypass), masuk) < 0.001)
        assertTrue("drive aktif mengubah bunyi",
            bedaRel(MasterEngine.proses(masuk, sr, pAktif), masuk) > 0.05)
    }

    @Test fun kompresorAmbangRasioAttackRelease() {
        fun paramsComp(ambang: Float, rasio: Float, attack: Float,
                       release: Float, output: Float = 0f): MasterParams {
            val p = MasterParams()
            p.compAktif = true; p.compThreshDb = ambang; p.compRatio = rasio
            p.compAttackMs = attack; p.compReleaseMs = release
            p.compOutputDb = output
            return p
        }
        val masuk = nada(1000.0, 1.0, 0.5f)  // puncak -6 dB
        val hasil = MasterEngine.kompresorBiasa(masuk, sr,
            paramsComp(-18f, 4f, 10f, 100f))
        println("kompresor rms ${rms(masuk)} -> ${rms(hasil)} " +
            "GR=${MasterEngine.gainReductionDb()}")
        assertTrue("di atas ambang ditekan", rms(hasil) < rms(masuk) * 0.6)
        assertTrue("gain reduction terukur -5..-11 dB",
            MasterEngine.gainReductionDb() in -11f..-5f)
        // Rasio lebih besar menekan lebih dalam
        val rasioBesar = MasterEngine.kompresorBiasa(masuk, sr,
            paramsComp(-18f, 20f, 10f, 100f))
        assertTrue("rasio 20 menekan lebih dari rasio 4",
            rms(rasioBesar) < rms(hasil))
        // Di bawah ambang tidak ditekan
        val pelan = nada(1000.0, 1.0, 0.05f)
        val hasilPelan = MasterEngine.kompresorBiasa(pelan, sr,
            paramsComp(-18f, 4f, 10f, 100f))
        assertTrue("di bawah ambang tetap",
            abs(rms(hasilPelan) / rms(pelan) - 1.0) < 0.05)
        assertEquals(0f, MasterEngine.gainReductionDb(), 0.01f)
        // Output gain
        val hasilOutput = MasterEngine.kompresorBiasa(masuk, sr,
            paramsComp(-18f, 4f, 10f, 100f, 6f))
        assertTrue("output +6 dB menggandakan",
            rms(hasilOutput) / rms(hasil) in 1.9..2.1)
        // Attack: cepat menahan awal bunyi keras, lambat membiarkan
        val serang = FloatArray(sr * 2)
        for (j in sr / 2 until sr) {
            val v = (0.8 * sin(2 * PI * 1000 * j / sr)).toFloat()
            serang[j * 2] = v; serang[j * 2 + 1] = v
        }
        val cepat = MasterEngine.kompresorBiasa(serang, sr,
            paramsComp(-18f, 4f, 1f, 100f))
        val lambat = MasterEngine.kompresorBiasa(serang, sr,
            paramsComp(-18f, 4f, 300f, 100f))
        val a0 = sr; val a1 = sr + sr / 10
        println("attack rms awal cepat=${rms(cepat, a0, a1)} " +
            "lambat=${rms(lambat, a0, a1)}")
        assertTrue("attack cepat menahan awal",
            rms(cepat, a0, a1) < rms(lambat, a0, a1) * 0.6)
        // Release: lambat menahan lebih lama sesudah bunyi keras lewat
        val lepas = FloatArray(sr * 2)
        for (j in 0 until sr) {
            val amp = if (j < sr / 3) 0.8 else 0.2
            val v = (amp * sin(2 * PI * 1000 * j / sr)).toFloat()
            lepas[j * 2] = v; lepas[j * 2 + 1] = v
        }
        val relCepat = MasterEngine.kompresorBiasa(lepas, sr,
            paramsComp(-18f, 4f, 1f, 10f))
        val relLambat = MasterEngine.kompresorBiasa(lepas, sr,
            paramsComp(-18f, 4f, 1f, 2000f))
        val r0 = (sr / 3 + sr / 20) * 2; val r1 = (sr / 3 + sr / 5) * 2
        println("release rms cepat=${rms(relCepat, r0, r1)} " +
            "lambat=${rms(relLambat, r0, r1)}")
        assertTrue("release lambat menahan lebih lama",
            rms(relLambat, r0, r1) < rms(relCepat, r0, r1) * 0.7)
    }

    @Test fun hfKompresorMenekanWilayahTinggi() {
        val masuk = campuran(1000.0 to 0.2f, 16000.0 to 0.6f, detik = 1.0)
        val p = MasterParams()
        p.hfAktif = true; p.hfAmbangDb = -30f; p.hfRasio = 8f
        p.hfFrekuensi = 8000f
        val hasil = MasterEngine.kompresorHf(masuk, sr, p)
        val spekMasuk = MasterEngine.analisisSpektrum(masuk, sr)
        val spekHasil = MasterEngine.analisisSpektrum(hasil, sr)
        println("HF tinggi ${spekMasuk[3]} -> ${spekHasil[3]}")
        assertTrue("wilayah tinggi ditekan", spekHasil[3] < spekMasuk[3] - 2f)
        assertTrue("menengah nyaris tetap",
            abs(spekHasil[2] - spekMasuk[2]) < 1f)
        // Nilai bawaan HF juga bekerja pada 16 kHz keras
        val pBawaan = MasterParams(); pBawaan.hfAktif = true
        val hasilBawaan = MasterEngine.kompresorHf(masuk, sr, pBawaan)
        assertTrue("HF bawaan menekan 16 kHz",
            energi(hasilBawaan, 16000.0) < energi(masuk, 16000.0) * 0.92)
    }

    @Test fun limiterThresholdCeilingReleaseQuality() {
        val masuk = nada(1000.0, 1.0, 1.5f)
        assertTrue("ceiling -1 ditahan",
            puncak(MasterEngine.limiter(masuk, sr, -1f)) <= 0.892f)
        assertTrue("ceiling -6 ditahan",
            puncak(MasterEngine.limiter(masuk, sr, -6f)) <= 0.502f)
        fun paramsLim(threshold: Float, ceiling: Float, release: Float,
                      quality: Int = 1): MasterParams {
            val p = MasterParams()
            p.limiterThresholdDb = threshold; p.limiterCeilingDb = ceiling
            p.limiterReleaseMs = release; p.qualityMode = quality
            return p
        }
        val sedang = nada(1000.0, 1.0, 0.9f)
        val threshRendah = puncak(MasterEngine.limiter(sedang, sr,
            paramsLim(-6f, -0.3f, 50f)))
        val threshTinggi = puncak(MasterEngine.limiter(sedang, sr,
            paramsLim(-0.3f, -0.3f, 50f)))
        println("limiter threshold -6 puncak=$threshRendah " +
            "threshold -0,3 puncak=$threshTinggi")
        assertTrue("threshold rendah menekan lebih awal",
            threshRendah < 0.6f && threshTinggi > 0.85f)
        // Release
        val lepas = FloatArray(sr * 2)
        for (j in 0 until sr) {
            val amp = if (j < sr / 3) 1.2 else 0.3
            val v = (amp * sin(2 * PI * 1000 * j / sr)).toFloat()
            lepas[j * 2] = v; lepas[j * 2 + 1] = v
        }
        val relCepat = MasterEngine.limiter(lepas, sr, paramsLim(-0.3f, -0.3f, 5f))
        val relLambat = MasterEngine.limiter(lepas, sr, paramsLim(-0.3f, -0.3f, 2000f))
        val r0 = (sr / 3 + sr / 20) * 2; val r1 = (sr / 3 + sr / 5) * 2
        println("limiter release cepat=${rms(relCepat, r0, r1)} " +
            "lambat=${rms(relLambat, r0, r1)}")
        assertTrue("release lambat menahan lebih lama",
            rms(relLambat, r0, r1) < rms(relCepat, r0, r1) * 0.92)
        // Quality: puncak antar-sampel hanya ditangkap Standard/High
        val antarSampel = nada(12000.0, 0.5, 1.2f, fase = PI / 4)
        val draft = MasterEngine.limiter(antarSampel, sr,
            paramsLim(-0.3f, -0.3f, 50f, 0))
        val standard = MasterEngine.limiter(antarSampel, sr,
            paramsLim(-0.3f, -0.3f, 50f, 1))
        val high = MasterEngine.limiter(antarSampel, sr,
            paramsLim(-0.3f, -0.3f, 50f, 2))
        println("quality puncak draft=${puncak(draft)} " +
            "standard=${puncak(standard)} high=${puncak(high)}")
        assertTrue("Draft ringan membiarkan puncak antar-sampel",
            puncak(draft) > 0.83f)
        assertTrue("Standard menangkap puncak antar-sampel",
            puncak(standard) < puncak(draft) * 0.95f)
        assertTrue("High paling ketat", puncak(high) < puncak(standard))
    }

    @Test fun stereo300MonoDanMeter() {
        val antiFase = nada(440.0, 0.5, 0.4f, kanan = -1f)
        val p300 = MasterParams(); p300.stereoAktif = true; p300.lebarPersen = 300f
        val lebar300 = MasterEngine.lebarStereo(antiFase, p300)
        println("stereo 300 rms ${rms(antiFase)} -> ${rms(lebar300)}")
        assertTrue("lebar 300 tiga kali side", rms(lebar300) > rms(antiFase) * 2.7)
        val p0 = MasterParams(); p0.lebarPersen = 0f
        assertTrue("lebar 0 anti-fase menjadi senyap",
            rms(MasterEngine.lebarStereo(antiFase, p0)) < 0.001)
        val stereo = campuran(440.0 to 0.3f, detik = 0.5, kananBeda = true)
        val mono = MasterEngine.mono(stereo)
        var selisih = 0f; var i = 0
        while (i + 1 < mono.size) {
            selisih = maxOf(selisih, abs(mono[i] - mono[i + 1])); i += 2
        }
        assertTrue("mono kedua kanal sama", selisih < 0.001f)
        // Meter L/R
        val timpang = FloatArray(sr * 2)
        for (j in 0 until sr) {
            timpang[j * 2] = (0.5 * sin(2 * PI * 440 * j / sr)).toFloat()
            timpang[j * 2 + 1] = (0.25 * sin(2 * PI * 440 * j / sr)).toFloat()
        }
        val meter = MasterEngine.meterStereo(timpang)
        println("meter=$meter")
        assertEquals(-6.02f, meter.puncakKiriDb, 0.1f)
        assertEquals(-12.04f, meter.puncakKananDb, 0.1f)
        assertEquals(-9.03f, meter.rmsKiriDb, 0.1f)
        assertEquals(-15.05f, meter.rmsKananDb, 0.1f)
    }

    @Test fun normalizeTargetPlatformDanCeiling() {
        val masuk = campuran(100.0 to 0.05f, 1000.0 to 0.05f, 8000.0 to 0.025f)
        val p = MasterParams()
        p.targetLufs = -14f
        val hasil = MasterEngine.proses(masuk, sr, p)
        val loud = MasterEngine.ukurLoudness(hasil, sr)
        println("normalize -14 hasil LUFS=${loud.integratedLufs} " +
            "puncak=${puncak(hasil)}")
        assertTrue("target -14 tercapai", abs(loud.integratedLufs - (-14f)) < 0.5f)
        assertTrue("puncak di bawah ceiling", puncak(hasil) <= 0.967f)
        // Platform mengubah loudness hasil sesuai targetnya
        fun lufsPlatform(nama: String): Float {
            val pp = MasterParams()
            PresetMastering.terapkanPlatform(pp, nama)
            return MasterEngine.ukurLoudness(
                MasterEngine.proses(masuk, sr, pp), sr).integratedLufs
        }
        assertTrue("Spotify -14", abs(lufsPlatform("Spotify") - (-14f)) < 0.5f)
        assertTrue("Apple Music -16", abs(lufsPlatform("Apple Music") - (-16f)) < 0.5f)
        assertTrue("Club/Loud -8", abs(lufsPlatform("Club/Loud") - (-8f)) < 0.5f)
        // Trek crest tinggi: Normalize tidak menembus ceiling
        val crest = campuran(1000.0 to 0.02f, detik = 3.0)
        for (j in 0 until sr / 100) {
            val v = (0.9 * sin(2 * PI * 1000 * j / sr)).toFloat()
            crest[j * 2] = v; crest[j * 2 + 1] = v
        }
        val pCrest = netral()
        pCrest.limiterAktif = true; pCrest.normalizeAktif = true
        pCrest.targetLufs = -8f
        val hasilCrest = MasterEngine.proses(crest, sr, pCrest)
        println("normalize crest puncak=${puncak(hasilCrest)} " +
            "LUFS=${MasterEngine.ukurLoudness(hasilCrest, sr).integratedLufs}")
        assertTrue("Normalize dibatasi ceiling", puncak(hasilCrest) <= 0.967f)
    }

    @Test fun presetBawaanSemuaBerbedaHasil() {
        val masuk = campuran(60.0 to 0.25f, 250.0 to 0.18f, 1000.0 to 0.18f,
            4000.0 to 0.12f, 12000.0 to 0.08f, kananBeda = true)
        val bawaan = MasterEngine.proses(masuk, sr, MasterParams())
        val hasilDefault = MasterEngine.proses(masuk, sr,
            PresetMastering.presetBawaan("Default"))
        assertTrue("Default persis nilai bawaan",
            bedaRel(hasilDefault, bawaan) < 0.0001)
        for (nama in PresetMastering.PRESET_BAWAAN) {
            if (nama == "Default") continue
            val hasil = MasterEngine.proses(masuk, sr,
                PresetMastering.presetBawaan(nama))
            val beda = bedaRel(hasil, bawaan)
            val lufs = MasterEngine.ukurLoudness(hasil, sr).integratedLufs
            println("preset $nama LUFS=$lufs bedaRel=$beda puncak=${puncak(hasil)}")
            assertTrue("preset $nama berbeda terukur dari Default", beda > 0.03)
        }
    }

    @Test fun fadeInOutBekerja() {
        val masuk = nada(440.0, 1.0, 0.5f)
        val p = MasterParams(); p.fadeInMs = 200; p.fadeOutMs = 200
        val hasil = MasterEngine.terapkanFade(masuk, sr, p)
        println("fade rms awal=${rms(hasil, 0, sr / 5)} " +
            "tengah=${rms(hasil, sr * 4 / 5, sr * 6 / 5)} " +
            "akhir=${rms(hasil, hasil.size - sr / 5)}")
        assertEquals(0f, abs(hasil[0]), 0.001f)
        assertTrue("awal fade jauh lebih pelan",
            rms(hasil, 0, sr / 5) < rms(masuk, 0, sr / 5) * 0.5)
        assertTrue("tengah tidak berubah",
            abs(rms(hasil, sr * 4 / 5, sr * 6 / 5) /
                rms(masuk, sr * 4 / 5, sr * 6 / 5) - 1.0) < 0.02)
        assertTrue("akhir fade jauh lebih pelan",
            rms(hasil, hasil.size - sr / 5) < rms(masuk, masuk.size - sr / 5) * 0.5)
        val tanpaFade = MasterEngine.terapkanFade(masuk, sr, MasterParams())
        assertTrue("fade 0 tidak mengubah", bedaRel(tanpaFade, masuk) < 0.0001)
    }

    @Test fun rantaiUrutanPersis() {
        // LOUDNESS GAIN (limiter otomatis) sebelum EQ: EQ sesudahnya
        // boleh menaikkan puncak melewati ceiling limiter loudness.
        val pEq = netral()
        pEq.loudnessGainDb = 12f; pEq.eqAktif = true; pEq.eqGainDb[0] = 12f
        val hasilEq = MasterEngine.proses(nada(60.0, 1.0, 0.4f), sr, pEq)
        val pTanpaEq = netral(); pTanpaEq.loudnessGainDb = 12f
        val hasilTanpaEq = MasterEngine.proses(nada(60.0, 1.0, 0.4f), sr, pTanpaEq)
        println("urutan loudness->EQ puncak=${puncak(hasilEq)} " +
            "tanpa EQ=${puncak(hasilTanpaEq)}")
        assertTrue("limiter loudness menahan sebelum EQ",
            puncak(hasilTanpaEq) <= 0.967f)
        assertTrue("EQ sesudah limiter loudness menaikkan puncak",
            puncak(hasilEq) > 1.2f)
        // LIMITER sebelum STEREO IMAGER: lebar 300 sesudah limiter
        // menaikkan puncak melewati ceiling.
        val pStereo = netral()
        pStereo.limiterAktif = true; pStereo.stereoAktif = true
        pStereo.lebarPersen = 300f
        val hasilStereo = MasterEngine.proses(
            nada(440.0, 0.5, 0.5f, kanan = -1f), sr, pStereo)
        println("urutan limiter->stereo300 puncak=${puncak(hasilStereo)}")
        assertTrue("stereo sesudah limiter", puncak(hasilStereo) > 1.2f)
        // OUTPUT gain sebelum Normalize: LUFS akhir tetap target.
        val masuk = campuran(100.0 to 0.05f, 1000.0 to 0.05f, 8000.0 to 0.025f)
        val pOutput = MasterParams(); pOutput.outputGainDb = 12f
        val lufs = MasterEngine.ukurLoudness(
            MasterEngine.proses(masuk, sr, pOutput), sr).integratedLufs
        println("urutan output->normalize LUFS=$lufs")
        assertTrue("Normalize sesudah output gain", abs(lufs - (-14f)) < 0.5f)
        // Master mati membypass semua
        val pMati = MasterParams()
        pMati.masterAktif = false; pMati.inputGainDb = 24f
        assertTrue("master mati bypass",
            bedaRel(MasterEngine.proses(masuk, sr, pMati), masuk) < 0.0001)
    }

    @Test fun presetGenreBerbedaHasil() {
        val masuk = campuran(60.0 to 0.3f, 300.0 to 0.2f, 1000.0 to 0.2f,
            10000.0 to 0.1f)
        val elektronik = MasterEngine.proses(masuk, sr,
            PresetMastering.presetGenre("Elektronik"))
        val jazz = MasterEngine.proses(masuk, sr,
            PresetMastering.presetGenre("Jazz"))
        val lE = MasterEngine.ukurLoudness(elektronik, sr).integratedLufs
        val lJ = MasterEngine.ukurLoudness(jazz, sr).integratedLufs
        println("LUFS elektronik=$lE jazz=$lJ")
        assertTrue("elektronik lebih keras dari jazz", lE > lJ + 2f)
    }

    @Test fun saranOtomatisDanReferensi() {
        val gelap = campuran(60.0 to 0.4f, 200.0 to 0.3f, 10000.0 to 0.01f)
        val saran = MasterEngine.saranOtomatis(gelap, sr, "Umum", true)
        println("saran EQ=${saran.eqGainDb}")
        assertTrue("EQ saran diaktifkan", saran.eqAktif)
        assertTrue("treble disarankan naik", saran.eqGainDb[4] > 1f)
        val terang = campuran(60.0 to 0.05f, 1000.0 to 0.2f, 10000.0 to 0.3f)
        val gain = MasterEngine.cocokkanReferensi(gelap, terang, sr)
        assertTrue("salin referensi menaikkan tinggi", gain[4] > 1f)
        assertTrue("salin referensi menurunkan rendah", gain[0] < 0f)
        val p = MasterParams()
        MasterEngine.terapkanGainReferensi(p, gain)
        assertTrue(p.eqAktif)
        assertEquals(listOf(60f, 250f, 1000f, 4000f, 12000f), p.eqFreqHz)
        assertEquals(gain[4], p.eqGainDb[4], 0.001f)
    }

    @Test fun formatWavBenar() {
        val masuk = nada(440.0, 0.1, 0.5f)
        for (bit in listOf(16, 24, 32)) {
            val out = ByteArrayOutputStream()
            PenulisWav.tulis(out, masuk, sr, bit)
            val byte = out.toByteArray()
            val bytePer = bit / 8
            assertEquals("RIFF", String(byte, 0, 4))
            assertEquals("WAVE", String(byte, 8, 4))
            assertEquals(44 + masuk.size * bytePer, byte.size)
            val srTulis = (byte[24].toInt() and 0xFF) or
                ((byte[25].toInt() and 0xFF) shl 8) or
                ((byte[26].toInt() and 0xFF) shl 16) or
                ((byte[27].toInt() and 0xFF) shl 24)
            assertEquals(sr, srTulis)
            assertEquals(bit, (byte[34].toInt() and 0xFF) or
                ((byte[35].toInt() and 0xFF) shl 8))
        }
    }

    @Test fun presetSimpanMuat() {
        val p = PresetMastering.presetGenre("Dangdut")
        p.eqGainDb[0] = 4.5f; p.lebarPersen = 130f
        val q = MasterParams.dariTeks(p.keTeks())
        assertEquals(4.5f, q.eqGainDb[0], 0.001f)
        assertEquals(130f, q.lebarPersen, 0.001f)
        assertEquals(p.targetLufs, q.targetLufs, 0.001f)
    }
}
