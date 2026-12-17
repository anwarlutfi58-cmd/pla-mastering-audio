package com.pla.mastering.ui

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pla.mastering.audio.PembacaAudio
import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.audio.TrekAudio
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetMastering
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** PLA Mastering Audio — mastering profesional langsung di HP.
 *  Tanpa login, tanpa unggah: audio tidak pernah meninggalkan HP.
 *  Daftar vertikal rapi, label TalkBack jelas tiap kontrol. */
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
    private val antreanBulk = ArrayList<Uri>()
    @Volatile private var sedangPutar = false
    private var jalur: AudioTrack? = null
    private lateinit var wadah: LinearLayout
    private var halaman = "Beranda"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            "Preset" -> tampilPreset()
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
        keterangan("Mastering profesional langsung di HP. Tanpa login, " +
            "audio tidak diunggah ke mana pun.")
        val t = trek
        keterangan(if (t == null) "Belum ada lagu dimuat."
            else "Lagu: ${t.nama}, ${t.sampel.size / 2 / t.sampleRate} detik, " +
                "${t.sampleRate} Hz")
        tombol("Muat Lagu") { pilihBerkas(KODE_LAGU) }
        tombol(if (sedangPutar) "Berhenti" else "Putar Hasil Mastering") {
            if (sedangPutar) { berhenti(); tampilBeranda() } else putar()
        }
        saklar("Dengar Asli (A/B)", putarAsli) { putarAsli = it }
        saklar("Ulangi Cuplikan (Loop)", loopAktif) { loopAktif = it }
        geser("Panjang cuplikan", 1f, 30f, cuplikanDetik.toFloat(), "detik") {
            cuplikanDetik = it.toInt().coerceIn(1, 30)
        }
        tombol("Analisis Loudness dan Spektrum") { analisis() }
        judul("Alat Mastering")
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
        tombol("Simpan Preset Saya") { simpanPreset() }
        tombol("Muat Preset Saya") { muatPreset() }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }
    private fun berkasPreset() = File(filesDir, "preset-mastering.txt")
    private fun simpanPreset() {
        berkasPreset().writeText(params.keTeks())
        pesan("Preset tersimpan di HP, tanpa batas jumlah")
    }
    private fun muatPreset() {
        val f = berkasPreset()
        if (!f.exists()) { pesan("Belum ada preset tersimpan"); return }
        params = MasterParams.dariTeks(f.readText())
        pesan("Preset dimuat")
    }

    // ---------- EQ ----------
    private fun tampilEq() {
        bersih(); judul("EQ Parametrik 20 Hz sampai 20 kHz")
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
                var lr = 0.0; var ll = 0.0; var rr = 0.0
                var i = 0
                while (i + 1 < hasil.size) {
                    lr += hasil[i] * hasil[i + 1]; ll += hasil[i] * hasil[i]
                    rr += hasil[i + 1] * hasil[i + 1]; i += 2
                }
                val korelasi = if (ll > 0 && rr > 0) lr / kotlin.math.sqrt(ll * rr) else 0.0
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
        keterangan(referensi?.let { "Referensi: ${it.nama}" }
            ?: "Belum ada trek referensi dimuat.")
        tombol("Muat Trek Referensi dari Berkas") { pilihBerkas(KODE_REFERENSI) }
        tombol("Bandingkan Loudness dan Spektrum") {
            val t = trek; val r = referensi
            if (t == null || r == null) { pesan("Muat lagu dan referensi dulu"); return@tombol }
            thread {
                val lm = MasterEngine.ukurLoudness(t.sampel, t.sampleRate)
                val lr = MasterEngine.ukurLoudness(r.sampel, r.sampleRate)
                val sm = MasterEngine.analisisSpektrum(t.sampel, t.sampleRate)
                val sref = MasterEngine.analisisSpektrum(r.sampel, r.sampleRate)
                val teks = "Lagu Anda ${String.format("%.1f", lm.integratedLufs)} LUFS, " +
                    "referensi ${String.format("%.1f", lr.integratedLufs)} LUFS. " +
                    "Selisih spektrum referensi dikurangi lagu Anda: " +
                    "Sub-Bass ${String.format("%.0f", sref[0] - sm[0])} desibel, " +
                    "Bass ${String.format("%.0f", sref[1] - sm[1])} desibel, " +
                    "Menengah ${String.format("%.0f", sref[2] - sm[2])} desibel, " +
                    "Tinggi ${String.format("%.0f", sref[3] - sm[3])} desibel."
                runOnUiThread { keterangan(teks); pesan(teks) }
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
        keterangan("Dengar cuplikan yang sama bergantian: pakai tombol Putar " +
            "dan saklar Dengar Asli di Beranda, panjang cuplikan 1 sampai 30 detik.")
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
    }

    // ---------- Ekspor ----------
    private fun tampilEkspor() {
        bersih(); judul("Ekspor dan Bulk")
        pilihan("Format WAV bit depth", listOf("16", "24", "32"),
            bitEkspor.toString()) { bitEkspor = it.toInt() }
        keterangan("WAV 16-bit, 24-bit, atau 32-bit float. " +
            "Tanpa batas ekspor per hari, tanpa login.")
        tombol("Ekspor Hasil Mastering") {
            val t = trek ?: run { pesan("Muat lagu dulu"); return@tombol }
            val nama = t.nama.substringBeforeLast('.') + "_Mastered.wav"
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_TITLE, nama)
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(intent, KODE_EKSPOR)
        }
        judul("Bulk Mastering sampai 10 Trek")
        keterangan("Antrean bulk: ${antreanBulk.size} trek")
        tombol("Tambah Trek ke Antrean Bulk") { pilihBerkas(KODE_BULK) }
        tombol("Proses Bulk dan Simpan ZIP") { prosesBulk() }
        tombol("Kembali ke Beranda") { keHalaman("Beranda") }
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
                        val entri = nama.substringBeforeLast('.') + "_Mastered.wav"
                        zip.putNextEntry(ZipEntry(entri))
                        PenulisWav.tulis(zip, hasil, t.sampleRate, bitEkspor)
                        zip.closeEntry()
                    }
                }
                runOnUiThread {
                    pesan("Bulk selesai: ${berkasZip.absolutePath}")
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
                pesan("Mengekspor")
                thread {
                    try {
                        val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                        contentResolver.openOutputStream(uri)?.use { out ->
                            PenulisWav.tulis(out, hasil, t.sampleRate, bitEkspor)
                        }
                        runOnUiThread { pesan("Ekspor selesai WAV $bitEkspor-bit") }
                    } catch (e: Exception) {
                        runOnUiThread { pesan("Ekspor gagal: ${e.message}") }
                    }
                }
            }
        }
    }

    private fun putar() {
        val t = trek ?: run { pesan("Muat lagu dulu"); return }
        berhenti()
        sedangPutar = true
        pesan(if (putarAsli) "Memutar asli" else "Memutar hasil mastering")
        thread {
            val sumber = if (putarAsli) {
                // A/B setara level: asli disamakan loudness-nya
                val hasil = MasterEngine.proses(t.sampel, t.sampleRate, params)
                val lm = MasterEngine.ukurLoudness(hasil, t.sampleRate).integratedLufs
                val la = MasterEngine.ukurLoudness(t.sampel, t.sampleRate).integratedLufs
                val g = com.pla.mastering.dsp.dbKeLinear((lm - la).coerceIn(-12f, 12f))
                FloatArray(t.sampel.size) { t.sampel[it] * g }
            } else MasterEngine.proses(t.sampel, t.sampleRate, params)
            val batas = if (loopAktif)
                minOf(sumber.size, cuplikanDetik * t.sampleRate * 2) else sumber.size
            val pcm = ShortArray(batas)
            for (i in 0 until batas) {
                pcm[i] = (sumber[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(t.sampleRate)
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
        tampilBeranda()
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
    }
}
