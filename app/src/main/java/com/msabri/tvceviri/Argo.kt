package com.msabri.tvceviri

/**
 * Argo düzeltici: Amerikan sokak ağzı, kısaltmalar ve düşük "g" ("goin'") makine çevirisini bozar.
 * Cümle çeviriye gitmeden önce bunlar standart İngilizceye çevrilir; anlam korunur, çeviri doğru çıkar.
 * Örnek: "You goin' call this or what?" → "You going to call this or what?"
 * Yalnızca hızlı (Google/cihaz) çeviride kullanılır; yapay zekâ argoyu zaten anlar.
 */
object Argo {
    // (desen, yerine) — kelime sınırlarıyla, büyük/küçük harf duyarsız
    private val kurallar: List<Pair<Regex, String>> = listOf(
        // Kısaltmalar
        "ain't" to "is not",
        "gonna" to "going to",
        "gotta" to "have to",
        "wanna" to "want to",
        "finna" to "going to",
        "tryna" to "trying to",
        "hafta" to "have to",
        "oughta" to "ought to",
        "kinda" to "kind of",
        "sorta" to "sort of",
        "outta" to "out of",
        "lotta" to "lot of",
        "lemme" to "let me",
        "gimme" to "give me",
        "dunno" to "do not know",
        "y'all" to "you all",
        "ya'll" to "you all",
        "'cause" to "because",
        "'cuz" to "because",
        "cuz" to "because",
        "'em" to "them",
        "ya" to "you",
        "yo'" to "your",
        "nah" to "no",
        "yeah" to "yes",
        "yep" to "yes",
        "nope" to "no",
        "c'mon" to "come on",
        "whatcha" to "what are you",
        "gotcha" to "got you",
        "betcha" to "bet you",
        "innit" to "isn't it",
        "goin' to" to "going to",
        "you goin'" to "you are going to",
        // Sokak argosu (oyunlarda sık)
        "homie" to "buddy",
        "homies" to "buddies",
        "homeboy" to "buddy",
        "dawg" to "buddy",
        "bruh" to "brother",
        "fam" to "buddy",
        "nigga" to "bro",
        "niggas" to "guys",
        "fool" to "idiot",
        "the hood" to "the neighborhood",
        "crib" to "house",
        "whip" to "car",
        "strap" to "gun",
        "five-o" to "police",
        "the feds" to "the federal agents",
        "dough" to "money",
        "bucks" to "dollars",
        "snitch" to "informer",
        "repo" to "repossess",
        "OG" to "veteran gangster"
    ).map { (en, tr) -> Regex("(?<![\\p{L}'])" + Regex.escape(en) + "(?![\\p{L}'])", RegexOption.IGNORE_CASE) to tr }

    /** Sonu düşük -ing: goin' → going, askin' → asking (yalnızca 4+ harfli kökler) */
    private val dusukIng = Regex("\\b(\\p{L}{3,})in'(?![\\p{L}])", RegexOption.IGNORE_CASE)

    fun duzelt(metin: String, profil: OyunProfili? = null): String {
        var s = dusukIng.replace(metin) { it.groupValues[1] + "ing" }
        // Oyuna özel argo önce (ör. "trippin'" genel kuraldan önce "overreacting" olsun)
        if (profil != null && profil.argo.isNotEmpty()) {
            for ((desen, yerine) in oyunKurallari(profil)) s = desen.replace(s) { m -> buyukHarfKoru(m.value, yerine) }
        }
        for ((desen, yerine) in kurallar) {
            s = desen.replace(s) { m -> buyukHarfKoru(m.value, yerine) }
        }
        return s
    }

    @Volatile private var sonProfil: OyunProfili? = null
    @Volatile private var sonKurallar: List<Pair<Regex, String>> = emptyList()

    private fun oyunKurallari(p: OyunProfili): List<Pair<Regex, String>> {
        if (sonProfil === p) return sonKurallar
        val l = p.argo.entries.sortedByDescending { it.key.length }.map { (k, v) ->
            // Kısaltmalar (LZ, HVT, OG) yalnızca BÜYÜK harfle yazıldığında eşleşsin; "op", "rv" gibi küçük kelimelerle karışmasın
            val secenek = if (k.length <= 4 && k == k.uppercase() && k.any { it.isLetter() }) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex("(?<![\\p{L}'])" + Regex.escape(k) + "(?![\\p{L}])", secenek) to v
        }
        sonKurallar = l; sonProfil = p
        return l
    }

    private fun buyukHarfKoru(orijinal: String, yeni: String): String =
        if (orijinal.firstOrNull()?.isUpperCase() == true) yeni.replaceFirstChar { it.uppercaseChar() } else yeni
}
