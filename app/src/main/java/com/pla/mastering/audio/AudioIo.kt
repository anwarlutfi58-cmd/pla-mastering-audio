package com.pla.mastering.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TrekAudio(val sampel: FloatArray, val sampleRate: Int, val nama: String)

/** Baca berkas audio apa pun yang didukung Android (MP3, WAV, FLAC,
 *  OGG, AAC, M4A, AIFF) menjadi stereo float di memori. */
object PembacaAudio {
    fun baca(context: Context, uri: Uri, nama: String): TrekAudio {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        return dekode(extractor, nama)
    }

    /** Baca berkas audio di penyimpanan (mis. hasil unduhan Suno). */
    fun bacaBerkas(berkas: java.io.File, nama: String): TrekAudio {
        val extractor = MediaExtractor()
        extractor.setDataSource(berkas.absolutePath)
        return dekode(extractor, nama)
    }

    private fun dekode(extractor: MediaExtractor, nama: String): TrekAudio {
        var trek = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                trek = i; format = f; break
            }
        }
        require(trek >= 0 && format != null) { "Berkas bukan audio yang dikenali" }
        extractor.selectTrack(trek)
        val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val kanal = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()
        val keluar = ArrayList<Float>(sr * 2 * 60)
        val info = MediaCodec.BufferInfo()
        var selesaiMasuk = false
        var selesaiKeluar = false
        var batasPutaran = 0
        while (!selesaiKeluar && batasPutaran++ < 2_000_000) {
            if (!selesaiMasuk) {
                val idx = codec.dequeueInputBuffer(10_000)
                if (idx >= 0) {
                    val buf = codec.getInputBuffer(idx)!!
                    val ukuran = extractor.readSampleData(buf, 0)
                    if (ukuran < 0) {
                        codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        selesaiMasuk = true
                    } else {
                        codec.queueInputBuffer(idx, 0, ukuran, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val idxOut = codec.dequeueOutputBuffer(info, 10_000)
            if (idxOut >= 0) {
                val buf = codec.getOutputBuffer(idxOut)!!
                buf.position(info.offset); buf.limit(info.offset + info.size)
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val pcm = buf.asShortBuffer()
                val jumlah = pcm.remaining()
                if (kanal == 1) {
                    for (i in 0 until jumlah) {
                        val v = pcm.get(i) / 32768f
                        keluar.add(v); keluar.add(v)
                    }
                } else {
                    var i = 0
                    while (i + 1 < jumlah) {
                        keluar.add(pcm.get(i) / 32768f)
                        keluar.add(pcm.get(i + 1) / 32768f)
                        i += kanal
                    }
                }
                codec.releaseOutputBuffer(idxOut, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) selesaiKeluar = true
            }
        }
        codec.stop(); codec.release(); extractor.release()
        val arr = FloatArray(keluar.size)
        for (i in keluar.indices) arr[i] = keluar[i]
        return TrekAudio(arr, sr, nama)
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
