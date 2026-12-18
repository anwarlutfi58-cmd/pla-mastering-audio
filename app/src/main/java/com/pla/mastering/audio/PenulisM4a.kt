package com.pla.mastering.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Tulis M4A (AAC dalam wadah MP4) memakai encoder AAC bawaan
 *  Android. Ditulis langsung ke deskriptor berkas tujuan pilihan
 *  pengguna (SAF) atau berkas biasa. */
object PenulisM4a {
    private val RATE_DIDUKUNG = intArrayOf(
        8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000)

    fun tulis(deskriptor: ParcelFileDescriptor, sampelMasuk: FloatArray,
              srMasuk: Int, kbps: Int = 256) {
        val sr = if (srMasuk in RATE_DIDUKUNG) srMasuk else 44100
        val sampel = resampleStereo(sampelMasuk, srMasuk, sr)
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, sr, 2).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000)
            setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(deskriptor.fileDescriptor,
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trekMuxer = -1
        var muxerJalan = false
        try {
            val info = MediaCodec.BufferInfo()
            val totalFrame = sampel.size / 2
            var posisiFrame = 0
            var masukSelesai = false
            var keluarSelesai = false
            var putaran = 0
            while (!keluarSelesai && putaran++ < 4_000_000) {
                if (!masukSelesai) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        buf.clear()
                        buf.order(ByteOrder.LITTLE_ENDIAN)
                        val muatFrame = buf.remaining() / 4
                        val jumlah = minOf(muatFrame, totalFrame - posisiFrame)
                        if (jumlah <= 0) {
                            codec.queueInputBuffer(idx, 0, 0,
                                posisiFrame * 1_000_000L / sr,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            masukSelesai = true
                        } else {
                            for (i in 0 until jumlah) {
                                for (ch in 0..1) {
                                    val v = (sampel[(posisiFrame + i) * 2 + ch]
                                        .coerceIn(-1f, 1f) * 32767f).toInt()
                                    buf.putShort(v.toShort())
                                }
                            }
                            codec.queueInputBuffer(idx, 0, jumlah * 4,
                                posisiFrame * 1_000_000L / sr, 0)
                            posisiFrame += jumlah
                        }
                    }
                }
                val idxOut = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    idxOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trekMuxer = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerJalan = true
                    }
                    idxOut >= 0 -> {
                        val buf = codec.getOutputBuffer(idxOut)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            info.size = 0
                        }
                        if (info.size > 0 && muxerJalan) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(trekMuxer, buf, info)
                        }
                        codec.releaseOutputBuffer(idxOut, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            keluarSelesai = true
                        }
                    }
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release()
            if (muxerJalan) try { muxer.stop() } catch (_: Exception) {}
            muxer.release()
        }
    }
}
