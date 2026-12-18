package com.pla.mastering.dsp

import java.io.File
import java.util.Base64

/** Penyimpanan preset kustom bernama, jumlah sungguhan tanpa batas:
 *  satu berkas per preset di folder khusus, nama bebas dari pengguna
 *  (dikodekan Base64 pada nama berkas supaya tidak bentrok dan aman
 *  untuk karakter apa pun). */
class PresetStore(private val folder: File) {

    init { folder.mkdirs() }

    private fun berkasUntuk(nama: String): File {
        val kode = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(nama.trim().toByteArray(Charsets.UTF_8))
        return File(folder, "$kode.txt")
    }

    private fun namaDariBerkas(berkas: File): String? = try {
        String(Base64.getUrlDecoder().decode(berkas.nameWithoutExtension),
            Charsets.UTF_8)
    } catch (_: Exception) { null }

    fun simpan(nama: String, params: MasterParams) {
        require(nama.isNotBlank()) { "Nama preset tidak boleh kosong" }
        folder.mkdirs()
        berkasUntuk(nama).writeText(params.keTeks())
    }

    fun daftar(): List<String> =
        (folder.listFiles { f -> f.extension == "txt" } ?: emptyArray())
            .mapNotNull { namaDariBerkas(it) }
            .sortedBy { it.lowercase() }

    fun muat(nama: String): MasterParams? {
        val f = berkasUntuk(nama)
        if (!f.exists()) return null
        return MasterParams.dariTeks(f.readText())
    }

    fun hapus(nama: String): Boolean = berkasUntuk(nama).delete()

    fun ada(nama: String): Boolean = berkasUntuk(nama).exists()
}
