package com.msabri.tvceviri

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Kumandayla kullanılan ana ekran. İki sütun:
 *  sol  = durum, başlat/durdur, kısayol, önizleme
 *  sağ  = görünüm ve okuma ayarları (◀ ▶ ile değişir; Geri tuşu sola döner)
 */
class MainActivity : Activity() {

    companion object {
        /** Kumanda kısayolu, çeviri kapalıyken uygulamayı açıp doğrudan başlatmak için kullanır */
        const val EK_OTOMATIK_BASLAT = "otomatik_baslat"

        private val ZEMIN1 = Color.rgb(15, 10, 40)
        private val ZEMIN2 = Color.rgb(12, 30, 60)
        private val MOR = Color.rgb(124, 58, 237)
        private val MAVI = Color.rgb(37, 99, 235)
        private val TURKUAZ = Color.rgb(6, 182, 212)
        private val PEMBE = Color.rgb(236, 72, 153)
        private val YAZI = Color.WHITE
        private val SOLUK = Color.rgb(165, 170, 200)
        private val LAVANTA = Color.rgb(196, 181, 253)
        private val YESIL = Color.rgb(52, 211, 153)
        private val KIRMIZI = Color.rgb(248, 113, 113)
        private val SARI = Color.rgb(251, 191, 36)
    }

    private val IZIN_KODU = 42
    private lateinit var ayar: Ayarlar
    private lateinit var ps5: Ps5Kayit
    private var ps5Durum: TextView? = null
    private var font: Typeface? = null
    private val yog by lazy { resources.displayMetrics.density }

    private lateinit var durumCip: TextView
    private lateinit var izinYazisi: TextView
    private lateinit var baslatBtn: View
    private var hataYazisi: TextView? = null
    private var kisayolDurum: TextView? = null
    private var tusDeger: TextView? = null
    private var tusOgreniliyor = false
    private var geminiDurum: TextView? = null
    private var bellekYazi: TextView? = null

    private fun bellekBilgisi() {
        val b = CeviriBellegi(this, ayar.oyunId)
        b.yukle { runOnUiThread { bellekYazi?.text = "Çeviri belleği (${OyunProfili.bul(ayar.oyunId).ad}): ${b.boyut} cümle kayıtlı" } }
    }
    /** Hangi tuş öğretiliyor: 1 = kırmızı (altyazı), 2 = yeşil (sayfa) */
    private var ogrenilenTus = 1
    private var menuTusDeger: TextView? = null
    private var onizleme: TextView? = null
    private lateinit var sagSutun: ScrollView
    private val ayarDegerleri = mutableListOf<Pair<TextView, () -> String>>()

    // ------------------------------------------------------------------ Kurulum

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ayar = Ayarlar(this)
        ps5 = Ps5Kayit(this)
        font = runCatching { resources.getFont(R.font.montserrat) }.getOrNull()

        val ayarEkrani = anaEkran()
        val otomatik = intent?.getBooleanExtra(EK_OTOMATIK_BASLAT, false) == true
        if (savedInstanceState == null && !otomatik) {
            // Açılış ekranı: 2 sn ya da herhangi bir tuşa basılınca ayarlara geç
            val acilis = acilisEkrani()
            setContentView(acilis)
            var gecildi = false
            val gec = {
                if (!gecildi && !isFinishing) {
                    gecildi = true
                    setContentView(ayarEkrani)
                    baslatBtn.requestFocus()
                }
            }
            acilis.isFocusable = true
            acilis.requestFocus()
            acilis.setOnKeyListener { _, _, olay -> if (olay.action == KeyEvent.ACTION_UP) gec(); true }
            acilis.postDelayed({ gec() }, 2200)
        } else {
            setContentView(ayarEkrani)
            baslatBtn.requestFocus()
            if (otomatik) baslatBtn.post { baslat() }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::durumCip.isInitialized) durumYaz()
    }

    private fun anaEkran(): View {
        val kok = FrameLayout(this).apply { background = zemin() }
        val satir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(40), dp(28), dp(40), dp(20))
        }
        kok.addView(satir, FrameLayout.LayoutParams(-1, -1))

        // ---------------- SOL SÜTUN
        val sol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(14), 0) }
        sol.addView(ustBaslik())
        // Yeni sürüm varsa en üstte görünen güncelleme kartı
        guncellemeKap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        sol.addView(guncellemeKap)
        Guncelleme.denetle(this) { yeni -> if (yeni != null) guncellemeGoster(yeni) }

        val durumKart = kart()
        durumCip = yazi("", 15f, 700, YAZI).apply { setPadding(dp(14), dp(6), dp(14), dp(6)) }
        durumKart.addView(durumCip, LinearLayout.LayoutParams(-2, -2))
        izinYazisi = yazi("", 13f, 500, SOLUK).apply { setPadding(0, dp(8), 0, 0) }
        durumKart.addView(izinYazisi)

        durumKart.addView(android.widget.Space(this), LinearLayout.LayoutParams(1, dp(10)))
        ayarSatiri(durumKart, "Çevrilecek görüntü", {
            if (ps5.kaynak == 1) "PS5 (Remote Play)" else "TV ekranı"
        }) {
            ps5.kaynak += it
            durumYaz()
        }
        ayarSatiri(durumKart, "Oyun", { OyunProfili.bul(ayar.oyunId).ad }) { yon ->
            val liste = OyunProfili.HEPSI
            val i = liste.indexOfFirst { it.id == ayar.oyunId }.coerceAtLeast(0)
            val yeni = liste[(i + yon).mod(liste.size)]
            ayar.oyunId = yeni.id
            // Oyunun altyazı bölgesini uygula (önce alt sınır, sonra üst: sınır kontrolleri takılmasın)
            ayar.bolgeAlt = 100; ayar.bolgeUst = yeni.bolgeUst; ayar.bolgeAlt = yeni.bolgeAlt
            bellekBilgisi()
            ayarDegerleri.forEach { (tv, m) -> tv.text = "‹  ${m()}  ›" }
        }
        val ps5Satir = eylemSatiri("PS5 bağlantısı", "Kur  ›") {
            startActivity(Intent(this, Ps5Activity::class.java))
        }
        durumKart.addView(ps5Satir)
        ayarSatiri(durumKart, "TV açılınca hazır (PS5)", { if (ayar.otomatikBaslat) "Açık" else "Kapalı" }) {
            ayar.otomatikBaslat = !ayar.otomatikBaslat
        }
        ps5Durum = yazi("", 12f, 500, SOLUK).apply { setPadding(dp(14), 0, 0, 0) }
        durumKart.addView(ps5Durum)

        val dugmeler = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        baslatBtn = dugme("▶  Çeviriyi başlat", birincil = true) { baslat() }
        dugmeler.addView(baslatBtn, LinearLayout.LayoutParams(0, -2, 1.4f).apply { rightMargin = dp(10) })
        dugmeler.addView(dugme("■  Durdur", birincil = false) {
            startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_DURDUR))
            durumCip.postDelayed({ durumYaz() }, 400)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        durumKart.addView(dugmeler)
        sol.addView(durumKart)

        // Kumanda kısayolu
        val kKart = kart("Kumanda kısayolu")
        kisayolDurum = yazi("", 13f, 500, SOLUK).apply { setPadding(0, 0, 0, dp(8)) }
        kKart.addView(kisayolDurum)
        kKart.addView(eylemSatiri("Kısayolu etkinleştir", "Ayarları aç  ›") {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                izinYazisi.text = "Ayarlar açılamadı: Ayarlar → Sistem → Erişilebilirlik → TV Çeviri kumanda kısayolu"
            }
        })
        val tusSatir = eylemSatiri("Altyazı çevirisi aç/kapa", "") {
            tusOgreniliyor = true; ogrenilenTus = 1
            tusDeger?.text = "Bir tuşa basın…"
        }
        tusDeger = tusSatir.getChildAt(1) as TextView
        kKart.addView(tusSatir)
        val menuSatir = eylemSatiri("Tüm sayfayı çevir", "") {
            tusOgreniliyor = true; ogrenilenTus = 2
            menuTusDeger?.text = "Bir tuşa basın…"
        }
        menuTusDeger = menuSatir.getChildAt(1) as TextView
        kKart.addView(menuSatir)
        sol.addView(kKart)

        // Tuş rehberi
        val rKartTus = kart("Kumanda tuşları ne işe yarar?")
        rKartTus.addView(tusAciklama(Color.rgb(239, 68, 68), "Kırmızı tuş",
            "Altyazı çevirisini açar/kapatır. Çeviri kapalıyken basınca uygulamayı açıp çeviriyi başlatır."))
        rKartTus.addView(tusAciklama(Color.rgb(34, 197, 94), "Yeşil tuş",
            "Ekrandaki tüm yazıları (menüler dahil) çevirip kendi yerlerinde gösterir. Tekrar basınca ya da 20 sn sonra kapanır."))
        rKartTus.addView(tusAciklama(Color.rgb(59, 130, 246), "Mavi tuş",
            "Son altyazıları (Türkçe + İngilizce) gösterir. Yanındaki QR'ı telefonla okutup yanlış çeviriyi düzeltebilirsiniz; TV bundan sonra öyle gösterir."))
        rKartTus.addView(tusAciklama(Color.rgb(234, 179, 8), "Sarı tuş",
            "Oyun seçer: Genel çeviri ya da GTA 5, MW2, Sims 4… Sarı/▲▼ ile değiştir, OK ile seç. Seçilen oyunun adları, terimleri ve çeviri hafızası kullanılır."))
        rKartTus.addView(yazi("Tuşları yukarıdaki satırlardan değiştirebilirsiniz. Kısayolun çalışması için bir kez 'Kısayolu etkinleştir' gerekir.",
            12f, 500, SOLUK).apply { setPadding(dp(4), dp(6), 0, 0) })
        sol.addView(rKartTus)

        // Önizleme
        val oKart = kart("Önizleme")
        oKart.addView(onizlemeKutusu())
        sol.addView(oKart)

        hataYazisi = yazi("", 12f, 500, KIRMIZI).apply { setPadding(dp(4), dp(10), 0, 0) }
        sol.addView(hataYazisi)
        sol.addView(yazi("Mustafa Sabri Doğruyol tarafından yapılmıştır  •  İyi Oyunlar! 🎮", 12f, 600, LAVANTA).apply {
            setPadding(dp(4), dp(14), 0, 0)
        })
        sol.addView(yazi("İletişim: info@msabridogruyol.com", 12f, 500, SOLUK).apply {
            setPadding(dp(4), dp(2), 0, 0)
        })
        sol.addView(yazi("Hazır cümle paketi: Tatoeba topluluğu (tatoeba.org), CC BY 2.0 FR", 10f, 500, SOLUK).apply {
            setPadding(dp(4), dp(2), 0, dp(8))
        })

        satir.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(sol)
        }, LinearLayout.LayoutParams(0, -1, 0.44f))

        // ---------------- SAĞ SÜTUN
        val sag = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        sag.addView(yazi("Ayarlar", 22f, 800, YAZI).apply { setPadding(dp(4), dp(6), 0, dp(2)) })
        sag.addView(yazi("Seçip ◀ ▶ ile değiştirin  •  Geri tuşu sol tarafa döner", 12f, 500, SOLUK).apply {
            setPadding(dp(4), 0, 0, dp(10))
        })

        // Oyunlarım: oyun paketi ekle/çıkar (paketler GitHub deposundan metin olarak iner)
        val oKartOyun = kart("Oyunlarım")
        oKartOyun.addView(yazi("Oynadığın oyunları ekle: oyunun adları, terimleri ve altyazı yeri pakette gelir. " +
            "Eklenen oyunlar 'Oyun' satırında ve sarı tuşta çıkar. Yeni oyunlar buraya kendiliğinden eklenir.", 12f, 500, SOLUK)
            .apply { setPadding(dp(4), 0, 0, dp(8)) })
        oyunSatirlari = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        oKartOyun.addView(oyunSatirlari)
        ayarSatiri(oKartOyun, "PS5'te oyunu otomatik tanı", { if (ayar.otomatikOyun) "Açık" else "Kapalı" }) {
            ayar.otomatikOyun = !ayar.otomatikOyun
        }
        lateinit var yeniOyunSatir: LinearLayout
        yeniOyunSatir = eylemSatiri("Listede olmayan oyunu ekle ✨", "Yapay zekâ ›") { yeniOyunSor(yeniOyunSatir.getChildAt(1) as TextView) }
        oKartOyun.addView(yeniOyunSatir)
        sag.addView(oKartOyun)
        oyunlariCiz()
        PaketYonetici.guncelle { oyunlariCiz() }

        // Çeviri modu: otomatik (varsayılan, kurulum yok) ya da yapay zekâ
        val modKart = kart("Çeviri")
        modKart.addView(yazi("Otomatik mod kurulum istemez: hazır oyun paketi ve çeviri belleği anında, yeni cümleler Google Çeviri ile (~0,3 sn) çevrilir. " +
            "Çevrilen her cümle TV'ye kaydedilir; oynadıkça tekrar eden yazılar anında gelir.", 12f, 500, SOLUK).apply { setPadding(dp(4), 0, 0, dp(8)) })
        ayarSatiri(modKart, "Çeviri modu", { if (ayar.cevirModu == 0) "Otomatik (hızlı)" else "Yapay zekâ" }) {
            ayar.cevirModu += it
            geminiYaz()
        }
        bellekYazi = yazi("", 12f, 600, LAVANTA).apply { setPadding(dp(4), dp(6), 0, dp(4)) }
        modKart.addView(bellekYazi)
        modKart.addView(eylemSatiri("Bu oyunun çeviri belleğini sil", "›") {
            CeviriBellegi(this, ayar.oyunId).temizle()
            bellekYazi?.text = "Çeviri belleği silindi (uygulamayı yeniden başlatınca geçerli olur)"
        })
        sag.addView(modKart)
        bellekBilgisi()

        val yzKart = kart("Yapay zekâ (isteğe bağlı, anahtar gerekir)")
        geminiDurum = yazi("", 13f, 600, YAZI).apply { setPadding(dp(4), 0, 0, dp(8)) }
        yzKart.addView(geminiDurum)
        lateinit var anahtarGirdiRef: android.widget.EditText
        lateinit var qrResim: ImageView
        lateinit var yzAciklama: TextView
        ayarSatiri(yzKart, "Sağlayıcı", { if (ayar.yzSaglayici == 1) "Claude (ücretli, çok ucuz)" else "Gemini (ücretsiz)" }) {
            ayar.yzSaglayici += it
            anahtarGirdiRef.setText(ayar.yzAnahtar)
            anahtarGirdiRef.hint = if (ayar.yzSaglayici == 1) "Claude API anahtarı (sk-ant-… ile başlar)" else "Gemini API anahtarı (AIza… ile başlar)"
            qrKod(yzAdres(), dp(150))?.let { qrResim.setImageBitmap(it) }
            yzAciklama.text = yzYardim()
            geminiYaz()
        }
        val yzSatir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        qrResim = ImageView(this).apply {
            qrKod(yzAdres(), dp(150))?.let { setImageBitmap(it) }
            setBackgroundColor(Color.WHITE); setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        yzSatir.addView(qrResim, LinearLayout.LayoutParams(dp(162), dp(162)).apply { rightMargin = dp(14) })
        yzAciklama = yazi(yzYardim(), 12f, 500, SOLUK)
        yzSatir.addView(yzAciklama, LinearLayout.LayoutParams(0, -2, 1f))
        yzKart.addView(yzSatir)
        val anahtarGirdi = android.widget.EditText(this).apply {
            hint = if (ayar.yzSaglayici == 1) "Claude API anahtarı (sk-ant-… ile başlar)" else "Gemini API anahtarı (AIza… ile başlar)"
            setHintTextColor(Color.argb(120, 255, 255, 255))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(ayar.yzAnahtar)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = odakArkaPlan(dp(12).toFloat(), Color.argb(40, 255, 255, 255))
        }
        anahtarGirdiRef = anahtarGirdi
        yzKart.addView(anahtarGirdi, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(6) })
        yzKart.addView(eylemSatiri("Anahtarı kaydet ve dene", "›") {
            ayar.yzAnahtar = anahtarGirdi.text.toString()
            if (ayar.yzAnahtar.isEmpty()) { geminiYaz(); return@eylemSatiri }
            geminiDurum?.text = "Deneniyor…"
            geminiDurum?.setTextColor(YAZI)
            val claude = ayar.yzSaglayici == 1
            val ornek = listOf("Hey homie, you good? Let's get out of here.")
            val sonucIsle: (List<String>?) -> Unit = { sonuc ->
                if (sonuc != null) {
                    geminiDurum?.text = "Çalışıyor ✓  Örnek: \"${sonuc[0]}\""
                    geminiDurum?.setTextColor(YESIL)
                } else {
                    val hata = if (claude) ClaudeCeviri.sonHata else GeminiCeviri.sonHata
                    geminiDurum?.text = "Olmadı: ${hata ?: "bilinmeyen hata"}"
                    geminiDurum?.setTextColor(KIRMIZI)
                }
            }
            if (claude) ClaudeCeviri.cevir(ayar.yzAnahtar, OyunProfili.bul(ayar.oyunId), emptyList(), ornek, sonucIsle)
            else GeminiCeviri.cevir(ayar.yzAnahtar, OyunProfili.bul(ayar.oyunId), emptyList(), ornek, sonucIsle)
        })
        sag.addView(yzKart)
        geminiYaz()

        val gKart = kart("Altyazı görünümü")
        ayarSatiri(gKart, "Yazı boyutu", { "${ayar.yaziBoyutu}" }) { ayar.yaziBoyutu += it * 2 }
        ayarSatiri(gKart, "Yazı rengi", { Gorunum.renkAdi(ayar) }) { ayar.yaziRengi += it }
        ayarSatiri(gKart, "Yazı kalınlığı", { if (ayar.kalinYazi) "Kalın" else "Normal" }) { ayar.kalinYazi = !ayar.kalinYazi }
        ayarSatiri(gKart, "Arka plan rengi", { Gorunum.arkaAdi(ayar) }) { ayar.arkaRengi += it }
        ayarSatiri(gKart, "Arka plan opaklığı", { "%${ayar.arkaOpaklik}" }) { ayar.arkaOpaklik += it * 10 }
        ayarSatiri(gKart, "Yazı gölgesi", { if (ayar.golge) "Açık" else "Kapalı" }) { ayar.golge = !ayar.golge }
        ayarSatiri(gKart, "En fazla satır", { "${ayar.maksSatir}" }) { ayar.maksSatir += it }
        ayarSatiri(gKart, "Şerit genişliği", { "%${ayar.seritGenislik}" }) { ayar.seritGenislik += it * 5 }
        ayarSatiri(gKart, "Çeviri konumu", { if (ayar.konum == 0) "Altyazının üstü" else "Ekranın tepesi" }) { ayar.konum += it }
        ayarSatiri(gKart, "İngilizce aslı", { if (ayar.orijinaliGoster) "Göster" else "Gizle" }) {
            ayar.orijinaliGoster = !ayar.orijinaliGoster
        }
        gKart.addView(eylemSatiri("Görünümü sıfırla", "↺") {
            ayar.yaziBoyutu = 28; ayar.yaziRengi = 0; ayar.kalinYazi = true; ayar.arkaRengi = 0
            ayar.arkaOpaklik = 75; ayar.golge = true; ayar.maksSatir = 3; ayar.seritGenislik = 80
            ayar.konum = 0; ayar.orijinaliGoster = false
            ayarDegerleri.forEach { (tv, m) -> tv.text = "‹  ${m()}  ›" }
            ayarDegisti()
        })
        sag.addView(gKart)

        val rKart = kart("Okuma ayarları")
        ayarSatiri(rKart, "Altyazı yerini otomatik bul", { if (ayar.otomatikBolge) "Açık" else "Kapalı" }) {
            ayar.otomatikBolge = !ayar.otomatikBolge
        }
        rKart.addView(eylemSatiri("Altyazı yerini yeniden öğren", "›") {
            getSharedPreferences("bolge", MODE_PRIVATE).edit().clear().apply()
            hataYazisi?.text = "Altyazı yeri, paketi olmayan oyunlarda ilk dakikalarda yeniden öğrenilecek."
        })
        ayarSatiri(rKart, "Konuşmacı renkleri", { if (ayar.konusmaciRenk) "Açık" else "Kapalı" }) {
            ayar.konusmaciRenk = !ayar.konusmaciRenk
        }
        ayarSatiri(rKart, "Bölge üst sınırı", { "%${ayar.bolgeUst}" }) { ayar.bolgeUst += it * 2 }
        ayarSatiri(rKart, "Bölge alt sınırı", { "%${ayar.bolgeAlt}" }) { ayar.bolgeAlt += it * 2 }
        ayarSatiri(rKart, "Bölge sol sınırı", { "%${ayar.bolgeSol}" }) { ayar.bolgeSol += it * 2 }
        ayarSatiri(rKart, "Bölge sağ sınırı", { "%${ayar.bolgeSag}" }) { ayar.bolgeSag += it * 2 }
        ayarSatiri(rKart, "Tanılama modu", { if (ayar.tanilama) "Açık (alan + okunan metin)" else "Kapalı" }) {
            ayar.tanilama = !ayar.tanilama
        }
        ayarSatiri(rKart, "Tarama sıklığı", { "${ayar.aralikMs} ms" }) { ayar.aralikMs += it * 50 }
        ayarSatiri(rKart, "Çeviri kalitesi", { if (ayar.cevrimici) "Yüksek (internet)" else "Çevrimdışı" }) {
            ayar.cevrimici = !ayar.cevrimici
        }
        ayarSatiri(rKart, "PS5 görüntü kalitesi", { if (ayar.ps5Kalite == 0) "720p (hızlı)" else "1080p (net)" }) {
            ayar.ps5Kalite += it
        }
        ayarSatiri(rKart, "Okuma netliği", { if (ayar.netlik == 0) "Hızlı" else "Net" }) { ayar.netlik += it }
        ayarSatiri(rKart, "Harf harf altyazıyı bekle", { if (ayar.bekleOturmasini) "Açık" else "Kapalı" }) {
            ayar.bekleOturmasini = !ayar.bekleOturmasini
        }
        rKart.addView(yazi(
            "Başlatınca 5 sn yeşil çerçeve okunan bölgeyi gösterir; altyazı içinde kalmalı. " +
                "Netlik değişikliği için Durdur → Başlat. TV ekranı modunda Netflix/Disney+ gibi korumalı uygulamalar okunamaz. " +
                "PS5 oyunları için üstten 'Çevrilecek görüntü: PS5' seçin.",
            12f, 500, SOLUK
        ).apply { setPadding(dp(4), dp(10), dp(4), 0) })
        sag.addView(rKart)

        sagSutun = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(sag)
        }
        satir.addView(sagSutun, LinearLayout.LayoutParams(0, -1, 0.56f))

        durumYaz()
        return kok
    }

    // ------------------------------------------------------------------ Bileşenler

    private fun dp(v: Int) = (v * yog).toInt()

    private fun yazi(metin: String, sp: Float, agirlik: Int, renk: Int) = TextView(this).apply {
        text = metin
        textSize = sp
        setTextColor(renk)
        font?.let { typeface = it }
        setFontVariationSettings("'wght' $agirlik")
    }

    private fun zemin(): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(ZEMIN1, Color.rgb(30, 27, 75), ZEMIN2)
    )

    private fun yzAdres() = if (ayar.yzSaglayici == 1) "https://console.anthropic.com/settings/keys" else "https://aistudio.google.com/apikey"

    private fun yzYardim() = if (ayar.yzSaglayici == 1)
        "Claude: 1. QR'ı telefonla okutun, Anthropic hesabı açın, Billing'den az bir kredi yükleyin (yeni hesaplara deneme kredisi verilir).\n" +
            "2. \"Create Key\" ile anahtar alın ve aşağıya yazın. Maliyet çok düşüktür (saatlik oyun ≈ birkaç kuruş).\n" +
            "İpucu: iPhone'daki Google TV uygulamasının klavyesiyle yapıştırabilirsiniz."
    else
        "Gemini: 1. QR'ı telefonla okutun, Google hesabınızla girin, \"Create API key\" deyin (ücretsiz).\n" +
            "2. Anahtarı aşağıya yazın. İpucu: iPhone'daki Google TV uygulamasının klavyesiyle yapıştırabilirsiniz.\n" +
            "Anahtar yoksa ya da kota dolarsa uygulama Google Çeviri ile devam eder."

    private fun geminiYaz() {
        val d = geminiDurum ?: return
        val ad = if (ayar.yzSaglayici == 1) "Claude" else "Gemini"
        when {
            ayar.yzAnahtar.isEmpty() -> { d.text = "$ad anahtarı girilmedi • Şu an Google Çeviri kullanılıyor"; d.setTextColor(SOLUK) }
            ayar.cevirModu == 0 -> { d.text = "Anahtar kayıtlı • Kullanmak için yukarıdan 'Çeviri modu: Yapay zekâ' seçin"; d.setTextColor(SOLUK) }
            else -> { d.text = "Açık ✓  Altyazılar $ad ile çevriliyor (cevap gecikirse yedek çeviri gösterilir)"; d.setTextColor(YESIL) }
        }
    }

    private fun qrKod(metin: String, boyut: Int): android.graphics.Bitmap? = try {
        val m = com.google.zxing.qrcode.QRCodeWriter()
            .encode(metin, com.google.zxing.BarcodeFormat.QR_CODE, boyut, boyut,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width)
            px[y * m.width + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
    } catch (e: Throwable) {
        null
    }

    /** Renkli nokta + tuş adı + açıklama satırı */
    private fun tusAciklama(renk: Int, ad: String, aciklama: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(4), dp(6), 0, dp(6))
            addView(View(this@MainActivity).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(renk) }
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { topMargin = dp(2); rightMargin = dp(12) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(yazi(ad, 15f, 700, YAZI))
                addView(yazi(aciklama, 13f, 500, SOLUK))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

    private fun ustBaslik(): View {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(14))
        }
        l.addView(ImageView(this).apply { setImageResource(R.drawable.uygulama_ikon) },
            LinearLayout.LayoutParams(dp(52), dp(52)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        t.addView(yazi("TV Çeviri", 26f, 800, YAZI))
        t.addView(yazi("Anlık Türkçe Altyazı", 13f, 600, LAVANTA))
        l.addView(t)
        return l
    }

    private fun kart(baslik: String? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(Color.argb(22, 255, 255, 255))
            setStroke(dp(1), Color.argb(34, 255, 255, 255))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        if (baslik != null) addView(yazi(baslik, 15f, 700, LAVANTA).apply { setPadding(dp(2), 0, 0, dp(8)) })
    }

    /** Odaklanınca mor-turkuaz parlayan kenar. */
    private fun odakArkaPlan(yaricap: Float, normalRenk: Int): StateListDrawable {
        val odak = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.argb(90, 124, 58, 237), Color.argb(70, 6, 182, 212))
        ).apply {
            cornerRadius = yaricap
            setStroke(dp(2), Color.rgb(167, 139, 250))
        }
        val normal = GradientDrawable().apply { cornerRadius = yaricap; setColor(normalRenk) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), odak)
            addState(intArrayOf(android.R.attr.state_pressed), odak)
            addState(intArrayOf(), normal)
        }
    }

    private fun dugme(metin: String, birincil: Boolean, tikla: () -> Unit): TextView =
        yazi(metin, 16f, 700, YAZI).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isFocusable = true
            isClickable = true
            background = if (birincil) {
                val r = dp(14).toFloat()
                val odak = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(PEMBE, MOR, TURKUAZ)).apply {
                    cornerRadius = r; setStroke(dp(2), Color.WHITE)
                }
                val normal = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(MOR, MAVI)).apply {
                    cornerRadius = r
                }
                StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), odak)
                    addState(intArrayOf(), normal)
                }
            } else odakArkaPlan(dp(14).toFloat(), Color.argb(40, 255, 255, 255))
            setOnClickListener { tikla() }
        }

    private var oyunSatirlari: LinearLayout? = null
    private var guncellemeKap: LinearLayout? = null

    private fun guncellemeGoster(yeni: Long) {
        val kap = guncellemeKap ?: return
        kap.removeAllViews()
        val k = kart("⬆ Yeni sürüm hazır")
        k.addView(yazi("Derleme $yeni yayında (sizdeki: ${Guncelleme.mevcutSurum(this)}). Ayarlarınız ve PS5 eşleşmeniz korunur.",
            12f, 500, SOLUK).apply { setPadding(dp(4), 0, 0, dp(6)) })
        lateinit var satir: LinearLayout
        satir = eylemSatiri("Şimdi güncelle", "İndir ve kur ›") {
            val deger = satir.getChildAt(1) as TextView
            if (!Guncelleme.izinVarMi(this)) {
                hataYazisi?.text = "Açılan ekranda 'TV Çeviri' için izni açın, sonra geri dönüp tekrar 'Şimdi güncelle'ye basın."
                return@eylemSatiri
            }
            if (CeviriService.calisiyor) runCatching {
                startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_DURDUR))
            }
            deger.text = "İndiriliyor…"
            Guncelleme.indirVeKur(this, { y -> deger.text = "%$y" }) { h -> deger.text = "Tekrar dene ›"; hataYazisi?.text = h }
        }
        k.addView(satir)
        kap.addView(k)
        kap.visibility = View.VISIBLE
    }

    /** "Oyunlarım" satırlarını yeniden çizer (odak aynı satırda kalır). */
    private fun oyunlariCiz(odakId: String? = null) {
        val kap = oyunSatirlari ?: return
        kap.removeAllViews()
        PaketYonetici.tumOyunlar().forEach { b ->
            val ekli = PaketYonetici.ekliMi(b.id)
            lateinit var satir: LinearLayout
            satir = eylemSatiri(b.ad, if (ekli) "✓ Ekli" else "+ Ekle") {
                val degerYazi = satir.getChildAt(1) as TextView
                if (PaketYonetici.ekliMi(b.id)) {
                    PaketYonetici.cikar(b.id)
                    if (ayar.oyunId == b.id) ayar.oyunId = "genel"
                    oyunlariCiz(b.id); oyunSecimiYenile()
                } else {
                    degerYazi.text = "İndiriliyor…"
                    PaketYonetici.ekle(b.id) { hata ->
                        if (hata != null) { degerYazi.text = "Hata"; hataYazisi?.text = hata; return@ekle }
                        // Eklenen oyunu hemen seç ve altyazı bölgesini uygula
                        val p = OyunProfili.bul(b.id)
                        ayar.oyunId = p.id
                        ayar.bolgeAlt = 100; ayar.bolgeUst = p.bolgeUst; ayar.bolgeAlt = p.bolgeAlt
                        oyunlariCiz(b.id); oyunSecimiYenile()
                    }
                }
            }
            satir.tag = b.id
            kap.addView(satir)
            if (b.id == odakId) satir.post { satir.requestFocus() }
        }
    }

    /** Oyun adını sorar, Gemini ile (Google aramalı) paketi oluşturup ekler. */
    private fun yeniOyunSor(durum: TextView) {
        if (ayar.geminiAnahtar.isBlank()) {
            hataYazisi?.text = "Paket oluşturmak için ücretsiz Gemini anahtarı gerekir: Ayarlar > Yapay zekâ kartında " +
                "sağlayıcıyı Gemini seçip QR kodla anahtarı ekleyin (çeviri modu Otomatik kalabilir)."
            return
        }
        val giris = android.widget.EditText(this).apply {
            hint = "Oyunun adı (ör. Red Dead Redemption 2)"
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Hangi oyun?")
            .setMessage("Yapay zekâ internette oyunun adlarını ve terimlerini araştırıp Türkçe paket hazırlar (1-3 dk). Oyunun tam adını yazın.")
            .setView(giris)
            .setPositiveButton("Oluştur") { _, _ ->
                val ad = giris.text.toString().trim()
                if (ad.length < 2) return@setPositiveButton
                durum.text = "Hazırlanıyor…"
                hataYazisi?.text = "\"$ad\" için paket hazırlanıyor, lütfen bekleyin (30-90 sn)…"
                PaketOlusturucu.olustur(ayar.geminiAnahtar, ad, { adim ->
                    durum.text = adim.substring(0, 3)
                    hataYazisi?.text = "\"$ad\": $adim (toplam 1-3 dk)"
                }) { paket, hata ->
                    durum.text = "Yapay zekâ ›"
                    if (paket == null) { hataYazisi?.text = hata; return@olustur }
                    val p = runCatching { PaketYonetici.yerelKaydet(paket) }.getOrNull()
                    if (p == null) { hataYazisi?.text = "Paket kaydedilemedi, tekrar deneyin."; return@olustur }
                    ayar.oyunId = p.id
                    ayar.bolgeAlt = 100; ayar.bolgeUst = p.bolgeUst; ayar.bolgeAlt = p.bolgeAlt
                    hataYazisi?.text = "✓ ${p.ad} paketi hazır: ${p.isimler.size} ad, ${p.sozluk.size} terim. Oyun seçildi."
                    oyunlariCiz(p.id); oyunSecimiYenile()
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
        giris.requestFocus()
    }

    private fun oyunSecimiYenile() {
        bellekBilgisi()
        ayarDegerleri.forEach { (tv, m) -> tv.text = "‹  ${m()}  ›" }
        ayarDegisti()
    }

    /** Etiket + sağda değer; OK ile çalışan satır. */
    private fun eylemSatiri(etiket: String, deger: String, tikla: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            isFocusable = true
            isClickable = true
            background = odakArkaPlan(dp(12).toFloat(), Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
            addView(yazi(etiket, 15f, 600, YAZI), LinearLayout.LayoutParams(0, -2, 1f))
            addView(yazi(deger, 14f, 700, LAVANTA).apply { gravity = Gravity.END })
            setOnClickListener { tikla() }
        }

    /** Etiket + ‹ değer › ; ◀ ▶ ve OK ile değişen ayar satırı. */
    private fun ayarSatiri(kart: LinearLayout, etiket: String, deger: () -> String, degistir: (Int) -> Unit) {
        val degerYazi = yazi("", 14f, 700, YAZI).apply {
            gravity = Gravity.CENTER
            minWidth = dp(150)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(40, 255, 255, 255))
            }
        }
        fun yaz() { degerYazi.text = "‹  ${deger()}  ›" }
        fun uygula(yon: Int) { degistir(yon); yaz(); ayarDegisti() }
        val s = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(10), dp(9))
            isFocusable = true
            isClickable = true
            background = odakArkaPlan(dp(12).toFloat(), Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
            addView(yazi(etiket, 15f, 600, YAZI), LinearLayout.LayoutParams(0, -2, 1f))
            addView(degerYazi)
            setOnClickListener { uygula(1) }
            setOnKeyListener { _: View, kod: Int, olay: KeyEvent ->
                if (olay.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (kod) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { uygula(-1); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { uygula(1); true }
                    else -> false
                }
            }
        }
        yaz()
        ayarDegerleri.add(degerYazi to deger)
        kart.addView(s)
    }

    /** Oyun sahnesini andıran zemin üstünde örnek altyazı: renk/opaklık etkisi görülsün. */
    private fun onizlemeKutusu(): View {
        val zemin = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(70, 110, 150), Color.rgb(200, 170, 120), Color.rgb(40, 60, 40))
            ).apply { cornerRadius = dp(14).toFloat() }
            setPadding(dp(12), dp(34), dp(12), dp(12))
        }
        val ornek = TextView(this).apply {
            text = "Köprüyü geçmeden önce cephaneni kontrol et, karşıda bizi bekliyor olabilirler."
        }
        zemin.addView(ornek, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
        onizleme = ornek
        onizlemeGuncelle()
        return zemin
    }

    private fun onizlemeGuncelle() {
        val o = onizleme ?: return
        // Önizleme kutusu sol sütunun içinde: genişliği ona göre ölçekle
        val kutuGenislik = (resources.displayMetrics.widthPixels * 0.44f).toInt() - dp(100)
        Gorunum.uygula(o, ayar, kutuGenislik)
        o.textSize = ayar.yaziBoyutu * 0.7f // önizleme kutusu küçük: orantılı küçült
    }

    private fun acilisEkrani(): View {
        val kutu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = zemin()
        }
        kutu.addView(ImageView(this).apply { setImageResource(R.drawable.acilis_logo) },
            LinearLayout.LayoutParams(dp(200), dp(200)))
        kutu.addView(yazi("TV Çeviri", 54f, 800, YAZI).apply { gravity = Gravity.CENTER })
        kutu.addView(yazi("Anlık Türkçe Altyazı", 20f, 600, LAVANTA).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(18))
        })
        kutu.addView(yazi("İyi Oyunlar! 🎮", 30f, 800, SARI).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(34))
        })
        kutu.addView(yazi("Mustafa Sabri Doğruyol tarafından yapılmıştır", 15f, 500, SOLUK).apply {
            gravity = Gravity.CENTER
        })
        kutu.addView(yazi("info@msabridogruyol.com", 13f, 500, SOLUK).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0)
        })
        return kutu
    }

    // ------------------------------------------------------------------ Durum

    private fun durumYaz() {
        kisayolYaz()
        val (metin, renk) = when {
            CeviriService.calisiyor && CeviriService.duraklatildi -> "●  DURAKLATILDI" to SARI
            CeviriService.calisiyor -> "●  ÇALIŞIYOR" to YESIL
            else -> "●  Durduruldu" to SOLUK
        }
        durumCip.text = metin
        durumCip.setTextColor(renk)
        durumCip.background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(Color.argb(40, Color.red(renk), Color.green(renk), Color.blue(renk)))
        }
        ps5Durum?.text = when {
            ps5.eslesmisMi -> "Eşleşti ✓  ${ps5.ad.ifEmpty { "PS5" }} (${ps5.adres})"
            else -> "Henüz eşleştirilmedi (PS5 için gerekli)"
        }
        ps5Durum?.setTextColor(if (ps5.eslesmisMi) YESIL else SOLUK)
        val katmanIzni = Settings.canDrawOverlays(this)
        izinYazisi.text = if (katmanIzni) "Ekran üstünde gösterme izni: var ✓"
        else "Ekran üstünde gösterme izni: YOK ✗  (Başlat'a basınca izin ekranı açılır)"
        val hata = Uygulama.sonHata(this)
        hataYazisi?.text = if (hata.isNullOrEmpty()) "" else "Son sorun (fotoğrafını çekip gönderin):\n$hata"
    }

    private fun kisayolYaz() {
        val etkin = KisayolService.etkinMi(this)
        kisayolDurum?.text = if (etkin)
            "Etkin ✓  Her uygulamada ve PS5 oyunlarında kumanda tuşları çalışır."
        else
            "Kapalı ✗  'Kısayolu etkinleştir' → TV Çeviri kumanda kısayolu → Açık."
        if (!tusOgreniliyor) {
            tusDeger?.text = KisayolService.tusAdi(ayar.kisayolTus) + "  ›"
            menuTusDeger?.text = KisayolService.tusAdi(ayar.menuTus) + "  ›"
        }
    }

    /** Ayar değişince önizlemeyi ve çalışan çeviriyi anında güncelle. */
    private fun ayarDegisti() {
        onizlemeGuncelle()
        if (CeviriService.calisiyor) {
            runCatching {
                startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_AYAR_YENILE))
            }
        }
    }

    // ------------------------------------------------------------------ Tuşlar

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EK_OTOMATIK_BASLAT, false) == true && !CeviriService.calisiyor) {
            durumCip.post { baslat() }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val kod = event.keyCode
        // "Tuşu öğret": bir sonraki tuşu kısayol olarak kaydet
        if (tusOgreniliyor) {
            val yasak = kod == KeyEvent.KEYCODE_DPAD_UP || kod == KeyEvent.KEYCODE_DPAD_DOWN ||
                kod == KeyEvent.KEYCODE_DPAD_LEFT || kod == KeyEvent.KEYCODE_DPAD_RIGHT ||
                kod == KeyEvent.KEYCODE_DPAD_CENTER || kod == KeyEvent.KEYCODE_ENTER ||
                kod == KeyEvent.KEYCODE_HOME || kod == KeyEvent.KEYCODE_POWER ||
                kod == KeyEvent.KEYCODE_VOLUME_UP || kod == KeyEvent.KEYCODE_VOLUME_DOWN
            if (event.action == KeyEvent.ACTION_UP) {
                when {
                    kod == KeyEvent.KEYCODE_BACK -> tusOgreniliyor = false
                    yasak -> {
                        (if (ogrenilenTus == 1) tusDeger else menuTusDeger)?.text = "Bu tuş olmaz, başka tuş…"
                        return true
                    }
                    else -> {
                        if (ogrenilenTus == 1) {
                            ayar.kisayolTus = kod
                            if (ayar.menuTus == kod) ayar.menuTus = android.view.KeyEvent.KEYCODE_UNKNOWN
                        } else {
                            ayar.menuTus = kod
                            if (ayar.kisayolTus == kod) ayar.kisayolTus = android.view.KeyEvent.KEYCODE_UNKNOWN
                        }
                        if (ayar.oyunTus == kod) ayar.oyunTus = android.view.KeyEvent.KEYCODE_UNKNOWN
                        tusOgreniliyor = false
                    }
                }
                kisayolYaz()
            }
            return true
        }
        // Sağ sütundayken Geri: uygulamadan çıkma, sol sütuna (Başlat) dön
        if (kod == KeyEvent.KEYCODE_BACK && ::sagSutun.isInitialized) {
            val odak = currentFocus
            if (odak != null && icindeMi(odak, sagSutun)) {
                if (event.action == KeyEvent.ACTION_UP) baslatBtn.requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun icindeMi(v: View, ust: ViewGroup): Boolean {
        var p = v.parent
        while (p != null) {
            if (p === ust) return true
            p = p.parent
        }
        return false
    }

    // ------------------------------------------------------------------ Başlatma

    private fun baslat() {
        if (!Settings.canDrawOverlays(this)) {
            katmanIzniIste()
            return
        }
        if (CeviriService.calisiyor) {
            izinYazisi.text = "Zaten çalışıyor."
            return
        }
        if (ps5.kaynak == 1) {
            if (!ps5.eslesmisMi) {
                izinYazisi.text = "PS5 henüz eşleştirilmedi: kurulum ekranı açılıyor."
                startActivity(Intent(this, Ps5Activity::class.java))
                return
            }
            // PS5 modunda ekran kaydı izni gerekmez: görüntü ağdan gelir
            try {
                startForegroundService(Intent(this, CeviriService::class.java).putExtra(CeviriService.EK_KAYNAK, 1))
            } catch (t: Throwable) {
                Uygulama.hataKaydet(this, "Çeviri hizmeti başlatılamadı", t)
                durumYaz()
                return
            }
            moveTaskToBack(true)
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), IZIN_KODU)
        } catch (e: ActivityNotFoundException) {
            izinYazisi.text = "Bu TV ekran kaydı izin penceresini açamadı (ekran yakalama desteklenmiyor)."
        }
    }

    private fun katmanIzniIste() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (e2: Exception) {
                izinYazisi.text = "İzin ekranı açılamadı. Ayarlar → Uygulamalar → Özel uygulama erişimi → " +
                    "'Diğer uygulamaların üzerinde göster' → TV Çeviri → Açık."
            }
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IZIN_KODU) return
        if (resultCode != RESULT_OK || data == null) {
            izinYazisi.text = "Ekran kaydı izni verilmedi. Çeviri için gerekli."
            return
        }
        val i = Intent(this, CeviriService::class.java)
            .putExtra(CeviriService.EK_KOD, resultCode)
            .putExtra(CeviriService.EK_VERI, data)
        try {
            startForegroundService(i)
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Çeviri hizmeti başlatılamadı", t)
            durumYaz()
            return
        }
        // Kullanıcıyı önceki uygulamaya / ana ekrana bırak
        moveTaskToBack(true)
    }
}
