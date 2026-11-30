package com.msabri.tvceviri

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Bölünmüş ekranın ortasındaki ayırıcı çizgiyi bulur (It Takes Two, Split Fiction vb.).
 * Girdi: ekranın orta bölgesinden alınmış dar bir şerit (gri ton, genişlik g, yükseklik y).
 * Ayırıcı = ortaya yakın, yukarıdan aşağı neredeyse aynı renkte (düşük değişim) ince bir sütun;
 * iki yanındaki sütunlar ise oyun görüntüsü olduğu için değişken. Tamamen düz/karanlık sahnede
 * (yanlar da düz) ayırıcı sayılmaz.
 */
object BolucuAlgilama {
    fun var_(gri: IntArray, g: Int, y: Int): Boolean {
        if (g < 12 || y < 12) return false
        fun ortalama(x: Int): Double { var t = 0.0; for (j in 0 until y) t += gri[j * g + x]; return t / y }
        fun sapma(x: Int, ort: Double): Double { var t = 0.0; for (j in 0 until y) { val d = gri[j * g + x] - ort; t += d * d }; return sqrt(t / y) }
        val ortaX = g / 2
        val yaricap = g / 4                     // ayırıcı tam ortada olmayabilir (±birkaç piksel)
        for (x in (ortaX - yaricap)..(ortaX + yaricap)) {
            val o = ortalama(x)
            if (sapma(x, o) > 8.0) continue     // sütun düz değil
            // Yanlardaki (±%40 g) sütunlar oyun görüntüsü: değişken ya da çizgiden belirgin farklı olmalı
            val sol = (x - g * 2 / 5).coerceAtLeast(0)
            val sag = (x + g * 2 / 5).coerceAtMost(g - 1)
            val oSol = ortalama(sol); val oSag = ortalama(sag)
            val sSol = sapma(sol, oSol); val sSag = sapma(sag, oSag)
            val yanlarDegisken = sSol > 18.0 && sSag > 18.0
            val yanlarFarkli = abs(oSol - o) > 30.0 && abs(oSag - o) > 30.0
            if (yanlarDegisken || (yanlarFarkli && sSol > 8.0 && sSag > 8.0)) return true
        }
        return false
    }
}
