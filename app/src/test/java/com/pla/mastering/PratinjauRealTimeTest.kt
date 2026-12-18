package com.pla.mastering

import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PratinjauRealTime
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Bukti pratinjau real time: kontrol diubah di tengah aliran,
 *  blok berikutnya langsung berubah bunyinya terukur, tanpa
 *  berhenti dan tanpa render seluruh trek. */
class PratinjauRealTimeTest {

    private val sr = 48000
    private val blokFrame = 2048

    private fun nada(freqHz: Double, amp: Float, detik: Double,
                     faseAwal: Double = 0.0): FloatArray {
        val frames = (sr * detik).toInt()
        val out = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val v = (amp * sin(2 * PI * freqHz * i / sr + faseAwal)).toFloat()
            out[i * 2] = v; out[i * 2 + 1] = v
        }
        return out
    }

    private fun rms(s: FloatArray): Double {
        var jumlah = 0.0
        for (v in s) jumlah += v * v
        return sqrt(jumlah / maxOf(1, s.size))
    }

    private fun paramsDasar(): MasterParams {
        val p = MasterParams()
        p.addaAktif = false
        p.mbAktif = false
        p.driveAktif = false
        p.normalizeAktif = false
        p.limiterAktif = false
        p.eqAktif = false
        p.stereoAktif = false
        p.loudnessGainDb = 0f
        return p
    }

    /** Alirkan [sumber] per blok; sesudah [blokUbah] blok, parameter
     *  diganti [paramsBaru]. Kembalikan RMS blok sebelum dan sesudah. */
    private fun aliranUbah(sumber: FloatArray, paramsAwal: MasterParams,
                           paramsBaru: MasterParams,
                           blokUbah: Int = 12): Pair<Double, Double> {
        val pratinjau = PratinjauRealTime(sr)
        var rmsSebelum = 0.0
        var rmsSesudah = 0.0
        var blok = 0
        var pos = 0
        while (pos + blokFrame * 2 <= sumber.size) {
            val potong = sumber.copyOfRange(pos, pos + blokFrame * 2)
            val hasil = pratinjau.prosesBlok(
                potong, if (blok < blokUbah) paramsAwal else paramsBaru)
            assertTrue("blok hasil tidak boleh kosong/senyap total",
                hasil.size == potong.size)
            if (blok == blokUbah - 1) rmsSebelum = rms(hasil)
            if (blok == blokUbah + 2) rmsSesudah = rms(hasil)
            pos += blokFrame * 2
            blok++
        }
        return rmsSebelum to rmsSesudah
    }

    @Test
    fun loudnessGainNaikLangsungTerdengarDiTengahAliran() {
        val sumber = nada(1000.0, 0.2f, 2.0)
        val awal = paramsDasar()
        val baru = paramsDasar().apply { loudnessGainDb = 12f }
        val (sebelum, sesudah) = aliranUbah(sumber, awal, baru)
        println("REALTIME loudness gain: RMS sebelum=$sebelum sesudah=$sesudah")
        assertTrue("RMS harus naik jelas sesudah gain +12 dB: " +
            "$sebelum -> $sesudah", sesudah > sebelum * 2.5)
    }

    @Test
    fun eqRendahNaikLangsungMengangkatWilayahRendah() {
        val sumber = nada(60.0, 0.2f, 2.0)
        val awal = paramsDasar()
        val baru = paramsDasar().apply {
            eqAktif = true
            eqGainDb[0] = 12f
        }
        val (sebelum, sesudah) = aliranUbah(sumber, awal, baru)
        println("REALTIME EQ 60Hz +12: RMS sebelum=$sebelum sesudah=$sesudah")
        assertTrue("wilayah rendah harus naik: $sebelum -> $sesudah",
            sesudah > sebelum * 1.8)
    }

    @Test
    fun stereoLebarNolLangsungMenjadiMono() {
        // Kiri nada 500 Hz, kanan senyap: lebar 0% membuat keduanya sama.
        val frames = sr * 2
        val sumber = FloatArray(frames * 2)
        for (i in 0 until frames) {
            sumber[i * 2] = (0.3 * sin(2 * PI * 500.0 * i / sr)).toFloat()
            sumber[i * 2 + 1] = 0f
        }
        val awal = paramsDasar()
        val baru = paramsDasar().apply {
            stereoAktif = true
            lebarPersen = 0f
        }
        val pratinjau = PratinjauRealTime(sr)
        var bedaSebelum = 0.0
        var bedaSesudah = 0.0
        var blok = 0
        var pos = 0
        while (pos + blokFrame * 2 <= sumber.size) {
            val potong = sumber.copyOfRange(pos, pos + blokFrame * 2)
            val hasil = pratinjau.prosesBlok(
                potong, if (blok < 12) awal else baru)
            var beda = 0.0
            var i = 0
            while (i + 1 < hasil.size) {
                beda = maxOf(beda, abs(hasil[i] - hasil[i + 1]).toDouble())
                i += 2
            }
            if (blok == 11) bedaSebelum = beda
            if (blok == 14) bedaSesudah = beda
            pos += blokFrame * 2
            blok++
        }
        println("REALTIME stereo 0%: beda L/R sebelum=$bedaSebelum sesudah=$bedaSesudah")
        assertTrue("sebelumnya L/R berbeda: $bedaSebelum", bedaSebelum > 0.1)
        assertTrue("sesudah lebar 0% L/R sama (mono): $bedaSesudah",
            bedaSesudah < 0.001)
    }

    @Test
    fun ketikKolomStereoTanpaEnterLangsungBerlaku() {
        // Kolom WIDTH diketik pengguna: tiap ketikan sah langsung
        // diteruskan ke parameter (tanpa Enter), blok bunyi
        // berikutnya langsung berubah. Di sini ketikan "0"
        // diterapkan di tengah aliran seperti jalur kolom UI.
        val frames = sr * 2
        val sumber = FloatArray(frames * 2)
        for (i in 0 until frames) {
            sumber[i * 2] = (0.3 * sin(2 * PI * 500.0 * i / sr)).toFloat()
            sumber[i * 2 + 1] = 0f
        }
        val params = paramsDasar().apply {
            stereoAktif = true
            lebarPersen = 100f
        }
        val pratinjau = PratinjauRealTime(sr)
        var bedaSebelumKetik = 0.0
        var bedaSesudahKetik = 0.0
        var blok = 0
        var pos = 0
        while (pos + blokFrame * 2 <= sumber.size) {
            if (blok == 12) {
                // Pengguna mengetik 0 di kolom WIDTH; nilai
                // langsung berlaku tanpa Enter.
                params.lebarPersen = "0".toFloat()
            }
            val potong = sumber.copyOfRange(pos, pos + blokFrame * 2)
            val hasil = pratinjau.prosesBlok(potong, params.salin())
            var beda = 0.0
            var i = 0
            while (i + 1 < hasil.size) {
                beda = maxOf(beda, abs(hasil[i] - hasil[i + 1]).toDouble())
                i += 2
            }
            if (blok == 11) bedaSebelumKetik = beda
            if (blok == 13) bedaSesudahKetik = beda
            pos += blokFrame * 2
            blok++
        }
        println("REALTIME ketik kolom WIDTH 0 tanpa Enter: " +
            "beda L/R sebelum=$bedaSebelumKetik sesudah=$bedaSesudahKetik")
        assertTrue("sebelum ketik L/R berbeda: $bedaSebelumKetik",
            bedaSebelumKetik > 0.1)
        assertTrue("sesudah ketik tanpa Enter langsung mono: " +
            "$bedaSesudahKetik", bedaSesudahKetik < 0.001)
    }

    @Test
    fun limiterCeilingTurunLangsungMenahanPuncak() {
        val sumber = nada(1000.0, 0.9f, 2.0)
        val awal = paramsDasar()
        val baru = paramsDasar().apply {
            limiterAktif = true
            limiterThresholdDb = -12f
            limiterCeilingDb = -12f
        }
        val pratinjau = PratinjauRealTime(sr)
        var puncakSebelum = 0.0
        var puncakSesudah = 0.0
        var blok = 0
        var pos = 0
        while (pos + blokFrame * 2 <= sumber.size) {
            val potong = sumber.copyOfRange(pos, pos + blokFrame * 2)
            val hasil = pratinjau.prosesBlok(
                potong, if (blok < 12) awal else baru)
            val puncak = hasil.maxOf { abs(it) }.toDouble()
            if (blok == 11) puncakSebelum = puncak
            if (blok == 14) puncakSesudah = puncak
            pos += blokFrame * 2
            blok++
        }
        println("REALTIME limiter -12dB: puncak sebelum=$puncakSebelum sesudah=$puncakSesudah")
        assertTrue("puncak awal tinggi: $puncakSebelum", puncakSebelum > 0.7)
        assertTrue("puncak sesudah tertahan ceiling -12 dB: $puncakSesudah",
            puncakSesudah < 0.3)
    }

    @Test
    fun presetBerubahDiTengahAliranLangsungBerbeda() {
        val sumber = nada(200.0, 0.25f, 2.0)
        val awal = paramsDasar()
        // Ibarat preset lain: drive menyala + output gain naik.
        val baru = paramsDasar().apply {
            driveAktif = true
            driveJumlah = 6f
            outputGainDb = 6f
        }
        val (sebelum, sesudah) = aliranUbah(sumber, awal, baru)
        println("REALTIME preset: RMS sebelum=$sebelum sesudah=$sesudah")
        assertTrue("ganti preset di tengah aliran harus terdengar: " +
            "$sebelum -> $sesudah", sesudah > sebelum * 1.5)
    }
}
