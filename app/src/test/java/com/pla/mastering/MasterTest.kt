package com.pla.mastering

import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetMastering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class MasterTest {
    private val sr = 48000

    private fun nada(frek: Double, detik: Double, amp: Float, kananSama: Boolean = true): FloatArray {
        val n = (sr * detik).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (amp * sin(2 * PI * frek * i / sr)).toFloat()
            out[i * 2] = v
            out[i * 2 + 1] = if (kananSama) v else -v
        }
        return out
    }
    private fun campuran(vararg bagian: Pair<Double, Float>): FloatArray {
        val n = sr * 3
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            var v = 0f
            for ((f, a) in bagian) v += (a * sin(2 * PI * f * i / sr)).toFloat()
            out[i * 2] = v; out[i * 2 + 1] = v
        }
        return out
    }
    private fun rms(buf: FloatArray): Double {
        var j = 0.0; for (v in buf) j += v * v
        return sqrt(j / buf.size)
    }
    private fun puncak(buf: FloatArray): Float = buf.maxOf { abs(it) }

    @Test fun targetLufsTercapai() {
        val masuk = campuran(100.0 to 0.2f, 1000.0 to 0.2f, 8000.0 to 0.1f)
        val p = MasterParams()
        p.targetLufs = -14f; p.limiterCeilingDb = -1f
        val hasil = MasterEngine.proses(masuk, sr, p)
        val loud = MasterEngine.ukurLoudness(hasil, sr)
        println("LUFS hasil=${loud.integratedLufs} puncak=${loud.truePeakDb}")
        assertTrue("LUFS ${loud.integratedLufs} dekat -14",
            abs(loud.integratedLufs - (-14f)) < 1.5f)
        assertTrue("puncak di bawah ceiling", puncak(hasil) <= 0.90f)
    }

    @Test fun limiterMenahanPuncak() {
        val masuk = nada(1000.0, 1.0, 1.5f)
        val hasil = MasterEngine.limiter(masuk, sr, -1f)
        println("puncak limiter=${puncak(hasil)}")
        assertTrue(puncak(hasil) <= 0.892f)
        val hasil6 = MasterEngine.limiter(masuk, sr, -6f)
        assertTrue(puncak(hasil6) <= 0.502f)
    }

    @Test fun eqMengubahWilayahnya() {
        val rendah = nada(60.0, 1.0, 0.3f)
        val tinggi = nada(12000.0, 1.0, 0.3f)
        val p = MasterParams(); p.eqGainDb[0] = 12f
        val rNaik = rms(MasterEngine.eqParametrik(rendah, sr, p)) / rms(rendah)
        val tTetap = rms(MasterEngine.eqParametrik(tinggi, sr, p)) / rms(tinggi)
        println("EQ rendah x$rNaik tinggi x$tTetap")
        assertTrue("rendah naik besar", rNaik > 2.0)
        assertTrue("tinggi nyaris tetap", tTetap < 1.3)
        val p2 = MasterParams(); p2.eqGainDb[4] = 12f
        val tNaik = rms(MasterEngine.eqParametrik(tinggi, sr, p2)) / rms(tinggi)
        assertTrue("tinggi naik", tNaik > 1.8)
    }

    @Test fun multibandMenekanPitanya() {
        val masuk = campuran(60.0 to 0.8f, 1000.0 to 0.2f)
        val p = MasterParams()
        p.mbAmbangDb.fill(0f); p.mbRasio.fill(1f)
        p.mbAmbangDb[0] = -30f; p.mbRasio[0] = 10f
        val hasil = MasterEngine.kompresorMultiband(masuk, sr, p)
        val spekMasuk = MasterEngine.analisisSpektrum(masuk, sr)
        val spekHasil = MasterEngine.analisisSpektrum(hasil, sr)
        println("sub ${spekMasuk[0]} -> ${spekHasil[0]}, mid ${spekMasuk[2]} -> ${spekHasil[2]}")
        assertTrue("sub turun", spekHasil[0] < spekMasuk[0] - 4f)
        assertTrue("menengah nyaris tetap", abs(spekHasil[2] - spekMasuk[2]) < 3f)
    }

    @Test fun lebarStereoMonoDanLebar() {
        val masuk = nada(440.0, 0.5, 0.4f, kananSama = false)
        val pMono = MasterParams(); pMono.lebarPersen = 0f
        val mono = MasterEngine.lebarStereo(masuk, pMono)
        var selisih = 0f
        var i = 0
        while (i + 1 < mono.size) { selisih = maxOf(selisih, abs(mono[i] - mono[i + 1])); i += 2 }
        assertTrue("0 persen = mono", selisih < 0.001f)
        val pLebar = MasterParams(); pLebar.lebarPersen = 200f
        val lebar = MasterEngine.lebarStereo(masuk, pLebar)
        assertTrue("200 persen lebih lebar dari masuk", rms(lebar) > rms(masuk) * 1.5)
    }

    @Test fun driveMenambahHarmonik() {
        val masuk = nada(200.0, 1.0, 0.5f)
        val p = MasterParams()
        p.driveAktif = true; p.driveJumlah = 80f
        val hasil = MasterEngine.vintageDrive(masuk, p)
        // Harmonik ke-3 (600 Hz) naik dibanding nada murni
        fun energi(buf: FloatArray, frek: Double): Double {
            var re = 0.0; var im = 0.0
            val n = buf.size / 2
            for (i in 0 until n) {
                val sudut = 2 * PI * frek * i / sr
                re += buf[i * 2] * kotlin.math.cos(sudut)
                im -= buf[i * 2] * sin(sudut)
            }
            return sqrt(re * re + im * im) / n
        }
        val h3Masuk = energi(masuk, 600.0); val h3Hasil = energi(hasil, 600.0)
        println("harmonik3 $h3Masuk -> $h3Hasil")
        assertTrue("harmonik naik", h3Hasil > h3Masuk * 5 + 0.005)
        assertTrue("level terjaga kompensasi", abs(rms(hasil) - rms(masuk)) < rms(masuk) * 0.35)
    }

    @Test fun presetGenreBerbedaHasil() {
        val masuk = campuran(60.0 to 0.3f, 300.0 to 0.2f, 1000.0 to 0.2f, 10000.0 to 0.1f)
        val elektronik = MasterEngine.proses(masuk, sr, PresetMastering.presetGenre("Elektronik"))
        val jazz = MasterEngine.proses(masuk, sr, PresetMastering.presetGenre("Jazz"))
        val lE = MasterEngine.ukurLoudness(elektronik, sr).integratedLufs
        val lJ = MasterEngine.ukurLoudness(jazz, sr).integratedLufs
        println("LUFS elektronik=$lE jazz=$lJ")
        assertTrue("elektronik lebih keras dari jazz", lE > lJ + 2f)
    }

    @Test fun saranOtomatisDanReferensi() {
        val gelap = campuran(60.0 to 0.4f, 200.0 to 0.3f, 10000.0 to 0.01f)
        val saran = MasterEngine.saranOtomatis(gelap, sr, "Umum", true)
        println("saran EQ=${saran.eqGainDb.joinToString()}")
        assertTrue("treble disarankan naik", saran.eqGainDb[4] > 1f)
        val terang = campuran(60.0 to 0.05f, 1000.0 to 0.2f, 10000.0 to 0.3f)
        val gain = MasterEngine.cocokkanReferensi(gelap, terang, sr)
        assertTrue("salin referensi menaikkan tinggi", gain[4] > 1f)
        assertTrue("salin referensi menurunkan rendah", gain[0] < 0f)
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
            val srTulis = (byte[24].toInt() and 0xFF) or ((byte[25].toInt() and 0xFF) shl 8) or
                ((byte[26].toInt() and 0xFF) shl 16) or ((byte[27].toInt() and 0xFF) shl 24)
            assertEquals(sr, srTulis)
            assertEquals(bit, (byte[34].toInt() and 0xFF) or ((byte[35].toInt() and 0xFF) shl 8))
        }
    }

    @Test fun addaDanHfBekerja() {
        val masuk = campuran(1000.0 to 0.2f, 10000.0 to 0.6f)
        val pHf = MasterParams()
        pHf.hfAktif = true; pHf.hfAmbangDb = -30f; pHf.hfRasio = 8f
        val hasilHf = MasterEngine.kompresorHf(masuk, sr, pHf)
        val spekMasuk = MasterEngine.analisisSpektrum(masuk, sr)
        val spekHf = MasterEngine.analisisSpektrum(hasilHf, sr)
        println("HF tinggi ${spekMasuk[3]} -> ${spekHf[3]}")
        assertTrue("wilayah tinggi ditekan", spekHf[3] < spekMasuk[3] - 2f)
        val pAdda = MasterParams()
        pAdda.addaAktif = true; pAdda.addaBitcrush = 80f; pAdda.addaDownsample = 4
        val hasilAdda = MasterEngine.simulatorAdda(nada(1000.0, 0.5, 0.5f), sr, pAdda)
        var beda = 0
        val asli = nada(1000.0, 0.5, 0.5f)
        for (i in asli.indices) if (abs(hasilAdda[i] - asli[i]) > 0.01f) beda++
        assertTrue("bitcrush mengubah bunyi", beda > asli.size / 4)
        // 9 karakter berbeda hasil
        val hasilKarakter = (0..8).map { k ->
            val p = MasterParams(); p.addaAktif = true; p.addaKarakter = k
            rms(MasterEngine.simulatorAdda(campuran(200.0 to 0.3f, 8000.0 to 0.2f), sr, p))
        }
        assertTrue("karakter berbeda-beda", hasilKarakter.distinct().size >= 5)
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
