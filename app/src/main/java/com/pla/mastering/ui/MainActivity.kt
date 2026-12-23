package com.pla.mastering.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pla.mastering.audio.PembacaAudio
import com.pla.mastering.audio.PenulisFlac
import com.pla.mastering.audio.PenulisMp3
import com.pla.mastering.audio.PenulisWav
import com.pla.mastering.audio.Suno
import com.pla.mastering.audio.TrekAudio
import com.pla.mastering.dsp.AsistenMastering
import com.pla.mastering.dsp.EksporAudio
import com.pla.mastering.dsp.GenreMastering
import com.pla.mastering.dsp.PilihanEkspor
import com.pla.mastering.dsp.HasilLoudness
import com.pla.mastering.dsp.MasterEngine
import com.pla.mastering.dsp.MasterParams
import com.pla.mastering.dsp.PresetMastering
import com.pla.mastering.dsp.PresetStore
import com.pla.mastering.dsp.PratinjauRealTime
import com.pla.mastering.dsp.judulDariNamaBerkas
import com.pla.mastering.dsp.tombolMasteringAktif
import com.pla.mastering.dsp.SaranAsisten
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** PLA Mastering Audio — layar mastering sama seperti masteraudio.pro
 *  di dalam login, semua berfungsi, tanpa login. Daftar vertikal,
 *  teks Indonesia, label TalkBack jelas tiap kontrol beserta nilai.
 *  Yang terkunci Pro di situs (Suno Bulk, Reference Track) di sini
 *  berfungsi penuh. Semua pemrosesan lokal di HP. */
class MainActivity : Activity() {

    // ---------- keadaan ----------
    private var params: MasterParams = MasterParams()
    private var namaPresetAktif = "Default"
    // Genre menu sendiri, terpisah dari Preset: preset bawaan
    // tidak diubah, genre punya resep dan kolomnya sendiri.
    private var genreAktif: String? = null
    private val nilaiKolomGenre = HashMap<String, HashMap<String, Float>>()
    private var trek: TrekAudio? = null
    private var referensi: TrekAudio? = null
    private var hasilMaster: FloatArray? = null
    private var gainAsliLevel = 1f
    private var perluProses = true
    @Volatile private var potretParams: MasterParams = MasterParams()
    @Volatile private var perluSeedRiwayat = true
    @Volatile private var sedangProses = false
    private var loudHasil: HasilLoudness? = null
    private var loudAsli: HasilLoudness? = null
    private var spektrumHasil: FloatArray? = null
    private var spektrumAsli: FloatArray? = null
    private var korelasiHasil = 0f
    private var grKompresorDb: Float? = null
    private var reduksiLimiterDb: Float? = null
    private var saranAsisten: SaranAsisten? = null
    private var genreTerdeteksi = ""
    private var modeFase = "L/R"
    private var zoomWaveform = 1.0f
    private var wilayahAwalDetik = 0f
    private var wilayahAkhirDetik = 0f
    private var abAsli = false
    private var pilihanEksporTertunda: PilihanEkspor? = null
    @Volatile private var sedangEkspor = false
    private var bulkFormat = "WAV"
    private var tautanBulkTertunda: List<String> = emptyList()
    private var namaEksporLer = "Default"

    // ---------- pemutar ----------
    @Volatile private var sedangMain = false
    @Volatile private var jedaMain = false
    @Volatile private var posisiFrame = 0L
    @Volatile private var generasiPutar = 0
    @Volatile private var loopLaguAktif = false
    private var jalur: AudioTrack? = null
    private var ketukPreviousTerakhir = 0L
    private val penangan = Handler(Looper.getMainLooper())

    // ---------- tampilan ----------
    private lateinit var gulir: ScrollView
    private lateinit var wadah: LinearLayout
    private val labelDinamis = HashMap<String, TextView>()
    private val tombolDinamis = HashMap<String, Button>()
    private val saklarDinamis = HashMap<String, Switch>()
    private val kolomDinamis = HashMap<String, KolomRef>()
    private var menjagaSaklar = false
    private var seekPosisi: SeekBar? = null
    private var seekPosisiDigeser = false
    private var kelompokAktif: String? = null
    private var layarTerakhir: String? = null

    /** Kontrol kolom isian nilai seperti aslinya: kolom angka yang
     *  diketuk lalu diisi nilainya, bukan slider geser kanan-kiri.
     *  Label terbaca nama kontrol + nilai + satuan. */
    private class KolomRef(
        val label: String, val min: Float, val maks: Float,
        val logSkala: Boolean, val format: (Float) -> String,
        val teks: TextView, val kolom: EditText,
        val tombolKurangi: Button, val tombolTambah: Button,
        var nilai: Float, val ubah: (Float) -> Unit
    ) {
        /** True saat teks kolom ditulis program (bukan ketikan
         *  pengguna), supaya pengamat teks tidak memicu ubah lagi. */
        var sedangDiaturProgram = false
        fun teksNilai(): String {
            val desimal = when {
                maks - min <= 2f -> 2
                maks - min <= 30f -> 1
                else -> 0
            }
            var t = String.format(Locale.US, "%.${desimal}f", nilai)
            if (t.contains(".")) t = t.trimEnd('0').trimEnd('.')
            if (t == "-0") t = "0"
            return t
        }
        fun segarkanLabel() {
            val t = "$label: ${format(nilai)}"
            teks.text = t
            teks.contentDescription = t
            kolom.contentDescription = "Kolom $label, kini ${format(nilai)}. " +
                "Ketuk untuk mengisi nilai ${format(min)} sampai ${format(maks)}. " +
                "Nilai langsung berlaku saat diketik, tanpa Enter"
            tombolKurangi.contentDescription =
                "Kurangi $label, kini ${format(nilai)}"
            tombolTambah.contentDescription =
                "Tambah $label, kini ${format(nilai)}"
        }
        fun aturNilai(v: Float, panggilUbah: Boolean) {
            nilai = v.coerceIn(min, maks)
            sedangDiaturProgram = true
            kolom.setText(teksNilai())
            sedangDiaturProgram = false
            segarkanLabel()
            if (panggilUbah) ubah(nilai)
        }
        /** Ketikan pengguna langsung berlaku seketika, TANPA
         *  Enter dan tanpa menulis ulang teks kolom (kursor
         *  tidak melompat): nilai sah langsung diteruskan ke
         *  ubah, bunyi berubah real time pada blok berikutnya. */
        fun terapkanKetikLangsung(): Boolean {
            val mentah = kolom.text.toString().trim()
                .replace(",", ".")
                .filter { it.isDigit() || it == '.' || it == '-' }
            val v = mentah.toFloatOrNull() ?: return false
            nilai = v.coerceIn(min, maks)
            segarkanLabel()
            ubah(nilai)
            return true
        }
        fun langkah(): Float {
            val rentang = maks - min
            return when {
                rentang <= 2f -> 0.05f
                rentang <= 10f -> 0.1f
                rentang <= 60f -> 0.5f
                rentang <= 300f -> 5f
                rentang <= 1000f -> 10f
                else -> 100f
            }
        }
        fun geserSatuLangkah(naik: Boolean) {
            val baru = if (logSkala) {
                if (naik) nilai * 1.059f else nilai / 1.059f
            } else if (naik) nilai + langkah() else nilai - langkah()
            aturNilai(baru, true)
        }
        /** Terapkan isi kolom; kembalikan false bila bukan angka. */
        fun terapkanIsiKolom(): Boolean {
            val mentah = kolom.text.toString().trim()
                .replace(",", ".")
                .filter { it.isDigit() || it == '.' || it == '-' }
            val v = mentah.toFloatOrNull() ?: return false
            aturNilai(v, true)
            return true
        }
    }

    private val penyimpanPreset: PresetStore
        get() = PresetStore(File(filesDir, "preset-mastering"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        params = try { PresetMastering.presetBawaan("Default") }
            catch (_: Exception) { MasterParams() }
        terapkanBawaanLayar()
        val pref = getSharedPreferences("pla-mastering", MODE_PRIVATE)
        params.temaGelap = pref.getBoolean("temaGelap", params.temaGelap)
        gulir = ScrollView(this)
        wadah = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 32)
        }
        gulir.addView(wadah)
        setContentView(gulir)
        bangunLayar()
        mulaiPenandaPosisi()
        // Persetujuan keamanan + panduan cukup sekali saja,
        // tidak meminta lagi setiap aplikasi dibuka.
        if (!pref.getBoolean("persetujuanAwalSelesai", false))
            dialogKeamananLaluPanduan()
    }

    override fun onDestroy() {
        berhentiTotal()
        penangan.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val kelompok = kelompokAktif
        if (kelompok != null && kelompok.startsWith("Genre: ")) {
            // Dari layar satu genre kembali ke daftar Genre.
            kelompokAktif = "Genre"
            bangunLayar()
        } else if (kelompok != null) {
            kelompokAktif = null
            bangunLayar()
        } else super.onBackPressed()
    }

    /** Nilai bawaan layar persis spesifikasi situs. */
    private fun terapkanBawaanLayar() {
        params.inputGainDb = 0f
        params.dcOffsetAktif = false
        params.dcFreqHz = 15f
        params.outputGainDb = 0f
        params.targetLufs = -14f
        params.normalizeAktif = false
        params.platform = "Custom"
        params.addaAktif = false
        params.addaSampleRate = 48000
        params.addaKarakter = 0
        params.msSideGain = 1.0f
        params.msAktif = false
        params.addaAdc = false
        params.addaDac = false
        params.loudnessGainAktif = false
        params.loudnessGainDb = 0f
        params.eqAktif = false
        if (params.eqFreqHz.isEmpty()) {
            params.eqFreqHz.addAll(listOf(60f, 250f, 1000f, 4000f, 12000f))
            params.eqGainDb.addAll(listOf(0f, 0f, 0f, 0f, 0f))
        }
        params.mbAktif = false
        params.mbLink = false
        for (i in params.mbBypass.indices) params.mbBypass[i] = false
        params.driveAktif = false
        params.driveBypass = false
        params.driveTabung = 0
        params.driveJumlah = 1f
        params.driveDensity = 2f
        params.compAktif = false
        params.compThreshDb = -18f
        params.compRatio = 4f
        params.compAttackMs = 10f
        params.compReleaseMs = 100f
        params.compOutputDb = 0f
        params.hfAktif = false
        params.hfAmbangDb = -18f
        params.hfRasio = 1.4f
        params.hfFrekuensi = 12000f
        params.hfLepasMs = 120f
        params.limiterAktif = false
        params.limiterThresholdDb = -0.3f
        params.limiterCeilingDb = -0.3f
        params.limiterReleaseMs = 50f
        params.stereoAktif = false
        params.lebarPersen = 100f
        params.temaGelap = true
        params.fadeInMs = 10
        params.fadeOutMs = 10
        params.monoCheck = false
        params.masterAktif = false
        params.loopAktif = false
    }

    // ---------- warna tema ----------
    private fun warnaLatar() = if (params.temaGelap) Color.parseColor("#121212")
        else Color.parseColor("#FAFAFA")
    private fun warnaPanel() = if (params.temaGelap) Color.parseColor("#1E1E1E")
        else Color.parseColor("#FFFFFF")
    private fun warnaTeks() = if (params.temaGelap) Color.parseColor("#F2F2F2")
        else Color.parseColor("#111111")
    private fun warnaTombol() = if (params.temaGelap) Color.parseColor("#2C2C2C")
        else Color.parseColor("#E6E6E6")
    private fun warnaAksen() = if (params.temaGelap) Color.parseColor("#4FC3F7")
        else Color.parseColor("#1565C0")

    private fun pesan(teks: String) =
        Toast.makeText(this, teks, Toast.LENGTH_LONG).show()

    private fun tandaiBerubah() {
        perluProses = true
        // Potret terbaru untuk pratinjau real time: perubahan kontrol
        // langsung terdengar pada blok berikutnya saat lagu berbunyi.
        potretParams = params.salin()
        aturLabel("statusProses",
            if (trek == null) "Belum ada trek. Upload atau impor Suno dulu."
            else "Pratinjau real time: perubahan kontrol langsung " +
                "terdengar saat lagu berbunyi.")
    }

    private fun fmt(v: Float, desimal: Int = 1): String =
        String.format(Locale.US, "%.${desimal}f", v)
    private fun fmtDb(v: Float): String = "${fmt(v)} dB"
    private fun fmtHz(v: Float): String =
        if (v >= 1000f) "${fmt(v / 1000f)} kHz" else "${v.toInt()} Hz"
    private fun fmtWaktu(detik: Float): String {
        val total = detik.toInt().coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }
    private fun dbDariLinear(x: Float): Float =
        if (x <= 1e-9f) -120f else (20f * log10(x.toDouble())).toFloat()
    private fun linearDariDb(db: Float): Float = 10f.pow(db / 20f)

    // ---------- pembantu tampilan ----------
    private fun panel(judulPanel: String): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(warnaPanel())
            setPadding(16, 12, 16, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12; bottomMargin = 2
            }
        }
        p.addView(TextView(this).apply {
            text = judulPanel
            textSize = 18f
            setTextColor(warnaTeks())
            contentDescription = "Panel $judulPanel"
            setPadding(0, 2, 0, 6)
        })
        wadah.addView(p)
        return p
    }

    private fun labelKe(induk: LinearLayout, teks: String, kunci: String? = null,
                        ukuran: Float = 16f): TextView {
        val tv = TextView(this).apply {
            text = teks; textSize = ukuran
            setTextColor(warnaTeks())
            contentDescription = teks
            setPadding(0, 4, 0, 4)
        }
        induk.addView(tv)
        if (kunci != null) labelDinamis[kunci] = tv
        return tv
    }

    private fun aturLabel(kunci: String, teks: String) {
        labelDinamis[kunci]?.let { it.text = teks; it.contentDescription = teks }
    }

    private fun tombolKe(induk: LinearLayout, teks: String, kunci: String? = null,
                         aksi: () -> Unit): Button {
        val b = Button(this).apply {
            text = teks; contentDescription = teks; textSize = 16f
            setTextColor(warnaTeks())
            setBackgroundColor(warnaTombol())
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(18, 12, 18, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 6 }
            setOnClickListener { aksi() }
        }
        induk.addView(b)
        if (kunci != null) tombolDinamis[kunci] = b
        return b
    }

    /** Nonaktifkan tombol sampai berkas termuat dan judul terbaca. */
    private fun kunciSampaiTrekDimuat(b: Button, label: String) {
        val aktif = tombolMasteringAktif(trek != null, trek?.nama)
        b.isEnabled = aktif
        if (!aktif) b.contentDescription =
            "$label, belum aktif, unggah berkas dulu"
    }

    private fun aturTombol(kunci: String, teks: String) {
        tombolDinamis[kunci]?.let { it.text = teks; it.contentDescription = teks }
        if (kunci == "playPause")
            tombolDinamis["playPauseAtas"]?.let {
                it.text = teks; it.contentDescription = teks
            }
    }

    private fun saklarKe(induk: LinearLayout, label: String, nilai: Boolean,
                         kunci: String? = null, ubah: (Boolean) -> Unit): Switch {
        val s = Switch(this).apply {
            text = label; isChecked = nilai; textSize = 17f
            setTextColor(warnaTeks())
            contentDescription = "$label, ${if (nilai) "ON" else "OFF"}"
            setPadding(0, 8, 0, 8)
            setOnCheckedChangeListener { _, v ->
                contentDescription = "$label, ${if (v) "ON" else "OFF"}"
                if (!menjagaSaklar) ubah(v)
            }
        }
        induk.addView(s)
        if (kunci != null) saklarDinamis[kunci] = s
        return s
    }

    private fun aturSaklar(kunci: String, nilai: Boolean) {
        val s = saklarDinamis[kunci] ?: return
        menjagaSaklar = true
        s.isChecked = nilai
        menjagaSaklar = false
    }

    /** Kolom isian nilai: label, kolom angka, tombol Kurangi/Tambah. */
    private fun kolomKe(induk: LinearLayout, label: String, min: Float, maks: Float,
                        nilai: Float, format: (Float) -> String,
                        kunci: String? = null, logSkala: Boolean = false,
                        ubah: (Float) -> Unit): KolomRef {
        val teks = TextView(this).apply {
            textSize = 16f; setTextColor(warnaTeks()); setPadding(0, 12, 0, 0)
        }
        induk.addView(teks)
        val baris = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val kolom = EditText(this).apply {
            textSize = 18f
            setTextColor(warnaTeks())
            setBackgroundColor(warnaTombol())
            gravity = Gravity.CENTER
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
            setPadding(16, 14, 16, 14)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun tombolLangkah(tanda: String): Button = Button(this).apply {
            text = tanda; textSize = 20f
            setTextColor(warnaTeks())
            setBackgroundColor(warnaTombol())
            setPadding(28, 10, 28, 10)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (tanda == "+") leftMargin = 10 else rightMargin = 10
            }
        }
        val tombolKurangi = tombolLangkah("-")
        val tombolTambah = tombolLangkah("+")
        baris.addView(tombolKurangi)
        baris.addView(kolom)
        baris.addView(tombolTambah)
        induk.addView(baris)
        val ref = KolomRef(label, min, maks, logSkala, format, teks, kolom,
            tombolKurangi, tombolTambah, nilai.coerceIn(min, maks), ubah)
        kolom.setText(ref.teksNilai())
        ref.segarkanLabel()
        // Nilai langsung berlaku saat diketik, tanpa Enter:
        // tiap perubahan teks yang sah langsung mengubah
        // parameter dan bunyi real time.
        kolom.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int,
                                           b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int,
                                       b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!ref.sedangDiaturProgram) ref.terapkanKetikLangsung()
            }
        })
        kolom.setOnFocusChangeListener { _, fokus ->
            if (fokus) kolom.selectAll()
            else if (!ref.terapkanIsiKolom()) {
                ref.aturNilai(ref.nilai, false)
                pesan("$label: isi angka ${format(min)} sampai ${format(maks)}")
            }
        }
        // Enter tetap boleh, tetapi tidak wajib: nilai sudah
        // berlaku sejak diketik.
        kolom.setOnEditorActionListener { _, aksi, _ ->
            if (aksi == EditorInfo.IME_ACTION_DONE) {
                if (!ref.terapkanIsiKolom()) {
                    ref.aturNilai(ref.nilai, false)
                    pesan("$label: isi angka ${format(min)} sampai ${format(maks)}")
                } else {
                    pesan("$label: ${format(ref.nilai)}")
                }
                kolom.clearFocus()
                true
            } else false
        }
        tombolKurangi.setOnClickListener {
            ref.geserSatuLangkah(false)
            pesan("$label: ${format(ref.nilai)}")
        }
        tombolTambah.setOnClickListener {
            ref.geserSatuLangkah(true)
            pesan("$label: ${format(ref.nilai)}")
        }
        if (kunci != null) kolomDinamis[kunci] = ref
        return ref
    }

    /** Tombol pilihan: ketuk membuka daftar pilih (dropdown). */
    private fun pilihanKe(induk: LinearLayout, label: String, nilaiKini: String,
                          kunci: String? = null,
                          buka: () -> Unit): Button =
        tombolKe(induk, "$label: $nilaiKini. Ketuk untuk memilih", kunci) { buka() }

    private fun dialogPilih(judulDialog: String, daftar: List<String>,
                            terpilih: Int, pilih: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(judulDialog)
            .setSingleChoiceItems(daftar.toTypedArray(), terpilih) { d, i ->
                d.dismiss(); pilih(i)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun dialogInfo(judulDialog: String, isi: String) {
        AlertDialog.Builder(this)
            .setTitle(judulDialog)
            .setMessage(isi)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun kolomDialog(label: String, awal: String = "",
                            multiBaris: Boolean = false,
                            angka: Boolean = false): EditText =
        EditText(this).apply {
            setText(awal)
            hint = label
            contentDescription = label
            textSize = 17f
            setTextColor(warnaTeks())
            setHintTextColor(warnaTeks())
            if (multiBaris) { setSingleLine(false); minLines = 4 }
            if (angka) inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

    // ---------- layar utama ----------
    /** Kelompok menu: tiap kelompok layarnya sendiri, dekat dituju,
     *  mengikuti kelompok panel aslinya. */
    private val daftarKelompok: List<Pair<String, () -> Unit>>
        get() = listOf(
            "Input & Output" to { bangunInputOutput() },
            "Reference Track" to { bangunReferensi() },
            "AD/DA Simulator" to { bangunAdda() },
            "Loudness" to { bangunLoudnessGain(); bangunLoudnessMeter() },
            "Waveform, Spectrum & Phase" to { bangunWaveformSpektrumFase() },
            "EQ & Multiband" to { bangunEqMultiband() },
            "Vintage Drive" to { bangunDrive() },
            "AI Assistant" to { bangunAsisten() },
            "Compressor & Limiter" to {
                bangunKompresor(); bangunHf(); bangunLimiter()
            },
            "Stereo" to { bangunStereo() },
            "Genre" to { bangunGenre() },
            "Preset" to { bangunPreset() }
        )

    private fun bangunLayar() {
        val layarKini = kelompokAktif ?: "Beranda"
        val posisiGulir = if (::gulir.isInitialized && layarKini == layarTerakhir)
            gulir.scrollY else 0
        layarTerakhir = layarKini
        labelDinamis.clear(); tombolDinamis.clear()
        saklarDinamis.clear(); kolomDinamis.clear()
        wadah.removeAllViews()
        gulir.setBackgroundColor(warnaLatar())
        wadah.setBackgroundColor(warnaLatar())

        // Tombol tema di pojok kiri atas saja, seperti aslinya.
        tombolKe(wadah, if (params.temaGelap) "Tema terang"
            else "Tema gelap", "tema") {
            params.temaGelap = !params.temaGelap
            getSharedPreferences("pla-mastering", MODE_PRIVATE).edit()
                .putBoolean("temaGelap", params.temaGelap).apply()
            bangunLayar()
            pesan(if (params.temaGelap) "Tema gelap aktif"
                else "Tema terang aktif")
        }
        labelKe(wadah, "PLA Mastering Audio", ukuran = 20f)
        labelKe(wadah, trek?.let {
            "Trek: ${it.nama}, ${fmtWaktu(durasiDetik())}, ${it.sampleRate} Hz"
        } ?: "Belum ada trek. Upload atau impor Suno dulu.", "infoTrek")
        if (kelompokAktif == null) labelKe(wadah,
            if (perluProses && trek != null)
                "Pratinjau real time: perubahan kontrol langsung " +
                    "terdengar saat lagu berbunyi."
            else if (trek == null) "Siap."
            else "Hasil mastering siap didengar.", "statusProses")
        bangunPemutarAtas()

        val kelompok = kelompokAktif
        if (kelompok == null) {
            bangunBilahAtas()
            val menu = panel("Kelompok Menu")
            for ((nama, _) in daftarKelompok) {
                tombolKe(menu, "Menu $nama") {
                    kelompokAktif = nama
                    bangunLayar()
                }
            }
            kunciSampaiTrekDimuat(
                tombolKe(menu, "Menu Export") { dialogExport() },
                "Menu Export")
        } else {
            labelKe(wadah, "Menu $kelompok", ukuran = 18f)
            if (kelompok.startsWith("Genre: ")) {
                bangunGenreSatu(kelompok.removePrefix("Genre: "))
            } else {
                daftarKelompok.firstOrNull { it.first == kelompok }
                    ?.second?.invoke()
            }
        }
        bangunTransport()

        gulir.post { gulir.scrollTo(0, posisiGulir) }
        segarkanSemuaMeter()
    }

    /** Pemutar ringkas di atas, bersih dan rapi: Play/Pause dan
     *  Loop mengulangi lagu langsung terjangkau di menu mana pun
     *  tanpa gulir panjang. Transport lengkap tetap di bawah. */
    private fun bangunPemutarAtas() {
        val p = panel("Pemutar")
        kunciSampaiTrekDimuat(
            tombolKe(p, if (sedangMain && !jedaMain) "Pause" else "Play",
                "playPauseAtas") { ketukPlayPause() },
            if (sedangMain && !jedaMain) "Pause" else "Play")
        saklarKe(p, "Loop mengulangi lagu", loopLaguAktif, "loopLagu") {
            loopLaguAktif = it
            aturSaklar("loopLaguBawah", it)
            pesan(if (it) "Loop mengulangi lagu aktif, lagu diulang " +
                "dari awal terus" else "Loop mengulangi lagu mati")
        }
    }

    private fun bangunBilahAtas() {
        val p = panel("Menu Utama")
        tombolKe(p, "Upload") { pilihBerkasAudio(KODE_UPLOAD) }
        tombolKe(p, "Suno (Import from Suno)") { dialogSuno() }
        tombolKe(p, "Suno Bulk") { dialogSunoBulk() }
        kunciSampaiTrekDimuat(
            tombolKe(p, "Export") { dialogExport() }, "Export")
        pilihanKe(p, "Preset aktif", namaPresetAktif, "presetAktif") {
            dialogPilihPresetAktif()
        }
        tombolKe(p, "Buka daftar preset") { dialogDaftarPreset() }
        tombolKe(p, "Kelola Preset") { dialogKelolaPreset() }
        tombolKe(p, "Save preset") { dialogSimpanPreset() }
    }


    private fun bangunInputOutput() {
        val p = panel("INPUT")
        val gainMasuk = kolomKe(p, "Input Gain", -24f, 24f, params.inputGainDb,
            { fmtDb(it) }, "inputGain") {
            params.inputGainDb = it; tandaiBerubah()
        }
        tombolKe(p, "Reset Input Gain ke 0 dB") {
            gainMasuk.aturNilai(0f, true); pesan("Input Gain 0 dB")
        }
        saklarKe(p, "DC OFFSET / High-pass 15 Hz", params.dcOffsetAktif) {
            params.dcOffsetAktif = it; params.dcFreqHz = 15f; tandaiBerubah()
        }
        labelKe(p, "METERS L/R: belum ada trek.", "meterLR")

        val o = panel("OUTPUT")
        kolomKe(o, "Output Gain", -24f, 24f, params.outputGainDb,
            { fmtDb(it) }, "outputGain") {
            params.outputGainDb = it; tandaiBerubah()
        }
        kolomKe(o, "Target LUFS", -60f, 0f, params.targetLufs,
            { "${fmt(it)} LUFS" }, "targetLufs") {
            params.targetLufs = it; tandaiBerubah()
        }
        saklarKe(o, "Normalize", params.normalizeAktif) {
            params.normalizeAktif = it; tandaiBerubah()
        }
        pilihanKe(o, "Quality Mode", NAMA_KUALITAS[params.qualityMode.coerceIn(0, 2)],
            "qualityMode") {
            dialogPilih("Quality Mode", NAMA_KUALITAS.toList(),
                params.qualityMode.coerceIn(0, 2)) { i ->
                params.qualityMode = i
                aturTombol("qualityMode",
                    "Quality Mode: ${NAMA_KUALITAS[i]}. Ketuk untuk memilih")
                tandaiBerubah()
                pesan("Quality Mode ${NAMA_KUALITAS[i]}")
            }
        }
    }

    private fun bangunReferensi() {
        val p = panel("Reference Track")
        labelKe(p, referensi?.let { "Referensi: ${it.nama}, " +
            "${fmtWaktu(it.sampel.size / 2f / it.sampleRate)}" }
            ?: "Belum ada trek referensi.", "infoReferensi")
        tombolKe(p, "Pilih berkas referensi") { pilihBerkasAudio(KODE_REFERENSI) }
        labelKe(p, "Banding spektrum: muat trek dan referensi dulu.",
            "bandingReferensi")
        tombolKe(p, "Salin karakter referensi ke EQ") { salinKarakterReferensi() }
    }

    private fun salinKarakterReferensi() {
        val t = trek; val r = referensi
        if (t == null || r == null) {
            pesan("Muat trek dan trek referensi dulu"); return
        }
        pesan("Menghitung karakter referensi")
        thread {
            try {
                val gain = MasterEngine.cocokkanReferensi(t.sampel, r.sampel, t.sampleRate)
                runOnUiThread {
                    while (params.eqGainDb.size < gain.size) {
                        params.eqFreqHz.add(
                            FREK_EQ_BAWAAN.getOrElse(params.eqGainDb.size) { 1000f })
                        params.eqGainDb.add(0f)
                    }
                    for (i in gain.indices) {
                        params.eqGainDb[i] = gain[i].coerceIn(-12f, 12f)
                    }
                    tandaiBerubah()
                    bangunLayar()
                    pesan("Karakter referensi disalin ke EQ. " +
                        "Centang PARAMETRIC EQ untuk mengaktifkannya. " +
                        gain.joinToString(", ") { fmtDb(it) })
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Gagal menyalin karakter: ${e.message}") }
            }
        }
    }

    private fun bangunAdda() {
        val p = panel("AD/DA SIMULATOR")
        saklarKe(p, "AD/DA SIMULATOR", params.addaAktif) {
            params.addaAktif = it; tandaiBerubah()
        }
        pilihanKe(p, "Sample rate",
            labelSampleRate(params.addaSampleRate), "addaSampleRate") {
            dialogPilih("Sample rate AD/DA",
                DAFTAR_SAMPLE_RATE.map { labelSampleRate(it) },
                DAFTAR_SAMPLE_RATE.indexOf(params.addaSampleRate).coerceAtLeast(0)) { i ->
                params.addaSampleRate = DAFTAR_SAMPLE_RATE[i]
                aturTombol("addaSampleRate", "Sample rate: " +
                    "${labelSampleRate(params.addaSampleRate)}. Ketuk untuk memilih")
                tandaiBerubah()
            }
        }
        pilihanKe(p, "Karakter AD/DA",
            KARAKTER_ADDA_UI[params.addaKarakter.coerceIn(0, 2)], "addaKarakter") {
            dialogPilih("Karakter AD/DA", KARAKTER_ADDA_UI.toList(),
                params.addaKarakter.coerceIn(0, 2)) { i ->
                params.addaKarakter = i
                aturTombol("addaKarakter",
                    "Karakter AD/DA: ${KARAKTER_ADDA_UI[i]}. Ketuk untuk memilih")
                tandaiBerubah()
            }
        }
        kolomKe(p, "M/S SIDE GAIN", 0f, 2f, params.msSideGain,
            { "${fmt(it, 2)}X" }, "msSideGain") {
            params.msSideGain = it; tandaiBerubah()
        }
        saklarKe(p, "M/S PROCESSING", params.msAktif) {
            params.msAktif = it; tandaiBerubah()
        }
        saklarKe(p, "ADC ACTIVE", params.addaAdc) {
            params.addaAdc = it; tandaiBerubah()
        }
        saklarKe(p, "DAC ACTIVE", params.addaDac) {
            params.addaDac = it; tandaiBerubah()
        }
    }

    private fun labelSampleRate(sr: Int): String =
        if (sr % 1000 == 0) "${sr / 1000} kHz"
        else "${fmt(sr / 1000f)} kHz"

    private fun bangunLoudnessGain() {
        val p = panel("LOUDNESS GAIN")
        saklarKe(p, "LOUDNESS GAIN", params.loudnessGainAktif) {
            params.loudnessGainAktif = it; tandaiBerubah()
        }
        val g = kolomKe(p, "Loudness Gain", 0f, 18f, params.loudnessGainDb,
            { fmtDb(it) }, "loudnessGain") { v ->
            params.loudnessGainDb = v
            if (v > 0f && !params.limiterAktif) {
                pesan("Centang LIMITER sendiri bila ingin " +
                    "perlindungan di atas 0 dB")
            }
            tandaiBerubah()
        }
        tombolKe(p, "Reset Loudness Gain ke 0 dB") {
            g.aturNilai(0f, true); pesan("Loudness Gain 0,0 dB")
        }
        labelKe(p, "Di atas 0 dB, limiter otomatis aktif.")
    }

    private fun durasiDetik(): Float {
        val t = trek ?: return 0f
        return t.sampel.size / 2f / t.sampleRate
    }

    private fun bangunWaveformSpektrumFase() {
        val p = panel("WAVEFORM")
        labelKe(p, "Waveform: belum ada trek.", "waveform")
        labelKe(p, "Zoom waveform: ${fmt(zoomWaveform)}x", "zoomWaveform")
        tombolKe(p, "Zoom In waveform") {
            zoomWaveform = (zoomWaveform * 2f).coerceAtMost(32f)
            segarkanWaveform()
        }
        tombolKe(p, "Zoom Out waveform") {
            zoomWaveform = (zoomWaveform / 2f).coerceAtLeast(1f)
            segarkanWaveform()
        }
        tombolKe(p, "Zoom Reset waveform 1.0x") {
            zoomWaveform = 1.0f; segarkanWaveform()
        }
        labelKe(p, "Posisi: 0:00 dari ${fmtWaktu(durasiDetik())}", "posisi")
        val durasi = durasiDetik()
        val seek = SeekBar(this).apply {
            max = (durasi * 10).toInt().coerceAtLeast(1)
            progress = (posisiDetik() * 10).toInt().coerceIn(0, max)
            progressTintList = ColorStateList.valueOf(warnaAksen())
            thumbTintList = ColorStateList.valueOf(warnaAksen())
            contentDescription = "Posisi putar, ${fmtWaktu(posisiDetik())} " +
                "dari ${fmtWaktu(durasi)}"
            setPadding(24, 12, 24, 12)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, pr: Int,
                                               dariPengguna: Boolean) {
                    if (!dariPengguna) return
                    lompatKeDetik(pr / 10f)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    seekPosisiDigeser = true
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seekPosisiDigeser = false
                }
            })
        }
        seekPosisi = seek
        p.addView(seek)
        val maksWilayah = durasi.coerceAtLeast(1f)
        kolomKe(p, "Awal wilayah loop", 0f, maksWilayah,
            wilayahAwalDetik.coerceIn(0f, maksWilayah),
            { fmtWaktu(it) }, "wilayahAwal") { v ->
            wilayahAwalDetik = v
            if (wilayahAkhirDetik <= v) {
                wilayahAkhirDetik = (v + 1f).coerceAtMost(maksWilayah)
                kolomDinamis["wilayahAkhir"]?.aturNilai(wilayahAkhirDetik, false)
            }
            segarkanWaveform()
        }
        kolomKe(p, "Akhir wilayah loop", 0f, maksWilayah,
            wilayahAkhirDetik.coerceIn(0f, maksWilayah),
            { fmtWaktu(it) }, "wilayahAkhir") { v ->
            wilayahAkhirDetik = v
            if (wilayahAwalDetik >= v) {
                wilayahAwalDetik = (v - 1f).coerceAtLeast(0f)
                kolomDinamis["wilayahAwal"]?.aturNilai(wilayahAwalDetik, false)
            }
            segarkanWaveform()
        }
        labelKe(p, "Wilayah loop: ${fmtWaktu(wilayahAwalDetik)} sampai " +
            fmtWaktu(wilayahAkhirDetik), "wilayahLoop")

        val s = panel("SPECTRUM ANALYZER")
        labelKe(s, "Spektrum: belum ada trek.", "spektrum")

        val f = panel("PHASE ANALYZER")
        labelKe(f, "Korelasi fase: belum ada trek.", "fase")
        pilihanKe(f, "Mode phase analyzer", modeFase, "modeFase") {
            dialogPilih("Mode phase analyzer", listOf("L/R", "M/S"),
                if (modeFase == "M/S") 1 else 0) { i ->
                modeFase = if (i == 1) "M/S" else "L/R"
                aturTombol("modeFase",
                    "Mode phase analyzer: $modeFase. Ketuk untuk memilih")
                segarkanFase()
            }
        }
    }

    private fun segarkanWaveform() {
        aturLabel("zoomWaveform", "Zoom waveform: ${fmt(zoomWaveform)}x")
        aturLabel("wilayahLoop", "Wilayah loop: ${fmtWaktu(wilayahAwalDetik)} " +
            "sampai ${fmtWaktu(wilayahAkhirDetik)}")
        val t = trek ?: run {
            aturLabel("waveform", "Waveform: belum ada trek."); return
        }
        val sumber = hasilMaster ?: t.sampel
        val totalFrame = sumber.size / 2
        val jendela = (totalFrame / zoomWaveform).toInt().coerceAtLeast(1)
        val tengah = posisiFrame.toInt().coerceIn(0, totalFrame)
        var awal = (tengah - jendela / 2).coerceAtLeast(0)
        if (awal + jendela > totalFrame) awal = (totalFrame - jendela).coerceAtLeast(0)
        var puncak = 0f; var jumlahKuadrat = 0.0; var hitung = 0
        var i = awal
        val langkah = maxOf(1, jendela / 20000)
        while (i < minOf(totalFrame, awal + jendela)) {
            val l = sumber[i * 2]; val r = sumber[i * 2 + 1]
            puncak = maxOf(puncak, abs(l), abs(r))
            jumlahKuadrat += (l * l + r * r).toDouble(); hitung += 2
            i += langkah
        }
        val rms = if (hitung > 0) sqrt(jumlahKuadrat / hitung).toFloat() else 0f
        aturLabel("waveform", "Waveform ${t.nama}: durasi ${fmtWaktu(durasiDetik())}, " +
            "zoom ${fmt(zoomWaveform)}x, jendela ${fmtWaktu(awal.toFloat() / t.sampleRate)} " +
            "sampai ${fmtWaktu((awal + jendela).toFloat() / t.sampleRate)}, " +
            "puncak jendela ${fmtDb(dbDariLinear(puncak))}, " +
            "RMS jendela ${fmtDb(dbDariLinear(rms))}.")
    }

    private fun teksSpektrum(spek: FloatArray?): String {
        if (spek == null || spek.size < 4) return "belum terukur"
        return "Sub-Bass 20–60 Hz ${fmt(spek[0], 0)} dB, " +
            "Bass 60–250 Hz ${fmt(spek[1], 0)} dB, " +
            "Menengah 250–4000 Hz ${fmt(spek[2], 0)} dB, " +
            "Tinggi 4000–20000 Hz ${fmt(spek[3], 0)} dB"
    }

    private fun segarkanFase() {
        val t = trek ?: run {
            aturLabel("fase", "Korelasi fase: belum ada trek."); return
        }
        val sumber = hasilMaster ?: t.sampel
        val korelasi = if (hasilMaster != null) korelasiHasil
            else AsistenMastering.korelasiFase(sumber)
        var eL = 0.0; var eR = 0.0; var eM = 0.0; var eS = 0.0; var n = 0
        var i = 0
        val langkah = maxOf(2, sumber.size / 40000) / 2 * 2
        while (i + 1 < sumber.size) {
            val l = sumber[i].toDouble(); val r = sumber[i + 1].toDouble()
            eL += l * l; eR += r * r
            val m = (l + r) / 2; val s = (l - r) / 2
            eM += m * m; eS += s * s; n++
            i += maxOf(2, langkah)
        }
        fun dbE(e: Double) = fmtDb(dbDariLinear(
            if (n > 0) sqrt(e / n).toFloat() else 0f))
        val rincian = if (modeFase == "M/S")
            "Mode M/S: Mid ${dbE(eM)}, Side ${dbE(eS)}."
        else "Mode L/R: Kiri ${dbE(eL)}, Kanan ${dbE(eR)}."
        aturLabel("fase", "Korelasi fase ${fmt(korelasi, 2)} dari -1 sampai +1. " +
            rincian + when {
                korelasi > 0.5f -> " Aman mono."
                korelasi > 0f -> " Lebar, periksa mono."
                else -> " Rawan hilang saat mono."
            })
    }

    private fun bangunLoudnessMeter() {
        val p = panel("LOUDNESS METER")
        labelKe(p, "Momentary: belum terukur.", "loudMomentary")
        labelKe(p, "Short-term: belum terukur.", "loudShortTerm")
        labelKe(p, "Integrated: belum terukur.", "loudIntegrated")
        labelKe(p, "LRA: belum terukur.", "loudLra")
        labelKe(p, "True Peak: belum terukur.", "loudTruePeak")
        pilihanKe(p, "Platform", params.platform, "platform") {
            dialogPilih("Platform", PLATFORM_UI.map { it.first },
                PLATFORM_UI.indexOfFirst { it.first == params.platform }
                    .coerceAtLeast(0)) { i ->
                params.platform = PLATFORM_UI[i].first
                params.targetLufs = PLATFORM_UI[i].second
                kolomDinamis["targetLufs"]?.aturNilai(params.targetLufs, false)
                aturTombol("platform", "Platform: ${params.platform}, " +
                    "target ${fmt(params.targetLufs)} LUFS. Ketuk untuk memilih")
                tandaiBerubah()
                pesan("Platform ${params.platform}, target LUFS " +
                    fmt(params.targetLufs))
            }
        }
        tombolKe(p, "Loudness Checker / Penalty Check") { cekPenalty() }
        labelKe(p, "Penalty Check: belum dijalankan.", "penalty")
    }

    private fun cekPenalty() {
        val t = trek ?: run { pesan("Upload trek dulu"); return }
        pesan("Mengukur loudness hasil mastering")
        prosesHasilLalu {
            val loud = loudHasil ?: return@prosesHasilLalu
            val targetPlatform = PLATFORM_UI
                .firstOrNull { it.first == params.platform }?.second
                ?: params.targetLufs
            val selisih = loud.integratedLufs - targetPlatform
            val teks = buildString {
                append("Penalty Check ${params.platform}: Integrated ")
                append("${fmt(loud.integratedLufs)} LUFS, target ")
                append("${fmt(targetPlatform)} LUFS. ")
                if (selisih > 0.1f) append("Di atas target ${fmt(selisih)} LU, " +
                    "platform akan menurunkan sekitar ${fmt(selisih)} dB (penalty). ")
                else if (selisih < -0.1f) append("Di bawah target " +
                    "${fmt(abs(selisih))} LU, tidak ada penalty, " +
                    "tetapi lebih pelan dari trek lain. ")
                else append("Pas di target, tidak ada penalty. ")
                append("True Peak ${fmt(loud.truePeakDb)} dBTP")
                append(if (loud.truePeakDb > -1f)
                    ", di atas -1 dBTP, rawan pecah saat dikode ulang."
                    else ", aman di bawah -1 dBTP.")
            }
            aturLabel("penalty", teks)
            dialogInfo("Loudness Checker / Penalty Check", teks)
        }
    }

    private fun bangunEqMultiband() {
        val p = panel("PARAMETRIC EQ")
        saklarKe(p, "PARAMETRIC EQ", params.eqAktif, "eqAktif") {
            params.eqAktif = it; tandaiBerubah()
        }
        tombolKe(p, "RESET EQ") {
            params.eqFreqHz.clear(); params.eqGainDb.clear()
            params.eqFreqHz.addAll(FREK_EQ_BAWAAN.toList())
            params.eqGainDb.addAll(listOf(0f, 0f, 0f, 0f, 0f))
            tandaiBerubah(); bangunLayar(); pesan("EQ direset")
        }
        for (i in params.eqGainDb.indices) {
            labelKe(p, "Titik EQ ${i + 1}")
            kolomKe(p, "Frekuensi titik EQ ${i + 1}", 20f, 20000f,
                params.eqFreqHz[i], { fmtHz(it) }, "eqFreq$i", logSkala = true) { v ->
                params.eqFreqHz[i] = v
                tandaiBerubah()
            }
            kolomKe(p, "Gain titik EQ ${i + 1} ${fmtHz(params.eqFreqHz[i])}",
                -12f, 12f, params.eqGainDb[i], { fmtDb(it) }, "eqGain$i") { v ->
                params.eqGainDb[i] = v; tandaiBerubah()
            }
            tombolKe(p, "Hapus titik EQ ${i + 1}") {
                if (params.eqGainDb.size <= 1) {
                    pesan("EQ minimal satu titik")
                } else {
                    params.eqFreqHz.removeAt(i); params.eqGainDb.removeAt(i)
                    tandaiBerubah(); bangunLayar()
                    pesan("Titik EQ ${i + 1} dihapus")
                }
            }
        }
        tombolKe(p, "Tambah titik EQ") {
            if (params.eqGainDb.size >= 10) pesan("EQ maksimal 10 titik")
            else {
                params.eqFreqHz.add(1000f); params.eqGainDb.add(0f)
                tandaiBerubah(); bangunLayar()
                pesan("Titik EQ ${params.eqGainDb.size} ditambah, 1000 Hz, 0 dB")
            }
        }

        // MULTIBAND COMPRESSOR di dalam panel EQ
        labelKe(p, "MULTIBAND COMPRESSOR", ukuran = 18f)
        saklarKe(p, "MULTIBAND COMPRESSOR", params.mbAktif, "mbAktif") {
            params.mbAktif = it; tandaiBerubah()
        }
        for (i in 0..3) {
            kolomKe(p, "Crossover ${NAMA_PITA_UI[i]} ke ${NAMA_PITA_UI[i + 1]}",
                40f, 16000f, nilaiMb(params.mbCrossover, i, CROSSOVER_BAWAAN[i]),
                { fmtHz(it) }, "mbX$i", logSkala = true) { v ->
                aturMb(params.mbCrossover, i, v)
                segarkanLabelPita(); tandaiBerubah()
            }
        }
        labelKe(p, "Spektrum multiband: belum terukur.", "spektrumMb")
        for (i in 0..4) {
            labelKe(p, labelPita(i), "pita$i", 17f)
            kolomKe(p, "THRESH band ${NAMA_PITA_UI[i]}", -40f, 0f,
                nilaiMb(params.mbAmbangDb, i, -18f), { fmtDb(it) }, "mbA$i") { v ->
                aturMb(params.mbAmbangDb, i, v); tandaiBerubah()
            }
            kolomKe(p, "RATIO band ${NAMA_PITA_UI[i]}", 1f, 10f,
                nilaiMb(params.mbRasio, i, 2f), { "${fmt(it)}:1" }, "mbR$i") { v ->
                aturMb(params.mbRasio, i, v); tandaiBerubah()
            }
            kolomKe(p, "GAIN band ${NAMA_PITA_UI[i]}", -12f, 12f,
                nilaiMb(params.mbGainDb, i, 0f), { fmtDb(it) }, "mbG$i") { v ->
                aturMb(params.mbGainDb, i, v); tandaiBerubah()
            }
            saklarKe(p, "BYPASS band ${NAMA_PITA_UI[i]}",
                params.mbBypass.getOrElse(i) { false }, "mbBypass$i") { v ->
                if (i in params.mbBypass.indices) params.mbBypass[i] = v
                tandaiBerubah()
            }
        }
        saklarKe(p, "Link band multiband", params.mbLink) {
            params.mbLink = it; tandaiBerubah()
        }
        tombolKe(p, "RESET MULTIBAND COMPRESSOR") {
            for (i in 0..3) aturMb(params.mbCrossover, i, CROSSOVER_BAWAAN[i])
            for (i in 0..4) {
                aturMb(params.mbAmbangDb, i, -18f)
                aturMb(params.mbRasio, i, 2f)
                aturMb(params.mbGainDb, i, 0f)
                if (i in params.mbBypass.indices) params.mbBypass[i] = false
            }
            params.mbLink = false
            tandaiBerubah(); bangunLayar()
            pesan("Multiband compressor direset")
        }
    }

    private fun labelPita(i: Int): String {
        val bawah = if (i == 0) 20f
            else nilaiMb(params.mbCrossover, i - 1, CROSSOVER_BAWAAN[i - 1])
        val atas = if (i == 4) 20000f
            else nilaiMb(params.mbCrossover, i, CROSSOVER_BAWAAN[i])
        return "Band ${NAMA_PITA_UI[i]} ${fmtHz(bawah)}–${fmtHz(atas)}"
    }

    private fun segarkanLabelPita() {
        for (i in 0..4) aturLabel("pita$i", labelPita(i))
    }

    // Array multiband DSP bisa FloatArray atau MutableList<Float>:
    // keduanya mendukung baca/tulis indeks; pembantu ini menjaga
    // panggilan tetap satu bentuk.
    private fun nilaiMb(daftar: Any, i: Int, bawaan: Float): Float = when (daftar) {
        is FloatArray -> daftar.getOrElse(i) { bawaan }
        is List<*> -> (daftar.getOrNull(i) as? Number)?.toFloat() ?: bawaan
        else -> bawaan
    }

    @Suppress("UNCHECKED_CAST")
    private fun aturMb(daftar: Any, i: Int, v: Float) {
        when (daftar) {
            is FloatArray -> if (i in daftar.indices) daftar[i] = v
            is MutableList<*> -> {
                val l = daftar as MutableList<Float>
                while (l.size <= i) l.add(0f)
                l[i] = v
            }
            is Array<*> -> {
                @Suppress("UNCHECKED_CAST")
                val a = daftar as Array<Float>
                if (i in a.indices) a[i] = v
            }
        }
    }

    private fun bangunDrive() {
        val p = panel("VINTAGE DRIVE")
        saklarKe(p, "VINTAGE DRIVE", params.driveAktif, "driveAktif") {
            params.driveAktif = it; tandaiBerubah()
        }
        saklarKe(p, "BYPASS Vintage Drive", params.driveBypass, "driveBypass") {
            params.driveBypass = it; tandaiBerubah()
        }
        labelKe(p, "Meter VU L/R: belum ada trek.", "vuDrive")
        pilihanKe(p, "Tabung", if (params.driveTabung == 1) "EL84" else "12AX7",
            "driveTabung") {
            dialogPilih("Tabung Vintage Drive", listOf("12AX7", "EL84"),
                params.driveTabung.coerceIn(0, 1)) { i ->
                params.driveTabung = i
                aturTombol("driveTabung",
                    "Tabung: ${if (i == 1) "EL84" else "12AX7"}. Ketuk untuk memilih")
                tandaiBerubah()
            }
        }
        kolomKe(p, "DRIVE / SATURATION", 0f, 10f, params.driveJumlah,
            { fmt(it) }, "driveJumlah") {
            params.driveJumlah = it; tandaiBerubah()
        }
        kolomKe(p, "DENSITY / HARMONICS", 0f, 8f, params.driveDensity,
            { fmt(it) }, "driveDensity") {
            params.driveDensity = it; tandaiBerubah()
        }
    }

    private fun bangunAsisten() {
        val p = panel("AI Mastering Assistant")
        tombolKe(p, "Analyze Track") { analisisAsisten() }
        labelKe(p, "Hasil analisis: belum dijalankan.", "hasilAsisten")
        tombolKe(p, "Terapkan Saran") {
            val saran = saranAsisten
            if (saran == null) pesan("Ketuk Analyze Track dulu")
            else {
                val tema = params.temaGelap
                params = saran.params.salin()
                params.temaGelap = tema
                namaPresetAktif = "Saran AI Mastering Assistant"
                tandaiBerubah(); bangunLayar()
                pesan("Saran AI Mastering Assistant diterapkan")
            }
        }
    }

    private fun analisisAsisten() {
        val t = trek ?: run { pesan("Upload trek dulu"); return }
        pesan("AI Mastering Assistant menganalisis trek")
        thread {
            try {
                val spek = MasterEngine.analisisSpektrum(t.sampel, t.sampleRate)
                val loud = MasterEngine.ukurLoudness(t.sampel, t.sampleRate)
                val genre = deteksiGenre(spek, loud)
                val saran = AsistenMastering.analisis(
                    t.sampel, t.sampleRate, genre, true)
                runOnUiThread {
                    genreTerdeteksi = genre
                    saranAsisten = saran
                    val tonal = when {
                        spek[3] > spek[2] - 2f -> "terang"
                        spek[3] < spek[2] - 14f -> "gelap"
                        spek[0] > spek[1] + 3f -> "berat di sub-bass"
                        else -> "seimbang"
                    }
                    aturLabel("hasilAsisten",
                        "Genre terdeteksi: $genre. Loudness " +
                        "${fmt(loud.integratedLufs)} LUFS, True Peak " +
                        "${fmt(loud.truePeakDb)} dBTP. Tonal balance: $tonal. " +
                        "Spektrum: ${teksSpektrum(spek)}. " +
                        saran.penjelasan.joinToString(" "))
                    pesan("Analisis selesai. Genre $genre, tonal balance $tonal. " +
                        "Ketuk Terapkan Saran untuk memakai sarannya.")
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Analisis gagal: ${e.message}") }
            }
        }
    }

    private fun deteksiGenre(spek: FloatArray, loud: HasilLoudness): String {
        if (spek.size < 4) return "Umum"
        return when {
            spek[0] > spek[1] + 4f && loud.integratedLufs > -11f -> "Elektronik"
            spek[0] > spek[1] + 2f -> "Hip-Hop"
            spek[3] > spek[2] - 3f && loud.lraLu < 6f -> "Rock"
            loud.lraLu > 10f -> "Jazz"
            spek[2] > spek[1] + 2f && spek[2] > spek[3] + 6f -> "Podcast"
            spek[3] < spek[2] - 10f -> "Akustik"
            else -> "Umum"
        }
    }

    private fun bangunKompresor() {
        val p = panel("COMPRESSOR")
        saklarKe(p, "COMPRESSOR", params.compAktif, "compAktif") {
            params.compAktif = it; tandaiBerubah()
        }
        kolomKe(p, "THRESHOLD Compressor", -60f, 0f, params.compThreshDb,
            { fmtDb(it) }, "compThresh") {
            params.compThreshDb = it; tandaiBerubah()
        }
        kolomKe(p, "RATIO Compressor", 1f, 20f, params.compRatio,
            { "${fmt(it)}:1" }, "compRatio") {
            params.compRatio = it; tandaiBerubah()
        }
        kolomKe(p, "ATTACK Compressor", 0.1f, 100f, params.compAttackMs,
            { "${fmt(it)} ms" }, "compAttack", logSkala = true) {
            params.compAttackMs = it; tandaiBerubah()
        }
        kolomKe(p, "RELEASE Compressor", 10f, 1000f, params.compReleaseMs,
            { "${it.toInt()} ms" }, "compRelease", logSkala = true) {
            params.compReleaseMs = it; tandaiBerubah()
        }
        labelKe(p, "Meter GR Compressor: proses trek dulu.", "grKompresor")
        kolomKe(p, "OUTPUT Compressor", -12f, 12f, params.compOutputDb,
            { fmtDb(it) }, "compOutput") {
            params.compOutputDb = it; tandaiBerubah()
        }
    }

    private fun bangunHf() {
        val p = panel("HF COMPRESSOR (DE-HARSH)")
        saklarKe(p, "HF COMPRESSOR (DE-HARSH)", params.hfAktif, "hfAktif") {
            params.hfAktif = it; tandaiBerubah()
        }
        kolomKe(p, "THRESH HF Compressor", -40f, 0f, params.hfAmbangDb,
            { fmtDb(it) }, "hfAmbang") {
            params.hfAmbangDb = it; tandaiBerubah()
        }
        kolomKe(p, "RATIO HF Compressor", 1f, 10f, params.hfRasio,
            { "${fmt(it)}:1" }, "hfRasio") {
            params.hfRasio = it; tandaiBerubah()
        }
        kolomKe(p, "FREQ HF Compressor", 2000f, 16000f, params.hfFrekuensi,
            { fmtHz(it) }, "hfFrekuensi", logSkala = true) {
            params.hfFrekuensi = it; tandaiBerubah()
        }
        kolomKe(p, "RELEASE HF Compressor", 10f, 500f, params.hfLepasMs,
            { "${it.toInt()} ms" }, "hfLepas", logSkala = true) {
            params.hfLepasMs = it; tandaiBerubah()
        }
    }

    private fun bangunLimiter() {
        val p = panel("LIMITER")
        saklarKe(p, "LIMITER", params.limiterAktif, "limiterAktif") {
            params.limiterAktif = it; tandaiBerubah()
        }
        val ambang = kolomKe(p, "THRESHOLD Limiter", -12f, 0f,
            params.limiterThresholdDb, { fmtDb(it) }, "limiterThreshold") {
            params.limiterThresholdDb = it; tandaiBerubah()
        }
        tombolKe(p, "Reset THRESHOLD Limiter ke -1 dB") {
            ambang.aturNilai(-1f, true); pesan("THRESHOLD Limiter -1,0 dB")
        }
        kolomKe(p, "CEILING Limiter", -12f, 0f, params.limiterCeilingDb,
            { fmtDb(it) }, "limiterCeiling") {
            params.limiterCeilingDb = it; tandaiBerubah()
        }
        kolomKe(p, "RELEASE Limiter", 10f, 500f, params.limiterReleaseMs,
            { "${it.toInt()} ms" }, "limiterRelease", logSkala = true) {
            params.limiterReleaseMs = it; tandaiBerubah()
        }
        labelKe(p, "Reduction Limiter: proses trek dulu.", "reduksiLimiter")
    }

    private fun bangunStereo() {
        val p = panel("STEREO IMAGER")
        saklarKe(p, "STEREO IMAGER", params.stereoAktif, "stereoAktif") {
            params.stereoAktif = it; tandaiBerubah()
        }
        val lebar = kolomKe(p, "WIDTH Stereo Imager", 0f, 300f,
            params.lebarPersen, { "${it.toInt()}%" }, "lebarPersen") {
            params.lebarPersen = it; tandaiBerubah()
        }
        tombolKe(p, "Reset WIDTH ke 100%") {
            lebar.aturNilai(100f, true); pesan("WIDTH 100%")
        }
    }

    // ---------- genre ----------
    /** Daftar Genre: menu sendiri, terpisah dari Preset.
     *  Preset bawaan tidak diubah; tiap genre layarnya sendiri
     *  dengan kolom sesuai karakter genre itu. */
    private fun bangunGenre() {
        val p = panel("GENRE")
        labelKe(p, "Pilih genre. Kolomnya sesuai karakter " +
            "genre itu, langsung terdengar real time.")
        labelKe(p, if (genreAktif == null) "Genre aktif: belum ada."
            else "Genre aktif: $genreAktif.", "genreAktifLabel")
        for (genre in GenreMastering.DAFTAR) {
            tombolKe(p, if (genre.nama == genreAktif)
                "Menu Genre ${genre.nama}, terpilih"
                else "Menu Genre ${genre.nama}") {
                kelompokAktif = "Genre: ${genre.nama}"
                bangunLayar()
            }
        }
    }

    /** Pakai resep genre [nama] dengan nilai kolom tersimpan;
     *  bunyi berubah real time lewat tandaiBerubah. */
    private fun pakaiGenre(nama: String) {
        val dimuat = GenreMastering.paramsGenre(
            nama, nilaiKolomGenre[nama] ?: emptyMap()) ?: return
        val tema = params.temaGelap
        params = dimuat
        params.temaGelap = tema
        genreAktif = nama
        namaPresetAktif = "Genre $nama"
        tandaiBerubah()
    }

    /** Layar satu genre: kolom khas genre itu saja, bukan kolom
     *  umum yang sama untuk semua genre. */
    private fun bangunGenreSatu(nama: String) {
        val genre = GenreMastering.cari(nama)
        if (genre == null) {
            val p = panel("GENRE")
            labelKe(p, "Genre $nama tidak ditemukan.")
            return
        }
        val p = panel("GENRE ${genre.nama.uppercase()}")
        labelKe(p, genre.keterangan)
        labelKe(p, if (genreAktif == genre.nama)
            "Genre ${genre.nama} sedang dipakai. Mengubah kolom " +
                "langsung terdengar real time."
            else "Mengubah kolom langsung memakai Genre " +
                "${genre.nama} dan terdengar real time.",
            "genreSatuStatus")
        tombolKe(p, "Pakai Genre ${genre.nama}") {
            pakaiGenre(genre.nama)
            bangunLayar()
            pesan("Genre ${genre.nama} dipakai")
        }
        val nilai = nilaiKolomGenre.getOrPut(genre.nama) { HashMap() }
        for (kolom in genre.kolom) {
            val awal = nilai[kolom.label] ?: kolom.bawaan
            kolomKe(p, kolom.label, kolom.min, kolom.maks, awal,
                { v -> if (kolom.satuan.isEmpty()) fmt(v)
                    else "${fmt(v)} ${kolom.satuan}" }) { v ->
                nilai[kolom.label] = v
                pakaiGenre(genre.nama)
                aturLabel("genreSatuStatus",
                    "Genre ${genre.nama} sedang dipakai. " +
                        "${kolom.label}: ${fmt(v)} ${kolom.satuan}.")
            }
        }
        tombolKe(p, "Kembalikan Kolom Genre ${genre.nama} ke Bawaan") {
            nilaiKolomGenre.remove(genre.nama)
            pakaiGenre(genre.nama)
            bangunLayar()
            pesan("Kolom Genre ${genre.nama} kembali ke bawaan")
        }
    }

    // ---------- preset ----------
    private data class MetaPreset(val nama: String, val folder: String,
                                  val genre: String, val publik: Boolean)

    private fun berkasMeta(): File = File(filesDir, "preset-meta.txt")

    private fun bacaMeta(): MutableMap<String, MetaPreset> {
        val hasil = HashMap<String, MetaPreset>()
        val f = berkasMeta()
        if (f.exists()) {
            for (baris in f.readLines()) {
                val bagian = baris.split("\t")
                if (bagian.size >= 4) {
                    hasil[bagian[0]] = MetaPreset(bagian[0], bagian[1],
                        bagian[2], bagian[3] == "1")
                }
            }
        }
        return hasil
    }

    private fun simpanMeta(meta: MetaPreset) {
        val semua = bacaMeta()
        semua[meta.nama] = meta
        fun bersih(s: String) = s.replace("\t", " ").replace("\n", " ").trim()
        berkasMeta().writeText(semua.values.joinToString("\n") {
            "${bersih(it.nama)}\t${bersih(it.folder)}\t${bersih(it.genre)}\t" +
                if (it.publik) "1" else "0"
        })
    }

    private fun hapusMeta(nama: String) {
        val semua = bacaMeta()
        semua.remove(nama)
        fun bersih(s: String) = s.replace("\t", " ").replace("\n", " ").trim()
        berkasMeta().writeText(semua.values.joinToString("\n") {
            "${bersih(it.nama)}\t${bersih(it.folder)}\t${bersih(it.genre)}\t" +
                if (it.publik) "1" else "0"
        })
    }

    private fun semuaNamaPreset(): List<String> =
        PRESET_BAWAAN_UI + penyimpanPreset.daftar()
            .filter { it !in PRESET_BAWAAN_UI }

    private fun pakaiPreset(nama: String) {
        val dimuat = if (nama in PRESET_BAWAAN_UI) {
            try { PresetMastering.presetBawaan(nama) } catch (_: Exception) { null }
        } else penyimpanPreset.muat(nama)
        if (dimuat == null) { pesan("Preset $nama tidak ditemukan"); return }
        val tema = params.temaGelap
        params = dimuat
        params.temaGelap = tema
        namaPresetAktif = nama
        genreAktif = null
        tandaiBerubah(); bangunLayar()
        pesan("Preset $nama dipakai")
    }


    private fun dialogPilihPresetAktif() {
        val daftar = semuaNamaPreset()
        dialogPilih("Preset aktif", daftar,
            daftar.indexOf(namaPresetAktif).coerceAtLeast(0)) { i ->
            pakaiPreset(daftar[i])
        }
    }

    private fun bangunPreset() {
        val p = panel("PRESET")
        labelKe(p, "Preset aktif: $namaPresetAktif", "presetAktifLabel")
        for (nama in PRESET_BAWAAN_UI) {
            tombolKe(p, if (nama == namaPresetAktif) "$nama, terpilih" else nama) {
                pakaiPreset(nama)
            }
        }
        val pribadi = penyimpanPreset.daftar()
        labelKe(p, if (pribadi.isEmpty()) "Preset pribadi: belum ada."
            else "Preset pribadi: ${pribadi.size} preset tersimpan di HP.")
        tombolKe(p, "Buka daftar preset, cari dan filter") { dialogDaftarPreset() }
        tombolKe(p, "Import .ler") { pilihBerkasLer() }
        tombolKe(p, "Ekspor .ler preset aktif") { mulaiEksporLer() }
        tombolKe(p, "Kelola Preset") { dialogKelolaPreset() }
        tombolKe(p, "Save preset") { dialogSimpanPreset() }
    }

    private fun dialogDaftarPreset() {
        var cari = ""
        var filterFolder = "Semua folder"
        var filterGenre = "Semua genre"
        var filterStatus = "Semua status"
        val wadahDialog = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 16)
            setBackgroundColor(warnaPanel())
        }
        val gulirDialog = ScrollView(this).apply { addView(wadahDialog) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Daftar preset")
            .setView(gulirDialog)
            .setNegativeButton("Tutup", null)
            .create()
        fun segarkan() {
            wadahDialog.removeAllViews()
            val meta = bacaMeta()
            val kolomCari = kolomDialog("Cari preset", cari)
            wadahDialog.addView(kolomCari)
            tombolKe(wadahDialog, "Cari preset dengan kata di atas") {
                cari = kolomCari.text.toString().trim(); segarkan()
            }
            val folderAda = listOf("Semua folder") +
                meta.values.map { it.folder }.filter { it.isNotBlank() }.distinct()
            tombolKe(wadahDialog, "Filter folder: $filterFolder. Ketuk untuk memilih") {
                dialogPilih("Filter folder", folderAda,
                    folderAda.indexOf(filterFolder).coerceAtLeast(0)) { i ->
                    filterFolder = folderAda[i]; segarkan()
                }
            }
            val genreAda = listOf("Semua genre") +
                meta.values.map { it.genre }.filter { it.isNotBlank() }.distinct()
            tombolKe(wadahDialog, "Filter genre: $filterGenre. Ketuk untuk memilih") {
                dialogPilih("Filter genre", genreAda,
                    genreAda.indexOf(filterGenre).coerceAtLeast(0)) { i ->
                    filterGenre = genreAda[i]; segarkan()
                }
            }
            val statusAda = listOf("Semua status", "Bawaan", "Pribadi", "Public")
            tombolKe(wadahDialog, "Filter status: $filterStatus. Ketuk untuk memilih") {
                dialogPilih("Filter status", statusAda,
                    statusAda.indexOf(filterStatus).coerceAtLeast(0)) { i ->
                    filterStatus = statusAda[i]; segarkan()
                }
            }
            val hasil = semuaNamaPreset().filter { nama ->
                val m = meta[nama]
                val bawaan = nama in PRESET_BAWAAN_UI
                (cari.isBlank() || nama.contains(cari, ignoreCase = true)) &&
                (filterFolder == "Semua folder" || m?.folder == filterFolder) &&
                (filterGenre == "Semua genre" || m?.genre == filterGenre) &&
                when (filterStatus) {
                    "Bawaan" -> bawaan
                    "Pribadi" -> !bawaan
                    "Public" -> m?.publik == true
                    else -> true
                }
            }
            labelKe(wadahDialog, "Ditemukan ${hasil.size} preset.")
            for (nama in hasil) {
                val m = meta[nama]
                val keterangan = buildString {
                    append(nama)
                    if (nama == namaPresetAktif) append(", terpilih")
                    append(if (nama in PRESET_BAWAAN_UI) ", bawaan" else ", pribadi")
                    if (m != null) {
                        if (m.folder.isNotBlank()) append(", folder ${m.folder}")
                        if (m.genre.isNotBlank()) append(", genre ${m.genre}")
                        if (m.publik) append(", public")
                    }
                    append(". Ketuk untuk memakai")
                }
                tombolKe(wadahDialog, keterangan) {
                    dialog.dismiss(); pakaiPreset(nama)
                }
            }
            tombolKe(wadahDialog, "Import .ler") {
                dialog.dismiss(); pilihBerkasLer()
            }
            tombolKe(wadahDialog, "Ekspor .ler preset aktif") {
                dialog.dismiss(); mulaiEksporLer()
            }
        }
        segarkan()
        dialog.show()
    }

    private fun dialogKelolaPreset() {
        val wadahDialog = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 16)
            setBackgroundColor(warnaPanel())
        }
        val gulirDialog = ScrollView(this).apply { addView(wadahDialog) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Kelola Preset")
            .setView(gulirDialog)
            .setNegativeButton("Tutup", null)
            .create()
        fun segarkan() {
            wadahDialog.removeAllViews()
            val meta = bacaMeta()
            val pribadi = penyimpanPreset.daftar()
            labelKe(wadahDialog, if (pribadi.isEmpty())
                "Belum ada preset pribadi. Simpan lewat Save preset."
                else "Preset pribadi: ${pribadi.size}, tersimpan di HP tanpa batas.")
            for (nama in pribadi) {
                val m = meta[nama]
                labelKe(wadahDialog, nama + (m?.let {
                    buildString {
                        if (it.folder.isNotBlank()) append(", folder ${it.folder}")
                        if (it.genre.isNotBlank()) append(", genre ${it.genre}")
                        append(if (it.publik) ", public" else ", pribadi")
                    }
                } ?: ""))
                tombolKe(wadahDialog, "Pakai preset $nama") {
                    dialog.dismiss(); pakaiPreset(nama)
                }
                tombolKe(wadahDialog, "Hapus preset $nama") {
                    penyimpanPreset.hapus(nama); hapusMeta(nama)
                    pesan("Preset $nama dihapus")
                    segarkan()
                }
            }
        }
        segarkan()
        dialog.show()
    }

    private fun dialogSimpanPreset() {
        val metaLama = bacaMeta()[namaPresetAktif]
        val wadahDialog = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 16)
            setBackgroundColor(warnaPanel())
        }
        val kolomNama = kolomDialog("Nama preset",
            if (namaPresetAktif in PRESET_BAWAAN_UI) "" else namaPresetAktif)
        val kolomFolder = kolomDialog("Folder preset", metaLama?.folder ?: "")
        val kolomGenre = kolomDialog("Genre preset", metaLama?.genre ?: "")
        var publik = metaLama?.publik ?: false
        wadahDialog.addView(kolomNama)
        wadahDialog.addView(kolomFolder)
        wadahDialog.addView(kolomGenre)
        saklarKe(wadahDialog, "Public", publik) { publik = it }
        AlertDialog.Builder(this)
            .setTitle("Save preset")
            .setView(wadahDialog)
            .setPositiveButton("Simpan") { _, _ ->
                val nama = kolomNama.text.toString().trim()
                if (nama.isBlank()) { pesan("Isi nama preset dulu"); return@setPositiveButton }
                try {
                    penyimpanPreset.simpan(nama, params)
                    simpanMeta(MetaPreset(nama,
                        kolomFolder.text.toString().trim(),
                        kolomGenre.text.toString().trim(), publik))
                    namaPresetAktif = nama
                    bangunLayar()
                    pesan("Preset $nama tersimpan di HP. Total preset pribadi: " +
                        penyimpanPreset.daftar().size)
                } catch (e: Exception) {
                    pesan("Gagal menyimpan preset: ${e.message}")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun teksLer(nama: String): String {
        val m = bacaMeta()[nama]
        return buildString {
            appendLine("nama=$nama")
            appendLine("folder=${m?.folder ?: ""}")
            appendLine("genre=${m?.genre ?: ""}")
            appendLine("public=${m?.publik ?: false}")
            append(params.keTeks())
        }
    }

    private fun mulaiEksporLer() {
        namaEksporLer = namaPresetAktif
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "${namaAman(namaEksporLer)}.ler")
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(intent, KODE_EKSPOR_LER)
    }

    private fun pilihBerkasLer() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(intent, KODE_IMPORT_LER)
    }

    private fun imporLer(uri: Uri) {
        thread {
            try {
                val teks = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalStateException("Berkas tidak bisa dibaca")
                val metaMap = HashMap<String, String>()
                for (baris in teks.lines()) {
                    val i = baris.indexOf('=')
                    if (i > 0) metaMap[baris.substring(0, i).trim()] =
                        baris.substring(i + 1).trim()
                }
                val nama = metaMap["nama"]?.takeIf { it.isNotBlank() }
                    ?: namaBerkas(uri).substringBeforeLast('.')
                val dimuat = MasterParams.dariTeks(teks)
                runOnUiThread {
                    penyimpanPreset.simpan(nama, dimuat)
                    simpanMeta(MetaPreset(nama, metaMap["folder"] ?: "",
                        metaMap["genre"] ?: "",
                        metaMap["public"]?.toBooleanStrictOrNull() ?: false))
                    pesan("Preset $nama diimpor dari berkas .ler")
                    pakaiPreset(nama)
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Import .ler gagal: ${e.message}") }
            }
        }
    }

    // ---------- transport ----------
    private fun bangunTransport() {
        val p = panel("Transport")
        val kolomMs = EditText(this).apply {
            setText(params.fadeInMs.toInt().toString())
            hint = "Kotak ms fade"
            contentDescription = "Kotak ms fade, nilai milidetik untuk Fade In dan Fade Out"
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 17f
            setTextColor(warnaTeks())
        }
        p.addView(kolomMs)
        fun nilaiMs(): Float? {
            val v = kolomMs.text.toString().trim().toFloatOrNull()
            if (v == null || v < 0f || v > 10000f) {
                pesan("Isi kotak ms dengan angka 0 sampai 10000")
                return null
            }
            return v
        }
        tombolKe(p, "Fade In, kini ${params.fadeInMs.toInt()} ms", "fadeIn") {
            val v = nilaiMs() ?: return@tombolKe
            params.fadeInMs = v.toInt(); tandaiBerubah()
            aturTombol("fadeIn", "Fade In, kini ${v.toInt()} ms")
            pesan("Fade In ${v.toInt()} ms")
        }
        tombolKe(p, "Fade Out, kini ${params.fadeOutMs.toInt()} ms", "fadeOut") {
            val v = nilaiMs() ?: return@tombolKe
            params.fadeOutMs = v.toInt(); tandaiBerubah()
            aturTombol("fadeOut", "Fade Out, kini ${v.toInt()} ms")
            pesan("Fade Out ${v.toInt()} ms")
        }
        tombolKe(p, "RETURN TO 0") {
            lompatKeDetik(0f); pesan("Kembali ke awal, 0:00")
        }
        tombolKe(p, "Previous, mundur 5 detik, ketuk dua kali ke awal") {
            val kini = System.currentTimeMillis()
            if (kini - ketukPreviousTerakhir < 600) {
                lompatKeDetik(0f); pesan("Ke awal trek, 0:00")
            } else {
                lompatKeDetik((posisiDetik() - 5f).coerceAtLeast(0f))
                pesan("Mundur 5 detik, posisi ${fmtWaktu(posisiDetik())}")
            }
            ketukPreviousTerakhir = kini
        }
        kunciSampaiTrekDimuat(
            tombolKe(p, if (sedangMain && !jedaMain) "Pause" else "Play",
                "playPause") { ketukPlayPause() },
            if (sedangMain && !jedaMain) "Pause" else "Play")
        tombolKe(p, "Next, maju 5 detik") {
            lompatKeDetik((posisiDetik() + 5f).coerceAtMost(durasiDetik()))
            pesan("Maju 5 detik, posisi ${fmtWaktu(posisiDetik())}")
        }
        saklarKe(p, "Loop mengulangi lagu", loopLaguAktif, "loopLaguBawah") {
            loopLaguAktif = it
            aturSaklar("loopLagu", it)
            pesan(if (it) "Loop mengulangi lagu aktif, lagu diulang " +
                "dari awal terus" else "Loop mengulangi lagu mati")
        }
        saklarKe(p, "Loop wilayah", params.loopAktif, "loopAktif") {
            params.loopAktif = it
            pesan(if (it) "Loop wilayah ${fmtWaktu(wilayahAwalDetik)} sampai " +
                "${fmtWaktu(wilayahAkhirDetik)} aktif" else "Loop mati")
        }
        saklarKe(p, "MONO check", params.monoCheck, "monoCheck") {
            params.monoCheck = it; potretParams = params.salin(); segarkanAudio()
            pesan(if (it) "MONO check aktif" else "MONO check mati, stereo")
        }
        val saklarMaster = saklarKe(p, "Master ON/OFF",
            params.masterAktif, "masterAktif") {
            params.masterAktif = it; tandaiBerubah(); segarkanAudio()
            pesan(if (it) "Master ON, bunyi hasil mastering"
                else "Master OFF, bunyi asli")
        }
        run {
            val aktif = tombolMasteringAktif(trek != null, trek?.nama)
            saklarMaster.isEnabled = aktif
            if (!aktif) saklarMaster.contentDescription =
                "Master ON/OFF, belum aktif, unggah berkas dulu"
        }
        tombolKe(p, if (abAsli) "A/B: kini Asli, ketuk untuk Hasil mastering"
            else "A/B: kini Hasil mastering, ketuk untuk Asli", "ab") {
            abAsli = !abAsli
            aturTombol("ab", if (abAsli)
                "A/B: kini Asli, ketuk untuk Hasil mastering"
                else "A/B: kini Hasil mastering, ketuk untuk Asli")
            segarkanAudio()
            pesan(if (abAsli) "A/B: bunyi asli, level disetarakan"
                else "A/B: hasil mastering")
        }
    }

    private fun tandaiPersetujuanSelesai() {
        getSharedPreferences("pla-mastering", MODE_PRIVATE).edit()
            .putBoolean("persetujuanAwalSelesai", true).apply()
    }

    // ---------- dialog pembuka ----------
    private fun dialogKeamananLaluPanduan() {
        AlertDialog.Builder(this)
            .setTitle("Penting: Headphone/Monitor Safety")
            .setMessage("Mastering bisa membuat suara jauh lebih keras. " +
                "Kecilkan volume headphone atau monitor dulu sebelum Play, " +
                "lalu naikkan perlahan.")
            .setCancelable(false)
            .setPositiveButton("Saya Mengerti & Lanjutkan") { _, _ ->
                tandaiPersetujuanSelesai()
                dialogPanduan(0)
            }
            .show()
    }

    private fun dialogPanduan(halaman: Int) {
        val isi = listOf(
            "Upload berkas MP3, WAV, FLAC, M4A, atau OGG, maksimal 200 MB. " +
                "Atau impor dari Suno.",
            "Pilih Preset, lalu atur alat mastering: EQ, kompresor, " +
                "limiter, dan lainnya.",
            "Dengarkan hasil dengan Play, bandingkan A/B asli lawan hasil.",
            "Export hasil sebagai WAV, MP3, atau FLAC."
        )
        AlertDialog.Builder(this)
            .setTitle("Panduan Singkat ${halaman + 1}/4")
            .setMessage(isi[halaman])
            .setNegativeButton("Lewati") { _, _ ->
                tandaiPersetujuanSelesai()
            }
            .setPositiveButton("Lanjut") { _, _ ->
                if (halaman < 3) dialogPanduan(halaman + 1)
                else tandaiPersetujuanSelesai()
            }
            .show()
    }



    private fun dialogPilihanTargetLufs(sesudah: () -> Unit = {}) {
        val daftar = PLATFORM_UI.map {
            "${it.first}, ${fmt(it.second)} LUFS"
        }
        AlertDialog.Builder(this)
            .setTitle("Pilih target LUFS")
            .setItems(daftar.toTypedArray()) { _, i ->
                params.platform = PLATFORM_UI[i].first
                params.targetLufs = PLATFORM_UI[i].second
                tandaiBerubah(); bangunLayar()
                pesan("Target LUFS ${fmt(params.targetLufs)}, " +
                    "platform ${params.platform}")
                prosesHasilLalu { }
                sesudah()
            }
            .setNegativeButton("Lewati") { _, _ ->
                bangunLayar(); prosesHasilLalu { }; sesudah()
            }
            .show()
    }

    // ---------- berkas ----------
    private fun pilihBerkasAudio(kode: Int) {
        // Jangan hanya "audio/*": lagu dari Unduhan, kartu SD,
        // atau aplikasi lain sering berjenis octet-stream dan
        // tersaring hilang dari pemilih. Sertakan jenis itu
        // supaya berkas Bos selalu bisa dipilih; formatnya
        // diperiksa sungguhan saat berkas dimuat.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "audio/*", "application/ogg",
                "application/octet-stream"))
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, kode)
    }

    private fun namaBerkas(uri: Uri): String {
        // Nama tampilan dari pemilih berkas; kegagalan kueri tidak
        // boleh menghentikan aplikasi atau menghilangkan judul.
        try {
            contentResolver.query(uri, null, null, null, null)?.use { kursor ->
                val idx = kursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && kursor.moveToFirst()) {
                    kursor.getString(idx)?.takeIf { it.isNotBlank() }
                        ?.let { return it }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() } ?: "lagu.wav"
    }

    /** Judul lagu terbaca TalkBack dari nama berkas/metadata. */
    private fun judulBerkas(uri: Uri): String {
        val dariNama = judulDariNamaBerkas(namaBerkas(uri))
        if (dariNama != "Lagu tanpa judul") return dariNama
        return try {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(this, uri)
                val judul = r.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                judul?.takeIf { it.isNotBlank() } ?: dariNama
            } finally { r.release() }
        } catch (_: Exception) { dariNama }
    }

    private fun ukuranBerkas(uri: Uri): Long {
        contentResolver.query(uri, null, null, null, null)?.use { kursor ->
            val idx = kursor.getColumnIndex(OpenableColumns.SIZE)
            if (idx >= 0 && kursor.moveToFirst() && !kursor.isNull(idx)) {
                return kursor.getLong(idx)
            }
        }
        return -1L
    }

    private fun namaAman(nama: String): String =
        nama.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()
            .ifBlank { "Lagu" }.take(80)

    private fun trekBaruDimuat(t: TrekAudio, dariUpload: Boolean) {
        berhentiTotal()
        trek = t
        hasilMaster = null; gainAsliLevel = 1f
        loudHasil = null; spektrumHasil = null
        grKompresorDb = null; reduksiLimiterDb = null
        saranAsisten = null; genreTerdeteksi = ""
        posisiFrame = 0; abAsli = false
        wilayahAwalDetik = 0f
        wilayahAkhirDetik = durasiDetik()
        perluProses = true
        bangunLayar()
        pesan("Trek dimuat: ${t.nama}, ${fmtWaktu(durasiDetik())}")
        if (dariUpload) dialogPilihanTargetLufs()
        else prosesHasilLalu { }
    }

    private fun muatBerkasAudio(uri: Uri, kode: Int) {
        // Pegang izin baca berkas pilihan supaya tidak dicabut
        // di tengah penyalinan/dekode.
        try {
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        val judul = judulBerkas(uri)
        val ukuran = try { ukuranBerkas(uri) } catch (_: Exception) { -1L }
        if (ukuran > MAKS_UPLOAD_BYTE) {
            pesan("Berkas terlalu besar, maksimal 200 MB")
            return
        }
        // Judul langsung terbaca sebelum dekode selesai.
        aturLabel("infoTrek", "Memuat trek: $judul")
        pesan("Memuat berkas audio: $judul")
        thread {
            try {
                val t = PembacaAudio.baca(this, uri, judul)
                runOnUiThread {
                    if (kode == KODE_REFERENSI) {
                        referensi = t
                        bangunLayar()
                        segarkanBandingReferensi()
                        pesan("Trek referensi dimuat: ${t.nama}")
                    } else trekBaruDimuat(t, dariUpload = true)
                }
            } catch (e: Throwable) {
                // OutOfMemoryError bukan Exception; tanpa ini aplikasi
                // terhenti diam-diam saat unggah lagu biasa.
                runOnUiThread {
                    aturLabel("infoTrek",
                        "Gagal memuat trek: $judul")
                    pesan("Gagal memuat berkas $judul: " +
                        (e.message ?: "format tidak dikenali"))
                }
            }
        }
    }

    private fun segarkanBandingReferensi() {
        val t = trek; val r = referensi
        if (t == null || r == null) {
            aturLabel("bandingReferensi",
                "Banding spektrum: muat trek dan referensi dulu.")
            return
        }
        thread {
            try {
                val sm = MasterEngine.analisisSpektrum(t.sampel, t.sampleRate)
                val sr2 = MasterEngine.analisisSpektrum(r.sampel, r.sampleRate)
                val lm = MasterEngine.ukurLoudness(t.sampel, t.sampleRate)
                val lr = MasterEngine.ukurLoudness(r.sampel, r.sampleRate)
                runOnUiThread {
                    aturLabel("bandingReferensi",
                        "Banding spektrum, referensi dikurangi trek: " +
                        "Sub-Bass ${fmt(sr2[0] - sm[0], 0)} dB, " +
                        "Bass ${fmt(sr2[1] - sm[1], 0)} dB, " +
                        "Menengah ${fmt(sr2[2] - sm[2], 0)} dB, " +
                        "Tinggi ${fmt(sr2[3] - sm[3], 0)} dB. " +
                        "Loudness trek ${fmt(lm.integratedLufs)} LUFS, " +
                        "referensi ${fmt(lr.integratedLufs)} LUFS.")
                }
            } catch (_: Exception) {}
        }
    }

    // ---------- Suno ----------
    private fun dialogSuno() {
        val kolom = kolomDialog("Tempel link atau ID Suno")
        AlertDialog.Builder(this)
            .setTitle("Import from Suno")
            .setView(kolom)
            .setPositiveButton("Import") { _, _ ->
                val tautan = kolom.text.toString().trim()
                if (tautan.isBlank()) pesan("Tempel link atau ID Suno dulu")
                else imporSuno(tautan)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun imporSuno(tautan: String) {
        pesan("Mengunduh lagu Suno publik")
        thread {
            try {
                val info = Suno.ambilInfo(tautan)
                val (byte, format) = Suno.unduhAudio(info)
                val berkas = File(cacheDir, "suno-${info.id}.$format")
                berkas.writeBytes(byte)
                val t = PembacaAudio.bacaBerkas(berkas,
                    info.judul.ifBlank { "Lagu Suno" })
                runOnUiThread { trekBaruDimuat(t, dariUpload = true) }
            } catch (e: Exception) {
                runOnUiThread { pesan("Import Suno gagal: ${e.message}") }
            }
        }
    }

    private fun dialogSunoBulk() {
        val wadahDialog = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 16)
            setBackgroundColor(warnaPanel())
        }
        val kolom = kolomDialog("Tempel sampai 10 link Suno, satu link per baris",
            multiBaris = true)
        wadahDialog.addView(kolom)
        labelKe(wadahDialog, "Format hasil mastering tiap lagu di dalam ZIP:")
        val tombolFormat = ArrayList<Button>()
        for (f in listOf("WAV", "MP3", "FLAC")) {
            tombolFormat.add(tombolKe(wadahDialog,
                if (f == bulkFormat) "$f, terpilih" else f) {
                bulkFormat = f
                for ((j, b) in tombolFormat.withIndex()) {
                    val nama = listOf("WAV", "MP3", "FLAC")[j]
                    val teks = if (nama == bulkFormat) "$nama, terpilih" else nama
                    b.text = teks; b.contentDescription = teks
                }
                pesan("Format Suno Bulk: $f")
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Suno Bulk")
            .setView(wadahDialog)
            .setPositiveButton("Mastering Semua, Simpan ZIP") { _, _ ->
                val daftar = kolom.text.toString().lines()
                    .map { it.trim() }.filter { it.isNotBlank() }
                when {
                    daftar.isEmpty() -> pesan("Tempel minimal satu link Suno")
                    daftar.size > 10 -> pesan("Suno Bulk maksimal 10 link, " +
                        "kini ${daftar.size}")
                    else -> {
                        tautanBulkTertunda = daftar
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_TITLE, "PLA-Suno-Bulk.zip")
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }
                        startActivityForResult(intent, KODE_SUNO_BULK_ZIP)
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun kerjakanSunoBulk(uriZip: Uri) {
        val daftar = tautanBulkTertunda
        if (daftar.isEmpty()) return
        val potret = params.salin()
        val format = bulkFormat
        pesan("Suno Bulk: memproses ${daftar.size} lagu")
        thread {
            var berhasil = 0
            val gagal = ArrayList<String>()
            try {
                val out = contentResolver.openOutputStream(uriZip)
                    ?: throw IllegalStateException("Tempat simpan ZIP tidak bisa dibuka")
                ZipOutputStream(out).use { zip ->
                    for ((indeks, tautan) in daftar.withIndex()) {
                        try {
                            runOnUiThread {
                                pesan("Suno Bulk ${indeks + 1} dari ${daftar.size}")
                            }
                            val info = Suno.ambilInfo(tautan)
                            val (byte, formatSumber) = Suno.unduhAudio(info)
                            val berkas = File(cacheDir,
                                "suno-bulk-${info.id}.$formatSumber")
                            berkas.writeBytes(byte)
                            val t = PembacaAudio.bacaBerkas(berkas, info.judul)
                            val hasil = MasterEngine.proses(
                                t.sampel, t.sampleRate, potret)
                            val namaEntri = namaAman(info.judul) +
                                "_Mastered." + format.lowercase()
                            zip.putNextEntry(ZipEntry(namaEntri))
                            tulisAudio(zip, hasil, t.sampleRate, format, info.judul)
                            zip.closeEntry()
                            berhasil++
                        } catch (e: Exception) {
                            gagal.add("lagu ${indeks + 1}: ${e.message}")
                        }
                    }
                }
                runOnUiThread {
                    pesan("Suno Bulk selesai: $berhasil dari ${daftar.size} lagu " +
                        "format $format masuk ZIP" +
                        if (gagal.isEmpty()) "."
                        else ". Gagal: ${gagal.joinToString("; ")}")
                }
            } catch (e: Exception) {
                runOnUiThread { pesan("Suno Bulk gagal: ${e.message}") }
            }
        }
    }

    // ---------- Export ----------
    /** Dialog "Export Audio" persis masteraudio.pro: EXPORT UNTUK
     *  PLATFORM satu klik, EXPORT KUSTOM format + kualitas 2x2 +
     *  dua centang bawaan kosong, kotak catatan di bawah. Tanpa
     *  kolom nama berkas, tanpa tombol konfirmasi terpisah —
     *  ketuk platform atau kualitas langsung ekspor. Semua
     *  pilihan berfungsi tanpa login/kunci PRO. */
    private fun dialogExport() {
        val t = trek ?: run { pesan("Upload trek dulu sebelum Export"); return }
        var formatKustom = EksporAudio.FORMAT_BAWAAN
        var bangunKualitasDialog: () -> Unit = {}
        val akar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(warnaLatar())
            setPadding(36, 28, 36, 28)
        }
        val gulirDialog = ScrollView(this).apply { addView(akar) }
        val dialog = AlertDialog.Builder(this).setView(gulirDialog).create()

        fun teksDialog(teks: String, ukuran: Float = 16f): TextView =
            TextView(this).apply {
                text = teks; textSize = ukuran
                setTextColor(warnaTeks())
                contentDescription = teks
                setPadding(0, 10, 0, 10)
            }
        fun tombolDialog(teks: String, keterangan: String,
                         aksi: () -> Unit): Button =
            Button(this).apply {
                text = teks; textSize = 16f
                setTextColor(warnaTeks())
                setBackgroundColor(warnaTombol())
                contentDescription = keterangan
                setPadding(14, 18, 14, 18)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = 6; rightMargin = 6; topMargin = 10
                }
                setOnClickListener { aksi() }
            }
        fun barisDialog(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        // Kepala: judul + subjudul, tombol Tutup kanan atas.
        val kepala = barisDialog()
        val judulWadah = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        judulWadah.addView(teksDialog("Export Audio", 22f))
        judulWadah.addView(teksDialog(
            "Format, kualitas, dan normalisasi untuk platform"))
        kepala.addView(judulWadah)
        kepala.addView(Button(this).apply {
            text = "Tutup"; textSize = 16f
            setTextColor(warnaTeks())
            setBackgroundColor(warnaTombol())
            contentDescription = "Tutup"
            setPadding(24, 14, 24, 14)
            setOnClickListener { dialog.dismiss() }
        })
        akar.addView(kepala)

        // EXPORT UNTUK PLATFORM, tombol 3 kolom.
        akar.addView(teksDialog("EXPORT UNTUK PLATFORM", 18f))
        akar.addView(teksDialog(
            "Satu klik untuk format + normalisasi loudness standar platform."))
        EksporAudio.PLATFORM.chunked(3).forEach { kelompok ->
            val baris = barisDialog()
            kelompok.forEach { plat ->
                val indeks = EksporAudio.PLATFORM.indexOf(plat)
                baris.addView(tombolDialog(
                    "${plat.nama}\n${plat.keterangan}",
                    "Export untuk ${plat.nama}, ${plat.keterangan}, " +
                        "normalisasi loudness standar platform") {
                    dialog.dismiss()
                    mulaiExport(EksporAudio.pilihanPlatform(indeks))
                })
            }
            repeat(3 - kelompok.size) {
                baris.addView(TextView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
            }
            akar.addView(baris)
        }

        // EXPORT KUSTOM: format WAV|MP3|FLAC, bawaan WAV terpilih.
        // Kualitas menyesuaikan format: MP3 pilih 320/128 kbps
        // (sample rate otomatis 44,1 kHz), WAV 16-bit
        // 44,1/48/96 kHz, FLAC 24-bit 48/96 kHz.
        akar.addView(teksDialog("EXPORT KUSTOM", 18f))
        akar.addView(teksDialog("Format"))
        val tombolFormat = mutableListOf<Button>()
        val wadahKualitas = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        fun segarkanFormat() {
            tombolFormat.forEachIndexed { i, b ->
                val nama = EksporAudio.FORMAT_KUSTOM[i]
                val terpilih = nama == formatKustom
                b.setBackgroundColor(
                    if (terpilih) warnaAksen() else warnaTombol())
                b.contentDescription =
                    if (terpilih) "Format $nama, terpilih" else "Format $nama"
            }
        }
        val barisFormat = barisDialog()
        EksporAudio.FORMAT_KUSTOM.forEach { nama ->
            val b = tombolDialog(nama, "Format $nama") {
                formatKustom = nama; segarkanFormat(); bangunKualitasDialog()
            }
            tombolFormat.add(b)
            barisFormat.addView(b)
        }
        akar.addView(barisFormat)
        segarkanFormat()

        // Dua centang, bawaan kosong, keterangan aslinya.
        fun centangDialog(label: String, keterangan: String): CheckBox {
            val c = CheckBox(this).apply {
                text = label; isChecked = false; textSize = 17f
                setTextColor(warnaTeks())
                contentDescription = "$label, tidak tercentang. $keterangan"
                setPadding(0, 12, 0, 0)
                setOnCheckedChangeListener { _, v ->
                    contentDescription = "$label, " +
                        (if (v) "tercentang" else "tidak tercentang") +
                        ". $keterangan"
                }
            }
            akar.addView(c)
            akar.addView(teksDialog(keterangan, 14f))
            return c
        }
        val centangNormalize = centangDialog(
            "Normalize ke target LUFS saat export",
            "Samakan loudness hasil ke target LUFS sebelum berkas ditulis.")
        val centangFast = centangDialog(
            "Fast Export (Low-spec)",
            "Untuk HP spesifikasi rendah: pemrosesan lebih ringan " +
                "dan ekspor lebih cepat.")

        // Kualitas per format; ketuk kualitas langsung ekspor.
        akar.addView(wadahKualitas)
        bangunKualitasDialog = {
            wadahKualitas.removeAllViews()
            wadahKualitas.addView(teksDialog(when (formatKustom) {
                "MP3" -> "Kualitas MP3, sample rate otomatis 44,1 kHz"
                "FLAC" -> "Kualitas FLAC 24-bit"
                else -> "Kualitas WAV 16-bit"
            }))
            EksporAudio.kualitasUntuk(formatKustom).chunked(2)
                .forEach { kelompok ->
                    val baris = barisDialog()
                    kelompok.forEach { k ->
                        val indeks = EksporAudio
                            .kualitasUntuk(formatKustom).indexOf(k)
                        baris.addView(tombolDialog(k.label,
                            "Export kustom ${k.label}") {
                            dialog.dismiss()
                            mulaiExport(EksporAudio.pilihanKustom(
                                formatKustom, indeks,
                                centangNormalize.isChecked,
                                centangFast.isChecked))
                        })
                    }
                    wadahKualitas.addView(baris)
                }
        }
        bangunKualitasDialog()

        // Kotak catatan bawah.
        akar.addView(TextView(this).apply {
            val catatan = "Catatan: Export platform langsung memakai " +
                "format dan normalisasi loudness standar platform. " +
                "Export kustom memakai format, centang, dan kualitas " +
                "yang dipilih; ketuk kualitas untuk mulai export."
            text = catatan; textSize = 14f
            setTextColor(warnaTeks())
            setBackgroundColor(warnaPanel())
            contentDescription = catatan
            setPadding(20, 16, 20, 16)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 18 }
        })
        dialog.show()
    }

    /** Export dirender DULU ke berkas sementara di penyimpanan
     *  aplikasi dan diverifikasi berisi, BARU pemilih simpan
     *  dibuka. Sebab hasil 0 MB pada v1.0.17: pemilih simpan
     *  membuat berkas tujuan kosong lebih dulu, lalu proses
     *  mastering berjalan sesudahnya; bila HP membunuh aplikasi
     *  saat pemilih terbuka (trek lagu besar di memori) atau
     *  proses gagal, yang tertinggal hanya nama berkas 0 byte
     *  dan kegagalannya diam. Sekarang isi sudah jadi dan
     *  terverifikasi sebelum berkas tujuan dibuat, keterangan
     *  ekspor tertunda disimpan di preferensi supaya tetap
     *  jalan walau aplikasi dibuat ulang, dan kegagalan apa
     *  pun menghapus berkas kosong serta menyebut sebabnya. */
    private fun mulaiExport(pilihan: PilihanEkspor) {
        val t = trek ?: run { pesan("Upload trek dulu sebelum Export"); return }
        if (sedangEkspor) { pesan("Export sedang berjalan, tunggu selesai"); return }
        sedangEkspor = true
        pilihanEksporTertunda = pilihan
        val potret = params.salin()
        EksporAudio.terapkanKeParams(potret, pilihan)
        // Bebaskan salinan hasil mastering lama supaya memori
        // cukup untuk proses ekspor lagu penuh.
        hasilMaster = null; perluProses = true
        pesan("Mengekspor ${EksporAudio.keterangan(pilihan)}, " +
            "tunggu sampai pemilih simpan muncul")
        thread {
            try {
                val hasil = MasterEngine.proses(t.sampel, t.sampleRate, potret)
                require(hasil.isNotEmpty()) { "hasil mastering kosong" }
                val srTulis = EksporAudio.sampleRateTulis(pilihan)
                val siap = EksporAudio.resample(hasil, t.sampleRate, srTulis)
                val sementara = File(cacheDir,
                    "ekspor-sementara." + pilihan.format.lowercase())
                sementara.outputStream().use { out ->
                    tulisAudio(out, siap, srTulis, pilihan.format,
                        t.nama.substringBeforeLast('.'), pilihan.bitDepth,
                        pilihan.bitrateKbps)
                }
                require(sementara.length() > 0) {
                    "berkas hasil ekspor kosong"
                }
                val nama = namaAman(t.nama.substringBeforeLast('.')) +
                    "_Mastered." + pilihan.format.lowercase()
                getSharedPreferences("pla-mastering", MODE_PRIVATE).edit()
                    .putString("eksporSementaraJalur", sementara.absolutePath)
                    .putString("eksporSementaraFormat", pilihan.format)
                    .apply()
                runOnUiThread {
                    val mime = when (pilihan.format) {
                        "MP3" -> "audio/mpeg"
                        "FLAC" -> "audio/flac"
                        else -> "audio/wav"
                    }
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = mime
                        putExtra(Intent.EXTRA_TITLE, nama)
                        addCategory(Intent.CATEGORY_OPENABLE)
                    }
                    startActivityForResult(intent, KODE_EXPORT)
                }
            } catch (e: Throwable) {
                sedangEkspor = false
                runOnUiThread { pesan("Export gagal: " +
                    (e.message ?: "memori HP tidak cukup, coba tutup aplikasi lain")) }
            }
        }
    }

    private fun tulisAudio(out: java.io.OutputStream, sampel: FloatArray,
                           sr: Int, format: String, judulLagu: String,
                           bitDepth: Int = 24, bitrateKbps: Int = 320) {
        when (format) {
            "MP3" -> PenulisMp3.tulis(out, sampel, sr, bitrateKbps,
                judulLagu, null)
            "FLAC" -> PenulisFlac.tulis(out, sampel, sr, bitDepth)
            else -> PenulisWav.tulis(out, sampel, sr, bitDepth)
        }
    }

    private fun kerjakanExport(uri: Uri) {
        // Keterangan tertunda dibaca dari preferensi juga,
        // supaya ekspor tetap selesai walau aplikasi dibuat
        // ulang saat pemilih simpan terbuka (trek di memori
        // hilang, tetapi berkas sementara hasil render ada).
        val pref = getSharedPreferences("pla-mastering", MODE_PRIVATE)
        val jalur = pref.getString("eksporSementaraJalur", null)
        val format = pilihanEksporTertunda?.format
            ?: pref.getString("eksporSementaraFormat", null) ?: "WAV"
        val sementara = jalur?.let { File(it) }
        thread {
            try {
                if (sementara == null || !sementara.exists() ||
                    sementara.length() == 0L) {
                    throw IllegalStateException(
                        "hasil render ekspor tidak ditemukan, " +
                        "ulangi Export dari menu Export")
                }
                val out = contentResolver.openOutputStream(uri, "wt")
                    ?: throw IllegalStateException("Tempat simpan tidak bisa dibuka")
                var tertulis = 0L
                out.use { tujuan ->
                    sementara.inputStream().use { asal ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val n = asal.read(buf)
                            if (n < 0) break
                            tujuan.write(buf, 0, n)
                            tertulis += n
                        }
                    }
                    tujuan.flush()
                }
                require(tertulis == sementara.length() && tertulis > 0) {
                    "berkas tersimpan tidak utuh ($tertulis byte)"
                }
                val mb = String.format(Locale.US, "%.2f",
                    tertulis / 1048576.0)
                val keterangan = pilihanEksporTertunda
                    ?.let { EksporAudio.keterangan(it) } ?: format
                runOnUiThread {
                    pesan("Export selesai: $keterangan, $mb MB tersimpan")
                }
            } catch (e: Throwable) {
                // Jangan tinggalkan berkas kosong 0 MB.
                try { DocumentsContract.deleteDocument(contentResolver, uri) }
                catch (_: Exception) {}
                runOnUiThread { pesan("Export gagal: " +
                    (e.message ?: "memori HP tidak cukup, coba tutup aplikasi lain")) }
            } finally {
                sedangEkspor = false
                try { sementara?.delete() } catch (_: Exception) {}
                pref.edit().remove("eksporSementaraJalur")
                    .remove("eksporSementaraFormat").apply()
            }
        }
    }

    @Deprecated("dipakai untuk pemilih berkas")
    override fun onActivityResult(kode: Int, hasil: Int, data: Intent?) {
        super.onActivityResult(kode, hasil, data)
        if (hasil != RESULT_OK) {
            if (kode == KODE_EXPORT) {
                // Pemilih simpan dibatalkan: bersihkan render
                // sementara, tidak ada berkas kosong tertinggal.
                sedangEkspor = false
                val pref = getSharedPreferences("pla-mastering", MODE_PRIVATE)
                pref.getString("eksporSementaraJalur", null)?.let {
                    try { File(it).delete() } catch (_: Exception) {}
                }
                pref.edit().remove("eksporSementaraJalur")
                    .remove("eksporSementaraFormat").apply()
                pesan("Export dibatalkan")
            }
            return
        }
        val uri = data?.data ?: return
        when (kode) {
            KODE_UPLOAD, KODE_REFERENSI -> muatBerkasAudio(uri, kode)
            KODE_EXPORT -> kerjakanExport(uri)
            KODE_SUNO_BULK_ZIP -> kerjakanSunoBulk(uri)
            KODE_IMPORT_LER -> imporLer(uri)
            KODE_EKSPOR_LER -> thread {
                try {
                    val out = contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException(
                            "Tempat simpan tidak bisa dibuka")
                    out.use {
                        it.write(teksLer(namaEksporLer)
                            .toByteArray(Charsets.UTF_8))
                    }
                    runOnUiThread {
                        pesan("Preset $namaEksporLer diekspor sebagai .ler")
                    }
                } catch (e: Exception) {
                    runOnUiThread { pesan("Ekspor .ler gagal: ${e.message}") }
                }
            }
        }
    }

    // ---------- pemrosesan ----------
    /** Proses trek di latar dengan MasterEngine.proses, ukur semua
     *  meter, lalu jalankan sesudahnya di utas UI. */
    private fun prosesHasilLalu(sesudah: () -> Unit) {
        val t = trek ?: run { sesudah(); return }
        if (!perluProses && hasilMaster != null) { sesudah(); return }
        if (sedangProses) {
            penangan.postDelayed({ prosesHasilLalu(sesudah) }, 300)
            return
        }
        sedangProses = true
        aturLabel("statusProses", "Sedang memproses hasil mastering")
        val potret = params.salin()
        thread {
            try {
                val hasil = MasterEngine.proses(t.sampel, t.sampleRate, potret)
                val loudH = MasterEngine.ukurLoudness(hasil, t.sampleRate)
                val loudA = MasterEngine.ukurLoudness(t.sampel, t.sampleRate)
                val spekH = MasterEngine.analisisSpektrum(hasil, t.sampleRate)
                val spekA = MasterEngine.analisisSpektrum(t.sampel, t.sampleRate)
                val korelasi = AsistenMastering.korelasiFase(hasil)
                // A/B setara level: asli digeser ke loudness hasil.
                val geserDb = (loudH.integratedLufs - loudA.integratedLufs)
                    .coerceIn(-24f, 24f)
                // A/B setara level cukup gain-nya, tanpa menyalin
                // seluruh lagu sekali lagi ke memori.
                val g = linearDariDb(geserDb)
                // GR kompresor terukur: bandingkan hasil dengan varian
                // tanpa kompresor (RMS hasil lawan varian).
                var gr: Float? = null
                if (potret.compAktif) {
                    val tanpa = potret.salin(); tanpa.compAktif = false
                    val varian = MasterEngine.proses(t.sampel, t.sampleRate, tanpa)
                    gr = (dbDariLinear(rms(varian)) - dbDariLinear(rms(hasil)))
                        .coerceAtLeast(0f)
                }
                // Reduction limiter terukur: puncak varian tanpa limiter
                // lawan puncak hasil.
                var reduksi: Float? = null
                if (potret.limiterAktif) {
                    val tanpa = potret.salin(); tanpa.limiterAktif = false
                    val varian = MasterEngine.proses(t.sampel, t.sampleRate, tanpa)
                    reduksi = (dbDariLinear(puncak(varian)) -
                        dbDariLinear(puncak(hasil))).coerceAtLeast(0f)
                }
                runOnUiThread {
                    hasilMaster = hasil
                    gainAsliLevel = g
                    loudHasil = loudH; loudAsli = loudA
                    spektrumHasil = spekH; spektrumAsli = spekA
                    korelasiHasil = korelasi
                    grKompresorDb = gr; reduksiLimiterDb = reduksi
                    perluProses = false
                    sedangProses = false
                    aturLabel("statusProses", "Hasil mastering siap didengar.")
                    segarkanSemuaMeter()
                    sesudah()
                }
            } catch (e: Throwable) {
                runOnUiThread {
                    sedangProses = false
                    aturLabel("statusProses", "Pemrosesan gagal: ${e.message}")
                    pesan("Pemrosesan gagal: ${e.message}")
                }
            }
        }
    }

    private fun rms(sampel: FloatArray): Float {
        if (sampel.isEmpty()) return 0f
        var jumlah = 0.0
        val langkah = maxOf(1, sampel.size / 200000)
        var hitung = 0
        var i = 0
        while (i < sampel.size) {
            jumlah += (sampel[i] * sampel[i]).toDouble(); hitung++
            i += langkah
        }
        return if (hitung > 0) sqrt(jumlah / hitung).toFloat() else 0f
    }

    private fun puncak(sampel: FloatArray): Float {
        var p = 0f
        for (v in sampel) { val a = abs(v); if (a > p) p = a }
        return p
    }

    private fun levelKanal(sampel: FloatArray): Pair<Float, Float> {
        var pL = 0f; var pR = 0f
        var i = 0
        while (i + 1 < sampel.size) {
            pL = maxOf(pL, abs(sampel[i]))
            pR = maxOf(pR, abs(sampel[i + 1]))
            i += 2
        }
        return dbDariLinear(pL) to dbDariLinear(pR)
    }

    private fun segarkanSemuaMeter() {
        val t = trek
        if (t == null) {
            aturLabel("meterLR", "METERS L/R: belum ada trek.")
            aturLabel("vuDrive", "Meter VU L/R: belum ada trek.")
            segarkanWaveform(); segarkanFase()
            return
        }
        val sumber = hasilMaster ?: t.sampel
        val (l, r) = levelKanal(sumber)
        aturLabel("meterLR", "METERS L/R: Kiri ${fmtDb(l)}, Kanan ${fmtDb(r)}" +
            if (hasilMaster != null) " (hasil mastering)." else " (trek asli).")
        aturLabel("vuDrive", "Meter VU L/R Vintage Drive: Kiri ${fmtDb(l)}, " +
            "Kanan ${fmtDb(r)}.")
        val loud = loudHasil
        if (loud != null) {
            aturLabel("loudMomentary",
                "Momentary: ${fmt(loud.momentaryMaxLufs)} LUFS")
            aturLabel("loudShortTerm",
                "Short-term: ${fmt(loud.shortTermMaxLufs)} LUFS")
            aturLabel("loudIntegrated",
                "Integrated: ${fmt(loud.integratedLufs)} LUFS")
            aturLabel("loudLra", "LRA: ${fmt(loud.lraLu)} LU")
            aturLabel("loudTruePeak",
                "True Peak: ${fmt(loud.truePeakDb)} dBTP")
        }
        aturLabel("spektrum", "Spektrum hasil: ${teksSpektrum(spektrumHasil ?: spektrumAsli)}")
        aturLabel("spektrumMb",
            "Spektrum multiband: ${teksSpektrum(spektrumHasil ?: spektrumAsli)}")
        aturLabel("grKompresor", grKompresorDb?.let {
            "Meter GR Compressor: pengurangan gain terukur ${fmtDb(it)}."
        } ?: if (params.compAktif) "Meter GR Compressor: proses trek dulu."
            else "Meter GR Compressor: kompresor OFF.")
        aturLabel("reduksiLimiter", reduksiLimiterDb?.let {
            "Reduction Limiter: ${fmtDb(it)}."
        } ?: if (params.limiterAktif) "Reduction Limiter: proses trek dulu."
            else "Reduction Limiter: limiter OFF.")
        segarkanWaveform()
        segarkanFase()
        segarkanBandingReferensi()
    }

    // ---------- pemutar ----------
    private fun posisiDetik(): Float {
        val t = trek ?: return 0f
        return posisiFrame.toFloat() / t.sampleRate
    }

    private fun ketukPlayPause() {
        trek ?: run { pesan("Upload trek dulu"); return }
        if (sedangMain && !jedaMain) {
            jedaMain = true
            try { jalur?.pause() } catch (_: Exception) {}
            aturTombol("playPause", "Play")
            pesan("Pause di ${fmtWaktu(posisiDetik())}")
            return
        }
        if (sedangMain && jedaMain) {
            jedaMain = false
            try { jalur?.play() } catch (_: Exception) {}
            aturTombol("playPause", "Pause")
            pesan("Play dari ${fmtWaktu(posisiDetik())}")
            return
        }
        mulaiPutar()
    }

    /** Putar real time: blok kecil diproses saat itu juga dengan
     *  parameter terbaru, jadi mengubah kontrol apa pun langsung
     *  terdengar tanpa berhenti dan tanpa render seluruh trek. */
    private fun mulaiPutar() {
        val t = trek ?: return
        berhentiTotal(pertahankanPosisi = true)
        potretParams = params.salin()
        perluSeedRiwayat = true
        sedangMain = true
        jedaMain = false
        val generasi = ++generasiPutar
        aturTombol("playPause", "Pause")
        pesan(if (!params.masterAktif) "Memutar bunyi asli, Master OFF"
            else if (abAsli) "Memutar asli, level disetarakan"
            else "Memutar hasil mastering real time")
        thread {
          try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(t.sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(32768)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            jalur = track
            track.play()
            val pratinjau = PratinjauRealTime(t.sampleRate)
            val potongFrame = 2048
            val pcm = ShortArray(potongFrame * 2)
            while (sedangMain && generasi == generasiPutar) {
                if (jedaMain) {
                    Thread.sleep(60)
                    continue
                }
                val totalFrame = t.sampel.size / 2
                if (totalFrame == 0) break
                val akhirLoop = (wilayahAkhirDetik * t.sampleRate).toLong()
                    .coerceIn(1, totalFrame.toLong())
                val awalLoop = (wilayahAwalDetik * t.sampleRate).toLong()
                    .coerceIn(0, akhirLoop - 1)
                if (params.loopAktif && posisiFrame >= akhirLoop) {
                    posisiFrame = awalLoop
                    perluSeedRiwayat = true
                }
                if (posisiFrame >= totalFrame) {
                    if (params.loopAktif) {
                        posisiFrame = awalLoop
                        perluSeedRiwayat = true
                    } else if (loopLaguAktif) {
                        // Loop mengulangi lagu: kembali ke awal
                        // dan terus berbunyi.
                        posisiFrame = 0
                        perluSeedRiwayat = true
                    } else break
                }
                if (perluSeedRiwayat) {
                    pratinjau.aturRiwayat(t.sampel, posisiFrame)
                    perluSeedRiwayat = false
                }
                val mulai = posisiFrame.toInt()
                val jumlah = minOf(potongFrame, totalFrame - mulai,
                    if (params.loopAktif)
                        (akhirLoop - posisiFrame).toInt().coerceAtLeast(1)
                    else potongFrame)
                val blokAsli = t.sampel.copyOfRange(
                    mulai * 2, (mulai + jumlah) * 2)
                val potret = potretParams
                val blokHasil = when {
                    !potret.masterAktif -> blokAsli
                    abAsli -> FloatArray(blokAsli.size) {
                        (blokAsli[it] * gainAsliLevel).coerceIn(-1f, 1f)
                    }
                    else -> pratinjau.prosesBlok(blokAsli, potret)
                }
                for (i in 0 until jumlah) {
                    // Jaga ukuran blok hasil: indeks di luar batas di
                    // utas pemutar menghentikan aplikasi seketika.
                    var l = blokHasil.getOrElse(i * 2) { blokAsli[i * 2] }
                    var r = blokHasil.getOrElse(i * 2 + 1) {
                        blokAsli[i * 2 + 1]
                    }
                    if (potret.monoCheck) {
                        val m = (l + r) / 2f; l = m; r = m
                    }
                    pcm[i * 2] = (l.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    pcm[i * 2 + 1] = (r.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                val tertulis = track.write(pcm, 0, jumlah * 2)
                if (tertulis > 0) posisiFrame += tertulis / 2
                else Thread.sleep(20)
            }
            if (generasi == generasiPutar) {
                val selesaiSendiri = sedangMain && !jedaMain &&
                    posisiFrame >= (trek?.sampel?.size ?: 0) / 2
                berhentiTotal(pertahankanPosisi = !selesaiSendiri)
                runOnUiThread {
                    aturTombol("playPause", "Play")
                    if (selesaiSendiri) pesan("Selesai memutar")
                }
            }
          } catch (e: Throwable) {
            // Kegagalan pemutar dilaporkan, bukan menghentikan
            // aplikasi tiba-tiba.
            if (generasi == generasiPutar) {
                berhentiTotal(pertahankanPosisi = true)
                runOnUiThread {
                    aturTombol("playPause", "Play")
                    pesan("Pemutaran berhenti: " +
                        (e.message ?: "kesalahan pemutar"))
                }
            }
          }
        }
    }

    private fun lompatKeDetik(detik: Float) {
        val t = trek ?: return
        posisiFrame = (detik.coerceIn(0f, durasiDetik()) * t.sampleRate).toLong()
        perluSeedRiwayat = true
        segarkanAudio()
        segarkanPenandaPosisi()
    }

    /** Buang bunyi lama di antrean supaya perubahan (seek, A/B, mono,
     *  master) langsung terdengar. */
    private fun segarkanAudio() {
        val track = jalur ?: return
        try {
            val main = sedangMain && !jedaMain
            track.pause(); track.flush()
            if (main) track.play()
        } catch (_: Exception) {}
    }

    private fun berhentiTotal(pertahankanPosisi: Boolean = false) {
        sedangMain = false
        jedaMain = false
        generasiPutar++
        try { jalur?.pause(); jalur?.flush(); jalur?.release() }
        catch (_: Exception) {}
        jalur = null
        if (!pertahankanPosisi) posisiFrame = 0
    }

    private fun mulaiPenandaPosisi() {
        penangan.post(object : Runnable {
            override fun run() {
                segarkanPenandaPosisi()
                penangan.postDelayed(this, 400)
            }
        })
    }

    private fun segarkanPenandaPosisi() {
        aturLabel("posisi",
            "Posisi: ${fmtWaktu(posisiDetik())} dari ${fmtWaktu(durasiDetik())}")
        val seek = seekPosisi
        if (seek != null && !seekPosisiDigeser) {
            seek.max = (durasiDetik() * 10).toInt().coerceAtLeast(1)
            seek.progress = (posisiDetik() * 10).toInt().coerceIn(0, seek.max)
            seek.contentDescription = "Posisi putar, " +
                "${fmtWaktu(posisiDetik())} dari ${fmtWaktu(durasiDetik())}"
        }
    }

    companion object {
        private const val MAKS_UPLOAD_BYTE = 200L * 1024 * 1024
        private const val KODE_UPLOAD = 1
        private const val KODE_REFERENSI = 2
        private const val KODE_EXPORT = 3
        private const val KODE_SUNO_BULK_ZIP = 4
        private const val KODE_IMPORT_LER = 5
        private const val KODE_EKSPOR_LER = 6
        private val NAMA_KUALITAS = arrayOf("Draft", "Standard", "High")
        private val KARAKTER_ADDA_UI = arrayOf(
            "Transparent — Neutral Reference",
            "Pure Reference",
            "Urban Punch")
        private val DAFTAR_SAMPLE_RATE =
            listOf(44100, 48000, 88200, 96000, 176400, 192000)
        private val PLATFORM_UI = listOf(
            "Custom" to -14f,
            "Spotify" to -14f,
            "Apple Music" to -16f,
            "iTunes" to -16f,
            "YouTube" to -14f,
            "Tidal" to -14f,
            "SoundCloud" to -14f,
            "CD Medium" to -9f,
            "Club/Loud" to -8f)
        private val PRESET_BAWAAN_UI = listOf(
            "Default", "Mastering", "Loud", "Warm", "Bright", "Vintage",
            "Punchy", "Smooth", "Aggressive", "Clean", "Deep", "Crisp",
            "Wide", "Intimate", "Epic", "Modern", "Rock", "Electronic",
            "Acoustic", "Cinematic")
        private val NAMA_PITA_UI =
            arrayOf("LOW", "LOW-MID", "MID", "HIGH-MID", "HIGH")
        private val CROSSOVER_BAWAAN = floatArrayOf(150f, 800f, 3000f, 10000f)
        private val FREK_EQ_BAWAAN =
            floatArrayOf(60f, 250f, 1000f, 4000f, 12000f)
    }
}
