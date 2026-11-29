package com.msabri.tvceviri

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Kumandayla kullanılan ana ekran: başlat/durdur ve ayarlar. ◀ ▶ tuşlarıyla değer değişir. */
class MainActivity : Activity() {

    companion object {
        /** Kumanda kısayolu, çeviri kapalıyken uygulamayı açıp doğrudan başlatmak için kullanır */
        const val EK_OTOMATIK_BASLAT = "otomatik_baslat"
    }

    private val IZIN_KODU = 42
    private lateinit var ayar: Ayarlar
    private lateinit var durum: TextView
    private var hataYazisi: TextView? = null
    private var kisayolDurum: TextView? = null
    private var tusButonu: Button? = null
    private var tusOgreniliyor = false
    private val ayarSatirlari = mutableListOf<Pair<Button, () -> String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ayar = Ayarlar(this)

        val kok = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(80, 48, 80, 48)
            setBackgroundColor(Color.rgb(16, 22, 34))
        }
        kok.addView(TextView(this).apply {
            text = "TV Çeviri"
            textSize = 34f
            setTextColor(Color.WHITE)
        })
        durum = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.rgb(176, 190, 210))
            setPadding(0, 8, 0, 24)
        }
        kok.addView(durum)

        val baslat = buton("▶  Çeviriyi başlat") { baslat() }
        kok.addView(baslat)
        kok.addView(buton("■  Durdur") {
            startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_DURDUR))
            durum.postDelayed({ durumYaz() }, 400)
        })

        // ---------------- Kumanda kısayolu
        baslik(kok, "Kumanda kısayolu")
        kisayolDurum = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.rgb(176, 190, 210))
            setPadding(0, 0, 0, 10)
        }
        kok.addView(kisayolDurum)
        kok.addView(buton("⚙  Kısayolu etkinleştir (Erişilebilirlik ayarlarını açar)") {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                durum.text = "Ayarlar açılamadı. Ayarlar → Sistem → Erişilebilirlik → TV Çeviri kumanda kısayolu → Açık"
            }
        })
        tusButonu = buton("") {
            tusOgreniliyor = true
            tusButonu?.text = "▶  Şimdi kumandada kullanmak istediğiniz tuşa basın…  (iptal: Geri)"
        }
        kok.addView(tusButonu)
        kisayolYaz()

        // ---------------- Görünüm (canlı önizlemeli)
        baslik(kok, "Altyazı görünümü  (seçip ◀ ▶ ile değiştirin, önizleme anında güncellenir)")
        onizlemeKur(kok)
        ayarSatiri(kok, { "Yazı boyutu: ${ayar.yaziBoyutu}" }) { ayar.yaziBoyutu += it * 2 }
        ayarSatiri(kok, { "Yazı rengi: ${Gorunum.renkAdi(ayar)}" }) { ayar.yaziRengi += it }
        ayarSatiri(kok, { "Yazı kalınlığı: " + if (ayar.kalinYazi) "Kalın" else "Normal" }) {
            ayar.kalinYazi = !ayar.kalinYazi
        }
        ayarSatiri(kok, { "Arka plan rengi: ${Gorunum.arkaAdi(ayar)}" }) { ayar.arkaRengi += it }
        ayarSatiri(kok, {
            "Arka plan opaklığı: %${ayar.arkaOpaklik}" + when (ayar.arkaOpaklik) {
                0 -> "  (tamamen saydam)"; 100 -> "  (tamamen dolu)"; else -> ""
            }
        }) { ayar.arkaOpaklik += it * 10 }
        ayarSatiri(kok, { "Yazı gölgesi/kenarı: " + if (ayar.golge) "Açık" else "Kapalı" }) {
            ayar.golge = !ayar.golge
        }
        ayarSatiri(kok, { "En fazla satır: ${ayar.maksSatir}" }) { ayar.maksSatir += it }
        ayarSatiri(kok, { "Şerit genişliği: ekranın %${ayar.seritGenislik}'i" }) { ayar.seritGenislik += it * 5 }
        ayarSatiri(kok, {
            "Çeviri konumu: " + if (ayar.konum == 0) "altyazının hemen üstü" else "ekranın tepesi"
        }) { ayar.konum += it }
        ayarSatiri(kok, { "İngilizce aslını da göster: " + if (ayar.orijinaliGoster) "Açık" else "Kapalı" }) {
            ayar.orijinaliGoster = !ayar.orijinaliGoster
        }
        kok.addView(buton("↺  Görünümü varsayılana döndür") {
            ayar.yaziBoyutu = 28; ayar.yaziRengi = 0; ayar.kalinYazi = true; ayar.arkaRengi = 0
            ayar.arkaOpaklik = 75; ayar.golge = true; ayar.maksSatir = 3; ayar.seritGenislik = 80
            ayar.konum = 0; ayar.orijinaliGoster = false
            ayarSatirlari.forEach { (b, m) -> b.text = "◀  " + m() + "  ▶" }
            ayarDegisti()
        })

        // ---------------- Okuma
        baslik(kok, "Okuma ayarları")
        ayarSatiri(kok, { "Altyazı bölgesi üst sınırı: ekranın %${ayar.bolgeUst}'i" }) { ayar.bolgeUst += it * 2 }
        ayarSatiri(kok, { "Altyazı bölgesi alt sınırı: ekranın %${ayar.bolgeAlt}'i" }) { ayar.bolgeAlt += it * 2 }
        ayarSatiri(kok, { "Tarama sıklığı: ${ayar.aralikMs} ms  (kısa = hızlı tepki, uzun = TV daha rahat)" }) {
            ayar.aralikMs += it * 50
        }
        ayarSatiri(kok, {
            "Okuma netliği: " + if (ayar.netlik == 0) "Hızlı (önerilen)" else "Net (küçük altyazılar için, TV'yi biraz daha yorar)"
        }) { ayar.netlik += it }
        ayarSatiri(kok, {
            "Harf harf yazılan altyazıda bitmesini bekle: " + if (ayar.bekleOturmasini) "Açık" else "Kapalı"
        }) { ayar.bekleOturmasini = !ayar.bekleOturmasini }

        hataYazisi = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.rgb(255, 138, 128))
            setPadding(0, 24, 0, 0)
        }
        kok.addView(hataYazisi)

        kok.addView(TextView(this).apply {
            textSize = 16f
            setTextColor(Color.rgb(150, 165, 185))
            setPadding(0, 28, 0, 0)
            text = "Kullanım: Başlat'a basın, ekran kaydına izin verin, sonra YouTube veya oyununuza geçin. " +
                "Başlangıçta 5 saniye yeşil çerçeve, okunan bölgeyi gösterir; altyazı çerçevenin içinde kalmalı. " +
                "Bölge, yazı boyutu ve konum ayarları çalışırken de anında uygulanır; " +
                "netlik ayarı için Durdur → Başlat yapın.\n" +
                "Not: Netflix, Disney+ gibi şifreli uygulamalar ekran kaydına izin vermez. " +
                "PS5 (HDMI) desteği bir sonraki sürümde gelecek."
        })

        kok.addView(TextView(this).apply {
            text = "Mustafa Sabri Doğruyol tarafından yapılmıştır  •  İyi Oyunlar! 🎮"
            textSize = 16f
            setTextColor(Color.rgb(255, 235, 59))
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 8)
        })

        val ayarEkrani = ScrollView(this).apply { addView(kok) }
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
                    baslat.requestFocus()
                }
            }
            acilis.isFocusable = true
            acilis.requestFocus()
            acilis.setOnKeyListener { _, _, olay -> if (olay.action == KeyEvent.ACTION_UP) gec(); true }
            acilis.postDelayed({ gec() }, 2000)
        } else {
            setContentView(ayarEkrani)
            baslat.requestFocus()
            if (otomatik) baslat.post { baslat() }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    override fun onResume() {
        super.onResume()
        durumYaz()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EK_OTOMATIK_BASLAT, false) == true && !CeviriService.calisiyor) {
            durum.post { baslat() }
        }
    }

    /** "Tuşu öğret": bir sonraki tuşu kısayol olarak kaydet. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!tusOgreniliyor) return super.dispatchKeyEvent(event)
        val kod = event.keyCode
        val yasak = kod == KeyEvent.KEYCODE_DPAD_UP || kod == KeyEvent.KEYCODE_DPAD_DOWN ||
            kod == KeyEvent.KEYCODE_DPAD_LEFT || kod == KeyEvent.KEYCODE_DPAD_RIGHT ||
            kod == KeyEvent.KEYCODE_DPAD_CENTER || kod == KeyEvent.KEYCODE_ENTER ||
            kod == KeyEvent.KEYCODE_HOME || kod == KeyEvent.KEYCODE_POWER ||
            kod == KeyEvent.KEYCODE_VOLUME_UP || kod == KeyEvent.KEYCODE_VOLUME_DOWN
        if (event.action == KeyEvent.ACTION_UP) {
            if (kod == KeyEvent.KEYCODE_BACK) {
                tusOgreniliyor = false
            } else if (yasak) {
                tusButonu?.text = "▶  Bu tuş kullanılamaz (yön/OK/ses). Başka bir tuşa basın…  (iptal: Geri)"
                return true
            } else {
                ayar.kisayolTus = kod
                tusOgreniliyor = false
            }
            kisayolYaz()
        }
        return true
    }

    private fun kisayolYaz() {
        val etkin = KisayolService.etkinMi(this)
        kisayolDurum?.text = if (etkin)
            "Etkin ✓  Herhangi bir uygulamada ${KisayolService.tusAdi(ayar.kisayolTus)}'a basınca çeviri açılır/kapanır."
        else
            "Kapalı ✗  Etkinleştirmek için alttaki düğme → 'TV Çeviri kumanda kısayolu' → Açık."
        tusButonu?.text = "⌨  Kısayol tuşu: ${KisayolService.tusAdi(ayar.kisayolTus)}  (değiştirmek için OK)"
    }

    private fun durumYaz() {
        kisayolYaz()
        val katmanIzni = Settings.canDrawOverlays(this)
        durum.text = buildString {
            append(
                when {
                    CeviriService.calisiyor && CeviriService.duraklatildi -> "Durum: DURAKLATILDI (kısayol tuşuyla açın)"
                    CeviriService.calisiyor -> "Durum: ÇALIŞIYOR"
                    else -> "Durum: durduruldu"
                }
            )
            append("   •   Ekran üstünde gösterme izni: ")
            append(if (katmanIzni) "var ✓" else "YOK ✗")
        }
        val hata = Uygulama.sonHata(this)
        hataYazisi?.text = if (hata.isNullOrEmpty()) "" else "Son sorun (fotoğrafını çekip gönderin):\n$hata"
    }

    private fun acilisEkrani(): View {
        val kutu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(13, 71, 161), Color.rgb(21, 101, 192), Color.rgb(10, 40, 90))
            )
        }
        val yogunluk = resources.displayMetrics.density
        kutu.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.acilis_logo)
            layoutParams = LinearLayout.LayoutParams((220 * yogunluk).toInt(), (220 * yogunluk).toInt())
        })
        kutu.addView(TextView(this).apply {
            text = "TV Çeviri"
            textSize = 52f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        kutu.addView(TextView(this).apply {
            text = "İyi Oyunlar! 🎮"
            textSize = 30f
            setTextColor(Color.rgb(255, 235, 59))
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 40)
        })
        kutu.addView(TextView(this).apply {
            text = "Mustafa Sabri Doğruyol tarafından yapılmıştır"
            textSize = 18f
            setTextColor(Color.rgb(200, 215, 240))
            gravity = Gravity.CENTER
        })
        return kutu
    }

    private fun baslik(kok: LinearLayout, yazi: String) {
        kok.addView(TextView(this).apply {
            text = yazi
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, 32, 0, 8)
        })
    }

    private var onizleme: TextView? = null

    /** Oyun sahnesini andıran zemin üstünde örnek altyazı: renk/opaklık etkisi görülsün. */
    private fun onizlemeKur(kok: LinearLayout) {
        val zemin = android.widget.FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(70, 110, 150), Color.rgb(200, 170, 120), Color.rgb(40, 60, 40))
            ).apply { cornerRadius = 14f }
            setPadding(24, 40, 24, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
        }
        val ornek = TextView(this).apply {
            text = "Köprüyü geçmeden önce cephaneni kontrol et, karşıda bizi bekliyor olabilirler."
        }
        zemin.addView(ornek, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        ))
        kok.addView(zemin)
        onizleme = ornek
        onizlemeGuncelle()
    }

    private fun onizlemeGuncelle() {
        val o = onizleme ?: return
        // Önizleme kutusu ekrandan dar: genişliği o kutuya göre ölçekle
        val kutuGenislik = resources.displayMetrics.widthPixels - 160 - 48
        Gorunum.uygula(o, ayar, kutuGenislik)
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

    private fun baslat() {
        if (!Settings.canDrawOverlays(this)) {
            katmanIzniIste()
            return
        }
        if (CeviriService.calisiyor) {
            durum.text = "Zaten çalışıyor. Ayarları uygulamak için önce Durdur'a basın."
            return
        }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), IZIN_KODU)
        } catch (e: ActivityNotFoundException) {
            durum.text = "Bu TV ekran kaydı izin penceresini açamadı. (Hata: ekran yakalama desteklenmiyor)"
        }
    }

    private fun katmanIzniIste() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (e2: Exception) {
                durum.text = "İzin ekranı açılamadı. Ayarlar → Uygulamalar → Özel uygulama erişimi → " +
                    "'Diğer uygulamaların üzerinde göster' → TV Çeviri → Açık yapın."
            }
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IZIN_KODU) return
        if (resultCode != RESULT_OK || data == null) {
            durum.text = "Ekran kaydı izni verilmedi. Çeviri için gerekli."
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

    private fun buton(yazi: String, tikla: () -> Unit): Button = Button(this).apply {
        text = yazi
        textSize = 20f
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(Color.WHITE)
        background = arkaPlan()
        setPadding(32, 18, 32, 18)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 10 }
        setOnClickListener { tikla() }
    }

    /** Odaklanınca ◀ ▶ ile değeri değiştiren ayar satırı. OK tuşu da ileri alır. */
    private fun ayarSatiri(kok: LinearLayout, metin: () -> String, degistir: (Int) -> Unit) {
        lateinit var b: Button
        fun uygula(yon: Int) {
            degistir(yon)
            b.text = "◀  " + metin() + "  ▶"
            ayarDegisti()
        }
        b = buton("") { uygula(1) }
        b.text = "◀  " + metin() + "  ▶"
        b.setOnKeyListener { _: View, kod: Int, olay: KeyEvent ->
            if (olay.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (kod) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { uygula(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { uygula(1); true }
                else -> false
            }
        }
        ayarSatirlari.add(b to metin)
        kok.addView(b)
    }

    private fun arkaPlan(): StateListDrawable {
        fun kutu(renk: Int, kenar: Int) = GradientDrawable().apply {
            cornerRadius = 14f
            setColor(renk)
            setStroke(4, kenar)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), kutu(Color.rgb(25, 118, 210), Color.WHITE))
            addState(intArrayOf(), kutu(Color.rgb(36, 46, 64), Color.rgb(36, 46, 64)))
        }
    }
}
