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

    /** Daktilo gibi harf harf yazılan altyazıda, metin oturana kadar bekle. */
    var bekleOturmasini: Boolean
        get() = p.getBoolean("oturma", true)
        set(v) = p.edit().putBoolean("oturma", v).apply()
}
