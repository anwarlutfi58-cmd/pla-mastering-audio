package com.pla.mastering.dsp

/** Menu Genre PLA Mastering Audio.
 *
 *  Genre adalah menu SENDIRI, terpisah dari Preset. Preset bawaan
 *  (20 preset di [PresetMastering.PRESET_BAWAAN]) tidak diubah,
 *  tidak diotak-atik, dan nilainya tetap persis seperti semula;
 *  berkas ini tidak menyentuh preset sama sekali.
 *
 *  Tiap genre punya resep mastering sendiri dan kolomnya sendiri
 *  sesuai karakter genre itu, bukan kolom umum yang sama untuk
 *  semua: DJ bass halus 40-45 Hz empuk memanjang terasa di dada
 *  tanpa dikeraskan (volume diserahkan pengguna);
 *  Koplo menonjolkan kendang, bass dangdut, vokal, treble, dan
 *  keras; genre lain mengikuti karakternya masing-masing.
 *  Mengubah kolom genre langsung mengubah bunyi real time lewat
 *  rantai DSP yang sama dengan mastering biasa. */
class KolomGenre(
    val label: String,
    val min: Float,
    val maks: Float,
    val bawaan: Float,
    val satuan: String,
    val terapkan: (MasterParams, Float) -> Unit
)

class GenreMaster(
    val nama: String,
    val keterangan: String,
    val kolom: List<KolomGenre>,
    val buat: () -> MasterParams
)

object GenreMastering {

    /** Kolom EQ genre: mengubah gain satu titik EQ khas genre. */
    private fun kolomEq(label: String, indeks: Int, bawaan: Float,
                        min: Float = -6f, maks: Float = 12f) =
        KolomGenre(label, min, maks, bawaan, "dB") { p, v ->
            if (indeks in p.eqGainDb.indices) p.eqGainDb[indeks] = v
            p.eqAktif = true
        }

    /** Kolom vokal: titik vokal utama plus titik kehadiran di
     *  atasnya ikut naik separuh, supaya vokal maju tanpa kasar. */
    private fun kolomVokal(label: String, indeks: Int, bawaan: Float) =
        KolomGenre(label, -6f, 10f, bawaan, "dB") { p, v ->
            if (indeks in p.eqGainDb.indices) p.eqGainDb[indeks] = v
            if (indeks + 1 in p.eqGainDb.indices)
                p.eqGainDb[indeks + 1] = (v * 0.75f).coerceIn(-6f, 10f)
            p.eqAktif = true
        }

    /** Kolom Lebar: pelebaran utama lewat gain Side M/S di tahap
     *  AD/DA (sebelum limiter, jadi puncak tetap terkendali dan
     *  keras tidak turun), ditambah sedikit Stereo Imager. */
    private fun kolomLebar(label: String, bawaan: Float,
                           min: Float = 60f, maks: Float = 220f) =
        KolomGenre(label, min, maks, bawaan, "persen") { p, v ->
            p.msAktif = true
            p.msSideGain = v / 100f
            p.stereoAktif = true
            p.lebarPersen = 100f + (v - 100f) * 0.15f
        }

    /** Kolom Keras 0..100: menaikkan loudness gain dan target
     *  LUFS dalam rentang khas genre itu. DJ/Koplo boleh sangat
     *  keras, Jazz/Podcast tetap sopan walau kolom penuh. */
    private fun kolomKeras(label: String, bawaan: Float,
                           targetMin: Float, targetMaks: Float,
                           loudMaks: Float) =
        KolomGenre(label, 0f, 100f, bawaan, "persen") { p, v ->
            val t = v / 100f
            p.loudnessGainAktif = true
            p.loudnessGainDb = t * loudMaks
            p.normalizeAktif = true
            p.targetLufs = targetMin + t * (targetMaks - targetMin)
        }

    /** Dasar resep genre: rantai lengkap menyala, titik EQ dan
     *  pita multiband khas genre, limiter menjaga puncak. */
    private fun dasar(
        eqFreq: FloatArray, eqGain: FloatArray,
        crossover: FloatArray, mbAmbang: FloatArray,
        mbRasio: FloatArray, mbGain: FloatArray,
        compAmbang: Float, compRasio: Float,
        compSerangMs: Float, compLepasMs: Float,
        drive: Float, density: Float, harmonik: Float = 0.5f,
        lebar: Float, karakterAdda: Int = 0,
        hfAktif: Boolean = false, hfAmbang: Float = -18f,
        hfRasio: Float = 1.4f, hfFreq: Float = 12000f,
        ceilingDb: Float = -0.3f, dcFreqHz: Float = 15f
    ): MasterParams {
        val p = MasterParams()
        p.masterAktif = true
        p.dcOffsetAktif = true
        p.dcFreqHz = dcFreqHz
        p.addaAktif = true
        p.addaKarakter = karakterAdda
        p.eqAktif = true
        p.eqFreqHz.clear(); eqFreq.forEach { p.eqFreqHz.add(it) }
        p.eqGainDb.clear(); eqGain.forEach { p.eqGainDb.add(it) }
        p.mbAktif = true
        p.mbLink = true
        crossover.copyInto(p.mbCrossover)
        mbAmbang.copyInto(p.mbAmbangDb)
        mbRasio.copyInto(p.mbRasio)
        mbGain.copyInto(p.mbGainDb)
        p.driveAktif = true
        p.driveBypass = drive <= 0f
        p.driveJumlah = drive
        p.driveDensity = density
        p.driveHarmonik = harmonik
        p.compAktif = true
        p.compThreshDb = compAmbang
        p.compRatio = compRasio
        p.compAttackMs = compSerangMs
        p.compReleaseMs = compLepasMs
        p.hfAktif = hfAktif
        p.hfAmbangDb = hfAmbang
        p.hfRasio = hfRasio
        p.hfFrekuensi = hfFreq
        p.limiterAktif = true
        p.limiterThresholdDb = ceilingDb
        p.limiterCeilingDb = ceilingDb
        p.stereoAktif = true
        p.lebarPersen = lebar
        p.normalizeAktif = true
        p.loudnessGainAktif = true
        return p
    }

    val DAFTAR: List<GenreMaster> = listOf(
        GenreMaster(
            "DJ",
            "Bass halus 40 sampai 45 Hz empuk memanjang terasa " +
                "di dada, kick bersih, vokal jernih. Volume tidak " +
                "dikeraskan, diserahkan ke pengguna.",
            listOf(
                kolomEq("Bass Halus DJ 42 Hz", 0, 4.5f, -6f, 8f),
                kolomEq("Kick DJ", 1, 2.5f, -6f, 6f),
                kolomVokal("Vokal DJ", 3, 2f),
                kolomLebar("Lebar DJ", 175f, 100f, 200f),
                KolomGenre("Volume DJ Pengguna", -12f, 0f, 0f, "dB") { p, v ->
                    // 0 dB = volume asli; pengguna mengatur keras
                    // sendiri di HP/pemutar. Genre DJ tidak
                    // menaikkan loudness dan tidak normalize.
                    p.outputGainDb = v
                    p.loudnessGainAktif = false
                    p.loudnessGainDb = 0f
                    p.normalizeAktif = false
                },
                kolomEq("Treble DJ", 5, 2f, -6f, 10f)
            )
        ) {
            dasar(
                // Titik bass tepat 42 Hz (di tengah 40-45 Hz):
                // low-shelf halus, bukan hentakan sempit, jadi
                // bass empuk memanjang terasa di dada.
                floatArrayOf(42f, 90f, 250f, 3000f, 8000f, 14000f),
                floatArrayOf(4.5f, 2.5f, -1f, 2f, 1.5f, 2f),
                floatArrayOf(70f, 250f, 2000f, 8000f),
                // Pita bass hampir tidak ditekan dan gain pita
                // kecil: bass naik halus, tidak pecah/gemberet.
                floatArrayOf(-14f, -16f, -16f, -15f, -16f),
                floatArrayOf(1.6f, 2f, 2.5f, 2.5f, 2f),
                floatArrayOf(1.5f, 1f, 0f, 0.5f, 1f),
                // Serang lambat, lepas panjang: pukulan lewat
                // utuh dan bass memanjang empuk, tidak memompa.
                -16f, 2.5f, 20f, 180f,
                // Drive mati dan karakter AD/DA
                // transparan: saturasi lama yang membuat pecah
                // dan gemberet dibuang dari genre DJ.
                drive = 0f, density = 1f, harmonik = 0.25f,
                lebar = 175f, karakterAdda = 0, hfAktif = true,
                ceilingDb = -1f, dcFreqHz = 15f
            ).apply {
                platform = "Custom"
                // Volume diserahkan pengguna: jangan dikeraskan.
                loudnessGainAktif = false
                loudnessGainDb = 0f
                normalizeAktif = false
                outputGainDb = 0f
            }
        },
        GenreMaster(
            "Koplo",
            "Kendang dan bass dangdut menghentak, vokal maju, " +
                "treble keras berkilau, suara keras khas koplo.",
            listOf(
                kolomEq("Kendang Koplo", 1, 4.5f),
                kolomEq("Bass Dangdut Koplo", 0, 5.5f),
                kolomVokal("Vokal Koplo", 2, 2.5f),
                kolomEq("Treble Koplo", 4, 3.5f, -6f, 10f),
                kolomKeras("Keras Koplo", 90f, -14f, -7.5f, 9f),
                kolomLebar("Lebar Koplo", 130f, 80f, 190f)
            )
        ) {
            dasar(
                floatArrayOf(70f, 180f, 900f, 3000f, 10000f),
                floatArrayOf(5.5f, 4.5f, 2.5f, 1.9f, 3.5f),
                floatArrayOf(120f, 500f, 2500f, 8000f),
                floatArrayOf(-18f, -18f, -16f, -15f, -16f),
                floatArrayOf(2.2f, 2.5f, 2.5f, 2.5f, 2f),
                floatArrayOf(3f, 2f, 1f, 1f, 1.5f),
                // Serang 12 ms: pukulan kendang lewat dulu baru
                // ditekan, jadi tetap tegas tidak lembek.
                -19f, 5f, 12f, 90f,
                drive = 3.5f, density = 4.5f, harmonik = 0.35f,
                lebar = 130f, karakterAdda = 2,
                hfAktif = true, hfAmbang = -17f, hfRasio = 1.3f,
                hfFreq = 10000f
            )
        },
        GenreMaster(
            "Dangdut",
            "Bass empuk, gendang jelas, vokal depan, treble " +
                "manis, hangat khas dangdut asli.",
            listOf(
                kolomEq("Bass Dangdut Empuk", 0, 3f),
                kolomEq("Gendang Dangdut", 1, 3f),
                kolomVokal("Vokal Dangdut", 2, 2f),
                kolomEq("Treble Dangdut Manis", 4, 2f, -6f, 10f),
                kolomLebar("Lebar Dangdut", 115f, 70f, 180f),
                kolomKeras("Keras Dangdut", 70f, -15f, -9f, 6f)
            )
        ) {
            dasar(
                floatArrayOf(65f, 160f, 800f, 2800f, 9000f),
                floatArrayOf(3f, 3f, 2f, 1.5f, 2f),
                floatArrayOf(120f, 500f, 2500f, 8000f),
                floatArrayOf(-20f, -18f, -16f, -15f, -17f),
                floatArrayOf(3f, 2.5f, 2f, 2.5f, 2f),
                floatArrayOf(1.5f, 1.5f, 0.5f, 0.5f, 1f),
                -17f, 3f, 15f, 110f,
                drive = 2.2f, density = 3.5f, harmonik = 0.3f,
                lebar = 115f, hfAktif = true, hfAmbang = -19f,
                hfFreq = 9000f
            )
        },
        GenreMaster(
            "Campursari",
            "Kendang dan saron gamelan jelas, bass sopan, " +
                "vokal depan, treble berkilau lembut.",
            listOf(
                kolomEq("Kendang Campursari", 1, 3f),
                kolomEq("Saron Gamelan Campursari", 3, 2.5f, -6f, 10f),
                kolomEq("Bass Campursari", 0, 2.5f),
                kolomVokal("Vokal Campursari", 2, 2f),
                kolomEq("Treble Campursari", 4, 2f, -6f, 10f),
                kolomLebar("Lebar Campursari", 120f, 70f, 180f),
                kolomKeras("Keras Campursari", 65f, -15f, -10f, 5f)
            )
        ) {
            dasar(
                floatArrayOf(70f, 200f, 700f, 3500f, 11000f),
                floatArrayOf(2.5f, 3f, 2f, 2.5f, 2f),
                floatArrayOf(130f, 550f, 2600f, 8500f),
                floatArrayOf(-20f, -18f, -16f, -15f, -17f),
                floatArrayOf(3f, 2.5f, 2f, 2.5f, 2f),
                floatArrayOf(1f, 1.5f, 0.5f, 1f, 1f),
                -17f, 3f, 14f, 110f,
                drive = 1.5f, density = 3f, harmonik = 0.35f,
                lebar = 120f, hfAktif = true, hfAmbang = -18f,
                hfFreq = 11000f
            )
        },
        GenreMaster(
            "Sholawat",
            "Vokal sholawat depan dan jernih, rebana hadrah " +
                "jelas, bass sopan, treble lembut tidak menusuk.",
            listOf(
                kolomVokal("Vokal Sholawat", 2, 3f),
                kolomEq("Rebana Hadrah Sholawat", 1, 2f),
                kolomEq("Bass Sholawat", 0, 2f),
                kolomEq("Treble Sholawat Lembut", 4, 1.5f, -6f, 10f),
                kolomLebar("Lebar Sholawat", 125f, 70f, 190f),
                kolomKeras("Keras Sholawat", 65f, -16f, -10f, 5f)
            )
        ) {
            dasar(
                floatArrayOf(70f, 200f, 900f, 3200f, 10000f),
                floatArrayOf(2f, 2f, 3f, 2.3f, 1.5f),
                floatArrayOf(130f, 600f, 2800f, 8500f),
                floatArrayOf(-19f, -18f, -16f, -15f, -18f),
                floatArrayOf(2.5f, 2.5f, 2f, 2f, 1.8f),
                floatArrayOf(1f, 1f, 1f, 0.5f, 0.5f),
                -18f, 2.5f, 15f, 140f,
                drive = 1.2f, density = 2.5f, harmonik = 0.3f,
                lebar = 125f, hfAktif = true, hfAmbang = -19f,
                hfRasio = 1.6f, hfFreq = 10000f
            )
        },
        GenreMaster(
            "Pop",
            "Vokal pop paling depan, bass rapi, treble bersih, " +
                "lebar dan keras seimbang untuk semua pemutar.",
            listOf(
                kolomVokal("Vokal Pop Depan", 2, 2.5f),
                kolomEq("Bass Pop Rapi", 0, 2f),
                kolomEq("Treble Pop Bersih", 4, 2.5f, -6f, 10f),
                kolomLebar("Lebar Pop", 120f, 70f, 200f),
                kolomKeras("Keras Pop", 75f, -15f, -9f, 6f),
                KolomGenre("Kehangatan Pop", 0f, 5f, 1.2f, "") { p, v ->
                    p.driveAktif = true
                    p.driveBypass = v <= 0f
                    p.driveJumlah = v
                }
            )
        ) {
            dasar(
                floatArrayOf(60f, 150f, 1000f, 4000f, 12000f),
                floatArrayOf(2f, 1f, 2.5f, 1.9f, 2.5f),
                floatArrayOf(120f, 600f, 3000f, 9000f),
                floatArrayOf(-20f, -18f, -16f, -16f, -17f),
                floatArrayOf(3f, 2.5f, 2.5f, 2.5f, 2f),
                floatArrayOf(1f, 0.5f, 0.5f, 0.5f, 1f),
                -18f, 3f, 10f, 120f,
                drive = 1.2f, density = 2.5f, lebar = 120f,
                hfAktif = true, hfAmbang = -18f, hfFreq = 12000f
            )
        },
        GenreMaster(
            "Rock",
            "Drum menghentak, bass padat, gitar garang, vokal " +
                "tetap di atas, drive tabung terasa.",
            listOf(
                kolomEq("Drum Rock", 0, 3f),
                kolomEq("Bass Rock", 1, 2f),
                kolomEq("Gitar Rock", 2, 2.5f, -6f, 10f),
                kolomEq("Vokal Rock", 3, 1.5f, -6f, 10f),
                KolomGenre("Drive Rock", 0f, 6f, 2.8f, "") { p, v ->
                    p.driveAktif = true
                    p.driveBypass = v <= 0f
                    p.driveJumlah = v
                    p.driveDensity = 2f + v * 0.7f
                },
                kolomLebar("Lebar Rock", 120f, 70f, 190f),
                kolomKeras("Keras Rock", 80f, -15f, -9f, 6f)
            )
        ) {
            dasar(
                floatArrayOf(60f, 180f, 800f, 3000f, 10000f),
                floatArrayOf(3f, 2f, 2.5f, 1.5f, 1.5f),
                floatArrayOf(120f, 500f, 2500f, 8000f),
                floatArrayOf(-20f, -18f, -15f, -15f, -16f),
                floatArrayOf(3f, 3f, 3f, 2.5f, 2.5f),
                floatArrayOf(1.5f, 1f, 1f, 0.5f, 0.5f),
                -16f, 3.5f, 8f, 100f,
                drive = 2.8f, density = 4f, harmonik = 0.45f,
                lebar = 120f
            )
        },
        GenreMaster(
            "Hip-Hop",
            "Sub 808 dalam, kick tegas, vokal rap jelas, " +
                "treble berkilau, keras dan lebar.",
            listOf(
                kolomEq("Sub 808 Hip-Hop", 0, 6f),
                kolomEq("Kick Hip-Hop", 1, 3.5f),
                kolomVokal("Vokal Hip-Hop", 3, 2f),
                kolomEq("Treble Hip-Hop", 4, 2f, -6f, 10f),
                kolomLebar("Lebar Hip-Hop", 135f, 80f, 200f),
                kolomKeras("Keras Hip-Hop", 88f, -14f, -8f, 7f)
            )
        ) {
            dasar(
                floatArrayOf(40f, 90f, 300f, 3000f, 12000f),
                floatArrayOf(6f, 3.5f, 0f, 2f, 2f),
                floatArrayOf(90f, 350f, 2000f, 8000f),
                floatArrayOf(-18f, -18f, -16f, -15f, -16f),
                floatArrayOf(2.5f, 2.5f, 2.5f, 2.5f, 2f),
                floatArrayOf(3f, 2f, 0f, 0.5f, 1f),
                -18f, 4f, 6f, 90f,
                drive = 1.6f, density = 3f, lebar = 135f,
                karakterAdda = 2, hfAktif = true, dcFreqHz = 18f
            )
        },
        GenreMaster(
            "Jazz",
            "Kontrabas hangat, piano dan terompet alami, " +
                "dinamika dijaga, tidak dipaksa keras.",
            listOf(
                kolomEq("Kontrabas Jazz", 0, 1.5f),
                kolomEq("Piano Jazz", 2, 1f, -6f, 10f),
                kolomEq("Terompet Saksofon Jazz", 3, 1.5f, -6f, 10f),
                kolomEq("Treble Jazz Lembut", 4, 1.5f, -6f, 10f),
                kolomLebar("Lebar Jazz", 115f, 70f, 180f),
                KolomGenre("Kompresi Jazz", 1f, 4f, 1.8f, "banding 1") { p, v ->
                    p.compAktif = true
                    p.compRatio = v
                    for (i in p.mbRasio.indices)
                        p.mbRasio[i] = (v * 0.85f).coerceIn(1f, 6f)
                },
                kolomKeras("Keras Jazz", 55f, -20f, -14f, 3f)
            )
        ) {
            dasar(
                floatArrayOf(60f, 200f, 800f, 3500f, 12000f),
                floatArrayOf(1.5f, 1f, 1f, 1.5f, 1.5f),
                floatArrayOf(130f, 700f, 3200f, 9500f),
                floatArrayOf(-16f, -15f, -15f, -15f, -16f),
                floatArrayOf(1.6f, 1.5f, 1.5f, 1.5f, 1.5f),
                floatArrayOf(0.5f, 0f, 0f, 0f, 0.5f),
                -18f, 1.8f, 25f, 220f,
                drive = 0.8f, density = 1.5f, harmonik = 0.3f,
                lebar = 115f, karakterAdda = 1, ceilingDb = -1f
            ).apply { platform = "Apple Music" }
        },
        GenreMaster(
            "Akustik",
            "Gitar akustik dan vokal alami, bass lembut, " +
                "treble jernih, dinamika tidak dirusak.",
            listOf(
                kolomEq("Gitar Akustik", 1, 1.5f, -6f, 10f),
                kolomVokal("Vokal Akustik", 2, 1.5f),
                kolomEq("Bass Akustik Lembut", 0, 1f),
                kolomEq("Treble Akustik Alami", 4, 2f, -6f, 10f),
                kolomLebar("Lebar Akustik", 110f, 70f, 180f),
                kolomKeras("Keras Akustik", 50f, -18f, -12f, 4f)
            )
        ) {
            dasar(
                floatArrayOf(80f, 300f, 1200f, 4500f, 12000f),
                floatArrayOf(1f, 1.5f, 1.5f, 1.1f, 2f),
                floatArrayOf(140f, 700f, 3200f, 9500f),
                floatArrayOf(-17f, -16f, -15f, -15f, -16f),
                floatArrayOf(2f, 2f, 2f, 2f, 2f),
                floatArrayOf(0.5f, 0f, 0.5f, 0.5f, 0.5f),
                -18f, 2f, 20f, 200f,
                drive = 0.6f, density = 1.2f, harmonik = 0.3f,
                lebar = 110f, karakterAdda = 1, ceilingDb = -0.8f
            )
        },
        GenreMaster(
            "Podcast",
            "Suara bicara jelas dan dekat, bass suara rapi, " +
                "desis dijinakkan, keras sopan untuk didengar lama.",
            listOf(
                kolomVokal("Vokal Podcast Jelas", 2, 3f),
                kolomEq("Bass Suara Podcast", 0, -3f),
                KolomGenre("Desis Podcast", 1f, 4f, 2f, "banding 1") { p, v ->
                    p.hfAktif = true
                    p.hfRasio = v
                    p.hfAmbangDb = -16f
                    p.hfFrekuensi = 7000f
                },
                kolomLebar("Lebar Podcast", 70f, 30f, 120f),
                kolomKeras("Keras Podcast", 60f, -20f, -14f, 4f)
            )
        ) {
            dasar(
                floatArrayOf(80f, 200f, 1000f, 3500f, 8000f),
                floatArrayOf(-3f, 0f, 3f, 2.3f, -1f),
                floatArrayOf(150f, 600f, 2800f, 7500f),
                floatArrayOf(-20f, -18f, -15f, -15f, -18f),
                floatArrayOf(3f, 3f, 3f, 2.5f, 2f),
                floatArrayOf(-1f, 0f, 1f, 0.5f, -0.5f),
                -20f, 3.5f, 8f, 160f,
                drive = 0f, density = 1f, lebar = 70f,
                hfAktif = true, hfAmbang = -16f, hfRasio = 2f,
                hfFreq = 7000f, ceilingDb = -1f, dcFreqHz = 40f
            )
        }
    )

    fun cari(nama: String): GenreMaster? =
        DAFTAR.firstOrNull { it.nama == nama }

    /** Setelan mastering genre [nama] dengan nilai kolom
     *  [nilaiKolom] (label -> nilai); kolom yang tidak disebut
     *  memakai nilai bawaan genre itu. Nilai dibatasi rentang
     *  kolomnya. Nama genre tak dikenal mengembalikan null. */
    fun paramsGenre(nama: String,
                    nilaiKolom: Map<String, Float> = emptyMap()): MasterParams? {
        val genre = cari(nama) ?: return null
        val p = genre.buat()
        for (kolom in genre.kolom) {
            val v = (nilaiKolom[kolom.label] ?: kolom.bawaan)
                .coerceIn(kolom.min, kolom.maks)
            kolom.terapkan(p, v)
        }
        return p
    }
}
