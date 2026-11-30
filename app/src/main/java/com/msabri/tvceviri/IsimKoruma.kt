package com.msabri.tvceviri

/**
 * Otomatik çeviride (Google / cihaz modeli) oyun adlarını korur: adlar çeviriden önce yer tutucuyla
 * değiştirilir, çeviriden sonra geri konur. Yer tutucu bozulursa çağıran taraf maskesiz çeviriye döner.
 */
object IsimKoruma {
    class Maske(val metin: String, val adlar: List<String>)

    @Volatile private var sonProfil: OyunProfili? = null
    @Volatile private var sirali: List<String> = emptyList()

    private fun adlar(profil: OyunProfili): List<String> {
        if (sonProfil !== profil) {
            sirali = profil.isimler.filter { it.length >= 3 }.distinct().sortedByDescending { it.length }
            sonProfil = profil
        }
        return sirali
    }

    private fun yerTutucu(i: Int) = "ZQ${i}X"

    /** Satırın tamamı bir ad mı (büyük/küçük harf duyarsız, sondaki noktalama yok sayılır). */
    fun tamAd(metin: String, profil: OyunProfili): String? {
        val m = metin.trim().trimEnd('.', '!', '?', ':', '…').trim()
        return adlar(profil).firstOrNull { it.equals(m, ignoreCase = true) }?.let { m }
    }

    /** Ad içermiyorsa null döner (maske gerekmez). */
    fun maskele(metin: String, profil: OyunProfili): Maske? {
        var s = metin
        val bulunan = ArrayList<String>()
        for (ad in adlar(profil)) {
            if (!s.contains(ad, ignoreCase = true)) continue
            val tekKelime = !ad.contains(' ')
            val desen = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(ad) + "(?![\\p{L}\\p{N}])")
            s = desen.replace(s) { m ->
                // Tek kelimelik adı cümle başında ("Control the area") ad sayma: sıradan kelime olabilir
                val sonrasi = s.getOrNull(m.range.last + 1)
                val hitap = sonrasi == ',' || sonrasi == ':' || sonrasi == '!' || sonrasi == '?'
                if (tekKelime && !hitap && m.range.first == s.indexOfFirst { it.isLetter() }) m.value
                else { bulunan.add(m.value); yerTutucu(bulunan.size - 1) }
            }
        }
        return if (bulunan.isEmpty()) null else Maske(s, bulunan)
    }

    /** Çeviriyi geri açar; yer tutuculardan biri kaybolduysa null (maskesiz çeviriye dönülür). */
    fun ac(ceviri: String, maske: Maske): String? {
        var s = ceviri
        for (i in maske.adlar.indices.reversed()) {
            val desen = Regex("ZQ\\s*${i}\\s*X", RegexOption.IGNORE_CASE)
            if (!desen.containsMatchIn(s)) return null
            s = desen.replace(s, Regex.escapeReplacement(maske.adlar[i]))
        }
        return s
    }
}
