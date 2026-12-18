package com.pla.mastering.dsp

import kotlin.math.pow

/** Setelan rantai mastering PLA Mastering Audio.
 *
 *  Susunan alat dan nilai bawaan mengikuti layar mastering yang
 *  menjadi acuan Bos, dengan urutan rantai persis:
 *  INPUT (gain + DC offset) -> AD/DA -> LOUDNESS GAIN -> EQ ->
 *  MULTIBAND -> VINTAGE DRIVE -> COMPRESSOR -> HF COMPRESSOR ->
 *  LIMITER -> STEREO IMAGER -> OUTPUT (gain + Normalize).
 *  Semua pemrosesan lokal di HP, tanpa login, tanpa unggah.
 *
 *  Nama field di berkas ini adalah antarmuka tetap untuk UI:
 *  jangan diganti tanpa mengubah UI pada saat yang sama. */
class MasterParams {
    // ---- INPUT ----
    var inputGainDb = 0f          // -24..24 dB
    var dcOffsetAktif = true      // high-pass pembuang DC offset
    var dcFreqHz = 15f            // frekuensi high-pass DC (Hz)

    // ---- OUTPUT / target ----
    var outputGainDb = 0f         // -24..24 dB
    var targetLufs = -14f         // -60..0 LUFS
    var normalizeAktif = true     // Normalize ke targetLufs
    var qualityMode = 1           // 0 Draft, 1 Standard, 2 High
    var platform = "Custom"

    // ---- AD/DA ----
    var addaAktif = true
    var addaSampleRate = 44100    // 44100/48000/88200/96000/176400/192000
    var addaKarakter = 0          // 0 Transparent, 1 Pure Reference, 2 Urban Punch
    var msSideGain = 1.00f        // pengali Side M/S (1.00 = tetap)
    var msAktif = false
    var addaAdc = true
    var addaDac = true
    var addaBitDepth = 24         // 16, 24, 32
    var addaDither = true
    var addaNoiseShaping = false
    var addaBitcrush = 0f         // 0..100
    var addaDownsample = 1        // 1, 2, 4, 8

    // ---- LOUDNESS GAIN ----
    // Di atas 0 dB limiter otomatis aktif di dalam rantai pada tahap ini.
    var loudnessGainAktif = true
    var loudnessGainDb = 0f       // 0..18 dB

    // ---- EQ parametrik: titik bisa ditambah/dihapus ----
    // eqFreqHz dan eqGainDb selalu sepasang per indeks; UI menambah
    // atau menghapus titik dengan menambah/menghapus keduanya.
    var eqAktif = false
    val eqFreqHz: MutableList<Float> = mutableListOf(60f, 250f, 1000f, 4000f, 12000f)
    val eqGainDb: MutableList<Float> = mutableListOf(0f, 0f, 0f, 0f, 0f)  // -12..12 dB

    // ---- Kompresor multiband 5 pita: LOW, LOW-MID, MID, HIGH-MID, HIGH ----
    var mbAktif = true
    val mbCrossover = floatArrayOf(150f, 800f, 3000f, 10000f)
    val mbAmbangDb = floatArrayOf(-20f, -18f, -16f, -17f, -15f)
    val mbRasio = floatArrayOf(3.0f, 3.5f, 3.0f, 3.0f, 2.5f)
    val mbGainDb = floatArrayOf(0f, 0f, 0f, 0f, 0f)
    val mbBypass = booleanArrayOf(false, false, false, false, false)
    var mbLink = true             // detektor kiri/kanan terikat (stereo link)

    // ---- Vintage Drive: saturasi tabung ----
    var driveAktif = true
    var driveBypass = false
    var driveTabung = 0           // 0 = 12AX7, 1 = EL84
    var driveJumlah = 1f          // jumlah drive, 0..10 (1 = bawaan)
    var driveDensity = 2f         // kepadatan harmonik, skala 0..8
    var driveHarmonik = 0.5f      // 0 = genap, 1 = ganjil

    // ---- Kompresor biasa ----
    var compAktif = false
    var compThreshDb = -18f       // -60..0 dB
    var compRatio = 4f
    var compAttackMs = 10f
    var compReleaseMs = 100f
    var compOutputDb = 0f

    // ---- Kompresor frekuensi tinggi (HF) ----
    var hfAktif = false
    var hfAmbangDb = -18f
    var hfRasio = 1.4f
    var hfFrekuensi = 12000f
    var hfLepasMs = 120f

    // ---- Limiter ----
    var limiterAktif = true
    var limiterThresholdDb = -0.3f
    var limiterCeilingDb = -0.3f
    var limiterReleaseMs = 50f

    // ---- Stereo imager ----
    var stereoAktif = false
    var lebarPersen = 100f        // 0..300 persen

    // ---- Tampilan & pemutaran ----
    var screwsAktif = true        // sekrup hias panel
    var temaGelap = true
    var fadeInMs = 0
    var fadeOutMs = 0
    var monoCheck = false         // dengar mono (pratinjau, bukan ekspor)
    var masterAktif = true        // saklar master: mati = bypass semua
    var loopAktif = false

    // ---- Nama lama (alias), dipertahankan supaya kode lama tetap jalan ----
    /** Alias lama dari [normalizeAktif]. */
    var targetLufsAktif: Boolean
        get() = normalizeAktif
        set(v) { normalizeAktif = v }

    /** Alias lama kepadatan drive skala 0..1; kini [driveDensity] 0..8. */
    var driveKepadatan: Float
        get() = driveDensity / 8f
        set(v) { driveDensity = (v * 8f).coerceIn(0f, 8f) }

    /** Alias lama gain Side dalam dB; kini [msSideGain] pengali linear. */
    var msGainSideDb: Float
        get() = linearKeDb(msSideGain)
        set(v) { msSideGain = dbKeLinear(v) }

    fun salin(): MasterParams {
        val p = MasterParams()
        p.inputGainDb = inputGainDb; p.dcOffsetAktif = dcOffsetAktif
        p.dcFreqHz = dcFreqHz
        p.outputGainDb = outputGainDb; p.targetLufs = targetLufs
        p.normalizeAktif = normalizeAktif; p.qualityMode = qualityMode
        p.platform = platform
        p.addaAktif = addaAktif; p.addaSampleRate = addaSampleRate
        p.addaKarakter = addaKarakter; p.msSideGain = msSideGain
        p.msAktif = msAktif; p.addaAdc = addaAdc; p.addaDac = addaDac
        p.addaBitDepth = addaBitDepth; p.addaDither = addaDither
        p.addaNoiseShaping = addaNoiseShaping; p.addaBitcrush = addaBitcrush
        p.addaDownsample = addaDownsample
        p.loudnessGainAktif = loudnessGainAktif; p.loudnessGainDb = loudnessGainDb
        p.eqAktif = eqAktif
        p.eqFreqHz.clear(); p.eqFreqHz.addAll(eqFreqHz)
        p.eqGainDb.clear(); p.eqGainDb.addAll(eqGainDb)
        p.mbAktif = mbAktif
        mbCrossover.copyInto(p.mbCrossover); mbAmbangDb.copyInto(p.mbAmbangDb)
        mbRasio.copyInto(p.mbRasio); mbGainDb.copyInto(p.mbGainDb)
        mbBypass.copyInto(p.mbBypass); p.mbLink = mbLink
        p.driveAktif = driveAktif; p.driveBypass = driveBypass
        p.driveTabung = driveTabung; p.driveJumlah = driveJumlah
        p.driveDensity = driveDensity; p.driveHarmonik = driveHarmonik
        p.compAktif = compAktif; p.compThreshDb = compThreshDb
        p.compRatio = compRatio; p.compAttackMs = compAttackMs
        p.compReleaseMs = compReleaseMs; p.compOutputDb = compOutputDb
        p.hfAktif = hfAktif; p.hfAmbangDb = hfAmbangDb; p.hfRasio = hfRasio
        p.hfFrekuensi = hfFrekuensi; p.hfLepasMs = hfLepasMs
        p.limiterAktif = limiterAktif; p.limiterThresholdDb = limiterThresholdDb
        p.limiterCeilingDb = limiterCeilingDb; p.limiterReleaseMs = limiterReleaseMs
        p.stereoAktif = stereoAktif; p.lebarPersen = lebarPersen
        p.screwsAktif = screwsAktif; p.temaGelap = temaGelap
        p.fadeInMs = fadeInMs; p.fadeOutMs = fadeOutMs
        p.monoCheck = monoCheck; p.masterAktif = masterAktif
        p.loopAktif = loopAktif
        return p
    }

    /** Simpan preset sebagai teks sederhana kunci=nilai, semua field
     *  termasuk daftar EQ yang berubah ukuran. */
    fun keTeks(): String {
        val sb = StringBuilder()
        fun a(k: String, v: Any) { sb.append(k).append('=').append(v).append('\n') }
        a("inputGainDb", inputGainDb); a("dcOffsetAktif", dcOffsetAktif)
        a("dcFreqHz", dcFreqHz)
        a("outputGainDb", outputGainDb); a("targetLufs", targetLufs)
        a("normalizeAktif", normalizeAktif); a("qualityMode", qualityMode)
        a("platform", platform)
        a("addaAktif", addaAktif); a("addaSampleRate", addaSampleRate)
        a("addaKarakter", addaKarakter); a("msSideGain", msSideGain)
        a("msAktif", msAktif); a("addaAdc", addaAdc); a("addaDac", addaDac)
        a("addaBitDepth", addaBitDepth); a("addaDither", addaDither)
        a("addaNoiseShaping", addaNoiseShaping); a("addaBitcrush", addaBitcrush)
        a("addaDownsample", addaDownsample)
        a("loudnessGainAktif", loudnessGainAktif); a("loudnessGainDb", loudnessGainDb)
        a("eqAktif", eqAktif)
        val jumlahEq = minOf(eqFreqHz.size, eqGainDb.size)
        a("eqJumlah", jumlahEq)
        for (i in 0 until jumlahEq) {
            a("eqF$i", eqFreqHz[i]); a("eqG$i", eqGainDb[i])
            if (i < 5) a("eq$i", eqGainDb[i])  // kunci lama untuk pembaca lama
        }
        a("mbAktif", mbAktif)
        mbCrossover.forEachIndexed { i, v -> a("mbX$i", v) }
        mbAmbangDb.forEachIndexed { i, v -> a("mbA$i", v) }
        mbRasio.forEachIndexed { i, v -> a("mbR$i", v) }
        mbGainDb.forEachIndexed { i, v -> a("mbG$i", v) }
        mbBypass.forEachIndexed { i, v -> a("mbB$i", v) }
        a("mbLink", mbLink)
        a("driveAktif", driveAktif); a("driveBypass", driveBypass)
        a("driveTabung", driveTabung); a("driveJumlah", driveJumlah)
        a("driveDensity", driveDensity); a("driveHarmonik", driveHarmonik)
        a("compAktif", compAktif); a("compThreshDb", compThreshDb)
        a("compRatio", compRatio); a("compAttackMs", compAttackMs)
        a("compReleaseMs", compReleaseMs); a("compOutputDb", compOutputDb)
        a("hfAktif", hfAktif); a("hfAmbangDb", hfAmbangDb); a("hfRasio", hfRasio)
        a("hfFrekuensi", hfFrekuensi); a("hfLepasMs", hfLepasMs)
        a("limiterAktif", limiterAktif); a("limiterThresholdDb", limiterThresholdDb)
        a("limiterCeilingDb", limiterCeilingDb); a("limiterReleaseMs", limiterReleaseMs)
        a("stereoAktif", stereoAktif); a("lebarPersen", lebarPersen)
        a("screwsAktif", screwsAktif); a("temaGelap", temaGelap)
        a("fadeInMs", fadeInMs); a("fadeOutMs", fadeOutMs)
        a("monoCheck", monoCheck); a("masterAktif", masterAktif)
        a("loopAktif", loopAktif)
        // Kunci lama supaya preset tetap terbaca versi aplikasi sebelumnya.
        a("targetLufsAktif", normalizeAktif)
        a("driveKepadatan", driveKepadatan)
        a("msGainSideDb", msGainSideDb)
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

            p.inputGainDb = f("inputGainDb", p.inputGainDb)
            p.dcOffsetAktif = b("dcOffsetAktif", p.dcOffsetAktif)
            p.dcFreqHz = f("dcFreqHz", p.dcFreqHz)
            p.outputGainDb = f("outputGainDb", p.outputGainDb)
            p.targetLufs = f("targetLufs", p.targetLufs)
            p.normalizeAktif = b("normalizeAktif",
                b("targetLufsAktif", p.normalizeAktif))
            p.qualityMode = n("qualityMode", p.qualityMode)
            p.platform = m["platform"] ?: p.platform
            p.addaAktif = b("addaAktif", p.addaAktif)
            p.addaSampleRate = n("addaSampleRate", p.addaSampleRate)
            p.addaKarakter = n("addaKarakter", p.addaKarakter)
            p.msSideGain = if (m.containsKey("msSideGain"))
                f("msSideGain", p.msSideGain)
            else if (m.containsKey("msGainSideDb"))
                dbKeLinear(f("msGainSideDb", 0f))
            else p.msSideGain
            p.msAktif = b("msAktif", p.msAktif)
            p.addaAdc = b("addaAdc", p.addaAdc); p.addaDac = b("addaDac", p.addaDac)
            p.addaBitDepth = n("addaBitDepth", p.addaBitDepth)
            p.addaDither = b("addaDither", p.addaDither)
            p.addaNoiseShaping = b("addaNoiseShaping", p.addaNoiseShaping)
            p.addaBitcrush = f("addaBitcrush", p.addaBitcrush)
            p.addaDownsample = n("addaDownsample", p.addaDownsample)
            p.loudnessGainAktif = b("loudnessGainAktif", p.loudnessGainAktif)
            p.loudnessGainDb = f("loudnessGainDb", p.loudnessGainDb)
            p.eqAktif = b("eqAktif", p.eqAktif)
            val jumlahEq = m["eqJumlah"]?.toIntOrNull()
            if (jumlahEq != null && jumlahEq >= 0) {
                p.eqFreqHz.clear(); p.eqGainDb.clear()
                for (i in 0 until jumlahEq) {
                    p.eqFreqHz.add(f("eqF$i", 1000f))
                    p.eqGainDb.add(f("eqG$i", 0f))
                }
            } else {
                // Format lama: lima gain eq0..eq4 pada frekuensi bawaan.
                for (i in 0 until minOf(5, p.eqGainDb.size))
                    p.eqGainDb[i] = f("eq$i", p.eqGainDb[i])
            }
            p.mbAktif = b("mbAktif", p.mbAktif)
            for (i in 0..3) p.mbCrossover[i] = f("mbX$i", p.mbCrossover[i])
            for (i in 0..4) {
                p.mbAmbangDb[i] = f("mbA$i", p.mbAmbangDb[i])
                p.mbRasio[i] = f("mbR$i", p.mbRasio[i])
                p.mbGainDb[i] = f("mbG$i", p.mbGainDb[i])
                p.mbBypass[i] = b("mbB$i", p.mbBypass[i])
            }
            p.mbLink = b("mbLink", p.mbLink)
            p.driveAktif = b("driveAktif", p.driveAktif)
            p.driveBypass = b("driveBypass", p.driveBypass)
            p.driveTabung = n("driveTabung", p.driveTabung)
            p.driveJumlah = f("driveJumlah", p.driveJumlah)
            p.driveDensity = if (m.containsKey("driveDensity"))
                f("driveDensity", p.driveDensity)
            else if (m.containsKey("driveKepadatan"))
                (f("driveKepadatan", 0.25f) * 8f).coerceIn(0f, 8f)
            else p.driveDensity
            p.driveHarmonik = f("driveHarmonik", p.driveHarmonik)
            p.compAktif = b("compAktif", p.compAktif)
            p.compThreshDb = f("compThreshDb", p.compThreshDb)
            p.compRatio = f("compRatio", p.compRatio)
            p.compAttackMs = f("compAttackMs", p.compAttackMs)
            p.compReleaseMs = f("compReleaseMs", p.compReleaseMs)
            p.compOutputDb = f("compOutputDb", p.compOutputDb)
            p.hfAktif = b("hfAktif", p.hfAktif)
            p.hfAmbangDb = f("hfAmbangDb", p.hfAmbangDb)
            p.hfRasio = f("hfRasio", p.hfRasio)
            p.hfFrekuensi = f("hfFrekuensi", p.hfFrekuensi)
            p.hfLepasMs = f("hfLepasMs", p.hfLepasMs)
            p.limiterAktif = b("limiterAktif", p.limiterAktif)
            p.limiterThresholdDb = f("limiterThresholdDb", p.limiterThresholdDb)
            p.limiterCeilingDb = f("limiterCeilingDb", p.limiterCeilingDb)
            p.limiterReleaseMs = f("limiterReleaseMs", p.limiterReleaseMs)
            p.stereoAktif = b("stereoAktif", p.stereoAktif)
            p.lebarPersen = f("lebarPersen", p.lebarPersen)
            p.screwsAktif = b("screwsAktif", p.screwsAktif)
            p.temaGelap = b("temaGelap", p.temaGelap)
            p.fadeInMs = n("fadeInMs", p.fadeInMs)
            p.fadeOutMs = n("fadeOutMs", p.fadeOutMs)
            p.monoCheck = b("monoCheck", p.monoCheck)
            p.masterAktif = b("masterAktif", p.masterAktif)
            p.loopAktif = b("loopAktif", p.loopAktif)
            return p
        }
    }
}

object PresetMastering {
    val NAMA_EQ = arrayOf("Rendah", "Rendah-Menengah", "Menengah",
        "Tinggi-Menengah", "Tinggi")
    val FREK_EQ = floatArrayOf(60f, 250f, 1000f, 4000f, 12000f)
    val NAMA_PITA = arrayOf("LOW", "LOW-MID", "MID", "HIGH-MID", "HIGH")
    /** Rentang tiap pita multiband (Hz): bawah..atas. */
    val RENTANG_PITA = arrayOf(
        20f..150f, 150f..800f, 800f..3000f, 3000f..10000f, 10000f..20000f
    )
    val KARAKTER_ADDA = arrayOf(
        "Transparent — Neutral Reference",
        "Pure Reference",
        "Urban Punch"
    )
    val SAMPLE_RATE_ADDA = intArrayOf(44100, 48000, 88200, 96000, 176400, 192000)
    val NAMA_KUALITAS = arrayOf("Draft", "Standard", "High")
    val TABUNG_DRIVE = arrayOf("12AX7", "EL84")
    /** Platform: nama, target LUFS, ceiling dB. Urutan persis layar acuan. */
    val PLATFORM = listOf(
        Triple("Custom", -14f, -0.3f),
        Triple("Spotify", -14f, -0.3f),
        Triple("Apple Music", -16f, -0.3f),
        Triple("iTunes", -16f, -0.3f),
        Triple("YouTube", -14f, -0.3f),
        Triple("Tidal", -14f, -0.3f),
        Triple("SoundCloud", -14f, -0.3f),
        Triple("CD Medium", -9f, -0.3f),
        Triple("Club/Loud", -8f, -0.3f)
    )

    /** Terapkan platform ke params: nama, target LUFS, dan ceiling
     *  (threshold limiter mengikuti ceiling). Mengembalikan false
     *  bila nama platform tidak dikenal. */
    fun terapkanPlatform(p: MasterParams, nama: String): Boolean {
        val plat = PLATFORM.firstOrNull { it.first == nama } ?: return false
        p.platform = plat.first
        p.targetLufs = plat.second
        p.limiterCeilingDb = plat.third
        p.limiterThresholdDb = plat.third
        return true
    }

    /** 20 preset bawaan, urutan persis layar acuan. */
    val PRESET_BAWAAN = listOf(
        "Default", "Mastering", "Loud", "Warm", "Bright", "Vintage",
        "Punchy", "Smooth", "Aggressive", "Clean", "Deep", "Crisp",
        "Wide", "Intimate", "Epic", "Modern", "Rock", "Electronic",
        "Acoustic", "Cinematic"
    )

    /** Preset bawaan: tiap nama setelan sungguhan yang berbeda,
     *  Default persis nilai bawaan MasterParams. Nama tak dikenal
     *  mengembalikan Default. */
    fun presetBawaan(nama: String): MasterParams {
        val p = MasterParams()
        fun eq(vararg gain: Float) {
            p.eqAktif = true; p.eqGainDb.setAll(*gain)
        }
        fun target(platform: String, lufs: Float) {
            p.platform = platform; p.targetLufs = lufs
        }
        fun lebar(persen: Float) { p.stereoAktif = true; p.lebarPersen = persen }
        fun kompresor(ambang: Float, rasio: Float, serang: Float,
                      lepas: Float, keluar: Float = 0f) {
            p.compAktif = true; p.compThreshDb = ambang; p.compRatio = rasio
            p.compAttackMs = serang; p.compReleaseMs = lepas
            p.compOutputDb = keluar
        }
        when (nama) {
            "Default" -> { /* nilai bawaan persis */ }
            "Mastering" -> {
                eq(1f, 0.5f, 0f, 0.5f, 1f)
                kompresor(-18f, 2.5f, 10f, 120f, 0.5f)
                p.driveJumlah = 1.2f; lebar(110f)
            }
            "Loud" -> {
                eq(2f, 0f, 0.5f, 1.5f, 2f)
                p.loudnessGainDb = 6f
                p.mbRasio.setAll(4f, 4f, 3.5f, 3.5f, 3f)
                kompresor(-20f, 4f, 5f, 80f, 1f)
                p.driveJumlah = 2f; p.driveDensity = 3f
                target("Club/Loud", -8f)
            }
            "Warm" -> {
                eq(2.5f, 1.5f, 0f, -1f, -2f)
                p.driveTabung = 0; p.driveJumlah = 2.5f
                p.driveDensity = 4f; p.driveHarmonik = 0.25f
                p.hfAktif = true; p.hfAmbangDb = -20f; p.hfRasio = 1.8f
                p.hfFrekuensi = 10000f
                target("Custom", -15f)
            }
            "Bright" -> {
                eq(-1f, 0f, 0.5f, 2f, 3.5f)
                p.driveJumlah = 0.5f; p.driveDensity = 1f
                p.addaKarakter = 1
            }
            "Vintage" -> {
                eq(1.5f, 1f, 0.5f, -0.5f, -2.5f)
                p.driveTabung = 1; p.driveJumlah = 3f
                p.driveDensity = 5f; p.driveHarmonik = 0.3f
                kompresor(-16f, 3f, 30f, 200f)
                target("Apple Music", -16f)
            }
            "Punchy" -> {
                eq(2f, 0f, 1f, 1f, 0.5f)
                p.mbAmbangDb[0] = -24f; p.mbRasio[0] = 4f; p.mbGainDb[0] = 1f
                kompresor(-16f, 4f, 5f, 80f, 1f)
                p.driveJumlah = 2f; p.driveDensity = 3f
                p.loudnessGainDb = 3f; p.addaKarakter = 2
                target("Custom", -12f)
            }
            "Smooth" -> {
                eq(0.5f, 0f, -1f, -1.5f, -1f)
                p.hfAktif = true; p.hfAmbangDb = -20f; p.hfRasio = 2f
                p.hfFrekuensi = 10000f; p.hfLepasMs = 150f
                kompresor(-18f, 2f, 20f, 250f)
                p.driveJumlah = 0.7f; p.driveDensity = 1.5f
                target("Custom", -15f)
            }
            "Aggressive" -> {
                eq(3f, -1f, 1.5f, 2.5f, 2f)
                p.loudnessGainDb = 8f
                p.mbRasio.setAll(4.5f, 4f, 4f, 4f, 3.5f)
                kompresor(-20f, 6f, 3f, 60f, 1.5f)
                p.driveTabung = 1; p.driveJumlah = 4f; p.driveDensity = 6f
                target("CD Medium", -9f)
            }
            "Clean" -> {
                eq(0.5f, 0f, 0f, 0.5f, 1f)
                p.driveBypass = true
                p.mbRasio.setAll(1.8f, 1.8f, 1.8f, 1.8f, 1.8f)
                p.addaKarakter = 1
                target("Apple Music", -16f)
            }
            "Deep" -> {
                eq(4f, 2f, 0f, -1f, -1f)
                p.mbAmbangDb[0] = -22f; p.mbGainDb[0] = 2f
                p.driveJumlah = 1.5f; lebar(90f)
            }
            "Crisp" -> {
                eq(-0.5f, 0f, 1f, 2.5f, 3f)
                p.hfAktif = true; p.hfAmbangDb = -16f; p.hfRasio = 1.4f
                p.hfFrekuensi = 12000f
                p.driveJumlah = 0.8f; p.driveDensity = 1.5f
                target("Custom", -13f)
            }
            "Wide" -> {
                eq(1f, 0f, -0.5f, 1f, 1.5f)
                lebar(180f); p.msAktif = true; p.msSideGain = 1.4f
            }
            "Intimate" -> {
                eq(1f, 0.5f, 1f, 0f, -1f)
                lebar(70f)
                kompresor(-20f, 2.5f, 15f, 180f)
                p.driveJumlah = 1.2f; p.driveDensity = 3f
                target("Apple Music", -16f)
            }
            "Epic" -> {
                eq(3f, 1f, 0f, 1.5f, 2f)
                lebar(160f); p.loudnessGainDb = 4f
                p.mbGainDb.setAll(1f, 0.5f, 0f, 0.5f, 0.5f)
                p.driveJumlah = 2f
                target("Custom", -11f)
            }
            "Modern" -> {
                eq(2f, -0.5f, 0f, 1.5f, 2.5f)
                p.loudnessGainDb = 5f; p.addaKarakter = 2
                kompresor(-18f, 3f, 8f, 100f, 0.5f)
                lebar(120f)
                target("Custom", -12f)
            }
            "Rock" -> {
                eq(1.5f, 0.5f, 1f, 1.5f, 1f)
                p.driveTabung = 0; p.driveJumlah = 2.5f; p.driveDensity = 4f
                kompresor(-16f, 3f, 10f, 120f)
                p.mbRasio.setAll(3f, 3f, 3f, 2.5f, 2.5f)
                target("Custom", -11f)
            }
            "Electronic" -> {
                eq(3f, 0f, -1f, 1f, 2.5f)
                p.addaKarakter = 2; lebar(130f)
                p.loudnessGainDb = 6f
                p.mbAmbangDb[0] = -24f; p.mbRasio[0] = 4f
                target("CD Medium", -9f)
            }
            "Acoustic" -> {
                eq(0f, 0f, 0.5f, 1f, 1.5f)
                p.mbRasio.setAll(1.6f, 1.6f, 1.6f, 1.6f, 1.6f)
                p.driveJumlah = 0.5f; p.driveDensity = 1f
                kompresor(-18f, 2f, 20f, 200f)
                target("Apple Music", -16f)
            }
            "Cinematic" -> {
                eq(2.5f, 0.5f, -0.5f, 0.5f, 1f)
                lebar(150f)
                p.mbRasio.setAll(2f, 2f, 2f, 2f, 2f)
                p.limiterThresholdDb = -1f; p.limiterCeilingDb = -1f
                p.driveJumlah = 0.8f
                target("Custom", -18f)
            }
            else -> { /* nama tak dikenal: Default */ }
        }
        return p
    }

    val GENRE = arrayOf("Umum", "Elektronik", "Hip-Hop", "Rock", "Jazz",
        "Podcast", "Dangdut", "Akustik")

    /** Preset genre: rantai setelan siap pakai per gaya musik. */
    fun presetGenre(genre: String): MasterParams {
        val p = MasterParams()
        fun eq(vararg gain: Float) {
            p.eqAktif = true; p.eqGainDb.setAll(*gain)
        }
        fun lebar(persen: Float) { p.stereoAktif = true; p.lebarPersen = persen }
        when (genre) {
            "Elektronik" -> {
                eq(2f, 0f, -1f, 1f, 2f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(3f, 2.5f, 2f, 2f, 2.5f)
                lebar(120f); terapkanPlatform(p, "Club/Loud")
            }
            "Hip-Hop" -> {
                eq(3f, 1f, 0f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-22f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(4f, 3f, 2f, 2f, 2f)
                lebar(110f); p.targetLufs = -11f
            }
            "Rock" -> {
                eq(1.5f, 0.5f, 1f, 1.5f, 1f)
                p.mbAmbangDb.setAll(-18f, -16f, -15f, -15f, -16f)
                p.mbRasio.setAll(2.5f, 2.5f, 2.5f, 2f, 2f)
                p.driveAktif = true; p.driveBypass = false
                p.driveJumlah = 2.5f; p.driveDensity = 4f
                p.targetLufs = -11f
            }
            "Jazz" -> {
                eq(0.5f, 0f, 0f, 0.5f, 1f)
                p.mbAmbangDb.setAll(-14f, -14f, -14f, -14f, -14f)
                p.mbRasio.setAll(1.5f, 1.5f, 1.5f, 1.5f, 1.5f)
                terapkanPlatform(p, "Apple Music")
            }
            "Podcast" -> {
                eq(-2f, 0f, 2f, 1.5f, 0.5f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -16f, -18f)
                p.mbRasio.setAll(3f, 3f, 3f, 2.5f, 2f)
                lebar(80f); p.targetLufs = -16f
            }
            "Dangdut" -> {
                eq(2.5f, 1f, 0.5f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-20f, -18f, -16f, -15f, -17f)
                p.mbRasio.setAll(3f, 2.5f, 2f, 2.5f, 2f)
                lebar(115f); p.targetLufs = -12f
            }
            "Akustik" -> {
                eq(0f, 0f, 0.5f, 1f, 1.5f)
                p.mbAmbangDb.setAll(-16f, -15f, -15f, -15f, -16f)
                p.mbRasio.setAll(2f, 2f, 2f, 2f, 2f)
                p.targetLufs = -14f
            }
            else -> { /* Umum: bawaan seimbang */ }
        }
        return p
    }
}

fun FloatArray.setAll(vararg v: Float) {
    for (i in indices) if (i < v.size) this[i] = v[i]
}

fun MutableList<Float>.setAll(vararg v: Float) {
    for (i in indices) if (i < v.size) this[i] = v[i]
}

fun dbKeLinear(db: Float): Float = 10f.pow(db / 20f)
fun linearKeDb(x: Float): Float =
    if (x <= 1e-9f) -120f else (20f * kotlin.math.log10(x.toDouble())).toFloat()
