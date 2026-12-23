package com.pla.mastering

import com.pla.mastering.dsp.GenreMastering
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.PresetMastering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Uji menu Genre: tiap genre kolomnya sendiri sesuai karakter,
 *  bunyinya terukur berubah sesuai genre, dan preset bawaan
 *  tidak diotak-atik sama sekali. */
class GenreMasteringTest {
    private val sr = 44100

    /** Lagu uji: sub 45, kick 90, kendang 180, vokal 1000,
     *  treble 10000, plus komponen samping 500 Hz berlawanan
     *  fase untuk mengukur lebar stereo. */
    private fun laguUji(detik: Double = 2.0): FloatArray {
        val n = (sr * detik).toInt()
        val out = FloatArray(n * 2)
        val bagian = listOf(
            45.0 to 0.22f, 90.0 to 0.18f, 180.0 to 0.18f,
            1000.0 to 0.20f, 10000.0 to 0.10f
        )
        for (i in 0 until n) {
            var v = 0f
            for ((f, a) in bagian)
                v += (a * sin(2 * PI * f * i / sr)).toFloat()
            val samping = (0.14f * sin(2 * PI * 500.0 * i / sr)).toFloat()
            out[i * 2] = v + samping
            out[i * 2 + 1] = v - samping
        }
        return out
    }

    /** Amplitudo satu frekuensi pada kanal kiri (Goertzel). */
    private fun energi(buf: FloatArray, frek: Double): Double {
        var re = 0.0; var im = 0.0
        val n = buf.size / 2
        // Lewati 0,25 detik pertama: filter dan kompresor menetap.
        val awal = sr / 4
        for (i in awal until n) {
            val sudut = 2 * PI * frek * i / sr
            re += buf[i * 2] * cos(sudut)
            im -= buf[i * 2] * sin(sudut)
        }
        return sqrt(re * re + im * im) / (n - awal)
    }

    private fun rmsSampingTengah(buf: FloatArray): Double {
        var tengah = 0.0; var samping = 0.0; var c = 0
        var i = sr / 2
        while (i + 1 < buf.size) {
            val m = (buf[i] + buf[i + 1]) / 2.0
            val s = (buf[i] - buf[i + 1]) / 2.0
            tengah += m * m; samping += s * s; c++
            i += 2
        }
        return sqrt(samping / maxOf(tengah, 1e-12))
    }

    private fun puncak(buf: FloatArray): Float = buf.maxOf { abs(it) }

    private fun prosesGenre(nama: String,
                            nilai: Map<String, Float> = emptyMap()): FloatArray {
        val p = GenreMastering.paramsGenre(nama, nilai)
        assertNotNull("Genre $nama harus ada", p)
        return MasterEngine.proses(laguUji(), sr, p!!)
    }

    @Test
    fun daftarGenreLengkapDanKolomnyaBedaTiapGenre() {
        val nama = GenreMastering.DAFTAR.map { it.nama }
        for (wajib in listOf("DJ", "Koplo", "Dangdut", "Pop",
            "Rock", "Hip-Hop", "Jazz", "Akustik", "Podcast"))
            assertTrue("Genre $wajib harus ada", wajib in nama)
        val semuaLabel = HashSet<Set<String>>()
        for (genre in GenreMastering.DAFTAR) {
            assertTrue("${genre.nama} kolomnya minimal lima",
                genre.kolom.size >= 5)
            val label = genre.kolom.map { it.label }.toSet()
            assertEquals("${genre.nama} label kolom tidak dobel",
                genre.kolom.size, label.size)
            assertTrue("Kolom ${genre.nama} tidak sama dengan genre lain",
                semuaLabel.add(label))
            for (kolom in genre.kolom) {
                assertTrue(kolom.min < kolom.maks)
                assertTrue(kolom.bawaan in kolom.min..kolom.maks)
            }
        }
        // Kolom khas sesuai perintah Bos.
        val dj = GenreMastering.cari("DJ")!!.kolom.map { it.label }
        for (wajib in listOf("Bass Halus DJ 42 Hz", "Kick DJ",
            "Vokal DJ", "Lebar DJ", "Volume DJ Pengguna"))
            assertTrue("Kolom DJ $wajib harus ada", wajib in dj)
        val koplo = GenreMastering.cari("Koplo")!!.kolom.map { it.label }
        for (wajib in listOf("Kendang Koplo", "Bass Dangdut Koplo",
            "Vokal Koplo", "Treble Koplo", "Keras Koplo"))
            assertTrue("Kolom Koplo $wajib harus ada", wajib in koplo)
        assertNull(GenreMastering.paramsGenre("Genre Ngawur"))
    }

    @Test
    fun presetBawaanTidakDiotakAtik() {
        assertEquals(
            listOf("Default", "Mastering", "Loud", "Warm", "Bright",
                "Vintage", "Punchy", "Smooth", "Aggressive", "Clean",
                "Deep", "Crisp", "Wide", "Intimate", "Epic", "Modern",
                "Rock", "Electronic", "Acoustic", "Cinematic"),
            PresetMastering.PRESET_BAWAAN)
        val default = PresetMastering.presetBawaan("Default")
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f), default.eqGainDb)
        assertEquals(-14f, default.targetLufs, 0.001f)
        val loud = PresetMastering.presetBawaan("Loud")
        assertEquals(6f, loud.loudnessGainDb, 0.001f)
        assertEquals(-8f, loud.targetLufs, 0.001f)
        val warm = PresetMastering.presetBawaan("Warm")
        assertEquals(2.5f, warm.eqGainDb[0], 0.001f)
        assertEquals(-2f, warm.eqGainDb[4], 0.001f)
    }

    @Test
    fun bunyiDjBassHalusTidakDikeraskanTerukur() {
        val asli = laguUji()
        val dj = prosesGenre("DJ")
        val pop = prosesGenre("Pop")
        // Sub dan kick naik relatif terhadap vokal.
        val subDj = energi(dj, 45.0) / energi(dj, 1000.0)
        val subAsli = energi(asli, 45.0) / energi(asli, 1000.0)
        assertTrue("Sub DJ $subDj harus di atas asli $subAsli",
            subDj > subAsli * 1.25)
        val kickDj = energi(dj, 90.0) / energi(dj, 1000.0)
        val kickPop = energi(pop, 90.0) / energi(pop, 1000.0)
        assertTrue("Kick DJ $kickDj harus di atas Pop $kickPop",
            kickDj > kickPop)
        // Lebar stereo DJ lebih lebar dari asli dan Pop.
        assertTrue("Lebar DJ harus di atas asli",
            rmsSampingTengah(dj) > rmsSampingTengah(asli) * 1.15)
        assertTrue("Lebar DJ harus di atas Pop",
            rmsSampingTengah(dj) > rmsSampingTengah(pop))
        // Volume diserahkan pengguna: DJ tidak dikeraskan,
        // tidak loudness gain, tidak normalize, output 0 dB,
        // ceiling -1 dB supaya bass tidak pecah.
        val pDj = GenreMastering.paramsGenre("DJ")!!
        assertTrue("DJ loudness gain mati", !pDj.loudnessGainAktif)
        assertEquals(0f, pDj.loudnessGainDb, 0.001f)
        assertTrue("DJ normalize mati", !pDj.normalizeAktif)
        assertEquals(0f, pDj.outputGainDb, 0.001f)
        assertEquals(-1f, pDj.limiterCeilingDb, 0.001f)
        assertEquals(42f, pDj.eqFreqHz[0], 0.001f)
        val lufsDj = MasterEngine.ukurLoudness(dj, sr).integratedLufs
        val lufsPop = MasterEngine.ukurLoudness(pop, sr).integratedLufs
        assertTrue("LUFS DJ $lufsDj tidak dipaksa keras di atas Pop $lufsPop",
            lufsDj < lufsPop)
        assertTrue("Puncak DJ ${puncak(dj)} tidak pecah di bawah -1 dB",
            puncak(dj) <= 0.90f)
        // Bass 40-45 Hz naik halus terhadap vokal, dan harmonik
        // gemberet 126 Hz (3x42) tidak ikut meledak.
        for (f in listOf(40.0, 42.0, 45.0)) {
            val rasioDj = energi(dj, f) / energi(dj, 1000.0)
            val rasioAsli = energi(asli, f) / energi(asli, 1000.0)
            assertTrue("Bass $f Hz DJ $rasioDj naik dari asli $rasioAsli",
                rasioDj > rasioAsli)
        }
    }

    @Test
    fun bunyiKoploKendangBassVokalTrebleKerasTerukur() {
        val koplo = prosesGenre("Koplo")
        val dangdut = prosesGenre("Dangdut")
        val pop = prosesGenre("Pop")
        val kendangKoplo = energi(koplo, 180.0) / energi(koplo, 1000.0)
        val kendangPop = energi(pop, 180.0) / energi(pop, 1000.0)
        assertTrue("Kendang Koplo $kendangKoplo di atas Pop $kendangPop",
            kendangKoplo > kendangPop * 1.15)
        val bassKoplo = energi(koplo, 90.0) / energi(koplo, 1000.0)
        val bassPop = energi(pop, 90.0) / energi(pop, 1000.0)
        assertTrue("Bass Koplo $bassKoplo di atas Pop $bassPop",
            bassKoplo > bassPop)
        val trebleKoplo = energi(koplo, 10000.0) / energi(koplo, 1000.0)
        val trebleDangdut = energi(dangdut, 10000.0) /
            energi(dangdut, 1000.0)
        assertTrue("Treble Koplo $trebleKoplo di atas Dangdut $trebleDangdut",
            trebleKoplo > trebleDangdut)
        val lufsKoplo = MasterEngine.ukurLoudness(koplo, sr).integratedLufs
        val lufsDangdut = MasterEngine.ukurLoudness(dangdut, sr)
            .integratedLufs
        assertTrue("LUFS Koplo $lufsKoplo di atas Dangdut $lufsDangdut",
            lufsKoplo > lufsDangdut + 0.5f)
        assertTrue("Puncak Koplo ${puncak(koplo)} tidak pecah",
            puncak(koplo) <= 0.98f)
    }

    @Test
    fun kolomGenreBenarMengubahBunyi() {
        val subKecil = prosesGenre("DJ",
            mapOf("Bass Halus DJ 42 Hz" to -6f))
        val subBesar = prosesGenre("DJ",
            mapOf("Bass Halus DJ 42 Hz" to 8f))
        val rasioKecil = energi(subKecil, 45.0) / energi(subKecil, 1000.0)
        val rasioBesar = energi(subBesar, 45.0) / energi(subBesar, 1000.0)
        assertTrue("Kolom Bass Halus DJ mengubah bunyi: " +
            "$rasioKecil -> $rasioBesar", rasioBesar > rasioKecil * 1.5)

        val kendangKecil = prosesGenre("Koplo",
            mapOf("Kendang Koplo" to -6f))
        val kendangBesar = prosesGenre("Koplo",
            mapOf("Kendang Koplo" to 12f))
        val rk = energi(kendangKecil, 180.0) / energi(kendangKecil, 1000.0)
        val rb = energi(kendangBesar, 180.0) / energi(kendangBesar, 1000.0)
        assertTrue("Kolom Kendang Koplo mengubah bunyi: $rk -> $rb",
            rb > rk * 1.5)

        val sempit = prosesGenre("DJ", mapOf("Lebar DJ" to 100f))
        val lebar = prosesGenre("DJ", mapOf("Lebar DJ" to 180f))
        assertTrue("Kolom Lebar DJ mengubah lebar stereo",
            rmsSampingTengah(lebar) > rmsSampingTengah(sempit) * 1.2)

        val pelan = prosesGenre("Koplo", mapOf("Keras Koplo" to 0f))
        val keras = prosesGenre("Koplo", mapOf("Keras Koplo" to 100f))
        val lufsPelan = MasterEngine.ukurLoudness(pelan, sr).integratedLufs
        val lufsKeras = MasterEngine.ukurLoudness(keras, sr).integratedLufs
        assertTrue("Kolom Keras Koplo mengubah keras: " +
            "$lufsPelan -> $lufsKeras", lufsKeras > lufsPelan + 2f)
    }

    @Test
    fun semuaGenreBunyinyaSehatDanBeda() {
        val hasil = HashMap<String, FloatArray>()
        for (genre in GenreMastering.DAFTAR) {
            val out = prosesGenre(genre.nama)
            hasil[genre.nama] = out
            assertTrue("${genre.nama} puncak tidak pecah: ${puncak(out)}",
                puncak(out) <= 0.99f)
            var jumlah = 0.0
            for (v in out) {
                assertTrue("${genre.nama} sampel sehat", v.isFinite())
                jumlah += v * v
            }
            assertTrue("${genre.nama} bunyi tidak kosong",
                sqrt(jumlah / out.size) > 0.01)
            val p = GenreMastering.paramsGenre(genre.nama)!!
            assertTrue("${genre.nama} mastering menyala", p.masterAktif)
            assertTrue("${genre.nama} EQ menyala", p.eqAktif)
            assertTrue("${genre.nama} limiter menyala", p.limiterAktif)
        }
        // Resep genre tidak sama satu sama lain.
        val sidik = GenreMastering.DAFTAR.map { genre ->
            val p = GenreMastering.paramsGenre(genre.nama)!!
            p.eqFreqHz.joinToString() + "|" + p.eqGainDb.joinToString() +
                "|" + p.targetLufs + "|" + p.lebarPersen
        }
        assertEquals("Resep tiap genre beda",
            sidik.size, sidik.toSet().size)
        // DJ tidak dikeraskan: LUFS-nya di bawah Koplo yang
        // memang keras, walau bassnya naik.
        val lufsDj = MasterEngine.ukurLoudness(hasil["DJ"]!!, sr)
            .integratedLufs
        val lufsKoplo = MasterEngine.ukurLoudness(hasil["Koplo"]!!, sr)
            .integratedLufs
        assertTrue("LUFS DJ $lufsDj di bawah Koplo $lufsKoplo",
            lufsDj < lufsKoplo)
    }
}
