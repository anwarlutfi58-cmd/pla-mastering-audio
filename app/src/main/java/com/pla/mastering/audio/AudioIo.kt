package com.pla.mastering.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.pla.mastering.dsp.PembacaWavAiff
import com.pla.mastering.dsp.PenampungSampel
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TrekAudio(val sampel: FloatArray, val sampleRate: Int, val nama: String)

/** Baca berkas audio unggahan menjadi stereo float di memori.
 *
 *  Jalur paling kokoh, sebab unggah di HP Bos masih gagal pada
 *  v1.0.11 yang mendekode langsung dari URI pemilih berkas:
 *  1. Berkas pilihan DISALIN dulu ke penyimpanan aplikasi
 *     (URI dari Unduhan/kartu SD/aplikasi lain sering tidak
 *     bisa dicari posisinya oleh dekoder, izinnya pun bisa
 *     dicabut di tengah jalan).
 *  2. WAV/AIFF dibaca pembaca sendiri (PembacaWavAiff):
 *     dekoder Android tidak mendukung AIFF dan sering menolak
 *     WAV 24-bit/float.
 *  3. Format lain (MP3, FLAC, OGG, AAC, M4A) didekode
 *     MediaExtractor+MediaCodec dari berkas salinan, dengan
 *     batas ukuran masukan besar, kanal/sample-rate keluaran
 *     dibaca dari format keluaran codec, dan pengawas macet.
 *  Kegagalan selalu melempar pesan berbahasa Indonesia yang
 *  menyebut sebabnya, tidak diam dan tidak menghentikan
 *  aplikasi. */
object PembacaAudio {

    private const val MAKS_SALIN_BYTE = 200L * 1024 * 1024

    fun baca(context: Context, uri: Uri, nama: String): TrekAudio {
        val salinan = salinKeAplikasi(context, uri, nama)
        try {
            return bacaBerkas(salinan, nama)
        } finally {
            try { salinan.delete() } catch (_: Exception) {}
        }
    }

    private fun salinKeAplikasi(context: Context, uri: Uri, nama: String): File {
        val akhiran = nama.substringAfterLast('.', "")
            .filter { it.isLetterOrDigit() }.take(8)
            .ifBlank { "audio" }
        val tujuan = File(context.cacheDir,
            "unggah-${System.currentTimeMillis()}.$akhiran")
        try {
            val masuk = context.contentResolver.openInputStream(uri)
                ?: throw IOException("penyedia berkas tidak memberi aliran data")
            masuk.use { input ->
                tujuan.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAKS_SALIN_BYTE) {
                            throw IllegalArgumentException(
                                "Berkas terlalu besar, maksimal 200 MB")
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
        } catch (e: SecurityException) {
            try { tujuan.delete() } catch (_: Exception) {}
            throw IllegalArgumentException(
                "Izin membaca berkas ditolak HP. Pilih ulang berkasnya " +
                "lewat tombol Upload.", e)
        } catch (e: IllegalArgumentException) {
            try { tujuan.delete() } catch (_: Exception) {}
            throw e
        } catch (e: IOException) {
            try { tujuan.delete() } catch (_: Exception) {}
            throw IllegalArgumentException(
                "Berkas tidak bisa dibaca dari tempatnya " +
                "(${e.message ?: "aliran data terputus"}). " +
                "Salin dulu berkasnya ke memori HP, lalu Upload lagi.", e)
        }
        if (tujuan.length() == 0L) {
            try { tujuan.delete() } catch (_: Exception) {}
            throw IllegalArgumentException(
                "Berkas yang dipilih kosong (0 byte). Pilih berkas lagu lain.")
        }
        return tujuan
    }

    /** Baca berkas audio di penyimpanan (salinan unggahan,
     *  hasil unduhan Suno). */
    fun bacaBerkas(berkas: java.io.File, nama: String): TrekAudio {
        // WAV/AIFF: pembaca sendiri, tidak bergantung dekoder HP.
        PembacaWavAiff.cobaBaca(berkas)?.let {
            return TrekAudio(it.sampel, it.sampleRate, nama)
        }
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(berkas.absolutePath)
            } catch (_: Exception) {
                // Sebagian HP menolak jalur berkas; coba lewat
                // deskriptor berkas yang terbuka.
                FileInputStream(berkas).use { aliran ->
                    extractor.setDataSource(aliran.fd)
                }
            }
        } catch (e: Exception) {
            try { extractor.release() } catch (_: Exception) {}
            throw IllegalArgumentException(
                "Format berkas tidak dikenali sebagai audio " +
                "(MP3, WAV, FLAC, OGG, AAC, M4A, AIFF). " +
                "Pastikan berkasnya lagu, bukan berkas lain.", e)
        }
        return dekode(extractor, nama)
    }

    private fun dekode(extractor: MediaExtractor, nama: String): TrekAudio {
        var codec: MediaCodec? = null
        var mime = ""
        try {
            var trek = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trek = i; format = f; break
                }
            }
            require(trek >= 0 && format != null) {
                "Berkas tidak berisi trek audio yang dikenali"
            }
            extractor.selectTrack(trek)
            var sr = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            require(sr in 4000..384000) { "Sample rate berkas tidak wajar" }
            var kanal = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            mime = format.getString(MediaFormat.KEY_MIME)!!
            // Frame terkompresi besar (mis. FLAC 96 kHz) tidak
            // boleh meledakkan buffer masukan dekoder.
            try {
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
            } catch (_: Exception) {}
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            // Penampung FloatArray, BUKAN ArrayList<Float>: cara lama
            // membuat satu objek per sampel dan menghabiskan memori
            // HP pada lagu biasa (unggah gagal, Play terhenti).
            val keluar = PenampungSampel(sr * 2 * 30)
            val info = MediaCodec.BufferInfo()
            var selesaiMasuk = false
            var selesaiKeluar = false
            var terakhirMaju = System.currentTimeMillis()
            while (!selesaiKeluar) {
                var maju = false
                if (!selesaiMasuk) {
                    val idx = c.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        maju = true
                        val buf = c.getInputBuffer(idx)
                        if (buf == null) {
                            selesaiMasuk = true
                        } else {
                            val ukuranSampel = extractor.sampleSize
                            if (ukuranSampel > buf.capacity()) {
                                // Frame lebih besar dari buffer:
                                // lewati frame ini, jangan crash.
                                extractor.advance()
                                c.queueInputBuffer(idx, 0, 0, 0, 0)
                            } else {
                                val ukuran = extractor.readSampleData(buf, 0)
                                if (ukuran < 0) {
                                    c.queueInputBuffer(idx, 0, 0, 0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    selesaiMasuk = true
                                } else {
                                    c.queueInputBuffer(idx, 0, ukuran,
                                        extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }
                }
                val idxOut = c.dequeueOutputBuffer(info, 10_000)
                if (idxOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // Kanal/sample-rate keluaran bisa beda dari
                    // masukan (mono, downmix); ikuti keluaran.
                    maju = true
                    try {
                        val f = c.outputFormat
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            kanal = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val srBaru = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (srBaru in 4000..384000) sr = srBaru
                        }
                    } catch (_: Exception) {}
                } else if (idxOut >= 0) {
                    maju = true
                    val buf = c.getOutputBuffer(idxOut)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        buf.order(ByteOrder.LITTLE_ENDIAN)
                        // Format keluaran codec bisa PCM 16-bit atau
                        // float tergantung perangkat/format berkas.
                        val outFormat = try { c.outputFormat }
                            catch (_: Exception) { null }
                        val encoding = if (outFormat != null &&
                            outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        else AudioFormat.ENCODING_PCM_16BIT
                        val kanalKeluar = if (outFormat != null &&
                            outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        else kanal
                        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            val fb = buf.asFloatBuffer()
                            val arr = FloatArray(fb.remaining())
                            fb.get(arr)
                            keluar.tambahPcmFloat(arr, arr.size, kanalKeluar)
                        } else {
                            val sb = buf.asShortBuffer()
                            val arr = ShortArray(sb.remaining())
                            sb.get(arr)
                            keluar.tambahPcm16(arr, arr.size, kanalKeluar)
                        }
                    }
                    c.releaseOutputBuffer(idxOut, false)
                    if (info.flags and
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)
                        selesaiKeluar = true
                }
                if (maju) {
                    terakhirMaju = System.currentTimeMillis()
                } else if (System.currentTimeMillis() - terakhirMaju > 20_000) {
                    throw IllegalArgumentException(
                        "Dekoder HP macet membaca berkas format $mime. " +
                        "Coba berkas lain atau ubah formatnya ke MP3/WAV.")
                }
            }
            val arr = keluar.hasil()
            require(arr.size >= 2) {
                "Berkas audio kosong atau rusak: tidak ada sampel terbaca"
            }
            return TrekAudio(arr, sr, nama)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Dekoder HP gagal membaca berkas" +
                (if (mime.isNotBlank()) " format $mime" else "") +
                ": ${e.message ?: e.javaClass.simpleName}. " +
                "Coba berkas lain atau ubah formatnya ke MP3/WAV.", e)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }
}

/** Tulis WAV stereo 16-bit, 24-bit, atau 32-bit float. */
object PenulisWav {
    fun tulis(out: OutputStream, sampel: FloatArray, sr: Int, bitDepth: Int) {
        val kanal = 2
        val bytePerSampel = when (bitDepth) { 16 -> 2; 24 -> 3; else -> 4 }
        val formatAudio = if (bitDepth == 32) 3 else 1  // 3 = float
        val dataUkuran = sampel.size * bytePerSampel
        val kepala = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        kepala.put("RIFF".toByteArray()); kepala.putInt(36 + dataUkuran)
        kepala.put("WAVE".toByteArray()); kepala.put("fmt ".toByteArray())
        kepala.putInt(16); kepala.putShort(formatAudio.toShort())
        kepala.putShort(kanal.toShort()); kepala.putInt(sr)
        kepala.putInt(sr * kanal * bytePerSampel)
        kepala.putShort((kanal * bytePerSampel).toShort())
        kepala.putShort(bitDepth.toShort())
        kepala.put("data".toByteArray()); kepala.putInt(dataUkuran)
        out.write(kepala.array())
        val potong = ByteArrayOutputStream()
        for (v0 in sampel) {
            val v = v0.coerceIn(-1f, 1f)
            when (bitDepth) {
                16 -> {
                    val s = (v * 32767f).toInt()
                    potong.write(s and 0xFF); potong.write((s shr 8) and 0xFF)
                }
                24 -> {
                    val s = (v * 8388607f).toInt()
                    potong.write(s and 0xFF); potong.write((s shr 8) and 0xFF)
                    potong.write((s shr 16) and 0xFF)
                }
                else -> {
                    val bit = java.lang.Float.floatToIntBits(v)
                    potong.write(bit and 0xFF); potong.write((bit shr 8) and 0xFF)
                    potong.write((bit shr 16) and 0xFF); potong.write((bit shr 24) and 0xFF)
                }
            }
            if (potong.size() > 65536) { out.write(potong.toByteArray()); potong.reset() }
        }
        out.write(potong.toByteArray())
        out.flush()
    }
}
