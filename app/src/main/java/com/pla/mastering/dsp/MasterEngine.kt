package com.pla.mastering.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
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

object MasterEngine {

    /** Proses seluruh trek stereo interleaved; mengembalikan larik baru. */
    fun proses(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        var buf = input.copyOf()
        if (p.eqAktif) buf = eqParametrik(buf, sr, p)
        if (p.mbAktif) buf = kompresorMultiband(buf, sr, p)
        if (p.hfAktif) buf = kompresorHf(buf, sr, p)
        if (p.driveAktif && p.driveJumlah > 0f) buf = vintageDrive(buf, p)
        if (p.addaAktif) buf = simulatorAdda(buf, sr, p)
        buf = lebarStereo(buf, p)
        if (p.loudnessGainDb != 0f) {
            val g = dbKeLinear(p.loudnessGainDb)
            for (i in buf.indices) buf[i] *= g
        }
        if (p.targetLufsAktif) {
            // Naik/turun ke target LUFS, lalu limiter menahan puncak.
            val kini = ukurLoudness(buf, sr).integratedLufs
            if (kini > -70f) {
                val g = dbKeLinear((p.targetLufs - kini).coerceIn(-24f, 24f))
                for (i in buf.indices) buf[i] *= g
            }
        }
        if (p.limiterAktif) buf = limiter(buf, sr, p.limiterCeilingDb)
        return buf
    }

    fun eqParametrik(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val out = input.copyOf()
        val filterL = Array(5) { i -> buatEq(sr, i, p.eqGainDb[i]) }
        val filterR = Array(5) { i -> buatEq(sr, i, p.eqGainDb[i]) }
        var i = 0
        while (i + 1 < out.size) {
            var l = out[i]; var r = out[i + 1]
            for (b in 0..4) { l = filterL[b].proses(l); r = filterR[b].proses(r) }
            out[i] = l; out[i + 1] = r; i += 2
        }
        return out
    }

    private fun buatEq(sr: Int, band: Int, gainDb: Float): Biquad = when (band) {
        0 -> Biquad.lowShelf(sr, PresetMastering.FREK_EQ[0], gainDb)
        4 -> Biquad.highShelf(sr, PresetMastering.FREK_EQ[4], gainDb)
        else -> Biquad.peaking(sr, PresetMastering.FREK_EQ[band], 1.0f, gainDb)
    }

    /** Pisah 5 pita crossover lalu kompres tiap pita sendiri-sendiri. */
    fun kompresorMultiband(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val n = input.size / 2
        val pita = Array(5) { FloatArray(input.size) }
        // Crossover bertingkat: LOW | sisa -> LOW-MID | sisa -> dst.
        var sisa = input.copyOf()
        for (b in 0..3) {
            // Crossover Linkwitz-Riley orde-4: dua biquad Butterworth
            // bertingkat, jumlah pita rata tanpa lubang fase.
            val f = p.mbCrossover[b].coerceIn(40f, 12000f)
            val lpL = arrayOf(Biquad.lowPass(sr, f), Biquad.lowPass(sr, f))
            val lpR = arrayOf(Biquad.lowPass(sr, f), Biquad.lowPass(sr, f))
            val hpL = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
            val hpR = arrayOf(Biquad.highPass(sr, f), Biquad.highPass(sr, f))
            val berikut = FloatArray(input.size)
            var i = 0
            while (i + 1 < sisa.size) {
                pita[b][i] = lpL[1].proses(lpL[0].proses(sisa[i]))
                pita[b][i + 1] = lpR[1].proses(lpR[0].proses(sisa[i + 1]))
                berikut[i] = hpL[1].proses(hpL[0].proses(sisa[i]))
                berikut[i + 1] = hpR[1].proses(hpR[0].proses(sisa[i + 1]))
                i += 2
            }
            sisa = berikut
        }
        sisa.copyInto(pita[4])
        val out = FloatArray(input.size)
        for (b in 0..4) {
            kompresPita(pita[b], sr, p.mbAmbangDb[b], p.mbRasio[b], p.mbGainDb[b])
            for (i in out.indices) out[i] += pita[b][i]
        }
        return out
    }

    private fun kompresPita(buf: FloatArray, sr: Int, ambangDb: Float, rasio: Float, gainDb: Float) {
        val serang = exp(-1.0 / (0.005 * sr)).toFloat()   // 5 ms
        val lepas = exp(-1.0 / (0.120 * sr)).toFloat()    // 120 ms
        var env = 0f
        val makeup = dbKeLinear(gainDb)
        var i = 0
        while (i + 1 < buf.size) {
            val puncak = max(abs(buf[i]), abs(buf[i + 1]))
            val koef = if (puncak > env) serang else lepas
            env = koef * env + (1 - koef) * puncak
            val envDb = linearKeDb(env)
            var grDb = 0f
            if (envDb > ambangDb && rasio > 1f) {
                grDb = (ambangDb + (envDb - ambangDb) / rasio) - envDb
            }
            val g = dbKeLinear(grDb) * makeup
            buf[i] *= g; buf[i + 1] *= g
            i += 2
        }
    }

    /** Kompresor HF: hanya wilayah di atas frekuensi fokus yang ditekan. */
    fun kompresorHf(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        val hpL = Biquad.highPass(sr, p.hfFrekuensi); val hpR = Biquad.highPass(sr, p.hfFrekuensi)
        val hf = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            hf[i] = hpL.proses(input[i]); hf[i + 1] = hpR.proses(input[i + 1]); i += 2
        }
        val sebelum = hf.copyOf()
        // Tekan pita HF dengan ambang/rasio/lepas pilihan, lalu ganti
        // bagian HF asli dengan hasil tekanan (selisihnya dikurangkan).
        val lepas = exp(-1.0 / ((p.hfLepasMs / 1000.0) * sr)).toFloat()
        val serang = exp(-1.0 / (0.002 * sr)).toFloat()
        var env = 0f
        i = 0
        while (i + 1 < hf.size) {
            val puncak = max(abs(hf[i]), abs(hf[i + 1]))
            val koef = if (puncak > env) serang else lepas
            env = koef * env + (1 - koef) * puncak
            val envDb = linearKeDb(env)
            var grDb = 0f
            if (envDb > p.hfAmbangDb && p.hfRasio > 1f) {
                grDb = (p.hfAmbangDb + (envDb - p.hfAmbangDb) / p.hfRasio) - envDb
            }
            val g = dbKeLinear(grDb)
            hf[i] *= g; hf[i + 1] *= g
            i += 2
        }
        val out = input.copyOf()
        for (j in out.indices) out[j] += hf[j] - sebelum[j]
        return out
    }

    /** Saturasi tabung: harmonik genap/ganjil, kepadatan, kompensasi gain. */
    fun vintageDrive(input: FloatArray, p: MasterParams): FloatArray {
        val drive = 1f + (p.driveJumlah / 100f) * 9f
        val bias = if (p.driveTabung == 0) 0.12f else 0.06f  // 12AX7 lebih asimetris
        val out = FloatArray(input.size)
        var rmsMasuk = 0.0; var rmsKeluar = 0.0
        for (i in input.indices) {
            val x = input[i]
            val genap = tanh((x * drive + bias).toDouble()).toFloat() -
                tanh(bias.toDouble()).toFloat()
            val ganjil = tanh((x * drive).toDouble()).toFloat()
            val y = genap * (1f - p.driveHarmonik) + ganjil * p.driveHarmonik
            val padat = y * (0.7f + 0.6f * p.driveKepadatan)
            out[i] = padat
            rmsMasuk += x * x; rmsKeluar += padat * padat
        }
        // Kompensasi gain otomatis: RMS keluar disamakan RMS masuk.
        if (rmsKeluar > 1e-12 && rmsMasuk > 1e-12) {
            val g = sqrt(rmsMasuk / rmsKeluar).toFloat()
            for (i in out.indices) out[i] *= g
        }
        return out
    }

    /** Simulator AD/DA: karakter konverter + bit depth/dither/bitcrush. */
    fun simulatorAdda(input: FloatArray, sr: Int, p: MasterParams): FloatArray {
        var buf = input.copyOf()
        // Warna karakter: saturasi lembut + kemiringan EQ khas tiap karakter.
        val warna = arrayOf(
            floatArrayOf(0.18f, 0.8f, -0.5f),   // Konsol Inggris: menengah padat
            floatArrayOf(0.25f, 0.4f, -1.0f),   // Tabung Amerika
            floatArrayOf(0.03f, 0f, 0.3f),      // Transparan Modern
            floatArrayOf(0.20f, 0.6f, -1.5f),   // Pita Analog
            floatArrayOf(0.08f, 0.2f, 0f),      // Solid State
            floatArrayOf(0.22f, 0.5f, -0.3f),   // Kelas A
            floatArrayOf(0.01f, 0f, 0.1f),      // Digital Bersih
            floatArrayOf(0.28f, 1.0f, -1.2f),   // Konsol Klasik
            floatArrayOf(0.15f, 0.6f, 0.2f)     // Konverter Mastering
        )[p.addaKarakter.coerceIn(0, 8)]
        if (p.addaAdc || p.addaDac) {
            val tahap = (if (p.addaAdc) 1 else 0) + (if (p.addaDac) 1 else 0)
            repeat(tahap) {
                val eq = MasterParams()
                eq.eqGainDb[2] = warna[1]; eq.eqGainDb[4] = warna[2]
                buf = eqParametrik(buf, sr, eq)
                for (i in buf.indices) {
                    val x = buf[i]
                    buf[i] = x + warna[0] * 0.25f * (tanh((x * 1.6f).toDouble()).toFloat() - x)
                }
            }
        }
        // Bitcrush + downsample
        if (p.addaBitcrush > 0f || p.addaDownsample > 1) {
            val bitEfektif = (16f - p.addaBitcrush / 100f * 12f).coerceAtLeast(2f)
            val langkah = 2f.pow(bitEfektif)
            var tahanL = 0f; var tahanR = 0f
            var i = 0; var hitung = 0
            while (i + 1 < buf.size) {
                if (hitung % p.addaDownsample == 0) {
                    tahanL = (kotlin.math.round(buf[i] * langkah) / langkah)
                    tahanR = (kotlin.math.round(buf[i + 1] * langkah) / langkah)
                }
                buf[i] = tahanL; buf[i + 1] = tahanR
                i += 2; hitung++
            }
        }
        // Kuantisasi bit depth + dither (+ noise shaping sederhana)
        val tingkat = 2f.pow(p.addaBitDepth - 1)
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
        return buf
    }

    /** Lebar stereo 0..200% dan gain Side M/S. */
    fun lebarStereo(input: FloatArray, p: MasterParams): FloatArray {
        val lebar = p.lebarPersen / 100f
        val sideGain = if (p.msAktif) dbKeLinear(p.msGainSideDb) else 1f
        val out = FloatArray(input.size)
        var i = 0
        while (i + 1 < input.size) {
            val mid = (input[i] + input[i + 1]) / 2f
            val side = (input[i] - input[i + 1]) / 2f * lebar * sideGain
            out[i] = mid + side
            out[i + 1] = mid - side
            i += 2
        }
        return out
    }

    /** Limiter lookahead: puncak tidak melewati ceiling. */
    fun limiter(input: FloatArray, sr: Int, ceilingDb: Float): FloatArray {
        val ceiling = dbKeLinear(ceilingDb.coerceIn(-12f, 0f))
        val n = input.size / 2
        val look = max(1, sr / 200)  // 5 ms
        // Gain yang dibutuhkan per sampel, lalu diratakan mundur (lookahead)
        val gain = FloatArray(n) { 1f }
        for (i in 0 until n) {
            val puncak = max(abs(input[i * 2]), abs(input[i * 2 + 1]))
            if (puncak > ceiling) gain[i] = ceiling / puncak
        }
        var gMin = 1f
        for (i in n - 1 downTo 0) {
            gMin = min(gMin, gain[i])
            gain[i] = gMin
            gMin += (1f - gMin) * (1f / look)  // lepas perlahan ke belakang
            if (gMin > 1f) gMin = 1f
        }
        val out = FloatArray(input.size)
        var gKini = 1f
        val lepas = exp(-1.0 / (0.050 * sr)).toFloat()
        for (i in 0 until n) {
            gKini = if (gain[i] < gKini) gain[i] else lepas * gKini + (1 - lepas) * gain[i]
            val g = min(gKini, gain[i])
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
        // Petakan wilayah ke pita EQ: sub->Rendah, bass->Rendah-Menengah,
        // menengah->Menengah+Tinggi-Menengah, tinggi->Tinggi
        fun koreksi(wilayah: Int): Float {
            val selisih = (sasaran[wilayah] - (spektrum[wilayah] - acuan))
            return (selisih * skala).coerceIn(-6f, 6f)
        }
        p.eqGainDb[0] = (p.eqGainDb[0] + koreksi(0)).coerceIn(-15f, 15f)
        p.eqGainDb[1] = (p.eqGainDb[1] + koreksi(1)).coerceIn(-15f, 15f)
        p.eqGainDb[2] = (p.eqGainDb[2] + koreksi(2)).coerceIn(-15f, 15f)
        p.eqGainDb[3] = (p.eqGainDb[3] + koreksi(2) * 0.5f).coerceIn(-15f, 15f)
        p.eqGainDb[4] = (p.eqGainDb[4] + koreksi(3)).coerceIn(-15f, 15f)
        // Limiter aman sesuai mode
        p.limiterCeilingDb = if (seimbang) -1f else -1.5f
        return p
    }

    /** Salin karakter trek referensi: EQ mengikuti selisih spektrum. */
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
}
