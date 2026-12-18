package com.pla.mastering.ui

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pla.mastering.audio.InfoSuno
import com.pla.mastering.audio.PembacaAudio
import com.pla.mastering.audio.PenulisFlac
import com.pla.mastering.audio.PenulisM4a
import com.pla.mastering.audio.PenulisMp3
import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.audio.Suno
import com.pla.mastering.audio.TautanYouTube
import com.pla.mastering.audio.TrekAudio
import com.pla.mastering.dsp.AsistenMastering
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetMastering
import com.pla.mastering.dsp.PresetStore
import com.pla.mastering.dsp.SaranAsisten
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** PLA Mastering Audio — mastering langsung di HP, tanpa login.
 *  Audio berkas tidak diunggah ke mana pun; internet hanya dipakai
 *  bila pengguna sendiri mengimpor/mengunduh lagu Suno publik.
 *  Daftar vertikal rapi, tiap alat menunya sendiri, label TalkBack
 *  jelas satu kali baca. */
class MainActivity : Activity() {
    private var trek: TrekAudio? = null
    private var referensi: TrekAudio? = null
    private var params = MasterParams()
    private var genreDipilih = "Umum"
    private var modeSeimbang = true
    private var putarAsli = false
    private var loopAktif = false
    private var cuplikanDetik = 15
    private var bitEkspor = 24
    private var formatEkspor = "WAV"
    private var flacBit = 24
    private val antreanBulk = ArrayList<Uri>()
    @Volatile private var sedangPutar = false
    private var jalur: AudioTrack? = null
    private lateinit var wadah: LinearLayout
    private var halaman = "Beranda"
    private var tautanSuno = ""
    private var infoSuno: InfoSuno? = null
    private var aksiSunoTertunda = ""
    private var tautanYouTube = ""
    private var saranAsisten: SaranAsisten? = null

    private val penyimpanPreset: PresetStore
        get() = PresetStore(File(filesDir, "preset-mastering"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        migrasiPresetLama()
        val gulir = ScrollView(this)
        wadah = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        gulir.addView(wadah)
        setContentView(gulir)
        tampilBeranda()
    }

    override fun onDestroy() { berhenti(); super.onDestroy() }

    /** Preset tunggal versi lama dipindah jadi preset bernama,
     *  tidak hilang. */
    private fun migrasiPresetLama() {
        val lama = File(filesDir, "preset-mastering.txt")
        if (lama.exists()) {
            try {
                val store = penyimpanPreset
                if (!store.ada("Preset Saya Lama")) {
                    store.simpan("Preset Saya Lama",
                        MasterParams.dariTeks(lama.readText()))
                }
                lama.delete()
            } catch (_: Exception) {}
        }
    }

    // ---------- pembantu tampilan ----------
    private fun bersih() { wadah.removeAllViews() }
    private fun judul(teks: String) {
        wadah.addView(TextView(this).apply {
            text = teks; textSize = 22f
            contentDescription = teks
            setPadding(0, 24, 0, 12)
        })
    }
    private fun keterangan(teks: String) {
        wadah.addView(TextView(this).apply {
            text = teks; textSize = 16f; contentDescription = teks
            setPadding(0, 8, 0, 8)
        })
    }
    private fun tombol(teks: String, aksi: () -> Unit) {
        wadah.addView(Button(this).apply {
            text = teks; contentDescription = teks; textSize = 18f
            setOnClickListener { aksi() }
        })
    }
    private fun saklar(label: String, nilai: Boolean, ubah: (Boolean) -> Unit) {
        wadah.addView(Switch(this).apply {
            text = label; isChecked = nilai; textSize = 18f
            contentDescription = label
            setOnCheckedChangeListener { _, v -> ubah(v) }
        })
    }
    private fun kolomTeks(label: String, awal: String, ubah: (String) -> Unit): EditText {
        keterangan(label)
        val kolom = EditText(this).apply {
            setText(awal)
            hint = label
            contentDescription = label
            textSize = 17f
            setSingleLine(false)
        }
        wadah.addView(kolom)
        kolom.setOnFocusChangeListener { _, fokus ->
            if (!fokus) ubah(kolom.text.toString())
        }
        return kolom
    }
    private fun geser(label: String, min: Float, maks: Float, nilai: Float,
                      satuan: String, ubah: (Float) -> Unit) {
        val teksNilai = TextView(this).apply { textSize = 17f }
        fun segarkan(v: Float) {
            val tampil = if (v == v.toInt().toFloat()) v.toInt().toString()
                else String.format("%.1f", v)
            teksNilai.text = "$label: $tampil $satuan"
            teksNilai.contentDescription = "$label, $tampil $satuan"
        }
        segarkan(nilai)
        wadah.addView(teksNilai)
        val langkah = 200
        wadah.addView(SeekBar(this).apply {
            max = langkah
            progress = (((nilai - min) / (maks - min)) * langkah).toInt().coerceIn(0, langkah)
            contentDescription = label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, dariPengguna: Boolean) {
                    val v = min + (maks - min) * p / langkah
                    segarkan(v)
                    if (dariPengguna) ubah(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
    }
    private fun pilihan(label: String, daftar: List<String>, terpilih: String,
                        ubah: (String) -> Unit) {
        keterangan("$label: $terpilih")
        for (item in daftar) {
            tombol(if (item == terpilih) "$item, terpilih" else item) {
                ubah(item); tampilHalaman()
            }
        }
    }
    private fun tampilHalaman() {
        when (halaman) {
            "Beranda" -> tampilBeranda()
            "Suno" -> tampilSuno()
            "Preset" -> tampilPreset()
            "Asisten" -> tampilAsisten()
            "EQ" -> tampilEq()
            "Multiband" -> tampilMultiband()
            "HF" -> tampilHf()
            "Drive" -> tampilDrive()
            "ADDA" -> tampilAdda()
            "Stereo" -> tampilStereo()
            "Loudness" -> tampilLoudness()
            "Referensi" -> tampilReferensi()
            "Ekspor" -> tampilEkspor()
            else -> tampilBeranda()
        }
    }
    private fun keHalaman(nama: String) { halaman = nama; tampilHalaman() }
    private fun pesan(teks: String) =
        Toast.makeText(this, teks, Toast.LENGTH_LONG).show()

    // ---------- Beranda ----------
    private fun tampilBeranda() {
        bersih()
        judul("PLA Mastering Audio")
        keterangan("Mastering langsung di HP. Tanpa login Google, tanpa " +
            "batas harian, audio berkas tidak diunggah ke mana pun.")
        val t = trek
        keterangan(if (t == null) "Belum ada lagu dimuat."
            else "Lagu: ${t.nama}, ${t.sampel.size / 2 / t.sampleRate} detik, " +
                "${t.sampleRate} Hz")
        tombol("Muat Lagu dari Berkas") { pilihBerkas(KODE_LAGU) }
        tombol("Impor dan Unduh Suno") { keHalaman("Suno") }
        tombol(if (sedangPutar) "Berhenti" else "Putar Hasil Mastering") {
            if (sedangPutar) { berhenti(); tampilBeranda() } else putarHasil()
        }
        saklar("Dengar Asli (A/B, loudness disamakan)", putarAsli) { putarAsli = it }
        saklar("Ulangi Cuplikan (Loop)", loopAktif) { loopAktif = it }
        geser("Panjang cuplikan", 1f, 30f, cuplikanDetik.toFloat(), "detik") {
            cuplikanDetik = it.toInt().coerceIn(1, 30)
        }
        tombol("Analisis Loudness dan Spektrum") { analisis() }
        judul("Alat Mastering")
        tombol("Asisten AI Lokal") { keHalaman("Asisten") }
        tombol("Preset, Genre, dan Saran Otomatis") { keHalaman("Preset") }
        tombol("EQ Parametrik") { keHalaman("EQ") }
        tombol("Kompresor Multiband 5 Pita") { keHalaman("Multiband") }
        tombol("Kompresor Frekuensi Tinggi") { keHalaman("HF") }
        tombol("Vintage Drive") { keHalaman("Drive") }
        tombol("Simulator AD/DA") { keHalaman("ADDA") }
        tombol("Lebar Stereo dan M/S") { keHalaman("Stereo") }
        tombol("Loudness, Limiter, dan Platform") { keHalaman("Loudness") }
        tombol("Trek Referensi") { keHalaman("Referensi") }
        tombol("Ekspor dan Bulk") { keHalaman("Ekspor") }
    }

    private fun analisis() {
        val t = trek ?: run { pesan("Muat lagu dulu"); return }
        thread {
            val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
            val loud = MasterEngine.ukurLoudness(hasil, t.sampleRate)
            val spektrum = MasterEngine.analisisSpektrum(hasil, t.sampleRate)
            val teks = "Hasil mastering: loudness terpadu " +
                "${String.format("%.1f", loud.integratedLufs)} LUFS, " +
                "puncak sejati ${String.format("%.1f", loud.truePeakDb)} dBTP, " +
                "rentang loudness ${String.format("%.1f", loud.lraLu)} LU, " +
                "momentary tertinggi ${String.format("%.1f", loud.momentaryMaxLufs)} LUFS. " +
                "Spektrum: Sub-Bass 20 sampai 60 Hz ${String.format("%.0f", spektrum[0])} desibel, " +
                "Bass 60 sampai 250 Hz ${String.format("%.0f", spektrum[1])} desibel, " +
                "Menengah 250 sampai 4000 Hz ${String.format("%.0f", spektrum[2])} desibel, " +
                "Tinggi 4000 sampai 20000 Hz ${String.format("%.0f", spektrum[3])} desibel."
            runOnUiThread { keterangan(teks); pesan(teks) }
        }
    }

    // ---------- Suno: impor untuk mastering + downloader ----------
    private fun tampilSuno() {
        bersih(); judul("Impor dan Unduh Suno")
        keterangan("Tempel tautan lagu Suno publik dari tombol Bagikan, " +
            "bentuk suno.com/song/... atau suno.com/s/... Tanpa daftar, " +
            "tanpa login, tanpa batas harian. Lagu harus diatur publik " +
            "di Suno; lagu pribadi tidak bisa dan tidak akan ditembus.")
        val kolom = kolomTeks("Tautan Suno publik", tautanSuno) { tautanSuno = it }
        fun tautanKini(): String {
            tautanSuno = kolom.text.toString().trim()
            return tautanSuno
        }
        val info = infoSuno
        if (info != null) {
            keterangan("Lagu Suno: ${info.judul}" +
                (if (info.artis.isNotBlank()) ", oleh ${info.artis}" else "") +
                ". ID ${info.id}.")
        }
        tombol("Periksa Tautan Suno") {
            val tautan = tautanKini()
            if (tautan.isBlank()) { pesan("Tempel tautan Suno dulu"); return@tombol }
            pesan("Memeriksa lagu Suno publik")
            thread {
                try {
                    val hasil = Suno.ambilInfo(tautan)
                    runOnUiThread {
                        infoSuno = hasil
                        pesan("Ditemukan: ${hasil.judul}" +
                            if (hasil.artis.isNotBlank()) " oleh ${hasil.artis}" else "")
                        tampilSuno()
                    }
                } catch (e: Exception) {
                    runOnUiThread { pesan("Gagal: ${e.message}") }
                }
            }
        }
        tombol("Impor Suno untuk Mastering") {
            val tautan = tautanKini()
            if (tautan.isBlank()) { pesan("Tempel tautan Suno dulu"); return@tombol }
            pesan("Mengunduh lagu Suno publik untuk dimastering")
            thread {
                try {
                    val hasilInfo = Suno.ambilInfo(tautan)
                    val (byte, format) = Suno.unduhAudio(hasilInfo)
                    val berkas = File(cacheDir, "suno-${hasilInfo.id}.$format")
                    berkas.writeBytes(byte)
                    val t = PembacaAudio.bacaBerkas(berkas,
                        hasilInfo.judul.ifBlank { "Lagu Suno" })
                    runOnUiThread {
                        infoSuno = hasilInfo
                        trek = t
                        pesan("Lagu Suno dimuat untuk mastering: ${t.nama}, " +
                            "${t.sampel.size / 2 / t.sampleRate} detik")
                        keHalaman("Beranda")
                    }
                } catch (e: Exception) {
                    runOnUiThread { pesan("Impor Suno gagal: ${e.message}") }
                }
            }
        }
        judul("Suno Downloader, Gratis Tanpa Daftar")
        keterangan("Unduhan disimpan ke tempat yang sampeyan pilih. " +
            "MP3 320 kbps menyertakan judul, artis, dan sampul di " +
            "dalam berkas. Sampul dan metadata juga bisa diunduh " +
            "sebagai ZIP tersendiri.")
        tombol("Unduh Suno sebagai M4A") { mulaiUnduhSuno("m4a", kolom) }
        tombol("Unduh Suno sebagai WAV 24-bit") { mulaiUnduhSuno("wav", kolom) }
        tombol("Unduh Suno sebagai MP3 320 kbps") { mulaiUnduhSuno("mp3", kolom) }
        tombol("Unduh Sampul dan Metadata Suno sebagai ZIP") {
            mulaiUnduhSuno("zip", kolom)
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    private fun mulaiUnduhSuno(format: String, kolom: EditText) {
        tautanSuno = kolom.text.toString().trim()
        if (tautanSuno.isBlank()) { pesan("Tempel tautan Suno dulu"); return }
        aksiSunoTertunda = format
        pesan("Memeriksa lagu Suno publik")
        thread {
            try {
                val hasil = Suno.ambilInfo(tautanSuno)
                runOnUiThread {
                    infoSuno = hasil
                    val namaDasar = namaAman(hasil.judul)
                    val (namaBerkas, mime) = when (format) {
                        "m4a" -> "$namaDasar.m4a" to "audio/mp4"
                        "wav" -> "$namaDasar.wav" to "audio/wav"
                        "mp3" -> "$namaDasar.mp3" to "audio/mpeg"
                        else -> "$namaDasar-sampul-metadata.zip" to "application/zip"
                    }
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = mime
                        putExtra(Intent.EXTRA_TITLE, namaBerkas)
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    startActivityForResult(intent, KODE_UNDUH_SUNO)
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Gagal: ${e.message}") }
            }
        }
    }

    private fun namaAman(nama: String): String =
        nama.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()
            .ifBlank { "Lagu Suno" }.take(80)

    private fun kerjakanUnduhanSuno(uri: Uri) {
        val info = infoSuno ?: run { pesan("Periksa tautan Suno dulu"); return }
        val format = aksiSunoTertunda
        pesan("Mengunduh dari Suno")
        thread {
            try {
                when (format) {
                    "zip" -> {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            ZipOutputStream(out).use { zip ->
                                if (info.sampulUrl != null) {
                                    try {
                                        val (byte, fmt) = Suno.unduhBerkas(info.sampulUrl)
                                        val ext = if (fmt == "png") "png" else "jpg"
                                        zip.putNextEntry(ZipEntry(
                                            "${namaAman(info.judul)}-sampul.$ext"))
                                        zip.write(byte); zip.closeEntry()
                                    } catch (_: Exception) {}
                                }
                                zip.putNextEntry(ZipEntry("metadata.txt"))
                                zip.write(info.metadataTeks().toByteArray(Charsets.UTF_8))
                                zip.closeEntry()
                                zip.putNextEntry(ZipEntry("metadata.json"))
                                zip.write(info.metadataJson().toByteArray(Charsets.UTF_8))
                                zip.closeEntry()
                            }
                        }
                    }
                    else -> {
                        val (byte, formatSumber) = Suno.unduhAudio(info)
                        when {
                            format == "m4a" && formatSumber == "m4a" -> {
                                // Sumber publiknya memang M4A: simpan apa adanya.
                                contentResolver.openOutputStream(uri)?.use { it.write(byte) }
                            }
                            else -> {
                                val berkas = File(cacheDir, "suno-${info.id}.$formatSumber")
                                berkas.writeBytes(byte)
                                val t = PembacaAudio.bacaBerkas(berkas, info.judul)
                                when (format) {
                                    "wav" -> contentResolver.openOutputStream(uri)?.use { out ->
                                        PenulisWav.tulis(out, t.sampel, t.sampleRate, 24)
                                    }
                                    "mp3" -> {
                                        var sampul: ByteArray? = null
                                        var mimeSampul = "image/jpeg"
                                        if (info.sampulUrl != null) {
                                            try {
                                                val (b, fmt) = Suno.unduhBerkas(info.sampulUrl)
                                                sampul = b
                                                mimeSampul = if (fmt == "png") "image/png"
                                                    else "image/jpeg"
                                            } catch (_: Exception) {}
                                        }
                                        contentResolver.openOutputStream(uri)?.use { out ->
                                            PenulisMp3.tulis(out, t.sampel, t.sampleRate,
                                                320, info.judul, info.artis,
                                                sampul, mimeSampul)
                                        }
                                    }
                                    "m4a" -> {
                                        val fd = contentResolver.openFileDescriptor(uri, "w")
                                            ?: throw IllegalStateException(
                                                "Tempat simpan tidak bisa dibuka")
                                        fd.use { PenulisM4a.tulis(it, t.sampel, t.sampleRate) }
                                    }
                                }
                            }
                        }
                    }
                }
                runOnUiThread {
                    pesan("Unduhan Suno selesai: ${info.judul} format " +
                        format.uppercase())
                    tampilSuno()
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Unduhan Suno gagal: ${e.message}") }
            }
        }
    }

    // ---------- Asisten AI lokal ----------
    private fun tampilAsisten() {
        bersih(); judul("Asisten AI Lokal")
        keterangan("Asisten menganalisis spektrum, loudness, dinamika, " +
            "dan stereo lagu langsung di HP, lalu memberi saran " +
            "mastering konkret berangka yang bisa langsung diterapkan. " +
            "Tanpa login, tanpa kredit, tanpa batas.")
        pilihan("Genre", PresetMastering.GENRE.toList(), genreDipilih) { genreDipilih = it }
        saklar("Mode saran seimbang (mati berarti aman)", modeSeimbang) { modeSeimbang = it }
        tombol("Minta Saran Asisten dari Analisis Lagu") {
            val t = trek ?: run { pesan("Muat lagu dulu"); return@tombol }
            pesan("Asisten menganalisis lagu")
            thread {
                val saran = AsistenMastering.analisis(
                    t.sampel, t.sampleRate, genreDipilih, modeSeimbang)
                runOnUiThread {
                    saranAsisten = saran
                    pesan("Saran asisten siap, ${saran.penjelasan.size} poin. " +
                        "Baca daftarnya lalu terapkan bila cocok.")
                    tampilAsisten()
                }
            }
        }
        val saran = saranAsisten
        if (saran != null) {
            judul("Saran Asisten")
            for ((i, poin) in saran.penjelasan.withIndex()) {
                keterangan("Saran ${i + 1}: $poin")
            }
            tombol("Terapkan Semua Saran Asisten") {
                params = saran.params.salin()
                pesan("Semua saran asisten diterapkan. Dengarkan hasilnya " +
                    "di Beranda, bandingkan A/B dengan asli.")
            }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Preset / genre / saran ----------
    private fun tampilPreset() {
        bersih(); judul("Preset, Genre, dan Saran Otomatis")
        pilihan("Genre", PresetMastering.GENRE.toList(), genreDipilih) { genreDipilih = it }
        tombol("Pakai Preset Genre $genreDipilih") {
            params = PresetMastering.presetGenre(genreDipilih)
            pesan("Preset $genreDipilih dipakai")
        }
        saklar("Mode saran seimbang (mati berarti aman)", modeSeimbang) { modeSeimbang = it }
        tombol("Saran Otomatis dari Analisis Lagu") {
            val t = trek ?: run { pesan("Muat lagu dulu"); return@tombol }
            thread {
                val saran = MasterEngine.saranOtomatis(t.sampel, t.sampleRate,
                    genreDipilih, modeSeimbang)
                runOnUiThread {
                    params = saran
                    pesan("Saran otomatis diterapkan. EQ Rendah " +
                        "${String.format("%.1f", saran.eqGainDb[0])} desibel, " +
                        "Tinggi ${String.format("%.1f", saran.eqGainDb[4])} desibel, " +
                        "limiter ${saran.limiterCeilingDb} dBTP")
                }
            }
        }
        judul("Preset Saya, Tanpa Batas Jumlah")
        val kolomNama = kolomTeks("Nama preset baru", "") {}
        tombol("Simpan Preset dengan Nama di Atas") {
            val nama = kolomNama.text.toString().trim()
            if (nama.isBlank()) { pesan("Isi nama preset dulu"); return@tombol }
            try {
                penyimpanPreset.simpan(nama, params)
                pesan("Preset $nama tersimpan. Total preset: " +
                    "${penyimpanPreset.daftar().size}")
                tampilPreset()
            } catch (e: Exception) {
                pesan("Gagal menyimpan preset: ${e.message}")
            }
        }
        val daftar = penyimpanPreset.daftar()
        keterangan(if (daftar.isEmpty()) "Belum ada preset tersimpan."
            else "Preset tersimpan: ${daftar.size} preset.")
        for (nama in daftar) {
            tombol("Muat Preset $nama") {
                val dimuat = penyimpanPreset.muat(nama)
                if (dimuat == null) pesan("Preset $nama tidak ditemukan")
                else {
                    params = dimuat
                    pesan("Preset $nama dimuat")
                }
            }
            tombol("Hapus Preset $nama") {
                penyimpanPreset.hapus(nama)
                pesan("Preset $nama dihapus")
                tampilPreset()
            }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- EQ ----------
    private fun tampilEq() {
        bersih(); judul("EQ Parametrik 20 Hz sampai 20 kHz")
        keterangan("Lima pita dari 20 Hz sampai 20 kHz: Rendah, " +
            "Rendah-Menengah, Menengah, Tinggi-Menengah, Tinggi.")
        saklar("EQ aktif", params.eqAktif) { params.eqAktif = it }
        for (i in 0..4) {
            geser("EQ ${PresetMastering.NAMA_EQ[i]} ${PresetMastering.FREK_EQ[i].toInt()} Hz",
                -15f, 15f, params.eqGainDb[i], "desibel") { params.eqGainDb[i] = it }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Multiband ----------
    private fun tampilMultiband() {
        bersih(); judul("Kompresor Multiband 5 Pita")
        saklar("Kompresor multiband aktif", params.mbAktif) { params.mbAktif = it }
        for (i in 0..3) {
            geser("Crossover ${PresetMastering.NAMA_PITA[i]} ke ${PresetMastering.NAMA_PITA[i + 1]}",
                40f, 12000f, params.mbCrossover[i], "Hz") { params.mbCrossover[i] = it }
        }
        for (i in 0..4) {
            judul("Pita ${PresetMastering.NAMA_PITA[i]}")
            geser("Ambang ${PresetMastering.NAMA_PITA[i]}", -40f, 0f,
                params.mbAmbangDb[i], "desibel") { params.mbAmbangDb[i] = it }
            geser("Rasio ${PresetMastering.NAMA_PITA[i]}", 1f, 10f,
                params.mbRasio[i], "banding 1") { params.mbRasio[i] = it }
            geser("Gain ${PresetMastering.NAMA_PITA[i]}", -12f, 12f,
                params.mbGainDb[i], "desibel") { params.mbGainDb[i] = it }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- HF ----------
    private fun tampilHf() {
        bersih(); judul("Kompresor Frekuensi Tinggi")
        saklar("Kompresor HF aktif", params.hfAktif) { params.hfAktif = it }
        geser("Ambang HF", -40f, 0f, params.hfAmbangDb, "desibel") { params.hfAmbangDb = it }
        geser("Rasio HF", 1f, 10f, params.hfRasio, "banding 1") { params.hfRasio = it }
        geser("Fokus frekuensi HF", 2000f, 12000f, params.hfFrekuensi, "Hz") {
            params.hfFrekuensi = it
        }
        geser("Lepas HF", 20f, 500f, params.hfLepasMs, "milidetik") { params.hfLepasMs = it }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Vintage Drive ----------
    private fun tampilDrive() {
        bersih(); judul("Vintage Drive — Saturasi Tabung")
        saklar("Vintage Drive aktif", params.driveAktif) { params.driveAktif = it }
        pilihan("Jenis tabung", listOf("12AX7", "EL84"),
            if (params.driveTabung == 0) "12AX7" else "EL84") {
            params.driveTabung = if (it == "12AX7") 0 else 1
        }
        geser("Drive saturasi", 0f, 100f, params.driveJumlah, "persen") {
            params.driveJumlah = it
        }
        geser("Kepadatan harmonik", 0f, 100f, params.driveKepadatan * 100f, "persen") {
            params.driveKepadatan = it / 100f
        }
        geser("Harmonik genap ke ganjil", 0f, 100f, params.driveHarmonik * 100f, "persen") {
            params.driveHarmonik = it / 100f
        }
        keterangan("Kompensasi gain otomatis menjaga level tetap sama.")
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- AD/DA ----------
    private fun tampilAdda() {
        bersih(); judul("Simulator AD/DA — 9 Karakter Konverter")
        saklar("Simulator AD/DA aktif", params.addaAktif) { params.addaAktif = it }
        pilihan("Karakter konverter", PresetMastering.KARAKTER_ADDA.toList(),
            PresetMastering.KARAKTER_ADDA[params.addaKarakter]) {
            params.addaKarakter = PresetMastering.KARAKTER_ADDA.indexOf(it)
        }
        saklar("Tahap ADC aktif", params.addaAdc) { params.addaAdc = it }
        saklar("Tahap DAC aktif", params.addaDac) { params.addaDac = it }
        pilihan("Bit depth konverter", listOf("16", "24", "32"),
            params.addaBitDepth.toString()) { params.addaBitDepth = it.toInt() }
        saklar("Dither", params.addaDither) { params.addaDither = it }
        saklar("Noise shaping", params.addaNoiseShaping) { params.addaNoiseShaping = it }
        geser("Bitcrush", 0f, 100f, params.addaBitcrush, "persen") { params.addaBitcrush = it }
        pilihan("Downsample", listOf("1", "2", "4", "8"),
            params.addaDownsample.toString()) { params.addaDownsample = it.toInt() }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Stereo ----------
    private fun tampilStereo() {
        bersih(); judul("Lebar Stereo dan M/S")
        geser("Lebar stereo", 0f, 200f, params.lebarPersen, "persen") {
            params.lebarPersen = it
        }
        saklar("Pemrosesan M/S aktif", params.msAktif) { params.msAktif = it }
        geser("Gain Side M/S", -12f, 12f, params.msGainSideDb, "desibel") {
            params.msGainSideDb = it
        }
        tombol("Periksa Korelasi Fase") {
            val t = trek ?: run { pesan("Muat lagu dulu"); return@tombol }
            thread {
                val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                val korelasi = AsistenMastering.korelasiFase(hasil)
                runOnUiThread {
                    pesan("Korelasi fase ${String.format("%.2f", korelasi)}. " +
                        "Mendekati 1 berarti mono aman, mendekati 0 berarti sangat lebar.")
                }
            }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Loudness ----------
    private fun tampilLoudness() {
        bersih(); judul("Loudness, Limiter, dan Platform")
        keterangan("Ceiling limiter bawaan minus 1,0 dBTP.")
        pilihan("Target platform", PresetMastering.PLATFORM.map { it.first },
            params.platform) { nama ->
            val p = PresetMastering.PLATFORM.first { it.first == nama }
            params.platform = p.first; params.targetLufs = p.second
            params.limiterCeilingDb = p.third
        }
        saklar("Normalisasi target LUFS aktif", params.targetLufsAktif) {
            params.targetLufsAktif = it
        }
        geser("Target loudness", -23f, -6f, params.targetLufs, "LUFS") {
            params.targetLufs = it
        }
        geser("Gain loudness", -12f, 12f, params.loudnessGainDb, "desibel") {
            params.loudnessGainDb = it
        }
        saklar("Limiter aktif", params.limiterAktif) { params.limiterAktif = it }
        geser("Ceiling limiter", -12f, 0f, params.limiterCeilingDb, "dBTP") {
            params.limiterCeilingDb = it
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Referensi ----------
    private fun tampilReferensi() {
        bersih(); judul("Trek Referensi")
        keterangan(referensi?.let { "Referensi: ${it.nama}, " +
            "${it.sampel.size / 2 / it.sampleRate} detik" }
            ?: "Belum ada trek referensi dimuat.")
        tombol("Muat Trek Referensi dari Berkas") { pilihBerkas(KODE_REFERENSI) }
        geser("Panjang cuplikan A/B", 1f, 30f, cuplikanDetik.toFloat(), "detik") {
            cuplikanDetik = it.toInt().coerceIn(1, 30)
        }
        saklar("Ulangi Cuplikan (Loop)", loopAktif) { loopAktif = it }
        tombol("Putar Cuplikan Lagu Hasil Mastering") { putarHasil() }
        tombol("Putar Cuplikan Trek Referensi") {
            val r = referensi ?: run { pesan("Muat trek referensi dulu"); return@tombol }
            putarSampel(r.sampel, r.sampleRate, "Memutar cuplikan referensi")
        }
        tombol("Berhenti Memutar") { berhenti(); pesan("Berhenti") }
        tombol("Tumpuk Spektrum dan Bandingkan Loudness") {
            val t = trek; val r = referensi
            if (t == null || r == null) { pesan("Muat lagu dan referensi dulu"); return@tombol }
            thread {
                val lm = MasterEngine.ukurLoudness(t.sampel, t.sampleRate)
                val lr = MasterEngine.ukurLoudness(r.sampel, r.sampleRate)
                val sm = MasterEngine.analisisSpektrum(t.sampel, t.sampleRate)
                val sref = MasterEngine.analisisSpektrum(r.sampel, r.sampleRate)
                val teks = "Lagu Anda ${String.format("%.1f", lm.integratedLufs)} LUFS, " +
                    "referensi ${String.format("%.1f", lr.integratedLufs)} LUFS. " +
                    "Tumpukan spektrum, selisih referensi dikurangi lagu Anda: " +
                    "Sub-Bass ${String.format("%.0f", sref[0] - sm[0])} desibel, " +
                    "Bass ${String.format("%.0f", sref[1] - sm[1])} desibel, " +
                    "Menengah ${String.format("%.0f", sref[2] - sm[2])} desibel, " +
                    "Tinggi ${String.format("%.0f", sref[3] - sm[3])} desibel."
                runOnUiThread { keterangan(teks); pesan(teks) }
            }
        }
        tombol("Samakan Loudness ke Referensi") {
            val r = referensi ?: run { pesan("Muat trek referensi dulu"); return@tombol }
            thread {
                val lr = MasterEngine.ukurLoudness(r.sampel, r.sampleRate)
                runOnUiThread {
                    params.targetLufs = lr.integratedLufs.coerceIn(-23f, -6f)
                    params.targetLufsAktif = true
                    pesan("Target loudness disamakan ke referensi: " +
                        "${String.format("%.1f", params.targetLufs)} LUFS")
                }
            }
        }
        tombol("Salin Karakter Referensi ke EQ") {
            val t = trek; val r = referensi
            if (t == null || r == null) { pesan("Muat lagu dan referensi dulu"); return@tombol }
            thread {
                val gain = MasterEngine.cocokkanReferensi(t.sampel, r.sampel, t.sampleRate)
                runOnUiThread {
                    gain.copyInto(params.eqGainDb); params.eqAktif = true
                    pesan("Karakter referensi disalin ke EQ")
                }
            }
        }
        judul("Referensi dari Tautan YouTube")
        keterangan("Jujur apa adanya: YouTube tidak menyediakan unduhan " +
            "audio publik untuk aplikasi pihak ketiga, dan audionya " +
            "dilindungi. Aplikasi ini tidak menembus perlindungan itu " +
            "dan tidak meminta login YouTube sampeyan. Jalan yang sah: " +
            "unduh berkas lagu referensi milik sampeyan sendiri, lalu " +
            "muat lewat tombol Muat Trek Referensi dari Berkas di atas. " +
            "Semua alat referensi di halaman ini bekerja penuh untuk " +
            "berkas itu: A/B cuplikan 1 sampai 30 detik, tumpuk " +
            "spektrum, samakan loudness, salin kurva EQ.")
        val kolomYt = kolomTeks("Tautan YouTube", tautanYouTube) { tautanYouTube = it }
        tombol("Periksa Tautan YouTube") {
            tautanYouTube = kolomYt.text.toString().trim()
            val id = TautanYouTube.ambilId(tautanYouTube)
            if (id == null) {
                pesan("Tautan YouTube tidak dikenali. Contoh bentuk: " +
                    "youtube.com/watch?v=... atau youtu.be/...")
            } else {
                pesan("Tautan YouTube dikenali, ID video $id. Audionya " +
                    "tidak bisa diambil langsung secara sah dari aplikasi " +
                    "ini; muat berkas referensinya lewat tombol berkas di atas.")
            }
        }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Ekspor ----------
    private fun tampilEkspor() {
        bersih(); judul("Ekspor dan Bulk")
        pilihan("Format ekspor", listOf("WAV", "MP3", "FLAC"), formatEkspor) {
            formatEkspor = it
        }
        when (formatEkspor) {
            "WAV" -> {
                pilihan("WAV bit depth", listOf("16", "24", "32"),
                    bitEkspor.toString()) { bitEkspor = it.toInt() }
                keterangan("WAV 16-bit, 24-bit, atau 32-bit float.")
            }
            "MP3" -> keterangan("MP3 320 kbps CBR, encoder LAME, " +
                "judul lagu disertakan sebagai tag ID3.")
            "FLAC" -> {
                pilihan("FLAC bit depth", listOf("16", "24"),
                    flacBit.toString()) { flacBit = it.toInt() }
                keterangan("FLAC lossless 16-bit atau 24-bit.")
            }
        }
        keterangan("Tanpa batas ekspor per hari, tanpa login.")
        tombol("Ekspor Hasil Mastering") {
            val t = trek ?: run { pesan("Muat lagu dulu"); return@tombol }
            val ext = formatEkspor.lowercase()
            val nama = namaAman(t.nama.substringBeforeLast('.')) + "_Mastered.$ext"
            val mime = when (formatEkspor) {
                "MP3" -> "audio/mpeg"
                "FLAC" -> "audio/flac"
                else -> "audio/wav"
            }
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = mime
                putExtra(Intent.EXTRA_TITLE, nama)
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(intent, KODE_EKSPOR)
        }
        judul("Bulk Mastering sampai 10 Trek")
        keterangan("Antrean bulk: ${antreanBulk.size} trek. Bulk memakai " +
            "format ekspor terpilih di atas.")
        tombol("Tambah Trek ke Antrean Bulk") { pilihBerkas(KODE_BULK) }
        tombol("Proses Bulk dan Simpan ZIP") { prosesBulk() }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    private fun tulisHasil(out: java.io.OutputStream, sampel: FloatArray,
                           sr: Int, judulLagu: String) {
        when (formatEkspor) {
            "MP3" -> PenulisMp3.tulis(out, sampel, sr, 320, judulLagu, null)
            "FLAC" -> PenulisFlac.tulis(out, sampel, sr, flacBit)
            else -> PenulisWav.tulis(out, sampel, sr, bitEkspor)
        }
    }

    private fun prosesBulk() {
        if (antreanBulk.isEmpty()) { pesan("Antrean bulk kosong"); return }
        pesan("Memproses ${antreanBulk.size} trek")
        thread {
            try {
                val folder = getExternalFilesDir(null) ?: filesDir
                val berkasZip = File(folder, "PLA-Mastering-Bulk.zip")
                ZipOutputStream(FileOutputStream(berkasZip)).use { zip ->
                    for (uri in antreanBulk.take(10)) {
                        val nama = namaBerkas(uri)
                        val t = PembacaAudio.baca(this, uri, nama)
                        val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                        val entri = namaAman(nama.substringBeforeLast('.')) +
                            "_Mastered." + formatEkspor.lowercase()
                        zip.putNextEntry(ZipEntry(entri))
                        tulisHasil(zip, hasil, t.sampleRate,
                            nama.substringBeforeLast('.'))
                        zip.closeEntry()
                    }
                }
                runOnUiThread {
                    pesan("Bulk selesai format $formatEkspor: ${berkasZip.absolutePath}")
                    antreanBulk.clear(); tampilEkspor()
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Bulk gagal: ${e.message}") }
            }
        }
    }

    // ---------- berkas & putar ----------
    private fun pilihBerkas(kode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "audio/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(intent, kode)
    }
    private fun namaBerkas(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { kursor ->
            val idx = kursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && kursor.moveToFirst()) return kursor.getString(idx)
        }
        return "lagu.wav"
    }

    @Deprecated("dipakai untuk pemilih berkas")
    override fun onActivityResult(kode: Int, hasil: Int, data: Intent?) {
        super.onActivityResult(kode, hasil, data)
        if (hasil != RESULT_OK) return
        val uri = data?.data ?: return
        when (kode) {
            KODE_LAGU, KODE_REFERENSI -> {
                pesan("Memuat lagu")
                thread {
                    try {
                        val t = PembacaAudio.baca(this, uri, namaBerkas(uri))
                        runOnUiThread {
                            if (kode == KODE_LAGU) trek = t else referensi = t
                            pesan("Dimuat: ${t.nama}")
                            tampilHalaman()
                        }
                    } catch (e: Exception) {
                        runOnUiThread { pesan("Gagal memuat: ${e.message}") }
                    }
                }
            }
            KODE_BULK -> {
                if (antreanBulk.size >= 10) pesan("Antrean bulk penuh, 10 trek")
                else { antreanBulk.add(uri); pesan("Ditambah: ${namaBerkas(uri)}") }
                tampilEkspor()
            }
            KODE_EKSPOR -> {
                val t = trek ?: return
                pesan("Mengekspor $formatEkspor")
                thread {
                    try {
                        val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                        contentResolver.openOutputStream(uri)?.use { out ->
                            tulisHasil(out, hasil, t.sampleRate,
                                t.nama.substringBeforeLast('.'))
                        }
                        runOnUiThread { pesan("Ekspor selesai $formatEkspor") }
                    } catch (e: Exception) {
                        runOnUiThread { pesan("Ekspor gagal: ${e.message}") }
                    }
                }
            }
            KODE_UNDUH_SUNO -> kerjakanUnduhanSuno(uri)
        }
    }

    private fun putarHasil() {
        val t = trek ?: run { pesan("Muat lagu dulu"); return }
        thread {
            val sumber = if (putarAsli) {
                // A/B setara level: asli disamakan loudness-nya
                val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                val lm = MasterEngine.ukurLoudness(hasil, t.sampleRate).integratedLufs
                val la = MasterEngine.ukurLoudness(t.sampel, t.sampleRate).integratedLufs
                val g = com.pla.mastering.dsp.dbKeLinear((lm - la).coerceIn(-12f, 12f))
                FloatArray(t.sampel.size) { t.sampel[it] * g }
            } else MasterEngine.proses(t.sampel, t.sampleRate, params)
            runOnUiThread {
                putarSampel(sumber, t.sampleRate,
                    if (putarAsli) "Memutar asli, loudness disamakan"
                    else "Memutar hasil mastering")
            }
        }
    }

    private fun putarSampel(sumber: FloatArray, sr: Int, keteranganPutar: String) {
        berhenti()
        sedangPutar = true
        pesan(keteranganPutar)
        thread {
            val batas = if (loopAktif)
                minOf(sumber.size, cuplikanDetik * sr * 2) else sumber.size
            val pcm = ShortArray(batas)
            for (i in 0 until batas) {
                pcm[i] = (sumber[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(pcm.size * 2, 8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            jalur = track
            track.play()
            do {
                var posisi = 0
                while (sedangPutar && posisi < pcm.size) {
                    val tulis = track.write(pcm, posisi,
                        minOf(8192, pcm.size - posisi))
                    if (tulis <= 0) break
                    posisi += tulis
                }
            } while (sedangPutar && loopAktif)
            berhenti()
            runOnUiThread { if (halaman == "Beranda") tampilBeranda() }
        }
        if (halaman == "Beranda") tampilBeranda()
    }

    private fun berhenti() {
        sedangPutar = false
        try { jalur?.pause(); jalur?.flush(); jalur?.release() } catch (_: Exception) {}
        jalur = null
    }

    companion object {
        private const val KODE_LAGU = 1
        private const val KODE_REFERENSI = 2
        private const val KODE_BULK = 3
        private const val KODE_EKSPOR = 4
        private const val KODE_UNDUH_SUNO = 5
    }
}
