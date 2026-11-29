package com.msabri.tvceviri

import android.content.Context
import android.util.Base64

/**
 * PS5 eşleştirme bilgileri ve kaynak seçimi. Eşleştirme bir kez yapılır, sonra hep kullanılır.
 * Anahtarlar Base64 olarak saklanır.
 */
class Ps5Kayit(context: Context) {
    private val p = context.getSharedPreferences("ps5", Context.MODE_PRIVATE)

    /** 0 = TV ekranı (ekran kaydı), 1 = PS5 (Remote Play) */
    var kaynak: Int
        get() = p.getInt("kaynak", 0)
        set(v) = p.edit().putInt("kaynak", v.mod(2)).apply()

    /** PSN hesap kimliği (8 bayt, Base64) */
    var hesapId: String
        get() = p.getString("hesapId", "") ?: ""
        set(v) = p.edit().putString("hesapId", v.trim()).apply()

    var adres: String
        get() = p.getString("adres", "") ?: ""
        set(v) = p.edit().putString("adres", v.trim()).apply()

    var ad: String
        get() = p.getString("ad", "") ?: ""
        set(v) = p.edit().putString("ad", v).apply()

    var ps5Mi: Boolean
        get() = p.getBoolean("ps5Mi", true)
        set(v) = p.edit().putBoolean("ps5Mi", v).apply()

    /** PSN hesabında Remote Play giriş kodu (4 hane) varsa */
    var girisKodu: String
        get() = p.getString("girisKodu", "") ?: ""
        set(v) = p.edit().putString("girisKodu", v.trim()).apply()

    var registKey: ByteArray?
        get() = p.getString("registKey", null)?.let { cozB64(it) }
        set(v) = p.edit().putString("registKey", v?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    var rpKey: ByteArray?
        get() = p.getString("rpKey", null)?.let { cozB64(it) }
        set(v) = p.edit().putString("rpKey", v?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).apply()

    val eslesmisMi: Boolean
        get() = adres.isNotEmpty() && registKey != null && rpKey != null

    fun eslesmeyiSil() {
        p.edit().remove("registKey").remove("rpKey").remove("ad").apply()
    }

    /** Son bağlantı günlüğü: sorun olursa ekranda gösterilir (fotoğrafı çekilip gönderilir). */
    fun gunlukEkle(satir: String) {
        val eski = p.getString("gunluk", "") ?: ""
        val yeni = (eski.lines().takeLast(14) + satir.take(160)).joinToString("\n").trim()
        p.edit().putString("gunluk", yeni).apply()
    }

    fun gunluk(): String = p.getString("gunluk", "") ?: ""
    fun gunlukTemizle() = p.edit().remove("gunluk").apply()

    companion object {
        fun cozB64(s: String): ByteArray? = try {
            Base64.decode(s.trim(), Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            null
        }

        /** Hesap kimliği geçerli mi: Base64 ve tam 8 bayt olmalı. */
        fun hesapIdGecerli(s: String): Boolean = cozB64(s)?.size == 8
    }
}
