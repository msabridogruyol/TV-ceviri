package com.msabri.tvceviri

import java.util.Locale

/**
 * Birleşik satırları sözlükten çevirir (Google'a gitmeden):
 *  • Birden çok cümle: "Get down! They're coming!" → her cümle ayrı ayrı sözlükte → birleştirilir
 *  • Baştaki ünlem/hitap: "Okay, let's go." / "Franklin, get in the car!" → "Tamam, hadi gidelim." / "Franklin, arabaya bin!"
 * Parçalardan biri bile bulunamazsa null döner (satır normal yoldan çevrilir; yarım çeviri gösterilmez).
 */
object Bilesik {
    private val TR = Locale("tr")
    private val CUMLE = Regex("(?<=[.!?…])\\s+(?=[\"“'A-Z0-9])")
    private val UNLEM = setOf(
        "hey", "okay", "ok", "alright", "all right", "well", "look", "listen", "yeah", "yes", "no", "oh", "ah", "uh", "um",
        "hmm", "come on", "damn", "man", "dude", "guys", "wait", "so", "now", "please", "sorry", "thanks", "right", "yo",
        "hey man", "oh no", "oh god", "oh my god", "whoa", "wow", "great", "good", "fine", "sure", "huh", "shit", "god"
    )

    fun bul(metin: String, tekBul: (String) -> String?): String? {
        val m = metin.trim()
        if (m.length < 4 || m.length > 200) return null
        // 1) Cümlelere böl
        val cumleler = m.split(CUMLE).map { it.trim() }.filter { it.isNotEmpty() }
        if (cumleler.size in 2..4) {
            val l = cumleler.map { c -> noktala(c, tekBul(c) ?: hitapli(c, tekBul) ?: return null) }
            return l.joinToString(" ")
        }
        // 2) Tek cümle: baştaki ünlem ya da hitap
        return hitapli(m, tekBul)?.let { noktala(m, it) }
    }

    /** Çevirinin sonundaki noktalamayı orijinalinkine eşitler ("Get down!" → "Eğil!" olsun, "Eğil" değil). */
    private fun noktala(orijinal: String, ceviri: String): String {
        val son = orijinal.trimEnd().takeLastWhile { it in ".!?…" }
        if (son.isEmpty()) return ceviri
        return ceviri.trimEnd().trimEnd('.', '!', '?', '…') + son
    }

    /** Sözlükte olmayabilecek kısa ünlemler */
    private val UNLEM_TR = mapOf(
        "so" to "Peki", "well" to "Şey", "now" to "Şimdi", "look" to "Bak", "listen" to "Dinle", "right" to "Peki", "um" to "Şey",
        "uh" to "Şey", "hmm" to "Hmm", "ah" to "Ah", "oh" to "Ah", "man" to "Dostum", "dude" to "Dostum", "guys" to "Millet",
        "hey" to "Hey", "yo" to "Hey", "god" to "Tanrım", "shit" to "Kahretsin", "huh" to "Ha", "please" to "Lütfen"
    )

    private fun hitapli(c: String, tekBul: (String) -> String?): String? {
        val virgul = c.indexOf(',')
        if (virgul <= 0 || virgul > 20 || virgul >= c.length - 3) return null
        val bas = c.substring(0, virgul).trim()
        val geri = c.substring(virgul + 1).trim()
        val basTr: String = when {
            bas.lowercase() in UNLEM -> (UNLEM_TR[bas.lowercase()] ?: tekBul(bas) ?: return null).trimEnd('.', '!', '?', '…', ',')
            // Hitap: tek ya da iki kelimelik büyük harfli ad (Franklin, / Captain Price,)
            bas.split(' ').size <= 2 && bas.split(' ').all { it.firstOrNull()?.isUpperCase() == true } -> bas
            else -> return null
        }
        val geriTr = tekBul(geri) ?: return null
        return "$basTr, " + geriTr.replaceFirstChar { if (it.isUpperCase()) it.lowercase(TR) else it.toString() }
    }
}
