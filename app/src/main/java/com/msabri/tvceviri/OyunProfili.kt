package com.msabri.tvceviri

/**
 * Oyuna özel çeviri profili:
 *  • isimler: asla çevrilmeyecek karakter/mekân/marka adları
 *  • sozluk: oyunda sık geçen kalıpların hazır Türkçesi (tam eşleşmede doğrudan kullanılır)
 *  • baglam: yapay zekâ çevirisine verilen oyun bilgisi (üslup, dünya, karakterler)
 *  • bolge: altyazının o oyunda ekranın neresinde çıktığı (yüzde)
 * Not: Oyunun kendi metinleri kopyalanmaz; sözlük ve bilgiler bu uygulama için yazılmıştır.
 */
data class OyunProfili(
    val id: String,
    val ad: String,
    val isimler: List<String>,
    val sozluk: Map<String, String>,
    val baglam: String,
    val bolgeUst: Int,
    val bolgeAlt: Int
) {
    fun sozlukteBul(metin: String): String? =
        sozluk[metin.trim().trimEnd('.', '!', ':', '…').trim().lowercase()]

    companion object {
        val GENEL = OyunProfili(
            "genel", "Genel (tüm oyunlar)", emptyList(), emptyMap(),
            "Bir video oyunu.", 74, 96
        )

        val GTA5 = OyunProfili(
            id = "gta5",
            ad = "GTA 5",
            isimler = listOf(
                // Karakterler
                "Franklin", "Michael", "Trevor", "Lamar", "Franklin Clinton", "Michael De Santa", "Trevor Philips",
                "Lamar Davis", "Jimmy", "Tracey", "Amanda", "De Santa", "Lester", "Lester Crest", "Simeon",
                "Simeon Yetarian", "Chop", "Wade", "Ron", "Floyd", "Dave Norton", "Steve Haines", "Devin Weston",
                "Martin Madrazo", "Patricia", "Madrazo", "Wei Cheng", "Tao Cheng", "Stretch", "Tanisha", "Denise",
                "Tonya", "Solomon", "Solomon Richards", "Molly", "Brad", "Andreas", "Fabien", "Friedlander",
                "Maude", "Barry", "Nigel", "Mary-Ann", "Beverly", "Josh", "Hao", "Ortega", "Cletus", "Omega",
                "Dom", "Elwood", "Mrs. Philips", "Packie", "Gustavo", "Karim", "Norm", "Daryl", "Rickie",
                // Yerler
                "Los Santos", "Blaine County", "San Andreas", "Sandy Shores", "Paleto Bay", "Grapeseed",
                "Alamo Sea", "Mount Chiliad", "Raton Canyon", "Fort Zancudo", "Zancudo", "Chumash", "Harmony",
                "Great Chaparral", "Tongva Hills", "Vinewood", "Vinewood Hills", "Rockford Hills", "Richman",
                "Grove Street", "Davis", "Strawberry", "Rancho", "Chamberlain Hills", "Banning", "Vespucci",
                "Vespucci Beach", "Del Perro", "Pillbox Hill", "Mission Row", "Textile City", "Legion Square",
                "Little Seoul", "Mirror Park", "La Mesa", "El Burro Heights", "Murrieta Heights", "Cypress Flats",
                "Elysian Island", "LSIA", "North Yankton", "Ludendorff", "Cayo Perico", "Pacific Standard",
                // Kurumlar, çeteler, markalar
                "Ammu-Nation", "Los Santos Customs", "LSPD", "LSSD", "FIB", "IAA", "NOOSE", "Merryweather",
                "Ballas", "Families", "Vagos", "Aztecas", "Marabunta Grande", "Lost MC", "The Lost", "Triads",
                "O'Neil", "Epsilon", "Lifeinvader", "Cluckin' Bell", "Burger Shot", "Pisswasser", "Benny's",
                "Vanilla Unicorn", "Maze Bank", "Union Depository", "Bawsaq", "Premium Deluxe Motorsport"
            ),
            sozluk = mapOf(
                "wasted" to "Öldün",
                "busted" to "Yakalandın",
                "mission passed" to "Görev Tamamlandı",
                "mission failed" to "Görev Başarısız",
                "respect" to "Saygı",
                "skip" to "Atla",
                "retry" to "Tekrar Dene",
                "you lost the cops" to "Polisleri ektin",
                "lose the cops" to "Polisleri ek",
                "lose your wanted level" to "Aranma seviyeni düşür",
                "get in the car" to "Arabaya bin",
                "get back in the vehicle" to "Araca geri bin",
                "go to the marker" to "İşarete git",
                "follow the target" to "Hedefi takip et",
                "kill the target" to "Hedefi öldür",
                "homie" to "Kanka",
                "dawg" to "Kanka",
                "homeboy" to "Kanka",
                "you good?" to "İyi misin?",
                "what's up, homie?" to "Naber kanka?",
                "let's go" to "Hadi gidelim",
                "come on" to "Hadi",
                "shit" to "Hassiktir",
                "damn" to "Lanet olsun"
            ),
            baglam = "Grand Theft Auto V (GTA 5): Los Santos'ta geçen, suç ve soygun temalı, bol argolu ve " +
                "küfürlü sokak ağzıyla konuşulan bir oyun. Franklin genç bir sokak çocuğu (\"homie\", \"dawg\" " +
                "gibi ifadeleri 'kanka/kardeşim' gibi doğal Türkçe argoyla çevir), Michael emekli bir soyguncu, " +
                "Trevor dengesiz ve çok küfürlü biri, Lamar Franklin'in arkadaşı. Konuşmaları resmi değil, " +
                "günlük ve argolu Türkçeyle; görev talimatlarını kısa ve net emir kipiyle çevir.",
            bolgeUst = 76,
            bolgeAlt = 96
        )

        val SPLIT_FICTION = OyunProfili(
            id = "split_fiction",
            ad = "Split Fiction",
            isimler = listOf("Mio", "Zoe", "Rader", "Rader Publishing", "Hazelight"),
            sozluk = mapOf(
                "play local" to "Yerel Oyna",
                "play online" to "Çevrimiçi Oyna",
                "friend's pass" to "Arkadaş Pası",
                "checkpoint" to "Kontrol Noktası",
                "side story" to "Yan Hikâye",
                "side stories" to "Yan Hikâyeler"
            ),
            baglam = "Split Fiction: iki kişilik, bölünmüş ekranla oynanan bir macera oyunu. Mio (bilimkurgu " +
                "yazarı, alaycı ve mesafeli) ile Zoe (fantastik hikâyeler yazan, neşeli ve iyimser) kendi " +
                "hikâyelerinin içinde mahsur kalır. Rader, yayıncılık şirketinin kötü niyetli patronu. " +
                "Konuşmalar samimi ve esprili; bilimkurgu ve fantastik terimleri anlaşılır Türkçeyle çevir.",
            bolgeUst = 72,
            bolgeAlt = 96
        )

        val HEPSI = listOf(GENEL, GTA5, SPLIT_FICTION)

        fun bul(id: String): OyunProfili = HEPSI.firstOrNull { it.id == id } ?: GENEL
    }
}
