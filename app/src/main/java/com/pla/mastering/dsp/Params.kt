package com.pla.mastering.dsp

import kotlin.math.pow

/** Setelan rantai mastering PLA Mastering Audio.
 *  Susunan alat mengikuti cara kerja mastering profesional:
 *  EQ parametrik -> kompresor multiband 5 pita -> kompresor HF ->
 *  Vintage Drive -> simulator AD/DA -> lebar stereo + M/S ->
 *  gain loudness -> limiter -> normalisasi target LUFS.
 *  Semua pemrosesan lokal di HP, tanpa login, tanpa unggah. */
class MasterParams {
    // EQ parametrik 5 pita: Rendah, Rendah-Menengah, Menengah,
    // Tinggi-Menengah, Tinggi (gain dB, -15..+15)
    var eqAktif = true
    val eqGainDb = floatArrayOf(0f, 0f, 0f, 0f, 0f)

    // Kompresor multiband 5 pita: LOW, LOW-MID, MID, HIGH-MID, HIGH
    var mbAktif = true
    val mbAmbangDb = floatArrayOf(-18f, -18f, -18f, -18f, -18f)
    val mbRasio = floatArrayOf(2f, 2f, 2f, 2f, 2f)
    val mbGainDb = floatArrayOf(0f, 0f, 0f, 0f, 0f)
    // Titik crossover antar pita (Hz), bisa digeser
    val mbCrossover = floatArrayOf(120f, 400f, 2000f, 6000f)

    // Kompresor frekuensi tinggi (HF)
    var hfAktif = false
    var hfAmbangDb = -20f
    var hfRasio = 3f
    var hfFrekuensi = 6000f
    var hfLepasMs = 120f

    // Vintage Drive: saturasi tabung
    var driveAktif = false
    var driveJumlah = 0f        // 0..100
    var driveKepadatan = 0.5f   // 0..1
    var driveHarmonik = 0.5f    // 0 = genap, 1 = ganjil
    var driveTabung = 0         // 0 = 12AX7, 1 = EL84

    // Simulator AD/DA: 9 karakter konverter
    var addaAktif = false
    var addaKarakter = 0
    var addaAdc = true
    var addaDac = true
    var addaBitDepth = 24       // 16, 24, 32
    var addaDither = true
    var addaNoiseShaping = false
    var addaBitcrush = 0f       // 0..100
    var addaDownsample = 1      // 1, 2, 4, 8

    // Lebar stereo 0..200 persen + M/S
    var lebarPersen = 100f
    var msAktif = false
    var msGainSideDb = 0f

    // Gain loudness + limiter + target LUFS
    var loudnessGainDb = 0f
    var limiterAktif = true
    var limiterCeilingDb = -1.0f   // -12..0 dBTP
    var targetLufsAktif = true
    var targetLufs = -14f
    var platform = "Spotify"

    fun salin(): MasterParams {
        val p = MasterParams()
        p.eqAktif = eqAktif; eqGainDb.copyInto(p.eqGainDb)
        p.mbAktif = mbAktif; mbAmbangDb.copyInto(p.mbAmbangDb)
        mbRasio.copyInto(p.mbRasio); mbGainDb.copyInto(p.mbGainDb)
        mbCrossover.copyInto(p.mbCrossover)
        p.hfAktif = hfAktif; p.hfAmbangDb = hfAmbangDb; p.hfRasio = hfRasio
        p.hfFrekuensi = hfFrekuensi; p.hfLepasMs = hfLepasMs
        p.driveAktif = driveAktif; p.driveJumlah = driveJumlah
        p.driveKepadatan = driveKepadatan; p.driveHarmonik = driveHarmonik
        p.driveTabung = driveTabung
        p.addaAktif = addaAktif; p.addaKarakter = addaKarakter
        p.addaAdc = addaAdc; p.addaDac = addaDac; p.addaBitDepth = addaBitDepth
        p.addaDither = addaDither; p.addaNoiseShaping = addaNoiseShaping
        p.addaBitcrush = addaBitcrush; p.addaDownsample = addaDownsample
        p.lebarPersen = lebarPersen; p.msAktif = msAktif; p.msGainSideDb = msGainSideDb
        p.loudnessGainDb = loudnessGainDb; p.limiterAktif = limiterAktif
        p.limiterCeilingDb = limiterCeilingDb; p.targetLufsAktif = targetLufsAktif
        p.targetLufs = targetLufs; p.platform = platform
        return p
    }

    /** Simpan/muat preset sebagai teks sederhana kunci=nilai. */
    fun keTeks(): String {
        val sb = StringBuilder()
        fun a(k: String, v: Any) { sb.append(k).append('=').append(v).append('\n') }
        a("eqAktif", eqAktif); eqGainDb.forEachIndexed { i, v -> a("eq$i", v) }
        a("mbAktif", mbAktif)
        mbAmbangDb.forEachIndexed { i, v -> a("mbA$i", v) }
        mbRasio.forEachIndexed { i, v -> a("mbR$i", v) }
        mbGainDb.forEachIndexed { i, v -> a("mbG$i", v) }
        mbCrossover.forEachIndexed { i, v -> a("mbX$i", v) }
        a("hfAktif", hfAktif); a("hfAmbangDb", hfAmbangDb); a("hfRasio", hfRasio)
        a("hfFrekuensi", hfFrekuensi); a("hfLepasMs", hfLepasMs)
        a("driveAktif", driveAktif); a("driveJumlah", driveJumlah)
        a("driveKepadatan", driveKepadatan); a("driveHarmonik", driveHarmonik)
        a("driveTabung", driveTabung)
        a("addaAktif", addaAktif); a("addaKarakter", addaKarakter)
        a("addaAdc", addaAdc); a("addaDac", addaDac); a("addaBitDepth", addaBitDepth)
        a("addaDither", addaDither); a("addaNoiseShaping", addaNoiseShaping)
        a("addaBitcrush", addaBitcrush); a("addaDownsample", addaDownsample)
        a("lebarPersen", lebarPersen); a("msAktif", msAktif); a("msGainSideDb", msGainSideDb)
        a("loudnessGainDb", loudnessGainDb); a("limiterAktif", limiterAktif)
        a("limiterCeilingDb", limiterCeilingDb); a("targetLufsAktif", targetLufsAktif)
        a("targetLufs", targetLufs); a("platform", platform)
        return sb.toString()
    }

    companion object {
        fun dariTeks(teks: String): MasterParams {
            val p = MasterParams()
            val m = HashMap<String, String>()
            teks.lines().forEach { baris ->
                val i = baris.indexOf('=')
                if (i > 0) m[baris.substring(0, i)] = baris.substring(i + 1)
            }
            fun b(k: String, d: Boolean) = m[k]?.toBooleanStrictOrNull() ?: d
            fun f(k: String, d: Float) = m[k]?.toFloatOrNull() ?: d
            fun n(k: String, d: Int) = m[k]?.toIntOrNull() ?: d
            p.eqAktif = b("eqAktif", p.eqAktif)
            for (i in 0..4) p.eqGainDb[i] = f("eq$i", p.eqGainDb[i])
            p.mbAktif = b("mbAktif", p.mbAktif)
            for (i in 0..4) {
                p.mbAmbangDb[i] = f("mbA$i", p.mbAmbangDb[i])
                p.mbRasio[i] = f("mbR$i", p.mbRasio[i])
                p.mbGainDb[i] = f("mbG$i", p.mbGainDb[i])
            }
            for (i in 0..3) p.mbCrossover[i] = f("mbX$i", p.mbCrossover[i])
            p.hfAktif = b("hfAktif", p.hfAktif); p.hfAmbangDb = f("hfAmbangDb", p.hfAmbangDb)
            p.hfRasio = f("hfRasio", p.hfRasio); p.hfFrekuensi = f("hfFrekuensi", p.hfFrekuensi)
            p.hfLepasMs = f("hfLepasMs", p.hfLepasMs)
            p.driveAktif = b("driveAktif", p.driveAktif); p.driveJumlah = f("driveJumlah", p.driveJumlah)
            p.driveKepadatan = f("driveKepadatan", p.driveKepadatan)
            p.driveHarmonik = f("driveHarmonik", p.driveHarmonik)
            p.driveTabung = n("driveTabung", p.driveTabung)
            p.addaAktif = b("addaAktif", p.addaAktif); p.addaKarakter = n("addaKarakter", p.addaKarakter)
            p.addaAdc = b("addaAdc", p.addaAdc); p.addaDac = b("addaDac", p.addaDac)
            p.addaBitDepth = n("addaBitDepth", p.addaBitDepth)
            p.addaDither = b("addaDither", p.addaDither)
            p.addaNoiseShaping = b("addaNoiseShaping", p.addaNoiseShaping)
            p.addaBitcrush = f("addaBitcrush", p.addaBitcrush)
            p.addaDownsample = n("addaDownsample", p.addaDownsample)
            p.lebarPersen = f("lebarPersen", p.lebarPersen)
            p.msAktif = b("msAktif", p.msAktif); p.msGainSideDb = f("msGainSideDb", p.msGainSideDb)
            p.loudnessGainDb = f("loudnessGainDb", p.loudnessGainDb)
            p.limiterAktif = b("limiterAktif", p.limiterAktif)
            p.limiterCeilingDb = f("limiterCeilingDb", p.limiterCeilingDb)
            p.targetLufsAktif = b("targetLufsAktif", p.targetLufsAktif)
            p.targetLufs = f("targetLufs", p.targetLufs)
            p.platform = m["platform"] ?: p.platform
            return p
        }
    }
}

object PresetMastering {
    val NAMA_EQ = arrayOf("Rendah", "Rendah-Menengah", "Menengah", "Tinggi-Menengah", "Tinggi")
    val FREK_EQ = floatArrayOf(100f, 300f, 1000f, 4000f, 10000f)
    val NAMA_PITA = arrayOf("LOW", "LOW-MID", "MID", "HIGH-MID", "HIGH")
    val KARAKTER_ADDA = arrayOf(
        "Konsol Inggris — Menengah Padat, Rasa Analog",
        "Tabung Amerika — Hangat dan Tebal",
        "Transparan Modern — Bersih dan Jernih",
        "Pita Analog — Lembut dan Bulat",
        "Solid State — Tegas dan Rapi",
        "Kelas A — Kaya Harmonik",
        "Digital Bersih — Nyaris Tanpa Warna",
        "Konsol Klasik — Vintage dan Berkarakter",
        "Konverter Mastering — Padat dan Musikal"
    )
    /** Platform: nama, target LUFS, ceiling dBTP. */
    val PLATFORM = listOf(
        Triple("Spotify", -14f, -1f),
        Triple("Apple Music", -16f, -1f),
        Triple("YouTube", -14f, -1f),
        Triple("Tidal", -14f, -1f),
        Triple("SoundCloud", -14f, -1f),
        Triple("CD", -9f, -0.3f),
        Triple("Klub", -8f, -0.5f),
        Triple("Siaran", -23f, -1f)
    )
    val GENRE = arrayOf("Umum", "Elektronik", "Hip-Hop", "Rock", "Jazz", "Podcast", "Dangdut", "Akustik")

    /** Preset genre: rantai setelan siap pakai per gaya musik. */
    fun presetGenre(genre: String): MasterParams {
        val p = MasterParams()
        when (genre) {
            "Elektronik" -> {
                p.eqGainDb.setAll(2f, 0f, -1f, 1f, 2f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(3f, 2.5f, 2f, 2f, 2.5f)
                p.lebarPersen = 120f; p.targetLufs = -9f; p.platform = "Klub"
                p.limiterCeilingDb = -0.5f
            }
            "Hip-Hop" -> {
                p.eqGainDb.setAll(3f, 1f, 0f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-22f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(4f, 3f, 2f, 2f, 2f)
                p.lebarPersen = 110f; p.targetLufs = -11f
            }
            "Rock" -> {
                p.eqGainDb.setAll(1.5f, 0.5f, 1f, 1.5f, 1f)
                p.mbAmbangDb.setAll(-18f, -16f, -15f, -15f, -16f)
                p.mbRasio.setAll(2.5f, 2.5f, 2.5f, 2f, 2f)
                p.driveAktif = true; p.driveJumlah = 25f
                p.targetLufs = -11f
            }
            "Jazz" -> {
                p.eqGainDb.setAll(0.5f, 0f, 0f, 0.5f, 1f)
                p.mbAmbangDb.setAll(-14f, -14f, -14f, -14f, -14f)
                p.mbRasio.setAll(1.5f, 1.5f, 1.5f, 1.5f, 1.5f)
                p.targetLufs = -16f; p.platform = "Apple Music"
            }
            "Podcast" -> {
                p.eqGainDb.setAll(-2f, 0f, 2f, 1.5f, 0.5f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(3f, 3f, 3f, 2.5f, 2f)
                p.lebarPersen = 80f; p.targetLufs = -16f
            }
            "Dangdut" -> {
                p.eqGainDb.setAll(2.5f, 1f, 0.5f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -15f, -17f)
                p.mbRasio.setAll(3f, 2.5f, 2f, 2.5f, 2f)
                p.lebarPersen = 115f; p.targetLufs = -12f
            }
            "Akustik" -> {
                p.eqGainDb.setAll(0f, 0f, 0.5f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-16f, -15f, -15f, -15f, -16f)
                p.mbRasio.setAll(2f, 2f, 2f, 2f, 2f)
                p.targetLufs = -14f
            }
            else -> { /* Umum: bawaan seimbang */ }
        }
        return p
    }
}

fun FloatArray.setAll(vararg v: Float) { for (i in indices) if (i < v.size) this[i] = v[i] }
fun dbKeLinear(db: Float): Float = 10f.pow(db / 20f)
fun linearKeDb(x: Float): Float =
    if (x <= 1e-9f) -120f else (20f * kotlin.math.log10(x.toDouble())).toFloat()
