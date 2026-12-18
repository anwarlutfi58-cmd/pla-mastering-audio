package com.pla.mastering.audio

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Info lagu Suno publik hasil membaca halaman publiknya.
 *  Tanpa login, tanpa menembus apa pun: hanya halaman publik dan
 *  berkas audio publik yang memang disematkan halaman itu. */
data class InfoSuno(
    val id: String,
    val judul: String,
    val artis: String,
    val halamanUrl: String,
    val audioUrl: String,
    val sampulUrl: String?,
    val videoUrl: String?
) {
    fun metadataTeks(): String = buildString {
        appendLine("Judul: $judul")
        appendLine("Artis: $artis")
        appendLine("ID Suno: $id")
        appendLine("Halaman Suno: $halamanUrl")
        appendLine("Sumber audio publik: $audioUrl")
        if (sampulUrl != null) appendLine("Sampul: $sampulUrl")
        if (videoUrl != null) appendLine("Video: $videoUrl")
        appendLine("Diunduh dengan PLA Mastering Audio, tanpa login.")
    }

    fun metadataJson(): String {
        fun esc(s: String?) = (s ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n")
        return "{\n" +
            "  \"judul\": \"${esc(judul)}\",\n" +
            "  \"artis\": \"${esc(artis)}\",\n" +
            "  \"idSuno\": \"${esc(id)}\",\n" +
            "  \"halamanSuno\": \"${esc(halamanUrl)}\",\n" +
            "  \"sumberAudio\": \"${esc(audioUrl)}\",\n" +
            "  \"sampul\": \"${esc(sampulUrl)}\",\n" +
            "  \"video\": \"${esc(videoUrl)}\"\n" +
            "}\n"
    }
}

object Suno {
    private val polaUuid = Regex(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val polaPendek = Regex("suno\\.com/s/([A-Za-z0-9_-]+)")

    /** Ambil ID lagu dari tautan suno.com/song/<uuid>, tautan CDN,
     *  atau UUID mentah. Tautan pendek suno.com/s/<kode> mengembalikan
     *  null di sini karena ID-nya baru ketahuan setelah mengikuti
     *  pengalihan (lihat [selesaikanTautan]). */
    fun ambilId(teks: String): String? = polaUuid.find(teks)?.value?.lowercase()

    fun tautanPendek(teks: String): String? =
        polaPendek.find(teks)?.let { "https://suno.com/s/${it.groupValues[1]}" }

    fun halamanDariId(id: String) = "https://suno.com/song/$id"

    /** Kandidat alamat audio publik yang dikenal untuk satu ID,
     *  dipakai hanya bila halaman publik tidak menyematkan alamat. */
    fun kandidatAudio(id: String): List<String> = listOf(
        "https://cdn1.suno.ai/$id.mp3",
        "https://cdn2.suno.ai/$id.mp3"
    )

    private fun koneksi(url: String, ikutiPengalihan: Boolean): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = ikutiPengalihan
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("User-Agent",
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,audio/*,*/*")
        return c
    }

    /** Selesaikan tautan apa pun menjadi ID lagu: tautan pendek
     *  diikuti pengalihannya sampai halaman lagu publik. */
    fun selesaikanId(teks: String): String {
        ambilId(teks)?.let { return it }
        val pendek = tautanPendek(teks)
            ?: throw IllegalArgumentException(
                "Tautan Suno tidak dikenali. Tempel tautan suno.com/song/... " +
                    "atau suno.com/s/... dari tombol Bagikan Suno.")
        var url = pendek
        repeat(6) {
            val c = koneksi(url, ikutiPengalihan = false)
            try {
                val kode = c.responseCode
                if (kode in 300..399) {
                    val tujuan = c.getHeaderField("Location")
                        ?: throw IllegalStateException("Pengalihan Suno tanpa tujuan")
                    url = URL(URL(url), tujuan).toString()
                    ambilId(url)?.let { return it }
                } else {
                    ambilId(url)?.let { return it }
                    throw IllegalStateException(
                        "Tautan pendek Suno menjawab kode $kode, lagu mungkin " +
                            "tidak publik atau tautan sudah tidak berlaku.")
                }
            } finally { c.disconnect() }
        }
        throw IllegalStateException("Terlalu banyak pengalihan dari tautan Suno")
    }

    /** Baca halaman publik lagu: judul, artis, sampul, dan alamat
     *  audio publik yang disematkan halaman itu. */
    fun ambilInfo(teksTautan: String): InfoSuno {
        val id = selesaikanId(teksTautan)
        val halaman = halamanDariId(id)
        val html = try {
            unduhTeks(halaman)
        } catch (e: Exception) {
            // Halaman tidak terbaca: tetap beri kandidat CDN publik,
            // unduhan audio nanti yang membuktikan bisa/tidaknya.
            return InfoSuno(id, "Lagu Suno $id", "", halaman,
                kandidatAudio(id)[0], null, null)
        }
        return uraikanHalaman(id, halaman, html)
    }

    /** Uraikan HTML halaman publik (dipisah supaya bisa diuji). */
    fun uraikanHalaman(id: String, halaman: String, htmlMentah: String): InfoSuno {
        val html = htmlMentah
            .replace("\\u002F", "/").replace("\\u002f", "/")
            .replace("\\/", "/").replace("&amp;", "&")
        fun meta(properti: String): String? {
            val pola1 = Regex(
                "<meta[^>]+(?:property|name)=\"$properti\"[^>]+content=\"([^\"]*)\"",
                RegexOption.IGNORE_CASE)
            val pola2 = Regex(
                "<meta[^>]+content=\"([^\"]*)\"[^>]+(?:property|name)=\"$properti\"",
                RegexOption.IGNORE_CASE)
            return (pola1.find(html) ?: pola2.find(html))?.groupValues?.get(1)
                ?.let { uraikanEntitas(it) }?.takeIf { it.isNotBlank() }
        }
        fun jsonTeks(kunci: String): String? {
            val pola = Regex("\"$kunci\"\\s*:\\s*\"([^\"]*)\"")
            return pola.find(html)?.groupValues?.get(1)
                ?.let { uraikanEntitas(it) }?.takeIf { it.isNotBlank() }
        }
        val judulMentah = meta("og:title") ?: jsonTeks("title")
            ?: Regex("<title>([^<]*)</title>", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.let { uraikanEntitas(it) }
        val judul = judulMentah
            ?.replace(Regex("\\s*[|\\-]\\s*Suno.*$", RegexOption.IGNORE_CASE), "")
            ?.trim()?.takeIf { it.isNotBlank() } ?: "Lagu Suno $id"
        val artis = jsonTeks("display_name") ?: jsonTeks("handle")
            ?: meta("music:musician") ?: ""
        val sampul = meta("og:image") ?: jsonTeks("image_url")
            ?: jsonTeks("image_large_url")
        val video = meta("og:video") ?: meta("og:video:url") ?: jsonTeks("video_url")
        val audio = pilihAudio(id, html) ?: kandidatAudio(id)[0]
        return InfoSuno(id, judul, artis, halaman, audio, sampul, video)
    }

    /** Pilih alamat audio publik dari halaman: utamakan yang memuat
     *  ID lagu ini, lalu M4A, dari host Suno/CloudFront saja. */
    fun pilihAudio(id: String, html: String): String? {
        val pola = Regex("https?://[^\\s\"'<>\\\\]+?\\.(?:m4a|mp3)(?:\\?[^\\s\"'<>\\\\]*)?",
            RegexOption.IGNORE_CASE)
        val semua = pola.findAll(html).map { it.value }.distinct().toList()
        val diizinkan = semua.filter { url ->
            val host = try { URL(url).host.lowercase() } catch (_: Exception) { "" }
            host.endsWith(".suno.ai") || host == "suno.ai" ||
                host.endsWith(".cloudfront.net") || host.endsWith(".suno.com")
        }
        if (diizinkan.isEmpty()) return null
        return diizinkan.firstOrNull { it.contains(id, ignoreCase = true) }
            ?: diizinkan.firstOrNull { it.contains(".m4a", ignoreCase = true) }
            ?: diizinkan[0]
    }

    private fun uraikanEntitas(s: String): String = s
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .replace("\\u0026", "&")

    private fun unduhTeks(url: String): String {
        val c = koneksi(url, ikutiPengalihan = true)
        try {
            val kode = c.responseCode
            require(kode in 200..299) { "Halaman Suno menjawab kode $kode" }
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Unduh berkas dari alamat publik; gagal jujur bila server
     *  menolak (mis. lagu tidak publik). Mengembalikan byte dan
     *  format terdeteksi dari isi berkas, bukan dari nama. */
    fun unduhBerkas(url: String): Pair<ByteArray, String> {
        val c = koneksi(url, ikutiPengalihan = true)
        try {
            val kode = c.responseCode
            require(kode in 200..299) {
                "Server Suno menjawab kode $kode. Lagu mungkin tidak publik " +
                    "atau alamat publiknya sudah kedaluwarsa."
            }
            val keluar = ByteArrayOutputStream()
            c.inputStream.use { masuk ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = masuk.read(buf)
                    if (n < 0) break
                    keluar.write(buf, 0, n)
                    require(keluar.size() < 200 * 1024 * 1024) { "Berkas terlalu besar" }
                }
            }
            val byte = keluar.toByteArray()
            return byte to deteksiFormat(byte)
        } finally { c.disconnect() }
    }

    /** Unduh audio lagu: alamat dari halaman dulu, lalu kandidat CDN. */
    fun unduhAudio(info: InfoSuno): Pair<ByteArray, String> {
        val daftar = (listOf(info.audioUrl) + kandidatAudio(info.id)).distinct()
        var galatTerakhir: Exception? = null
        for (url in daftar) {
            try {
                val (byte, format) = unduhBerkas(url)
                if (format in listOf("mp3", "m4a", "wav", "ogg")) return byte to format
                galatTerakhir = IllegalStateException(
                    "Isi unduhan dari Suno bukan audio yang dikenali")
            } catch (e: Exception) {
                galatTerakhir = e
            }
        }
        throw IllegalStateException(
            "Audio publik lagu ini tidak bisa diunduh tanpa login. " +
                "Pastikan lagu diatur publik di Suno. " +
                (galatTerakhir?.message ?: ""))
    }

    fun deteksiFormat(b: ByteArray): String {
        fun teks(awal: Int, panjang: Int) =
            if (b.size >= awal + panjang) String(b, awal, panjang, Charsets.US_ASCII) else ""
        return when {
            teks(0, 3) == "ID3" -> "mp3"
            b.size > 2 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xE0) == 0xE0 -> "mp3"
            teks(4, 4) == "ftyp" -> "m4a"
            teks(0, 4) == "RIFF" -> "wav"
            teks(0, 4) == "OggS" -> "ogg"
            teks(0, 4) == "fLaC" -> "flac"
            b.size > 2 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
            teks(1, 3) == "PNG" -> "png"
            teks(0, 4) == "RIFF" -> "wav"
            else -> "tidak dikenal"
        }
    }
}

/** Pengurai tautan YouTube untuk trek referensi. */
object TautanYouTube {
    private val pola = Regex(
        "(?:youtube\\.com/(?:watch\\?[^\\s]*v=|shorts/|embed/|live/)|youtu\\.be/)" +
            "([A-Za-z0-9_-]{6,20})")
    fun ambilId(teks: String): String? = pola.find(teks)?.groupValues?.get(1)
}
