package com.msabri.tvceviri

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

/** Konuşmacı adını ("May: …") renklendirir: her karakter hep aynı renkte, kimin konuştuğu bir bakışta belli. */
object Renklendir {
    private val AD = Regex("^([A-ZÇĞİÖŞÜ][\\p{L}.'’-]*(?: [A-ZÇĞİÖŞÜ][\\p{L}.'’-]*){0,2}):\\s")
    private val BILINEN = mapOf(
        "may" to Color.rgb(244, 114, 182), "cody" to Color.rgb(96, 165, 250), "rose" to Color.rgb(251, 191, 36),
        "mio" to Color.rgb(167, 139, 250), "zoe" to Color.rgb(251, 146, 60),
        "franklin" to Color.rgb(74, 222, 128), "michael" to Color.rgb(96, 165, 250), "trevor" to Color.rgb(251, 146, 60),
        "lamar" to Color.rgb(250, 204, 21), "price" to Color.rgb(74, 222, 128), "soap" to Color.rgb(96, 165, 250),
        "ghost" to Color.rgb(203, 213, 225), "gaz" to Color.rgb(251, 191, 36)
    )
    private val PALET = intArrayOf(
        Color.rgb(96, 165, 250), Color.rgb(244, 114, 182), Color.rgb(74, 222, 128), Color.rgb(251, 191, 36),
        Color.rgb(167, 139, 250), Color.rgb(45, 212, 191), Color.rgb(251, 146, 60), Color.rgb(248, 113, 113)
    )

    fun renk(ad: String): Int = BILINEN[ad.lowercase()] ?: PALET[(ad.lowercase().hashCode() and 0x7fffffff) % PALET.size]

    fun uygula(metin: String, acik: Boolean): CharSequence {
        if (!acik || !metin.contains(':')) return metin
        val sb = SpannableStringBuilder(metin)
        var bas = 0
        for (satir in metin.split('\n')) {
            val m = AD.find(satir.removePrefix("◀ ").removePrefix("▶ "))
            if (m != null) {
                val kayma = if (satir.startsWith("◀ ") || satir.startsWith("▶ ")) 2 else 0
                val s = bas + kayma; val e = s + m.groupValues[1].length + 1
                sb.setSpan(ForegroundColorSpan(renk(m.groupValues[1])), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            bas += satir.length + 1
        }
        return sb
    }
}
