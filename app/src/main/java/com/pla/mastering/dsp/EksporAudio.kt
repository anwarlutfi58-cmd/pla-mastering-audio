package com.pla.mastering.dsp

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pilihan Export persis dialog "Export Audio" masteraudio.pro
 *  yang dicatat dari layar dalam (berkas uji nada, dialog dibuka
 *  lalu ditutup tanpa mengekspor). Di sini semua pilihan berfungsi
 *  penuh tanpa login dan tanpa kunci PRO. */
data class PilihanEkspor(
    val format: String,          // WAV | MP3 | FLAC
    val bitDepth: Int,           // WAV 16 | FLAC 24 (MP3 tidak memakai bit depth)
    val sampleRate: Int,         // 44100 | 48000 | 96000
    val normalize: Boolean,
    val fastExport: Boolean,
    val platform: String? = null, // nama platform di PresetMastering.PLATFORM
    val bitrateKbps: Int = 320    // MP3: pilihan 320 atau 128 kbps
)

/** Satu pilihan kualitas ekspor kustom, sesuaikan formatnya:
 *  MP3 dipilih kbps-nya, WAV/FLAC dipilih bit depth/sample rate. */
data class KualitasEkspor(
    val label: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val bitrateKbps: Int = 320
)

data class PlatformEkspor(
    val nama: String,
    val keterangan: String,
    val format: String,
    val bitDepth: Int,
    val sampleRate: Int,
    val namaPlatform: String
)

object EksporAudio {

    /** EXPORT UNTUK PLATFORM: urutan dan keterangan persis aslinya,
     *  tombol 3 kolom. Satu klik = format + normalisasi loudness
     *  standar platform itu. */
    val PLATFORM = listOf(
        PlatformEkspor("Spotify", "MP3 320kbps/44.1kHz", "MP3", 16, 44100, "Spotify"),
        PlatformEkspor("Apple Music", "MP3 320/44.1", "MP3", 16, 44100, "Apple Music"),
        PlatformEkspor("iTunes", "MP3 320/44.1", "MP3", 16, 44100, "iTunes"),
        PlatformEkspor("YouTube", "MP3 320/44.1", "MP3", 16, 44100, "YouTube"),
        PlatformEkspor("Tidal", "FLAC Lossless/48kHz", "FLAC", 24, 48000, "Tidal"),
        PlatformEkspor("SoundCloud", "MP3 320/44.1", "MP3", 16, 44100, "SoundCloud"),
        PlatformEkspor("CD", "WAV 16-bit/48kHz", "WAV", 16, 48000, "CD Medium"),
        PlatformEkspor("Club / Loud", "WAV 24-bit/48kHz", "WAV", 24, 48000, "Club/Loud")
    )

    /** EXPORT KUSTOM: format WAV|MP3|FLAC, bawaan WAV terpilih. */
    val FORMAT_KUSTOM = listOf("WAV", "MP3", "FLAC")
    const val FORMAT_BAWAAN = "WAV"

    /** Kualitas kustom MENYESUAIKAN format (perintah Bos):
     *  MP3 otomatis sample rate 44,1 kHz, tinggal pilih
     *  320 kbps atau 128 kbps. WAV selalu 16-bit, sample rate
     *  44.100 sampai 96.000 Hz. FLAC 24-bit 48/96 kHz. */
    fun kualitasUntuk(format: String): List<KualitasEkspor> = when (format) {
        "MP3" -> listOf(
            KualitasEkspor("MP3 320 kbps", 16, 44100, 320),
            KualitasEkspor("MP3 128 kbps", 16, 44100, 128)
        )
        "FLAC" -> listOf(
            KualitasEkspor("FLAC 24-bit/48kHz", 24, 48000),
            KualitasEkspor("FLAC 24-bit/96kHz", 24, 96000)
        )
        else -> listOf(
            KualitasEkspor("WAV 16-bit/44,1kHz", 16, 44100),
            KualitasEkspor("WAV 16-bit/48kHz", 16, 48000),
            KualitasEkspor("WAV 16-bit/96kHz", 16, 96000)
        )
    }

    fun labelKualitas(bitDepth: Int, sampleRate: Int): String =
        if (sampleRate == 44100) "$bitDepth-bit/44,1kHz"
        else "$bitDepth-bit/${sampleRate / 1000}kHz"

    /** Keterangan hasil ekspor untuk diumumkan ke pengguna. */
    fun keterangan(pilihan: PilihanEkspor): String = when (pilihan.format) {
        "MP3" -> "MP3 ${pilihan.bitrateKbps} kbps/44,1kHz"
        else -> "${pilihan.format} " +
            labelKualitas(pilihan.bitDepth, sampleRateTulis(pilihan))
    }

    fun pilihanPlatform(indeks: Int): PilihanEkspor {
        val p = PLATFORM[indeks]
        return PilihanEkspor(p.format, p.bitDepth, p.sampleRate,
            normalize = true, fastExport = false, platform = p.namaPlatform)
    }

    fun pilihanKustom(format: String, indeksKualitas: Int,
                      normalize: Boolean, fastExport: Boolean): PilihanEkspor {
        val k = kualitasUntuk(format)[indeksKualitas]
        return PilihanEkspor(format, k.bitDepth, k.sampleRate,
            normalize, fastExport, bitrateKbps = k.bitrateKbps)
    }

    /** Terapkan pilihan ke salinan params sebelum MasterEngine.proses.
     *  Platform: target LUFS + ceiling platform itu dan Normalize
     *  menyala. Kustom: Normalize mengikuti centang pengguna (bawaan
     *  kosong). Fast Export (Low-spec): kualitas Draft tanpa
     *  oversample dan simulator AD/DA dilewati supaya HP
     *  spesifikasi rendah tetap ringan. */
    fun terapkanKeParams(p: MasterParams, pilihan: PilihanEkspor) {
        if (pilihan.platform != null) {
            PresetMastering.terapkanPlatform(p, pilihan.platform)
            p.normalizeAktif = true
        } else {
            p.normalizeAktif = pilihan.normalize
        }
        if (pilihan.fastExport) {
            p.qualityMode = 0
            p.addaAktif = false
        }
    }

    /** Sample rate yang benar-benar ditulis: WAV/FLAC mendukung
     *  44,1/48/96/192 kHz persis pilihan; MP3 MPEG-1 Layer III
     *  batas formatnya 48 kHz, jadi pilihan di atas itu ditulis
     *  48 kHz (platform MP3 selalu 44,1 kHz persis). */
    fun sampleRateTulis(pilihan: PilihanEkspor): Int =
        if (pilihan.format == "MP3") min(pilihan.sampleRate, 48000)
        else pilihan.sampleRate

    /** Resample stereo interpolasi kubik Catmull-Rom ke sample rate
     *  tujuan ekspor. */
    fun resample(sampel: FloatArray, dariSr: Int, keSr: Int): FloatArray {
        // Rate sama: pakai larik yang sama, jangan menyalin
        // lagu penuh lagi (memori HP untuk ekspor lagu besar).
        if (dariSr == keSr || sampel.isEmpty()) return sampel
        val frames = sampel.size / 2
        val framesKeluar = max(1, (frames.toDouble() * keSr / dariSr).roundToInt())
        val out = FloatArray(framesKeluar * 2)
        fun nilai(frame: Int, ch: Int): Float =
            sampel[frame.coerceIn(0, frames - 1) * 2 + ch]
        for (i in 0 until framesKeluar) {
            val pos = i.toDouble() * dariSr / keSr
            val dasar = pos.toInt()
            val t = (pos - dasar).toFloat()
            for (ch in 0..1) {
                val p0 = nilai(dasar - 1, ch); val p1 = nilai(dasar, ch)
                val p2 = nilai(dasar + 1, ch); val p3 = nilai(dasar + 2, ch)
                out[i * 2 + ch] = 0.5f * ((2f * p1) + (-p0 + p2) * t +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t * t * t)
            }
        }
        return out
    }
}
