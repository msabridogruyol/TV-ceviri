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
    val bolgeAlt: Int,
    /** Oyuna özel argo/jargon → anlaşılır İngilizce (çeviriden önce) */
    val argo: Map<String, String> = emptyMap()
) {
    fun sozlukteBul(metin: String): String? {
        val temiz = metin.trim().trimEnd('.', '!', ':', '…').trim()
        sozluk[temiz.lowercase()]?.let { return it }
        // "Ad + kalıp": baştaki 1-3 büyük harfli kelime ad sayılır, kalanı sözlükte "is hungry" gibi bir kalıpsa
        val k = temiz.split(' ')
        for (n in 1..minOf(3, k.size - 1)) {
            if (!k[n - 1].firstOrNull().let { it != null && it.isUpperCase() }) break
            if (k[n - 1] in ZAMIR) break
            val kalip = k.drop(n).joinToString(" ")
            if (k[n] !in BILDIRIM_FIILI) continue
            sozluk[kalip.lowercase()]?.let { tr -> return k.take(n).joinToString(" ") + " " + tr }
        }
        return null
    }

    companion object {
        private val ZAMIR = setOf("I", "We", "You", "He", "She", "They", "It", "Let's", "This", "That", "There", "What", "Who")
        private val BILDIRIM_FIILI = setOf(
            "is", "has", "had", "was", "got", "went", "needs", "wants", "feels", "just", "became", "earned",
            "reached", "completed", "unlocked", "learned", "joined", "left", "won", "lost", "died"
        )

        val GENEL = OyunProfili(
            "genel", "Genel (tüm oyunlar)", emptyList(), emptyMap(),
            "Bir video oyunu.", 74, 96
        )

        val GTA5 = OyunProfili(
            id = "gta5",
            ad = "GTA 5",
            isimler = OyunTerimleri.GTA5_ISIM + listOf(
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
            sozluk = OyunTerimleri.GTA5_SOZLUK + OyunEk.al("gta5") + mapOf(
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
            bolgeAlt = 96,
            argo = OyunArgo.GTA5
        )

        val SPLIT_FICTION = OyunProfili(
            id = "split_fiction",
            ad = "Split Fiction",
            isimler = listOf("Mio", "Zoe", "Rader", "Rader Publishing", "Hazelight"),
            sozluk = OyunEk.al("split_fiction") + mapOf(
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


        val MW2 = OyunProfili(
            id = "mw2",
            ad = "CoD Modern Warfare II",
            isimler = OyunTerimleri.MW2_ISIM + listOf(
                "Price", "Captain Price", "Soap", "MacTavish", "Ghost", "Gaz", "Kyle Garrick", "Farah", "Alex",
                "Laswell", "Kate Laswell", "Graves", "Phillip Graves", "Shepherd", "Hassan", "Hassan Zyani",
                "Valeria", "El Sin Nombre", "Alejandro", "Rudy", "Nikolai", "Makarov", "Nikto", "Konig",
                "Task Force 141", "TF 141", "Shadow Company", "KorTac", "Al-Qatala", "Las Almas Cartel",
                "Los Vaqueros", "Urzikstan", "Al Mazrah", "Las Almas", "Ciudad", "Amsterdam", "Mexico",
                "Chicago", "Warzone", "DMZ", "Spec Ops", "Gunsmith", "AC-130", "Black Hawk", "Little Bird",
                "Bravo", "Alpha", "Charlie", "Delta", "Echo", "Overlord", "Nikolai"
            ),
            sozluk = OyunTerimleri.MW2_SOZLUK + OyunEk.al("mw2") + mapOf(
                "tango down" to "Hedef etkisiz",
                "target down" to "Hedef etkisiz",
                "enemy down" to "Düşman etkisiz",
                "copy" to "Anlaşıldı",
                "copy that" to "Anlaşıldı",
                "roger" to "Anlaşıldı",
                "roger that" to "Anlaşıldı",
                "affirmative" to "Olumlu",
                "negative" to "Olumsuz",
                "clear" to "Temiz",
                "room clear" to "Oda temiz",
                "all clear" to "Her yer temiz",
                "area secure" to "Bölge güvende",
                "contact" to "Temas",
                "contact front" to "Önde temas",
                "contact left" to "Solda temas",
                "contact right" to "Sağda temas",
                "enemy contact" to "Düşman teması",
                "breach" to "Gir",
                "breach and clear" to "Gir ve temizle",
                "stack up" to "Kapıda toplan",
                "on me" to "Bana katıl",
                "on my mark" to "İşaretimle",
                "move" to "İlerle",
                "move up" to "İlerle",
                "hold" to "Bekle",
                "hold position" to "Pozisyonu koru",
                "fall back" to "Geri çekil",
                "cover me" to "Beni koru",
                "covering fire" to "Ateşle destek ver",
                "reloading" to "Şarjör değiştiriyorum",
                "frag out" to "Bomba atıldı",
                "grenade" to "El bombası",
                "sniper" to "Keskin nişancı",
                "overwatch" to "Gözcü",
                "exfil" to "Tahliye",
                "infil" to "Sızma",
                "extraction" to "Tahliye",
                "lz" to "İniş bölgesi",
                "hvt" to "Yüksek değerli hedef",
                "rpg" to "Roketatar",
                "objective secured" to "Hedef ele geçirildi",
                "mission failed" to "Görev başarısız",
                "you are leaving the combat area" to "Çatışma bölgesinden çıkıyorsun",
                "return to the combat area" to "Çatışma bölgesine dön",
                "killstreak" to "Seri ödül",
                "uav" to "İHA",
                "uav online" to "İHA aktif",
                "airstrike" to "Hava saldırısı",
                "loadout" to "Teçhizat",
                "perks" to "Avantajlar",
                "lethal" to "Ölümcül",
                "tactical" to "Taktik",
                "primary" to "Birincil",
                "secondary" to "İkincil"
            ),
            baglam = "Call of Duty: Modern Warfare II: askerî operasyon temalı birinci şahıs nişancı oyunu. Task Force 141 " +
                "(Captain Price, Soap, Ghost, Gaz) ve Meksika özel kuvvetleri (Alejandro, Rudy) terörist ve karteller " +
                "üzerine görev yapar. Telsiz konuşmaları kısa, net ve askerî jargonla; Türkçede de kısa askerî komutlarla çevir " +
                "(\"Copy\" = Anlaşıldı, \"Tango down\" = Hedef etkisiz). Kod adlarını ve rütbeleri çevirme.",
            bolgeUst = 70,
            bolgeAlt = 92,
            argo = OyunArgo.MW2
        )

        val SIMS4 = OyunProfili(
            id = "sims4",
            ad = "The Sims 4",
            isimler = listOf(
                "Sim", "Sims", "Simoleons", "Simoleon", "§", "Willow Creek", "Oasis Springs", "Newcrest",
                "San Myshuno", "Brindleton Bay", "Windenburg", "Del Sol Valley", "Strangerville", "Sulani",
                "Glimmerbrook", "Britechester", "Evergreen Harbor", "Mt. Komorebi", "Henford-on-Bagley",
                "Tartosa", "Copperdale", "San Sequoia", "Chestnut Ridge", "Tomarang", "Ciudad Enamorada",
                "Bella Goth", "Mortimer Goth", "Goth", "Landgraab", "Plumbob", "Grim Reaper"
            ),
            sozluk = OyunTerimleri.SIMS4_SOZLUK + OyunEk.al("sims4") + mapOf(
                // İhtiyaçlar
                "hunger" to "Açlık", "energy" to "Enerji", "bladder" to "Tuvalet", "hygiene" to "Hijyen",
                "fun" to "Eğlence", "social" to "Sosyal", "needs" to "İhtiyaçlar",
                // Ruh halleri
                "happy" to "Mutlu", "sad" to "Üzgün", "angry" to "Kızgın", "tense" to "Gergin",
                "embarrassed" to "Utanmış", "uncomfortable" to "Rahatsız", "bored" to "Sıkılmış",
                "inspired" to "İlham dolu", "focused" to "Odaklanmış", "energized" to "Enerjik",
                "confident" to "Kendinden emin", "flirty" to "Flörtöz", "playful" to "Oyuncu",
                "dazed" to "Sersemlemiş", "fine" to "İyi", "very happy" to "Çok mutlu", "ecstatic" to "Kendinden geçmiş",
                "moodlets" to "Ruh hâli etkileri", "emotions" to "Duygular",
                // Ana arayüz
                "simology" to "Simoloji", "aspiration" to "Hedef", "aspirations" to "Hedefler",
                "traits" to "Özellikler", "skills" to "Beceriler", "career" to "Kariyer", "relationships" to "İlişkiler",
                "inventory" to "Envanter", "household" to "Hane", "household funds" to "Hane bütçesi",
                "build mode" to "İnşa modu", "buy mode" to "Satın alma modu", "live mode" to "Yaşam modu",
                "create a sim" to "Sim Oluştur", "manage worlds" to "Dünyaları Yönet", "gallery" to "Galeri",
                "lot" to "Arsa", "lots" to "Arsalar", "neighborhood" to "Mahalle", "travel" to "Seyahat",
                "bills" to "Faturalar", "pay bills" to "Faturaları öde", "promotion" to "Terfi",
                "whims" to "Arzular", "wants" to "İstekler", "fears" to "Korkular", "reward store" to "Ödül mağazası",
                "satisfaction points" to "Memnuniyet puanı",
                // Beceriler
                "cooking" to "Yemek pişirme", "gourmet cooking" to "Gurme mutfak", "charisma" to "Karizma",
                "comedy" to "Komedi", "fitness" to "Fitness", "gardening" to "Bahçecilik", "handiness" to "Tamircilik",
                "logic" to "Mantık", "mischief" to "Yaramazlık", "painting" to "Resim", "programming" to "Programlama",
                "rocket science" to "Roket bilimi", "writing" to "Yazarlık", "guitar" to "Gitar", "piano" to "Piyano",
                "violin" to "Keman", "fishing" to "Balıkçılık", "photography" to "Fotoğrafçılık", "mixology" to "Kokteyl yapımı",
                // Etkileşimler
                "friendly" to "Arkadaşça", "romance" to "Romantik", "mean" to "Kaba", "funny" to "Komik",
                "flirt" to "Flört et", "chat" to "Sohbet et", "introduce yourself" to "Kendini tanıt",
                "ask to be friends" to "Arkadaş olmayı teklif et", "hug" to "Sarıl", "kiss" to "Öp", "first kiss" to "İlk öpücük",
                "woohoo" to "WooHoo", "try for baby" to "Bebek denemesi", "propose" to "Evlenme teklif et",
                "ask to go steady" to "Sevgili olmayı teklif et", "break up" to "Ayrıl", "insult" to "Hakaret et",
                "argue" to "Tartış", "fight" to "Kavga et", "apologize" to "Özür dile", "compliment" to "İltifat et",
                "tell joke" to "Fıkra anlat", "go to bed" to "Yatmaya git", "sleep" to "Uyu", "nap" to "Kestir",
                "eat" to "Ye", "drink" to "İç", "cook" to "Pişir", "have quick meal" to "Hızlıca bir şeyler ye",
                "take shower" to "Duş al", "take bath" to "Banyo yap", "use toilet" to "Tuvaleti kullan",
                "wash hands" to "Elleri yıka", "brush teeth" to "Dişleri fırçala", "clean up" to "Topla",
                "watch tv" to "TV izle", "browse web" to "İnternette gezin", "play games" to "Oyun oyna",
                "read" to "Oku", "work out" to "Spor yap", "jog" to "Koş", "practice" to "Pratik yap",
                "go to work" to "İşe git", "go to school" to "Okula git", "take day off" to "İzin al",
                "call" to "Ara", "invite over" to "Eve davet et", "throw party" to "Parti ver", "plan social event" to "Sosyal etkinlik planla",
                "repair" to "Onar", "upgrade" to "Geliştir", "sell" to "Sat", "put away" to "Kaldır", "cancel" to "İptal",
                "join" to "Katıl", "leave" to "Ayrıl", "dance" to "Dans et", "sit" to "Otur", "stand" to "Ayağa kalk",
                // Yaşam evreleri
                "baby" to "Bebek", "infant" to "Yeni doğan", "toddler" to "Yürümeye başlayan çocuk", "child" to "Çocuk",
                "teen" to "Ergen", "young adult" to "Genç yetişkin", "adult" to "Yetişkin", "elder" to "Yaşlı",
                "age up" to "Yaş atla", "birthday" to "Doğum günü", "aging" to "Yaşlanma"
            ),
            baglam = "The Sims 4: bir yaşam simülasyonu. Simler Simlish konuştuğu için altyazı yoktur; metinlerin çoğu menü, " +
                "etkileşim seçenekleri (Flirt, Chat, Go to bed), ihtiyaçlar, ruh hâlleri, beceriler ve bildirim pencereleridir. " +
                "Arayüz metinlerini kısa ve oyunun Türkçe sürümü varmış gibi doğal çevir; bildirimlerde samimi, esprili bir dil kullan. " +
                "Para birimi Simoleon (§); WooHoo kelimesini çevirme.",
            bolgeUst = 60,
            bolgeAlt = 98,
            argo = OyunArgo.SIMS4
        )

        /** Uygulamanın içinde gelen paketler (internet olmadan da çalışır). */
        val YERLESIK = listOf(GTA5, MW2, SIMS4, SPLIT_FICTION)
        /** Yerleşik paketlerin sürümü: depodaki paket daha yüksekse onun yerine o kullanılır. */
        val YERLESIK_SURUM = mapOf("gta5" to 1, "mw2" to 1, "sims4" to 1, "split_fiction" to 1)

        /** Seçicilerde görünen: Genel + "Oyunlarım" listesindeki oyunlar. */
        val HEPSI: List<OyunProfili> get() = PaketYonetici.secilebilir()

        fun bul(id: String): OyunProfili = if (id == "genel") GENEL else PaketYonetici.profil(id) ?: GENEL
    }
}
