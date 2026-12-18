package com.pla.mastering.dsp

import kotlin.math.abs
import kotlin.math.sqrt

/** Hasil asisten mastering lokal (Analyze Track): setelan siap
 *  diterapkan plus penjelasan konkret berangka tentang genre,
 *  loudness, keseimbangan nada, dan saran perbaikan. Tanpa login
 *  dan tanpa kredit. */
data class SaranAsisten(
    val params: MasterParams,
    val penjelasan: List<String>
)

object AsistenMastering {

    fun analisis(input: FloatArray, sr: Int, genre: String,
                 seimbang: Boolean): SaranAsisten {
        val p = MasterEngine.saranOtomatis(input, sr, genre, seimbang)
        val loud = MasterEngine.ukurLoudness(input, sr)
        val spek = MasterEngine.analisisSpektrum(input, sr)
        val korelasi = korelasiFase(input)
        val lebarKini = lebarStereoTerukur(input)
        val jelas = ArrayList<String>()
        fun angka(v: Float) = String.format("%.1f", v)

        jelas.add("Genre $genre, loudness lagu ${angka(loud.integratedLufs)} LUFS, " +
            "puncak sejati ${angka(loud.truePeakDb)} dBTP, rentang loudness " +
            "${angka(loud.lraLu)} LU.")

        // Keseimbangan nada (tonal balance) -> EQ, sudah dihitung
        // saranOtomatis dan EQ diaktifkan di sana.
        fun gainEq(i: Int) = if (i < p.eqGainDb.size) p.eqGainDb[i] else 0f
        jelas.add("Keseimbangan nada terukur: Sub-Bass ${angka(spek[0])} desibel, " +
            "Bass ${angka(spek[1])} desibel, Menengah ${angka(spek[2])} desibel, " +
            "Tinggi ${angka(spek[3])} desibel. EQ diaktifkan dengan titik " +
            "60 Hz ${angka(gainEq(0))}, 250 Hz ${angka(gainEq(1))}, " +
            "1000 Hz ${angka(gainEq(2))}, 4000 Hz ${angka(gainEq(3))}, " +
            "12000 Hz ${angka(gainEq(4))} desibel supaya seimbang untuk " +
            "genre $genre.")
        if (spek[0] > spek[1] + 3f) {
            jelas.add("Sub-Bass terlalu menonjol dibanding Bass, rawan bergemuruh " +
                "di speaker kecil. Pita LOW kompresor multiband diperketat " +
                "ambang ${angka(p.mbAmbangDb[0] - 3f)} desibel rasio " +
                "${angka(p.mbRasio[0] + 1f)} banding 1.")
            p.mbAmbangDb[0] = (p.mbAmbangDb[0] - 3f).coerceAtLeast(-40f)
            p.mbRasio[0] = (p.mbRasio[0] + 1f).coerceAtMost(10f)
        }
        if (spek[3] > spek[2] - 2f) {
            jelas.add("Wilayah tinggi sangat terang, rawan kasar dan melelahkan " +
                "telinga. Kompresor frekuensi tinggi diaktifkan ambang " +
                "-20 desibel rasio 2 banding 1 fokus 10000 Hz lepas 120 ms.")
            p.hfAktif = true; p.hfAmbangDb = -20f; p.hfRasio = 2f
            p.hfFrekuensi = 10000f; p.hfLepasMs = 120f
        } else if (spek[3] < spek[2] - 14f) {
            jelas.add("Wilayah tinggi redup, lagu terdengar gelap. EQ titik " +
                "12000 Hz dinaikkan ke ${angka(gainEq(4))} desibel dan " +
                "kompresor HF dimatikan.")
            p.hfAktif = false
        }

        // Dinamika -> kompresor multiband
        when {
            loud.lraLu > 12f -> {
                jelas.add("Dinamika sangat lebar (${angka(loud.lraLu)} LU), bagian " +
                    "pelan bisa tenggelam di platform streaming. Rasio kompresor " +
                    "multiband semua pita dinaikkan 0,5.")
                for (i in 0..4) p.mbRasio[i] = (p.mbRasio[i] + 0.5f).coerceAtMost(10f)
            }
            loud.lraLu in 0.1f..4f -> {
                jelas.add("Dinamika sudah rapat (${angka(loud.lraLu)} LU), lagu " +
                    "sudah padat. Rasio kompresor diturunkan 0,5 supaya tidak " +
                    "semakin gepeng.")
                for (i in 0..4) p.mbRasio[i] = (p.mbRasio[i] - 0.5f).coerceAtLeast(1f)
            }
            else -> jelas.add("Dinamika sehat (${angka(loud.lraLu)} LU), " +
                "kompresor multiband dibiarkan pada preset genre.")
        }

        // Stereo -> lebar dan keamanan mono
        when {
            korelasi < 0.2f -> {
                jelas.add("Korelasi fase rendah (${String.format("%.2f", korelasi)}), " +
                    "lagu sangat lebar dan rawan hilang sebagian saat diputar mono. " +
                    "Stereo imager diaktifkan dan lebar diturunkan ke 90 persen.")
                p.stereoAktif = true; p.lebarPersen = 90f
            }
            korelasi > 0.95f && lebarKini < 15f -> {
                jelas.add("Lagu nyaris mono (korelasi " +
                    "${String.format("%.2f", korelasi)}). Stereo imager " +
                    "diaktifkan dan lebar dinaikkan ke 120 persen supaya " +
                    "terasa lebih lapang, tetap aman mono.")
                p.stereoAktif = true; p.lebarPersen = 120f
            }
            else -> jelas.add("Stereo sehat: korelasi fase " +
                "${String.format("%.2f", korelasi)}, lebar terukur " +
                "${angka(lebarKini)} persen. Lebar dibiarkan " +
                "${angka(p.lebarPersen)} persen.")
        }

        // Loudness target dan limiter
        val selisihTarget = p.targetLufs - loud.integratedLufs
        if (abs(selisihTarget) > 1f) {
            jelas.add("Target platform ${p.platform} ${angka(p.targetLufs)} LUFS, " +
                "selisih ${angka(selisihTarget)} LU dari lagu asli. Normalize " +
                "ke target LUFS diaktifkan supaya tidak diturunkan paksa platform.")
        } else {
            jelas.add("Loudness sudah dekat target ${p.platform} " +
                "${angka(p.targetLufs)} LUFS, Normalize dibiarkan aktif " +
                "sebagai pengaman.")
        }
        p.normalizeAktif = true
        p.limiterAktif = true
        p.limiterCeilingDb = if (seimbang) -0.3f else -1.0f
        p.limiterThresholdDb = p.limiterCeilingDb
        p.limiterReleaseMs = 50f
        jelas.add("Limiter threshold dan ceiling dipasang " +
            "${angka(p.limiterCeilingDb)} dB release 50 ms " +
            (if (seimbang) "(mode seimbang)" else "(mode aman)") +
            ", puncak sejati lagu asli ${angka(loud.truePeakDb)} dBTP, supaya " +
            "tidak pecah setelah diubah ke MP3 atau AAC platform.")

        if (genre == "Rock" || genre == "Dangdut") {
            p.driveAktif = true; p.driveBypass = false
            if (p.driveJumlah < 1.5f) p.driveJumlah = 1.5f
            jelas.add("Genre $genre cocok diberi kehangatan tabung: Vintage Drive " +
                "jumlah ${angka(p.driveJumlah)} density ${angka(p.driveDensity)} " +
                "tabung " + (if (p.driveTabung == 0) "12AX7" else "EL84") +
                " dengan kompensasi gain otomatis.")
        }
        return SaranAsisten(p, jelas)
    }

    fun korelasiFase(input: FloatArray): Float {
        var lr = 0.0; var ll = 0.0; var rr = 0.0
        var i = 0
        while (i + 1 < input.size) {
            lr += input[i] * input[i + 1]
            ll += input[i] * input[i]
            rr += input[i + 1] * input[i + 1]
            i += 2
        }
        return if (ll > 0 && rr > 0) (lr / sqrt(ll * rr)).toFloat() else 0f
    }

    /** Lebar terukur: energi Side dibanding Mid, dalam persen. */
    fun lebarStereoTerukur(input: FloatArray): Float {
        var mid = 0.0; var side = 0.0
        var i = 0
        while (i + 1 < input.size) {
            val m = (input[i] + input[i + 1]) / 2f
            val s = (input[i] - input[i + 1]) / 2f
            mid += m * m; side += s * s
            i += 2
        }
        return if (mid > 0) (sqrt(side / mid) * 100).toFloat() else 0f
    }
}
