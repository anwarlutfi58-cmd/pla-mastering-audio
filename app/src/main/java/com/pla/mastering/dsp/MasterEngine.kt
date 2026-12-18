package com.pla.mastering.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/** Biquad RBJ satu kanal. */
class Biquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0
    private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun atur(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        this.b0 = b0 / a0; this.b1 = b1 / a0; this.b2 = b2 / a0
        this.a1 = a1 / a0; this.a2 = a2 / a0
    }
    fun proses(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x.toDouble(); y2 = y1; y1 = y
        return y.toFloat()
    }
    companion object {
        fun peaking(sr: Int, f: Float, q: Float, gainDb: Float): Biquad {
            val w = 2 * PI * f / sr; val alpha = sin(w) / (2 * q)
            val a = 10.0.pow(gainDb / 40.0); val cw = cos(w)
            return Biquad().apply {
                atur(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
            }
        }
        fun lowShelf(sr: Int, f: Float, gainDb: Float): Biquad {
            val w = 2 * PI * f / sr; val a = 10.0.pow(gainDb / 40.0)
            val alpha = sin(w) / 2 * sqrt(2.0); val cw = cos(w)
            val sq = 2 * sqrt(a) * alpha
            return Biquad().apply {
                atur(a * ((a + 1) - (a - 1) * cw + sq), 2 * a * ((a - 1) - (a + 1) * cw),
                    a * ((a + 1) - (a - 1) * cw - sq), (a + 1) + (a - 1) * cw + sq,
                    -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sq)
            }
        }
        fun highShelf(sr: Int, f: Float, gainDb: Float): Biquad {
            val w = 2 * PI * f / sr; val a = 10.0.pow(gainDb / 40.0)
            val alpha = sin(w) / 2 * sqrt(2.0); val cw = cos(w)
            val sq = 2 * sqrt(a) * alpha
            return Biquad().apply {
                atur(a * ((a + 1) + (a - 1) * cw + sq), -2 * a * ((a - 1) + (a + 1) * cw),
                    a * ((a + 1) + (a - 1) * cw - sq), (a + 1) - (a - 1) * cw + sq,
                    2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sq)
            }
        }
        fun lowPass(sr: Int, f: Float, q: Float = 0.7071f): Biquad {
            val w = 2 * PI * f / sr; val alpha = sin(w) / (2 * q); val cw = cos(w)
            return Biquad().apply {
                atur((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
            }
        }
        fun highPass(sr: Int, f: Float, q: Float = 0.7071f): Biquad {
            val w = 2 * PI * f / sr; val alpha = sin(w) / (2 * q); val cw = cos(w)
            return Biquad().apply {
                atur((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
            }
        }
    }
}

/** Hasil ukur loudness gaya BS.1770 / EBU R128. */
data class HasilLoudness(
    val integratedLufs: Float,
    val truePeakDb: Float,
    val lraLu: Float,
    val momentaryMaxLufs: Float,
    val shortTermMaxLufs: Float
)

/** Meter stereo: puncak dan RMS tiap kanal dalam dBFS. */
data class MeterStereo(
    val puncakKiriDb: Float,
    val puncakKananDb: Float,
    val rmsKiriDb: Float,
    val rmsKananDb: Float
)

object MasterEngine {

    // Gain reduction kompresor biasa pada pemrosesan terakhir.
    // Nilai negatif, misalnya -6 berarti ditekan 6 dB.
    @Volatile private var grMaksDb = 0f
    @Volatile private var grAkhirDb = 0f

    /** Gain reduction terbesar (paling negatif) kompresor biasa pada
     *  pemrosesan terakhir lewat [kompresorBiasa] atau [proses]. */
    fun gainReductionDb(): Float = grMaksDb

    /** Gain reduction kompresor biasa pada sampel terakhir pemrosesan
     *  terakhir (negatif atau 0). */
    fun gainReductionTerakhirDb(): Float = grAkhirDb

    /** Proses seluruh trek stereo interleaved; mengembalikan larik baru.
     *
     *  Urutan rantai persis layar acuan:
     *  INPUT (gain + DC offset) -> AD/DA -> LOUDNESS GAIN (di atas
     *  0 dB limiter otomatis aktif pada tahap ini) -> EQ -> MULTIBAND
     *  -> VINTAGE DRIVE -> COMPRESSOR -> HF COMPRESSOR -> LIMITER ->
     *  STEREO IMAGER -> OUTPUT (gain + Normalize ke target LUFS).
     *
     *  Normalize mencapai target LUFS persis selama ruang puncak
     *  cukup; bila limiter aktif gain Normalize dibatasi ceiling
     *  limiter supaya ekspor tidak pecah.
     *  masterAktif=false membypass seluruh rantai. fadeInMs/fadeOutMs
     *  diterapkan terpisah lewat [terapkanFade] saat ekspor, monoCheck
     *  lewat [mono] untuk pratinjau, supaya Normalize tidak digeser
     *  fade dan ekspor tidak ikut menjadi mono. */
    fun proses(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        if (!p.masterAktif) return input.copyOf()
        // INPUT
        var buf = tahapInput(input, sr, p)
        // AD/DA
        if (p.addaAktif) buf = simulatorAdda(buf, sr, p)
        // LOUDNESS GAIN (+ limiter otomatis bila di atas 0)
        if (p.loudnessGainAktif && p.loudnessGainDb != 0f) {
            val g = dbKeLinear(p.loudnessGainDb.coerceIn(0f, 18f))
            for (i in buf.indices) buf[i] *= g
            if (p.loudnessGainDb > 0f) buf = limiter(buf, sr, p)
        }
        // EQ
        if (p.eqAktif) buf = eqParametrik(buf, sr, p)
        // MULTIBAND
        if (p.mbAktif) buf = kompresorMultiband(buf, sr, p)
        // VINTAGE DRIVE
        if (p.driveAktif && !p.driveBypass) buf = vintageDrive(buf, p)
        // COMPRESSOR
        if (p.compAktif) {
            buf = kompresorBiasa(buf, sr, p)
        } else {
            grMaksDb = 0f; grAkhirDb = 0f
        }
        // HF COMPRESSOR
        if (p.hfAktif) buf = kompresorHf(buf, sr, p)
        // LIMITER
        if (p.limiterAktif) buf = limiter(buf, sr, p)
        // STEREO IMAGER
        if (p.stereoAktif) buf = lebarStereo(buf, p)
        // OUTPUT: gain lalu Normalize ke target LUFS
        if (p.outputGainDb != 0f) {
            val g = dbKeLinear(p.outputGainDb.coerceIn(-24f, 24f))
            for (i in buf.indices) buf[i] *= g
        }
        if (p.normalizeAktif) {
            val kini = ukurLoudness(buf, sr).integratedLufs
            if (kini > -70f) {
                var selisih = (p.targetLufs.coerceIn(-60f, 0f) - kini)
                    .coerceIn(-48f, 48f)
                if (selisih > 0f && p.limiterAktif) {
                    // Normalize tidak boleh menembus ceiling limiter:
                    // gain dibatasi ruang puncak yang tersisa supaya
                    // hasil ekspor tidak pecah di atas 0 dBFS. Pada
                    // trek biasa batas ini tidak mengikat dan target
                    // LUFS tercapai persis.
                    var puncak = 0f
                    for (v in buf) if (abs(v) > puncak) puncak = abs(v)
                    if (puncak > 0f) {
                        val ruangDb = p.limiterCeilingDb.coerceIn(-24f, 0f) -
                            linearKeDb(puncak)
                        if (selisih > ruangDb) selisih = ruangDb
                    }
                }
                val g = dbKeLinear(selisih)
                for (i in buf.indices) buf[i] *= g
            }
        }
        return buf
    }

    /** Tahap INPUT: input gain (-24..24 dB) lalu high-pass pembuang
     *  DC offset pada dcFreqHz bila dcOffsetAktif. */
    fun tahapInput(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        var buf = input.copyOf()
        if (p.inputGainDb != 0f) {
            val g = dbKeLinear(p.inputGainDb.coerceIn(-24f, 24f))
            for (i in buf.indices) buf[i] *= g
        }
        if (p.dcOffsetAktif) buf = hapusDcOffset(buf, sr, p.dcFreqHz)
        return buf
    }

    /** Buang DC offset dengan high-pass dua tahap (orde 4) pada
     *  frekuensi [freqHz] (bawaan 15 Hz). */
    fun hapusDcOffset(input: FloatArray, sr: Int, freqHz: Float = 15f): FloatArray {
        val f = freqHz.coerceIn(2f, 200f)
        val hpL = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
        val hpR = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            out[i] = hpL[1].proses(hpL[0].proses(input[i]))
            out[i + 1] = hpR[1].proses(hpR[0].proses(input[i + 1]))
            i += 2
        }
        return out
    }

    /** EQ parametrik dari daftar titik eqFreqHz/eqGainDb.
     *  Titik <=120 Hz berupa low-shelf, >=8000 Hz high-shelf, di
     *  antaranya peaking Q=1. Gain tiap titik dibatasi -12..12 dB.
     *  Titik yang ditambah/dihapus UI langsung ikut diproses. */
    fun eqParametrik(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val jumlah = min(p.eqFreqHz.size, p.eqGainDb.size)
        val titik = ArrayList<Pair<Float, Float>>()
        for (i in 0 until jumlah) {
            val gain = p.eqGainDb[i].coerceIn(-12f, 12f)
            if (gain != 0f) titik.add(p.eqFreqHz[i] to gain)
        }
        if (titik.isEmpty()) return input.copyOf()
        val filterL = titik.map { buatEq(sr, it.first, it.second) }
        val filterR = titik.map { buatEq(sr, it.first, it.second) }
        val out = input.copyOf()
        var i = 0
        while (i + 1 < out.size) {
            var l = out[i]; var r = out[i + 1]
            for (b in filterL.indices) {
                l = filterL[b].proses(l); r = filterR[b].proses(r)
            }
            out[i] = l; out[i + 1] = r; i += 2
        }
        return out
    }

    private fun buatEq(sr: Int, freqHz: Float, gainDb: Float): Biquad {
        val f = freqHz.coerceIn(20f, sr * 0.45f)
        return when {
            f <= 120f -> Biquad.lowShelf(sr, f, gainDb)
            f >= 8000f -> Biquad.highShelf(sr, f, gainDb)
            else -> Biquad.peaking(sr, f, 1.0f, gainDb)
        }
    }

    /** Pisah 5 pita crossover lalu kompres tiap pita sendiri-sendiri.
     *  Pita dengan mbBypass=true lewat tanpa kompresi dan tanpa gain
     *  pita. mbLink=true mengikat detektor kiri/kanan (gain sama
     *  untuk kedua kanal); false berarti tiap kanal sendiri. */
    fun kompresorMultiband(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        // Hemat memori: SATU penampung pita dipakai ulang dan
        // langsung dijumlahkan ke keluaran. Cara lama menampung
        // 5 pita penuh + sisa + berikut sekaligus (7 salinan lagu)
        // sehingga unggah lagu biasa kehabisan memori di HP.
        val out = FloatArray(input.size)
        val pita = FloatArray(input.size)
        var sisa = input.copyOf()
        var batasBawah = 40f
        for (b in 0..3) {
            val f = p.mbCrossover[b].coerceIn(batasBawah, 16000f)
            batasBawah = f * 1.2f
            val lpL = arrayOf(Biquad.lowPass(sr, f), Biquad.lowPass(sr, f))
            val lpR = arrayOf(Biquad.lowPass(sr, f), Biquad.lowPass(sr, f))
            val hpL = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
            val hpR = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
            val berikut = FloatArray(input.size)
            var i = 0
            while (i + 1 < sisa.size) {
                pita[i] = lpL[1].proses(lpL[0].proses(sisa[i]))
                pita[i + 1] = lpR[1].proses(lpR[0].proses(sisa[i + 1]))
                berikut[i] = hpL[1].proses(hpL[0].proses(sisa[i]))
                berikut[i + 1] = hpR[1].proses(hpR[0].proses(sisa[i + 1]))
                i += 2
            }
            sisa = berikut
            if (!p.mbBypass[b]) {
                kompresPita(pita, sr, p.mbAmbangDb[b], p.mbRasio[b],
                    p.mbGainDb[b], p.mbLink)
            }
            for (j in out.indices) out[j] += pita[j]
        }
        if (!p.mbBypass[4]) {
            kompresPita(sisa, sr, p.mbAmbangDb[4], p.mbRasio[4],
                p.mbGainDb[4], p.mbLink)
        }
        for (j in out.indices) out[j] += sisa[j]
        return out
    }

    private fun gainReduksiDb(envDb: Float, ambangDb: Float, rasio: Float): Float {
        if (rasio <= 1f) return 0f
        val lebih = envDb - ambangDb
        val lutut = 6f  // soft knee 6 dB
        return when {
            lebih <= -lutut / 2 -> 0f
            lebih >= lutut / 2 -> -(lebih * (1f - 1f / rasio))
            else -> -((1f - 1f / rasio) *
                (lebih + lutut / 2) * (lebih + lutut / 2) / (2f * lutut))
        }
    }

    private fun kompresPita(buf: FloatArray, sr: Int, ambangDb: Float,
                            rasio: Float, gainDb: Float, link: Boolean) {
        val serang = exp(-1.0 / (0.005 * sr)).toFloat()   // 5 ms
        val lepas = exp(-1.0 / (0.120 * sr)).toFloat()    // 120 ms
        val makeup = dbKeLinear(gainDb)
        var i = 0
        if (link) {
            var env = 0f
            while (i + 1 < buf.size) {
                val puncak = max(abs(buf[i]), abs(buf[i + 1]))
                val koef = if (puncak > env) serang else lepas
                env = koef * env + (1 - koef) * puncak
                val g = dbKeLinear(gainReduksiDb(linearKeDb(env), ambangDb, rasio)) * makeup
                buf[i] *= g; buf[i + 1] *= g
                i += 2
            }
        } else {
            var envL = 0f; var envR = 0f
            while (i + 1 < buf.size) {
                val koefL = if (abs(buf[i]) > envL) serang else lepas
                val koefR = if (abs(buf[i + 1]) > envR) serang else lepas
                envL = koefL * envL + (1 - koefL) * abs(buf[i])
                envR = koefR * envR + (1 - koefR) * abs(buf[i + 1])
                buf[i] *= dbKeLinear(gainReduksiDb(linearKeDb(envL), ambangDb, rasio)) * makeup
                buf[i + 1] *= dbKeLinear(gainReduksiDb(linearKeDb(envR), ambangDb, rasio)) * makeup
                i += 2
            }
        }
    }

    /** Kompresor biasa: threshold/ratio/attack/release/output.
     *  Gain reduction terakhir bisa dibaca lewat [gainReductionDb]. */
    fun kompresorBiasa(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val ambang = p.compThreshDb.coerceIn(-60f, 0f)
        val rasio = p.compRatio.coerceIn(1f, 100f)
        val serang = exp(-1.0 / ((p.compAttackMs.coerceIn(0.1f, 1000f) / 1000.0) * sr)).toFloat()
        val lepas = exp(-1.0 / ((p.compReleaseMs.coerceIn(5f, 5000f) / 1000.0) * sr)).toFloat()
        val keluar = dbKeLinear(p.compOutputDb.coerceIn(-24f, 24f))
        val out = FloatArray(input.size)
        var env = 0f
        var grMaks = 0f
        var grAkhir = 0f
        var i = 0
        while (i + 1 < input.size) {
            val puncak = max(abs(input[i]), abs(input[i + 1]))
            val koef = if (puncak > env) serang else lepas
            env = koef * env + (1 - koef) * puncak
            grAkhir = gainReduksiDb(linearKeDb(env), ambang, rasio)
            if (grAkhir < grMaks) grMaks = grAkhir
            val g = dbKeLinear(grAkhir) * keluar
            out[i] = input[i] * g
            out[i + 1] = input[i + 1] * g
            i += 2
        }
        grMaksDb = grMaks
        grAkhirDb = grAkhir
        return out
    }

    /** Kompresor HF: hanya wilayah di atas frekuensi fokus yang ditekan. */
    fun kompresorHf(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val f = p.hfFrekuensi.coerceIn(1000f, sr * 0.45f)
        val hpL = Biquad.highPass(sr, f); val hpR = Biquad.highPass(sr, f)
        val hf = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            hf[i] = hpL.proses(input[i]); hf[i + 1] = hpR.proses(input[i + 1]); i += 2
        }
        val sebelum = hf.copyOf()
        // Tekan pita HF dengan ambang/rasio/lepas pilihan, lalu ganti
        // bagian HF asli dengan hasil tekanan (selisihnya dikurangkan).
        val lepas = exp(-1.0 / ((p.hfLepasMs.coerceIn(5f, 5000f) / 1000.0) * sr)).toFloat()
        val serang = exp(-1.0 / (0.002 * sr)).toFloat()
        var env = 0f
        i = 0
        while (i + 1 < hf.size) {
            val puncak = max(abs(hf[i]), abs(hf[i + 1]))
            val koef = if (puncak > env) serang else lepas
            env = koef * env + (1 - koef) * puncak
            val g = dbKeLinear(gainReduksiDb(linearKeDb(env), p.hfAmbangDb, p.hfRasio))
            hf[i] *= g; hf[i + 1] *= g
            i += 2
        }
        val out = input.copyOf()
        for (j in out.indices) out[j] += hf[j] - sebelum[j]
        return out
    }

    /** Saturasi tabung Vintage Drive.
     *  driveJumlah 0..10 (bawaan 1), driveDensity 0..8 (bawaan 2)
     *  menaikkan kekuatan dan kepadatan harmonik. 12AX7 lebih
     *  asimetris (harmonik genap, bias besar), EL84 lebih simetris
     *  dan lunak. driveHarmonik mencampur genap (0) dan ganjil (1).
     *  Gain dikompensasi supaya RMS keluar sama dengan RMS masuk. */
    fun vintageDrive(input: FloatArray, p: MasterParams): FloatArray {
        val jumlah = p.driveJumlah.coerceIn(0f, 10f)
        if (jumlah <= 0f) return input.copyOf()
        val density = p.driveDensity.coerceIn(0f, 8f)
        val harmonik = p.driveHarmonik.coerceIn(0f, 1f)
        val tabung = p.driveTabung.coerceIn(0, 1)
        val drive = (1f + jumlah * (0.55f + density * 0.28f)) *
            (if (tabung == 0) 1.15f else 0.8f)
        val bias = if (tabung == 0) 0.22f else 0.05f
        val tanhBias = tanh(bias.toDouble()).toFloat()
        val out = FloatArray(input.size)
        var rmsMasuk = 0.0; var rmsKeluar = 0.0
        for (i in input.indices) {
            val x = input[i]
            val genap = tanh((x * drive + bias).toDouble()).toFloat() - tanhBias
            val ganjil = if (tabung == 0) {
                tanh((x * drive).toDouble()).toFloat()
            } else {
                // EL84: campuran tanh dan soft-clip rasional, lebih lunak.
                val z = x * drive
                0.65f * tanh(z.toDouble()).toFloat() +
                    0.35f * (z / (1f + abs(z))) * 1.4f
            }
            val y = genap * (1f - harmonik) + ganjil * harmonik
            val padat = y * (0.8f + 0.07f * density)
            out[i] = padat
            rmsMasuk += x * x; rmsKeluar += padat * padat
        }
        // Kompensasi gain otomatis: RMS keluar disamakan RMS masuk.
        if (rmsKeluar > 1e-12 && rmsMasuk > 1e-12) {
            val g = sqrt(rmsMasuk / rmsKeluar).toFloat().coerceIn(0.2f, 5f)
            for (i in out.indices) out[i] *= g
        }
        return out
    }

    /** Simulator AD/DA: resample ke addaSampleRate lalu kembali ke
     *  sample rate trek, karakter konverter (3 karakter), kuantisasi
     *  bit depth/dither/bitcrush, dan gain Side M/S bila msAktif.
     *  addaAdc/addaDac menentukan tahap warna konverter yang dipakai;
     *  keduanya mati berarti hanya M/S yang bekerja. */
    fun simulatorAdda(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        var buf = input.copyOf()
        if (p.addaAdc || p.addaDac) {
            val tahap = (if (p.addaAdc) 1 else 0) + (if (p.addaDac) 1 else 0)
            // Warna karakter: saturasi, gain rendah, gain menengah, gain tinggi.
            val warna = arrayOf(
                floatArrayOf(0.03f, 0f, 0f, 0.1f),     // Transparent — Neutral Reference
                floatArrayOf(0.008f, 0f, -0.1f, 0.35f), // Pure Reference
                floatArrayOf(0.20f, 1.2f, 0.6f, 0.8f)   // Urban Punch
            )[p.addaKarakter.coerceIn(0, 2)]
            val target = p.addaSampleRate.coerceIn(8000, 384000)
            fun warnaEq(b: FloatArray): FloatArray {
                val eq = MasterParams()
                eq.eqAktif = true
                eq.eqGainDb[0] = warna[1] / tahap
                eq.eqGainDb[2] = warna[2] / tahap
                eq.eqGainDb[4] = warna[3] / tahap
                return eqParametrik(b, sr, eq)
            }
            if (p.addaAdc) buf = warnaEq(buf)
            // Anti-alias sebelum turun sample rate, dan band-limit
            // sesudah kembali, supaya wilayah di atas Nyquist tujuan
            // sungguh hilang seperti konverter sungguhan.
            if (target < sr) buf = lowPassStereo(buf, sr, target * 0.45f)
            val saturasi = warna[0] * tahap / 2f
            buf = resamplePulangPergi(buf, sr, target) { x ->
                x + saturasi * (tanh((x * 1.8f).toDouble()).toFloat() - x)
            }
            if (target < sr) buf = lowPassStereo(buf, sr, target * 0.45f)
            if (p.addaDac) buf = warnaEq(buf)
            // Bitcrush + downsample
            if (p.addaBitcrush > 0f || p.addaDownsample > 1) {
                val bitEfektif = (16f - p.addaBitcrush.coerceIn(0f, 100f) / 100f * 12f)
                    .coerceAtLeast(2f)
                val langkah = 2f.pow(bitEfektif)
                val tahan = max(1, p.addaDownsample)
                var tahanL = 0f; var tahanR = 0f
                var i = 0; var hitung = 0
                while (i + 1 < buf.size) {
                    if (hitung % tahan == 0) {
                        tahanL = kotlin.math.round(buf[i] * langkah) / langkah
                        tahanR = kotlin.math.round(buf[i + 1] * langkah) / langkah
                    }
                    buf[i] = tahanL; buf[i + 1] = tahanR
                    i += 2; hitung++
                }
            }
            // Kuantisasi bit depth + dither (+ noise shaping sederhana)
            val tingkat = 2f.pow(p.addaBitDepth.coerceIn(2, 32) - 1)
            val acak = Random(12345)
            var galatL = 0f; var galatR = 0f
            var i = 0
            while (i + 1 < buf.size) {
                for (ch in 0..1) {
                    var x = buf[i + ch]
                    if (p.addaNoiseShaping) x -= if (ch == 0) galatL else galatR
                    if (p.addaDither) x += (acak.nextFloat() + acak.nextFloat() - 1f) / tingkat
                    val y = (kotlin.math.round(x * tingkat) / tingkat).coerceIn(-1f, 1f)
                    if (ch == 0) galatL = y - x else galatR = y - x
                    buf[i + ch] = y
                }
                i += 2
            }
        }
        if (p.msAktif) buf = msSide(buf, p.msSideGain)
        return buf
    }

    private fun lowPassStereo(input: FloatArray, sr: Int, freqHz: Float,
                              tahap: Int = 2): FloatArray {
        val f = freqHz.coerceIn(100f, sr * 0.49f)
        val lpL = Array(tahap) { Biquad.lowPass(sr, f) }
        val lpR = Array(tahap) { Biquad.lowPass(sr, f) }
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            var l = input[i]; var r = input[i + 1]
            for (b in 0 until tahap) {
                l = lpL[b].proses(l); r = lpR[b].proses(r)
            }
            out[i] = l; out[i + 1] = r
            i += 2
        }
        return out
    }

    /** Resample ke [target] lalu kembali ke [sr], menerapkan
     *  [prosesTitik] pada sample rate tujuan. Dikerjakan per blok
     *  dengan sampel penjaga supaya sample rate 192000 pada trek
     *  panjang tidak menghabiskan memori HP. */
    private fun resamplePulangPergi(input: FloatArray, sr: Int, target: Int,
                                    prosesTitik: (Float) -> Float): FloatArray {
        if (target == sr) {
            val out = FloatArray(input.size)
            for (i in input.indices) out[i] = prosesTitik(input[i])
            return out
        }
        val frames = input.size / 2
        val out = FloatArray(input.size)
        val blok = 16384
        val jaga = 16
        var awal = 0
        while (awal < frames) {
            val akhir = min(frames, awal + blok)
            val extAwal = max(0, awal - jaga)
            val extAkhir = min(frames, akhir + jaga)
            val seg = input.copyOfRange(extAwal * 2, extAkhir * 2)
            var naik = resampleStereo(seg, sr, target)
            for (i in naik.indices) naik[i] = prosesTitik(naik[i])
            if (target > sr) {
                // Saring alias saturasi pada sample rate tujuan
                // sebelum turun kembali (desimasi konverter).
                naik = lowPassStereo(naik, target, sr * 0.48f, tahap = 1)
            }
            val turun = resampleStereo(naik, target, sr)
            val framesTurun = turun.size / 2
            for (fr in awal until akhir) {
                val idx = (fr - extAwal).coerceIn(0, max(0, framesTurun - 1))
                out[fr * 2] = turun[idx * 2]
                out[fr * 2 + 1] = turun[idx * 2 + 1]
            }
            awal = akhir
        }
        return out
    }

    /** Resample stereo interpolasi kubik Catmull-Rom. */
    private fun resampleStereo(input: FloatArray, dariSr: Int, keSr: Int): FloatArray {
        val frames = input.size / 2
        if (frames == 0) return FloatArray(0)
        val framesKeluar = max(1, (frames.toDouble() * keSr / dariSr).roundToInt())
        val out = FloatArray(framesKeluar * 2)
        fun sampel(frame: Int, ch: Int): Float =
            input[frame.coerceIn(0, frames - 1) * 2 + ch]
        for (i in 0 until framesKeluar) {
            val pos = i.toDouble() * dariSr / keSr
            val dasar = pos.toInt()
            val t = (pos - dasar).toFloat()
            for (ch in 0..1) {
                val p0 = sampel(dasar - 1, ch); val p1 = sampel(dasar, ch)
                val p2 = sampel(dasar + 1, ch); val p3 = sampel(dasar + 2, ch)
                out[i * 2 + ch] = 0.5f * ((2f * p1) + (-p0 + p2) * t +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t * t * t)
            }
        }
        return out
    }

    /** Gain Side M/S: Side dikali [sideGain] (1.00 = tetap). */
    fun msSide(input: FloatArray, sideGain: Float): FloatArray {
        val g = sideGain.coerceIn(0f, 4f)
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            val mid = (input[i] + input[i + 1]) / 2f
            val side = (input[i] - input[i + 1]) / 2f * g
            out[i] = mid + side
            out[i + 1] = mid - side
            i += 2
        }
        return out
    }

    /** Lebar stereo 0..300 persen (100 = tetap, 0 = mono). */
    fun lebarStereo(input: FloatArray, p: MasterParams): FloatArray {
        val lebar = p.lebarPersen.coerceIn(0f, 300f) / 100f
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            val mid = (input[i] + input[i + 1]) / 2f
            val side = (input[i] - input[i + 1]) / 2f * lebar
            out[i] = mid + side
            out[i + 1] = mid - side
            i += 2
        }
        return out
    }

    /** Jadikan mono: kedua kanal sama dengan rata-rata kiri/kanan.
     *  Untuk monoCheck pratinjau dan ekspor mono bila diminta. */
    fun mono(input: FloatArray): FloatArray {
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            val m = (input[i] + input[i + 1]) / 2f
            out[i] = m; out[i + 1] = m
            i += 2
        }
        return out
    }

    /** Fade in/out halus (raised-cosine) sesuai fadeInMs/fadeOutMs.
     *  Diterapkan UI sesudah [proses] saat ekspor/pratinjau. */
    fun terapkanFade(input: FloatArray, sr: Int, p: MasterParams): FloatArray =
        terapkanFade(input, sr, p.fadeInMs, p.fadeOutMs)

    fun terapkanFade(input: FloatArray, sr: Int, fadeInMs: Int,
                     fadeOutMs: Int): FloatArray {
        val out = input.copyOf()
        val frames = out.size / 2
        val masuk = min(frames, max(0, fadeInMs) * sr / 1000)
        val keluar = min(frames, max(0, fadeOutMs) * sr / 1000)
        for (fr in 0 until masuk) {
            val g = (0.5 - 0.5 * cos(PI * fr / masuk)).toFloat()
            out[fr * 2] *= g; out[fr * 2 + 1] *= g
        }
        for (fr in 0 until keluar) {
            val idx = frames - 1 - fr
            val g = (0.5 - 0.5 * cos(PI * fr / keluar)).toFloat()
            out[idx * 2] *= g; out[idx * 2 + 1] *= g
        }
        return out
    }

    /** Meter L/R: puncak dan RMS tiap kanal dalam dBFS. */
    fun meterStereo(input: FloatArray): MeterStereo {
        var puncakL = 0f; var puncakR = 0f
        var jumlahL = 0.0; var jumlahR = 0.0; var frames = 0
        var i = 0
        while (i + 1 < input.size) {
            puncakL = max(puncakL, abs(input[i]))
            puncakR = max(puncakR, abs(input[i + 1]))
            jumlahL += input[i] * input[i]
            jumlahR += input[i + 1] * input[i + 1]
            frames++; i += 2
        }
        if (frames == 0) return MeterStereo(-120f, -120f, -120f, -120f)
        return MeterStereo(
            linearKeDb(puncakL), linearKeDb(puncakR),
            linearKeDb(sqrt(jumlahL / frames).toFloat()),
            linearKeDb(sqrt(jumlahR / frames).toFloat())
        )
    }

    /** Alias singkat [meterStereo]. */
    fun meter(input: FloatArray): MeterStereo = meterStereo(input)

    /** Limiter lookahead sederhana: threshold = ceiling, release
     *  50 ms, kualitas Standard. Puncak tidak melewati ceiling. */
    fun limiter(input: FloatArray, sr: Int, ceilingDb: Float): FloatArray {
        val p = MasterParams()
        p.limiterThresholdDb = ceilingDb
        p.limiterCeilingDb = ceilingDb
        p.limiterReleaseMs = 50f
        p.qualityMode = 1
        return limiter(input, sr, p)
    }

    /** Limiter lookahead threshold/ceiling/release.
     *  Di atas threshold sinyal ditekan rasio 20:1, dan puncak tidak
     *  pernah melewati ceiling. qualityMode menentukan ketegasan
     *  true-peak: Draft lookahead 1 ms tanpa oversample, Standard
     *  5 ms oversample 2x, High 10 ms oversample 4x dengan margin
     *  ceiling tambahan 0,1 dB. */
    fun limiter(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val n = input.size / 2
        if (n == 0) return input.copyOf()
        val ceilingDb = p.limiterCeilingDb.coerceIn(-24f, 0f)
        val thresholdDb = p.limiterThresholdDb.coerceIn(-60f, 0f)
        val kualitas = p.qualityMode.coerceIn(0, 2)
        val look = max(1, (sr * when (kualitas) { 0 -> 0.001; 2 -> 0.010; else -> 0.005 }).toInt())
        val oversample = when (kualitas) { 0 -> 1; 2 -> 4; else -> 2 }
        val ceilingEfektifDb = ceilingDb - if (kualitas == 2) 0.1f else 0f
        val ceiling = dbKeLinear(ceilingEfektifDb)

        // Gain yang dibutuhkan tiap frame dari puncak (termasuk
        // puncak antar-sampel bila oversample).
        val gainPerlu = FloatArray(n) { 1f }
        fun sampel(frame: Int, ch: Int): Float =
            input[frame.coerceIn(0, n - 1) * 2 + ch]
        for (i in 0 until n) {
            var puncak = max(abs(input[i * 2]), abs(input[i * 2 + 1]))
            if (oversample > 1 && i + 1 < n) {
                for (ch in 0..1) {
                    val p0 = sampel(i - 1, ch); val p1 = sampel(i, ch)
                    val p2 = sampel(i + 1, ch); val p3 = sampel(i + 2, ch)
                    for (k in 1 until oversample) {
                        val t = k.toFloat() / oversample
                        val v = 0.5f * ((2f * p1) + (-p0 + p2) * t +
                            (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t +
                            (-p0 + 3f * p1 - 3f * p2 + p3) * t * t * t)
                        if (abs(v) > puncak) puncak = abs(v)
                    }
                }
            }
            if (puncak > 0f) {
                var g = 1f
                val puncakDb = linearKeDb(puncak)
                if (puncakDb > thresholdDb) {
                    val sasaranDb = thresholdDb + (puncakDb - thresholdDb) / 20f
                    g = min(g, dbKeLinear(sasaranDb) / puncak)
                }
                g = min(g, ceiling / puncak)
                gainPerlu[i] = g.coerceIn(0f, 1f)
            }
        }
        // Lookahead: gain frame ini adalah minimum kebutuhan dalam
        // jendela lookahead di depannya (sliding minimum O(n)).
        val gain = FloatArray(n)
        val antre = java.util.ArrayDeque<Int>()
        var kanan = -1
        for (i in 0 until n) {
            val batas = min(n - 1, i + look)
            while (kanan < batas) {
                kanan++
                while (!antre.isEmpty() && gainPerlu[antre.peekLast()!!] >= gainPerlu[kanan])
                    antre.pollLast()
                antre.addLast(kanan)
            }
            while (!antre.isEmpty() && antre.peekFirst()!! < i) antre.pollFirst()
            gain[i] = gainPerlu[antre.peekFirst()!!]
        }
        // Ramp turun halus menuju puncak (dari belakang), supaya
        // gain tidak jatuh mendadak tepat sebelum puncak.
        val langkahMaks = 1f / look
        for (i in n - 2 downTo 0) {
            val batas = gain[i + 1] + langkahMaks
            if (gain[i] > batas) gain[i] = batas
        }
        // Release: gain pulih perlahan sesudah puncak lewat.
        val lepas = exp(-1.0 / ((p.limiterReleaseMs.coerceIn(1f, 5000f) / 1000.0) * sr)).toFloat()
        val out = FloatArray(input.size)
        var gKini = 1f
        for (i in 0 until n) {
            gKini = if (gain[i] < gKini) gain[i]
                else lepas * gKini + (1 - lepas) * gain[i]
            val g = min(gKini, gainPerlu[i])
            out[i * 2] = (input[i * 2] * g).coerceIn(-ceiling, ceiling)
            out[i * 2 + 1] = (input[i * 2 + 1] * g).coerceIn(-ceiling, ceiling)
        }
        return out
    }

    /** Loudness BS.1770: K-weighting (shelf + high-pass), gerbang relatif. */
    fun ukurLoudness(input: FloatArray, sr: Int): HasilLoudness {
        val n = input.size / 2
        if (n == 0) return HasilLoudness(-70f, -70f, 0f, -70f, -70f)
        val shelfL = Biquad.highShelf(sr, 1681f, 4f); val shelfR = Biquad.highShelf(sr, 1681f, 4f)
        val hpL = Biquad.highPass(sr, 38f, 0.5f); val hpR = Biquad.highPass(sr, 38f, 0.5f)
        val daya = DoubleArray(n)
        var puncak = 0f
        for (i in 0 until n) {
            val l = hpL.proses(shelfL.proses(input[i * 2]))
            val r = hpR.proses(shelfR.proses(input[i * 2 + 1]))
            daya[i] = (l * l + r * r).toDouble()
            puncak = max(puncak, max(abs(input[i * 2]), abs(input[i * 2 + 1])))
        }
        fun lufsDariRataDaya(rata: Double): Float =
            if (rata <= 1e-12) -70f else (-0.691 + 10 * kotlin.math.log10(rata)).toFloat()
        // Blok 400 ms tumpang tindih 75% untuk integrated bergate
        val blok = max(1, (0.4 * sr).toInt()); val lompat = max(1, blok / 4)
        val nilaiBlok = ArrayList<Float>()
        var awal = 0
        while (awal + blok <= n) {
            var jumlah = 0.0
            for (i in awal until awal + blok) jumlah += daya[i]
            nilaiBlok.add(lufsDariRataDaya(jumlah / blok))
            awal += lompat
        }
        if (nilaiBlok.isEmpty()) {
            var jumlah = 0.0; for (d in daya) jumlah += d
            nilaiBlok.add(lufsDariRataDaya(jumlah / n))
        }
        val tanpaGate = nilaiBlok.filter { it > -70f }
        val integrated = if (tanpaGate.isEmpty()) -70f else {
            val rataAwal = tanpaGate.map { 10.0.pow(it / 10.0) }.average()
            val ambangRelatif = (10 * kotlin.math.log10(rataAwal) - 10).toFloat()
            val lolos = tanpaGate.filter { it > ambangRelatif }
            if (lolos.isEmpty()) -70f
            else (10 * kotlin.math.log10(lolos.map { 10.0.pow(it / 10.0) }.average())).toFloat()
        }
        // Momentary (400 ms) & short-term (3 dtk) maksimum, LRA dari short-term
        val momentary = nilaiBlok.maxOrNull() ?: -70f
        val blok3 = max(1, 3 * sr)
        val shortTerm = ArrayList<Float>()
        awal = 0
        while (awal + blok3 <= n) {
            var jumlah = 0.0
            for (i in awal until awal + blok3) jumlah += daya[i]
            shortTerm.add(lufsDariRataDaya(jumlah / blok3))
            awal += lompat
        }
        val stMax = shortTerm.maxOrNull() ?: momentary
        val lra = if (shortTerm.size >= 4) {
            val urut = shortTerm.filter { it > -70f }.sorted()
            if (urut.size >= 4) {
                val p10 = urut[(urut.size * 0.10).toInt().coerceIn(0, urut.size - 1)]
                val p95 = urut[(urut.size * 0.95).toInt().coerceIn(0, urut.size - 1)]
                max(0f, p95 - p10)
            } else 0f
        } else 0f
        return HasilLoudness(integrated, linearKeDb(puncak), lra, momentary, stMax)
    }

    /** Energi per wilayah frekuensi untuk analisis spektrum (dB relatif). */
    fun analisisSpektrum(input: FloatArray, sr: Int): FloatArray {
        // Wilayah: Sub-Bass 20-60, Bass 60-250, Menengah 250-4000, Tinggi 4000-20000
        val batas = floatArrayOf(20f, 60f, 250f, 4000f, 20000f)
        val hasil = FloatArray(4)
        for (b in 0..3) {
            val lpL = Biquad.lowPass(sr, batas[b + 1]); val lpR = Biquad.lowPass(sr, batas[b + 1])
            val hpL = Biquad.highPass(sr, batas[b]); val hpR = Biquad.highPass(sr, batas[b])
            var jumlah = 0.0; var hitung = 0
            var i = 0
            while (i + 1 < input.size) {
                val l = hpL.proses(lpL.proses(input[i]))
                val r = hpR.proses(lpR.proses(input[i + 1]))
                jumlah += l * l + r * r; hitung++
                i += 2
            }
            hasil[b] = linearKeDb(sqrt(jumlah / max(1, hitung)).toFloat())
        }
        return hasil
    }

    /** Saran otomatis gaya AI: analisis spektrum + genre, mode aman/seimbang. */
    fun saranOtomatis(input: FloatArray, sr: Int, genre: String, seimbang: Boolean): MasterParams {
        val p = PresetMastering.presetGenre(genre)
        val spektrum = analisisSpektrum(input, sr)
        // Sasaran keseimbangan relatif antar wilayah (dB)
        val sasaran = floatArrayOf(-3f, 0f, -1f, -6f)
        val acuan = spektrum[1]
        val skala = if (seimbang) 0.7f else 0.4f
        // Petakan wilayah ke titik EQ bawaan 60/250/1000/4000/12000 Hz:
        // sub->60, bass->250, menengah->1000+4000, tinggi->12000
        fun koreksi(wilayah: Int): Float {
            val selisih = (sasaran[wilayah] - (spektrum[wilayah] - acuan))
            return (selisih * skala).coerceIn(-6f, 6f)
        }
        while (p.eqGainDb.size < 5) { p.eqFreqHz.add(1000f); p.eqGainDb.add(0f) }
        p.eqGainDb[0] = (p.eqGainDb[0] + koreksi(0)).coerceIn(-12f, 12f)
        p.eqGainDb[1] = (p.eqGainDb[1] + koreksi(1)).coerceIn(-12f, 12f)
        p.eqGainDb[2] = (p.eqGainDb[2] + koreksi(2)).coerceIn(-12f, 12f)
        p.eqGainDb[3] = (p.eqGainDb[3] + koreksi(2) * 0.5f).coerceIn(-12f, 12f)
        p.eqGainDb[4] = (p.eqGainDb[4] + koreksi(3)).coerceIn(-12f, 12f)
        p.eqAktif = true
        // Limiter sesuai mode: seimbang ceiling -0,3, aman -1,0.
        p.limiterAktif = true
        p.limiterCeilingDb = if (seimbang) -0.3f else -1.0f
        p.limiterThresholdDb = p.limiterCeilingDb
        p.normalizeAktif = true
        return p
    }

    /** Salin karakter trek referensi: gain EQ 5 titik mengikuti
     *  selisih spektrum, untuk titik bawaan 60/250/1000/4000/12000 Hz. */
    fun cocokkanReferensi(milik: FloatArray, referensi: FloatArray, sr: Int): FloatArray {
        val a = analisisSpektrum(milik, sr)
        val b = analisisSpektrum(referensi, sr)
        val gain = FloatArray(5)
        gain[0] = ((b[0] - a[0]) * 0.7f).coerceIn(-12f, 12f)
        gain[1] = ((b[1] - a[1]) * 0.7f).coerceIn(-12f, 12f)
        gain[2] = ((b[2] - a[2]) * 0.7f).coerceIn(-12f, 12f)
        gain[3] = ((b[2] - a[2]) * 0.35f + (b[3] - a[3]) * 0.35f).coerceIn(-12f, 12f)
        gain[4] = ((b[3] - a[3]) * 0.7f).coerceIn(-12f, 12f)
        return gain
    }

    /** Terapkan gain hasil [cocokkanReferensi] ke params: daftar EQ
     *  diatur ke 5 titik bawaan dan EQ diaktifkan. */
    fun terapkanGainReferensi(p: MasterParams, gain: FloatArray) {
        p.eqFreqHz.clear(); p.eqGainDb.clear()
        for (i in 0 until 5) {
            p.eqFreqHz.add(PresetMastering.FREK_EQ[i])
            p.eqGainDb.add((if (i < gain.size) gain[i] else 0f).coerceIn(-12f, 12f))
        }
        p.eqAktif = true
    }
}
