package com.pla.mastering.dsp

import kotlin.math.abs
import kotlin.math.pow

/** Pratinjau real time: lagu berbunyi, kontrol diubah, bunyi
 *  langsung berubah saat itu juga tanpa berhenti dan tanpa render
 *  seluruh trek dulu.
 *
 *  Cara kerja: pemutar mengirim blok kecil (mis. 2048 frame).
 *  Setiap blok diproses dengan rantai DSP yang sama persis dengan
 *  ekspor ([MasterEngine.proses]) memakai potret parameter
 *  terbaru, didahului riwayat bunyi asli sekitar 1/6 detik supaya
 *  keadaan filter dan envelope kompresor sudah hangat dan tidak
 *  ada bunyi putus di sambungan blok. Yang dikeluarkan hanya
 *  bagian bloknya.
 *
 *  Normalize ke target LUFS pada pratinjau memakai gain yang
 *  dihaluskan antar-blok (loudness jendela riwayat+blok diukur,
 *  gain bergerak perlahan ke sasaran) supaya tidak memompa;
 *  ekspor tetap Normalize persis seluruh trek di MasterEngine.
 */
class PratinjauRealTime(private val sampleRate: Int) {

    private val frameRiwayat = maxOf(1024, sampleRate / 6)
    private var riwayat = FloatArray(0)
    private var gainNormalizeDb: Float? = null

    /** Tanam riwayat dari bunyi asli sebelum [frameAkhir]
     *  (dipakai saat mulai putar dan saat melompat posisi). */
    fun aturRiwayat(sampelAsli: FloatArray, frameAkhir: Long) {
        val totalFrame = sampelAsli.size / 2
        val akhir = frameAkhir.coerceIn(0, totalFrame.toLong()).toInt()
        val awal = maxOf(0, akhir - frameRiwayat)
        riwayat = sampelAsli.copyOfRange(awal * 2, akhir * 2)
        gainNormalizeDb = null
    }

    fun reset() {
        riwayat = FloatArray(0)
        gainNormalizeDb = null
    }

    /** Proses satu blok bunyi asli stereo interleaved dengan
     *  parameter terbaru [p]; mengembalikan blok hasil mastering
     *  sepanjang blok masukan. */
    fun prosesBlok(blokAsli: FloatArray, p: MasterParams): FloatArray {
        if (blokAsli.isEmpty()) return FloatArray(0)
        val gabung = FloatArray(riwayat.size + blokAsli.size)
        riwayat.copyInto(gabung)
        blokAsli.copyInto(gabung, riwayat.size)

        // Normalize ditangani terpisah dengan gain halus antar-blok.
        val potret = p.salin()
        val normalize = potret.normalizeAktif && potret.masterAktif
        potret.normalizeAktif = false
        val hasilGabung = MasterEngine.proses(gabung, sampleRate, potret)

        var hasil = hasilGabung.copyOfRange(riwayat.size, hasilGabung.size)

        if (normalize) {
            val loud = MasterEngine.ukurLoudness(hasilGabung, sampleRate)
                .integratedLufs
            if (loud > -70f) {
                var sasaranDb = (p.targetLufs.coerceIn(-60f, 0f) - loud)
                    .coerceIn(-48f, 48f)
                if (sasaranDb > 0f && p.limiterAktif) {
                    var puncak = 0f
                    for (v in hasilGabung) if (abs(v) > puncak) puncak = abs(v)
                    if (puncak > 0f) {
                        val ruangDb = p.limiterCeilingDb.coerceIn(-24f, 0f) -
                            linearKeDb(puncak)
                        if (sasaranDb > ruangDb) sasaranDb = ruangDb
                    }
                }
                val kiniDb = gainNormalizeDb
                val baruDb = if (kiniDb == null) sasaranDb
                    else kiniDb + (sasaranDb - kiniDb) * 0.08f
                gainNormalizeDb = baruDb
                // Ramp gain dari nilai blok sebelumnya ke nilai baru
                // supaya tidak ada lompatan level di sambungan blok.
                val dariDb = kiniDb ?: baruDb
                val frames = hasil.size / 2
                for (fr in 0 until frames) {
                    val t = if (frames <= 1) 1f else fr.toFloat() / (frames - 1)
                    val g = 10f.pow((dariDb + (baruDb - dariDb) * t) / 20f)
                    hasil[fr * 2] *= g
                    hasil[fr * 2 + 1] *= g
                }
            }
        } else {
            gainNormalizeDb = null
        }

        // Riwayat berikutnya: ekor bunyi asli gabungan.
        val simpan = minOf(frameRiwayat * 2, gabung.size)
        riwayat = gabung.copyOfRange(gabung.size - simpan, gabung.size)
        return hasil
    }
}
