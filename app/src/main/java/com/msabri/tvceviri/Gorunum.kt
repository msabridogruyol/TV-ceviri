package com.msabri.tvceviri

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/** Altyazı görünümü: hem TV'deki şerit hem ayarlar ekranındaki canlı önizleme bunu kullanır. */
object Gorunum {
    val RENKLER = listOf(
        "Beyaz" to Color.WHITE,
        "Sarı" to Color.rgb(255, 235, 59),
        "Açık sarı" to Color.rgb(255, 245, 157),
        "Açık mavi" to Color.rgb(128, 222, 234),
        "Açık yeşil" to Color.rgb(165, 214, 167),
        "Turuncu" to Color.rgb(255, 204, 128),
        "Pembe" to Color.rgb(248, 187, 208)
    )

    val ARKA_RENKLER = listOf(
        "Siyah" to Color.rgb(0, 0, 0),
        "Koyu gri" to Color.rgb(40, 40, 40),
        "Lacivert" to Color.rgb(13, 27, 62),
        "Koyu yeşil" to Color.rgb(18, 45, 30)
    )

    fun renkAdi(ayar: Ayarlar) = RENKLER[ayar.yaziRengi.coerceIn(0, RENKLER.size - 1)].first
    fun arkaAdi(ayar: Ayarlar) = ARKA_RENKLER[ayar.arkaRengi.coerceIn(0, ARKA_RENKLER.size - 1)].first

    /** Türkçe çeviri yazısına tüm görsel ayarları uygular. */
    fun uygula(tv: TextView, ayar: Ayarlar, ekranGenislik: Int) {
        val renk = RENKLER[ayar.yaziRengi.coerceIn(0, RENKLER.size - 1)].second
        val arka = ARKA_RENKLER[ayar.arkaRengi.coerceIn(0, ARKA_RENKLER.size - 1)].second
        val alfa = (ayar.arkaOpaklik * 255 / 100).coerceIn(0, 255)

        tv.setTextColor(renk)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, ayar.yaziBoyutu.toFloat())
        tv.typeface = if (ayar.kalinYazi) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        tv.background = GradientDrawable().apply {
            cornerRadius = 12f
            setColor(Color.argb(alfa, Color.red(arka), Color.green(arka), Color.blue(arka)))
        }
        // Arka plan saydamlaştıkça gölgeyi güçlendir ki yazı her zeminde okunsun
        if (ayar.golge) {
            val yaricap = if (ayar.arkaOpaklik < 40) 8f else 4f
            tv.setShadowLayer(yaricap, 0f, 2f, Color.BLACK)
        } else {
            tv.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        tv.maxLines = ayar.maksSatir
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.gravity = Gravity.CENTER
        tv.setPadding(28, 10, 28, 12)
        if (ekranGenislik > 0) tv.maxWidth = ekranGenislik * ayar.seritGenislik / 100
    }
}
