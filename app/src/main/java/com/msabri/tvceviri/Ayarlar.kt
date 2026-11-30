package com.msabri.tvceviri

import android.content.Context

/** Kullanıcı ayarları (TV kapansa da saklanır). Yüzdeler ekran yüksekliğine göredir. */
class Ayarlar(context: Context) {
    private val p = context.getSharedPreferences("ayarlar", Context.MODE_PRIVATE)

    var bolgeUst: Int
        get() = p.getInt("bolgeUst", 74)
        set(v) = p.edit().putInt("bolgeUst", v.coerceIn(0, bolgeAlt - 6)).apply()

    var bolgeAlt: Int
        get() = p.getInt("bolgeAlt", 96)
        set(v) = p.edit().putInt("bolgeAlt", v.coerceIn(bolgeUst + 6, 100)).apply()

    /** Okunan alanın sol/sağ sınırı (% ekran genişliği) */
    var bolgeSol: Int
        get() = p.getInt("bolgeSol", 0)
        set(v) = p.edit().putInt("bolgeSol", v.coerceIn(0, bolgeSag - 10)).apply()

    var bolgeSag: Int
        get() = p.getInt("bolgeSag", 100)
        set(v) = p.edit().putInt("bolgeSag", v.coerceIn(bolgeSol + 10, 100)).apply()

    /** Tanılama: okunan alan sürekli görünür, okunan metin ve süreler ekranda yazar */
    var tanilama: Boolean
        get() = p.getBoolean("tanilama", false)
        set(v) = p.edit().putBoolean("tanilama", v).apply()

    var yaziBoyutu: Int
        get() = p.getInt("yaziBoyutu", 28)
        set(v) = p.edit().putInt("yaziBoyutu", v.coerceIn(14, 60)).apply()

    /** 0 = altyazı bölgesinin hemen üstü, 1 = ekranın tepesi */
    var konum: Int
        get() = p.getInt("konum", 0)
        set(v) = p.edit().putInt("konum", v.mod(2)).apply()

    var orijinaliGoster: Boolean
        get() = p.getBoolean("orijinal", false)
        set(v) = p.edit().putBoolean("orijinal", v).apply()

    /** İki tarama arasındaki süre (ms). Kısa = daha hızlı tepki, uzun = TV daha rahat. */
    var aralikMs: Int
        get() = p.getInt("aralik", 500)
        set(v) = p.edit().putInt("aralik", v.coerceIn(250, 2000)).apply()

    /** 0 = Hızlı (1280 piksel, TV'yi az yorar), 1 = Net (1920 piksel, küçük altyazılar için) */
    var netlik: Int
        get() = p.getInt("netlik", 0)
        set(v) = p.edit().putInt("netlik", v.mod(2)).apply()

    /** Yazı rengi: Gorunum.RENKLER içindeki sıra */
    var yaziRengi: Int
        get() = p.getInt("yaziRengi", 0)
        set(v) = p.edit().putInt("yaziRengi", v.mod(Gorunum.RENKLER.size)).apply()

    /** Arka plan rengi: Gorunum.ARKA_RENKLER içindeki sıra */
    var arkaRengi: Int
        get() = p.getInt("arkaRengi", 0)
        set(v) = p.edit().putInt("arkaRengi", v.mod(Gorunum.ARKA_RENKLER.size)).apply()

    /** Arka plan opaklığı (%): 0 = tamamen saydam, 100 = tamamen dolu */
    var arkaOpaklik: Int
        get() = p.getInt("arkaOpaklik", 75)
        set(v) = p.edit().putInt("arkaOpaklik", v.coerceIn(0, 100)).apply()

    var kalinYazi: Boolean
        get() = p.getBoolean("kalin", true)
        set(v) = p.edit().putBoolean("kalin", v).apply()

    /** Yazı etrafında koyu gölge/kenar: saydam arka planda okunurluğu artırır */
    var golge: Boolean
        get() = p.getBoolean("golge", true)
        set(v) = p.edit().putBoolean("golge", v).apply()

    /** Şeridin en fazla satır sayısı */
    var maksSatir: Int
        get() = p.getInt("maksSatir", 3)
        set(v) = p.edit().putInt("maksSatir", v.coerceIn(1, 5)).apply()

    /** Şerit genişliği (% ekran): yazı bu genişliğe sığmazsa alt satıra geçer */
    var seritGenislik: Int
        get() = p.getInt("seritGenislik", 80)
        set(v) = p.edit().putInt("seritGenislik", v.coerceIn(40, 100)).apply()

    /** Çeviriyi aç/kapa yapan kumanda tuşu (varsayılan: kırmızı tuş) */
    var kisayolTus: Int
        get() = p.getInt("kisayolTus", android.view.KeyEvent.KEYCODE_PROG_RED)
        set(v) = p.edit().putInt("kisayolTus", v).apply()

    /** Menü çevirisini aç/kapa yapan kumanda tuşu (varsayılan: yeşil tuş) */
    var menuTus: Int
        get() = p.getInt("menuTus", android.view.KeyEvent.KEYCODE_PROG_GREEN)
        set(v) = p.edit().putInt("menuTus", v).apply()

    /** İnternet varken Google Çeviri (daha kaliteli); yoksa/hatada cihazdaki model */
    var cevrimici: Boolean
        get() = p.getBoolean("cevrimici", true)
        set(v) = p.edit().putBoolean("cevrimici", v).apply()

    /** PS5 görüntü kalitesi: 0 = 720p (hızlı, önerilen), 1 = 1080p (küçük altyazılar için daha net) */
    var ps5Kalite: Int
        get() = p.getInt("ps5Kalite", 0)
        set(v) = p.edit().putInt("ps5Kalite", v.mod(2)).apply()

    /** Seçili oyun profili (OyunProfili.id) */
    /** TV açılınca PS5 çevirisini kendiliğinden başlat (PS5 modunda) */
    var otomatikBaslat: Boolean
        get() = p.getBoolean("otomatikBaslat", true)
        set(v) = p.edit().putBoolean("otomatikBaslat", v).apply()

    /** Paketi olmayan oyunda altyazının ekrandaki yerini kendisi bulsun */
    var otomatikBolge: Boolean
        get() = p.getBoolean("otomatikBolge", true)
        set(v) = p.edit().putBoolean("otomatikBolge", v).apply()

    /** Konuşmacı adına göre renkli altyazı */
    var konusmaciRenk: Boolean
        get() = p.getBoolean("konusmaciRenk", true)
        set(v) = p.edit().putBoolean("konusmaciRenk", v).apply()

    var gecmisTus: Int
        get() = p.getInt("gecmisTus", android.view.KeyEvent.KEYCODE_PROG_BLUE)
        set(v) = p.edit().putInt("gecmisTus", v).apply()

    /** PS5'te açılan oyunu tanıyıp paketini kendiliğinden seç */
    var otomatikOyun: Boolean
        get() = p.getBoolean("otomatikOyun", true)
        set(v) = p.edit().putBoolean("otomatikOyun", v).apply()

    var oyunTus: Int
        get() = p.getInt("oyunTus", android.view.KeyEvent.KEYCODE_PROG_YELLOW)
        set(v) = p.edit().putInt("oyunTus", v).apply()

    var oyunId: String
        get() = p.getString("oyunId", "genel") ?: "genel"
        set(v) = p.edit().putString("oyunId", v).apply()

    /** Kullanıcının kendi Gemini API anahtarı (boşsa yapay zekâ çevirisi kapalı) */
    var geminiAnahtar: String
        get() = p.getString("geminiAnahtar", "") ?: ""
        set(v) = p.edit().putString("geminiAnahtar", v.trim()).apply()

    /** Yapay zekâ sağlayıcısı: 0 = Gemini (ücretsiz), 1 = Claude (ücretli, çok ucuz) */
    var yzSaglayici: Int
        get() = p.getInt("yzSaglayici", 0)
        set(v) = p.edit().putInt("yzSaglayici", v.mod(2)).apply()

    var claudeAnahtar: String
        get() = p.getString("claudeAnahtar", "") ?: ""
        set(v) = p.edit().putString("claudeAnahtar", v.trim()).apply()

    /** Seçili sağlayıcının anahtarı */
    var yzAnahtar: String
        get() = if (yzSaglayici == 1) claudeAnahtar else geminiAnahtar
        set(v) { if (yzSaglayici == 1) claudeAnahtar = v else geminiAnahtar = v }

    /** 0 = Otomatik (hazır paket + bellek + Google, kurulum gerekmez), 1 = Yapay zekâ (anahtar gerekir) */
    var cevirModu: Int
        get() = p.getInt("cevirModu", 0)
        set(v) = p.edit().putInt("cevirModu", v.mod(2)).apply()

    var geminiAcik: Boolean
        get() = p.getBoolean("geminiAcik", true)
        set(v) = p.edit().putBoolean("geminiAcik", v).apply()

    /** Daktilo gibi harf harf yazılan altyazıda, metin oturana kadar bekle. */
    var bekleOturmasini: Boolean
        get() = p.getBoolean("oturma2", false)
        set(v) = p.edit().putBoolean("oturma2", v).apply()

    /** Oyunun altyazı bölgesini uygular: bu oyun için öğrenilmiş bölge varsa o, yoksa paketin bölgesi. */
    fun bolgeUygula(context: android.content.Context, profil: OyunProfili) {
        val b = context.getSharedPreferences("bolge", android.content.Context.MODE_PRIVATE)
        val ust = b.getInt("ust_${profil.id}", -1)
        val alt = b.getInt("alt_${profil.id}", -1)
        bolgeAlt = 100
        if (ust in 0..95 && alt in (ust + 5)..100) { bolgeUst = ust; bolgeAlt = alt }
        else { bolgeUst = profil.bolgeUst; bolgeAlt = profil.bolgeAlt }
    }
}
