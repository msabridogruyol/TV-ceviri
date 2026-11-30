package com.msabri.tvceviri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.LruCache
import android.view.WindowManager
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs

/**
 * Ekranı yakalar -> altyazı bölgesini keser -> OCR -> İngilizce→Türkçe -> Katman'da gösterir.
 *
 * TV'yi yormamak için:
 *  • Ekran sürekli kopyalanmaz; yalnızca tarama anında bir kare alınır (isteğe bağlı yakalama).
 *  • Görüntü belleği her seferinde yeniden ayrılmaz, aynı bitmap'ler kullanılır.
 *  • Altyazı bölgesi değişmediyse OCR hiç çalıştırılmaz.
 *  • Aynı anda tek OCR ve tek çeviri çalışır; araya gelen yeni metin sıraya değil, en sona yazılır.
 *  • Tarama iş parçacığı düşük öncelikte çalışır; video/oyun önceliklidir.
 *
 * Durum değişkenleri yalnızca ana iş parçacığında değiştirilir (ML Kit dinleyicileri de oradadır).
 */
class CeviriService : Service() {

    companion object {
        const val EYLEM_DURDUR = "durdur"
        const val EYLEM_AYAR_YENILE = "ayar_yenile"
        const val EYLEM_ACKAPA = "ac_kapa"
        /** Yeşil tuş: o anki ekranın tamamını çevir / çevirileri kapat */
        const val EYLEM_SAYFA = "sayfa"
        const val EYLEM_GECMIS = "gecmis"
        const val EK_OTOMATIK = "otomatik"
        private const val SAYFA_SURESI_MS = 20_000L
        /** "AD: konuşma" biçimi (ad en çok 3 kelime, büyük harfle başlar) */
        private val KONUSMACI = Regex("^([A-ZÇĞİÖŞÜ][\\p{L}.'’-]*(?: [A-ZÇĞİÖŞÜ][\\p{L}.'’-]*){0,2}):\\s+(.+)$")
        const val EK_KOD = "kod"
        const val EK_VERI = "veri"
        /** 0 = TV ekranı, 1 = PS5 (Remote Play) */
        const val EK_KAYNAK = "kaynak"
        private const val KANAL = "ceviri"
        private const val KAYBOLMA_MS = 1500L      // altyazı kaybolunca şeridin gizlenme süresi
        private const val ZORUNLU_OCR_MS = 3000L   // görüntü aynı görünse de en az bu sıklıkla oku
        private const val KARE_BEKLEME_MS = 2000L  // isteğe bağlı yakalama çalışmazsa sürekli moda geç
        private const val MAKS_METIN = 400
        @Volatile var calisiyor = false
        /** Kumanda kısayoluyla geçici olarak kapatıldı (hizmet açık, okuma durdu) */
        @Volatile var duraklatildi = false
        /** Önbellekte "bu metin İngilizce değil, çevirme" işareti */
        private const val ATLA = "\u0000"
        private val SIK_INGILIZCE = hashSetOf(
            "the", "you", "to", "is", "and", "a", "of", "i", "it", "we", "your", "my", "me", "this", "that",
            "in", "on", "for", "are", "be", "do", "don't", "i'm", "it's", "you're", "what", "get", "go", "have",
            "with", "not", "can", "will", "just", "here", "there", "now", "out", "up", "all", "he", "she", "they"
        )
    }

    private val ana = Handler(Looper.getMainLooper())
    private var isci: HandlerThread? = null
    private var isciHandler: Handler? = null

    private var projeksiyon: MediaProjection? = null
    private var sanalEkran: VirtualDisplay? = null
    private var okuyucu: ImageReader? = null
    private var katman: Katman? = null
    private lateinit var ayar: Ayarlar

    private var tanima: TextRecognizer? = null
    private var cevirmen: Translator? = null
    private var dilTanima: LanguageIdentifier? = null
    @Volatile private var modelHazir = false

    private var ekranG = 0
    private var ekranY = 0
    private var yakalaG = 0
    private var yakalaY = 0

    // --- İşçi iş parçacığı durumu ---
    @Volatile private var mesgul = false          // OCR sürüyor
    @Volatile private var kareBekleniyor = false  // bir kare istendi, gelmedi
    private var kareIstemeZamani = 0L
    private var surekliMod = false                // bazı TV'lerde isteğe bağlı yakalama çalışmazsa
    private var tamBitmap: Bitmap? = null
    private var seritBitmap: Bitmap? = null
    private var seritTuval: Canvas? = null
    private var oncekiImza: IntArray? = null
    private var sonOcrZamani = 0L
    @Volatile private var cerceveBitis = 0L

    // --- Ana iş parçacığı durumu ---
    private var sonNormal = ""        // ekranda gösterilen cümlenin sade hali
    private var sonGorulme = 0L
    private var sonOcrBos = true
    private var adayNormal: String? = null   // "oturmasını bekle" için
    private var adayMetin: String? = null
    private var ceviriSuruyor = false
    private var bekleyenMetin: String? = null
    private var siyahSayac = 0
    private var drmUyarildi = false
    private var ceviriHatasiGosterildi = false
    private val onbellek = LruCache<String, String>(400)

    private var ekranKapaliAlici: BroadcastReceiver? = null
    private var ps5: Ps5Baglanti? = null
    // Sayfa çevirisi (yeşil tuş)
    @Volatile private var sayfaIstek = false      // bir sonraki kare tam ekran okunacak
    @Volatile private var sayfaKaresi = false     // şu an işlenen kare sayfa karesi
    @Volatile private var kesifIstek = false      // altyazı yeri öğrenmek için sessiz tam ekran okuma
    @Volatile private var kesifKaresi = false
    private var ogrenme: BolgeOgrenme? = null
    private var ogrenmeOyun: String? = null
    private var ogrenmeBitis = 0L
    private var sayfaGosteriliyor = false
    private var sayfaKatman: MenuKatman? = null
    private var ceviriNesli = 0
    private var gosterimZamani = 0L
    private var sonOkunan = ""
    private var sonOcrSure = 0L
    private var sonCeviriBilgi = ""
    /** Yapay zekâ çevirisine bağlam olarak verilen son İngilizce altyazılar */
    private val gecmis = ArrayDeque<String>()
    private val geminiOnbellek = LruCache<String, List<String>>(300)
    private var bellek: CeviriBellegi? = null
    private var bellekOyun = ""

    /** Seçili oyunun kalıcı çeviri belleği (oyun değişirse yenisi yüklenir). */
    // ------------------------------------------------------------------ Geçmiş ve telefondan düzeltme

    private val gecmisListe = ArrayDeque<Pair<String, String>>()   // (ingilizce, türkçe), en yeni başta
    private var duzeltme: Duzeltmeler? = null
    private var sunucu: DuzeltmeSunucu? = null
    private var gecmisKatman: GecmisKatman? = null
    private val gecmisKapat = Runnable { gecmisKatman?.kapat() }

    private fun duz(): Duzeltmeler {
        val d = duzeltme
        if (d != null && d.oyunId == ayar.oyunId) return d
        return Duzeltmeler(this, ayar.oyunId).also { duzeltme = it }
    }

    private fun gecmiseEkle(en: String, tr: String) {
        if (en.isBlank() || tr.isBlank()) return
        synchronized(gecmisListe) {
            gecmisListe.removeAll { it.first == en }
            gecmisListe.addFirst(en to tr)
            while (gecmisListe.size > 30) gecmisListe.removeLast()
        }
    }

    private fun sunucuyuBaslat() {
        if (sunucu != null) return
        sunucu = DuzeltmeSunucu(
            gecmis = { synchronized(gecmisListe) { gecmisListe.toList() } },
            depo = { duz() },
            oyunAdi = { OyunProfili.bul(ayar.oyunId).ad },
            kaydedildi = { en, tr ->
                ana.post {
                    gecmiseEkle(en, tr)
                    onbellek.evictAll(); geminiOnbellek.evictAll()
                    sonNormal = ""; oncekiImza = null   // ekrandaki altyazı düzeltilmiş hâliyle yeniden çizilsin
                    katman?.bilgi("✓ Düzeltme kaydedildi")
                    ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 1500)
                }
            }
        ).also { runCatching { it.baslat() } }
    }

    /** Mavi tuş: son altyazılar + düzeltme QR'ı (tekrar basınca ya da 20 sn sonra kapanır). */
    private fun gecmisTusu() {
        if (!calisiyor) return
        val k = gecmisKatman ?: GecmisKatman(this).also { gecmisKatman = it }
        if (k.acik) { k.kapat(); ana.removeCallbacks(gecmisKapat); return }
        sunucuyuBaslat()
        val adres = sunucu?.adres
        val qr = adres?.let { Qr.bitmap(it, 300) }
        k.goster(synchronized(gecmisListe) { gecmisListe.toList() }, qr, adres)
        ana.removeCallbacks(gecmisKapat)
        ana.postDelayed(gecmisKapat, 20_000)
    }

    private fun bellek(): CeviriBellegi {
        val oyun = ayar.oyunId
        val b = bellek
        if (b != null && bellekOyun == oyun) return b
        bellekOyun = oyun
        return CeviriBellegi(this, oyun).also { it.yukle(); bellek = it }
    }
    private var gosterilenUzunluk = 0
    private var yerinde: YerindeKatman? = null
    @Volatile private var sonSeritUst = 0
    /** OCR satırı: metin + şerit içindeki konumu */
    private data class Satir(val metin: String, val kutu: android.graphics.Rect)
    /** Ekranın bir bölümündeki altyazı (bölünmüş ekranda sol/sağ ayrı) */
    private data class Grup(val metin: String, val alan: android.graphics.Rect, val yarim: Boolean)
    private var adayGruplar: List<Grup> = emptyList()
    private var ps5Modu = false
    @Volatile private var yuvKare = false
    private var sonBolge = -1

    override fun onBind(intent: Intent?): IBinder? = null

    // ------------------------------------------------------------------ Başlatma

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            EYLEM_DURDUR -> { stopSelf(); return START_NOT_STICKY }
            EYLEM_AYAR_YENILE -> { ayarlariUygula(); return START_NOT_STICKY }
            EYLEM_ACKAPA -> { acKapa(); return START_NOT_STICKY }
            EYLEM_SAYFA -> { sayfaTusu(); return START_NOT_STICKY }
            EYLEM_GECMIS -> { gecmisTusu(); return START_NOT_STICKY }
        }
        if (calisiyor) return START_NOT_STICKY

        ps5Modu = intent?.getIntExtra(EK_KAYNAK, 0) == 1
        otomatikMod = ps5Modu && intent?.getBooleanExtra(EK_OTOMATIK, false) == true
        try {
            onPlanaGec()
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Hizmet başlatılamadı", t)
            stopSelf(); return START_NOT_STICKY
        }

        val kod = intent?.getIntExtra(EK_KOD, 0) ?: 0
        val veri: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EK_VERI, Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(EK_VERI)
        if (veri == null && !ps5Modu) {
            Uygulama.mesajKaydet(this, "Ekran kaydı izni alınamadı, tekrar Başlat'a basın.")
            stopSelf(); return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            Uygulama.mesajKaydet(this, "'Diğer uygulamaların üzerinde göster' izni kapalı.")
            stopSelf(); return START_NOT_STICKY
        }

        duraklatildi = false
        ayar = Ayarlar(this)
        sonBolge = listOf(ayar.bolgeUst, ayar.bolgeAlt, ayar.bolgeSol, ayar.bolgeSag, if (ayar.tanilama) 1 else 0).hashCode()
        ekranOlcusu()

        try {
            katman = Katman(this, ekranY).also {
                it.kur(ayar)
                // Otomatik başlatmada sessiz: TV'de başka bir şey izlenirken ekrana yazı/çerçeve çıkmasın
                if (!otomatikMod) it.bilgi("TV Çeviri başladı • Türkçe paket hazırlanıyor…")
            }
            if (!otomatikMod) cerceveyiGoster(5000)
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Ekran üstü şerit açılamadı", t)
            stopSelf(); return START_NOT_STICKY
        }

        isci = HandlerThread("tarama", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() }
        isciHandler = Handler(isci!!.looper)

        motorlariHazirla()
        if (ps5Modu) {
            ps5BaglantisiniBaslat()
        } else if (veri == null || !yakalamayiBaslat(kod, veri)) {
            stopSelf(); return START_NOT_STICKY
        }
        ekranKapaninca()
        calisiyor = true
        Uygulama.hatayiTemizle(this)
        return START_NOT_STICKY
    }

    private fun onPlanaGec() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(KANAL, "Çeviri", NotificationManager.IMPORTANCE_LOW))
        val durdur = PendingIntent.getService(
            this, 1, Intent(this, CeviriService::class.java).setAction(EYLEM_DURDUR),
            PendingIntent.FLAG_IMMUTABLE
        )
        val bildirim = Notification.Builder(this, KANAL)
            .setContentTitle("TV Çeviri çalışıyor")
            .setContentText(if (ps5Modu) "PS5 altyazıları Türkçeye çevriliyor" else "Altyazılar Türkçeye çevriliyor")
            .setSmallIcon(R.drawable.ikon)
            .addAction(Notification.Action.Builder(null, "Durdur", durdur).build())
            .setOngoing(true)
            .build()
        if (ps5Modu) {
            // PS5 modunda ekran kaydı yok: ağdan görüntü alınıyor
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, bildirim, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(1, bildirim)
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, bildirim, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, bildirim)
        }
    }

    private fun ekranOlcusu() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            ekranG = b.width(); ekranY = b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            ekranG = m.widthPixels; ekranY = m.heightPixels
        }
        if (ekranG <= 0 || ekranY <= 0) { ekranG = 1920; ekranY = 1080 }
        if (ps5Modu) {
            // PS5 görüntüsü sabit 1280x720 gelir; bölge yüzdeleri aynen geçerlidir (ikisi de 16:9)
            if (ayar.ps5Kalite == 1) { yakalaG = 1920; yakalaY = 1080 } else { yakalaG = 1280; yakalaY = 720 }
            return
        }
        val hedef = if (ayar.netlik == 1) 1920 else 1280
        yakalaG = minOf(hedef, ekranG)
        yakalaY = (ekranY.toLong() * yakalaG / ekranG).toInt()
    }

    private fun cerceveyiGoster(sure: Long) {
        katman?.cerceveGoster(ayar.bolgeUst, ayar.bolgeAlt, ayar.bolgeSol, ayar.bolgeSag)
        // Tanılama modunda çerçeve sürekli görünür ve okumayı durdurmaz
        if (ayar.tanilama) { cerceveBitis = 0L; tanilamaYaz(); return }
        cerceveBitis = SystemClock.uptimeMillis() + sure
        ana.postDelayed({
            if (ayar.tanilama) return@postDelayed
            katman?.cerceveGizle()
            if (sonNormal.isEmpty() && modelHazir) katman?.gizle()
        }, sure)
    }

    private fun ayarlariUygula() {
        if (calisiyor) onYukle()
        if (!calisiyor) return
        try {
            katman?.yenile(ayar)
            // Yeşil çerçeveyi yalnızca okuma bölgesi değiştiyse göster (renk vb. değişiminde değil)
            val bolge = listOf(ayar.bolgeUst, ayar.bolgeAlt, ayar.bolgeSol, ayar.bolgeSag, if (ayar.tanilama) 1 else 0).hashCode()
            if (bolge != sonBolge) {
                sonBolge = bolge
                if (!ayar.tanilama) { katman?.tanilama(null); katman?.cerceveGizle() }
                cerceveyiGoster(3000)
                oncekiImza = null // yeni bölge: yeniden oku
            }
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Ayar uygulanamadı", t)
        }
    }

    private fun ekranKapaninca() {
        // TV bekleme moduna geçince boşuna çalışmasın
        // PS5 modunda "TV açılınca hazır" açıksa kapanmaz: uyur, ekran açılınca yeniden bağlanır
        val alici = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val uyuyabilir = ps5Modu && ayar.otomatikBaslat
                when (i?.action) {
                    Intent.ACTION_SCREEN_OFF -> if (uyuyabilir) uyu() else stopSelf()
                    Intent.ACTION_SCREEN_ON -> if (uyuyabilir) uyan()
                }
            }
        }
        val filtre = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(alici, filtre, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(alici, filtre)
        ekranKapaliAlici = alici
    }

    // ------------------------------------------------------------------ Motorlar

    /** Google bağlantısını sıcak tut: uzun sessizlikten sonraki ilk altyazıda bağlantı kurulumu beklenmesin. */
    private val sicakTut = object : Runnable {
        override fun run() {
            if (!calisiyor) return
            if (!uyuyor && !duraklatildi && ayar.cevrimici) CevrimiciCeviri.sicakTut()
            ana.postDelayed(this, 45_000)
        }
    }

    /** Oyunun hafızası, düzeltmeleri ve ad listesi ilk altyazıdan ÖNCE yüklensin (ilk satırda disk beklenmesin). */
    private fun onYukle() {
        runCatching {
            bellek(); duz()
            val profil = OyunProfili.bul(ayar.oyunId)
            Thread { runCatching { IsimKoruma.maskele("warm up", profil) } }.start()
        }
    }

    private fun motorlariHazirla() {
        GenelPaket.hazirla(this)
        if (ayar.cevrimici) CevrimiciCeviri.isit()
        ana.removeCallbacks(sicakTut); ana.postDelayed(sicakTut, 45_000)
        onYukle()
        tanima = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        dilTanima = runCatching { LanguageIdentification.getClient() }.getOrNull()
        cevirmen = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.TURKISH)
                .build()
        )
        modeliIndir(1)
    }

    /** Türkçe paketi indirir; internet yoksa 30 sn'de bir yeniden dener. */
    private fun modeliIndir(deneme: Int) {
        val c = cevirmen ?: return
        c.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                if (!calisiyor && deneme > 1) return@addOnSuccessListener
                modelHazir = true
                katman?.bilgi("Hazır ✓ Altyazı bekleniyor…")
                ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 2500)
            }
            .addOnFailureListener { e ->
                katman?.bilgi("Türkçe paket inemedi (deneme $deneme). İnterneti kontrol edin, 30 sn sonra tekrar denenecek.")
                if (deneme == 1) Uygulama.hataKaydet(this, "Türkçe paket indirilemedi", e)
                ana.postDelayed({ if (cevirmen != null) modeliIndir(deneme + 1) }, 30_000)
            }
    }

    // ------------------------------------------------------------------ Yakalama

    private fun ps5BaglantisiniBaslat() {
        val h = isciHandler ?: return
        surekliMod = true // PS5 kareleri sürekli akar; ekran kopyası açılıp kapanmaz
        val b = Ps5Baglanti(Ps5Kayit(this), ayar.ps5Kalite == 1, h, object : Ps5Baglanti.Dinleyici {
            override fun durum(mesaj: String, hata: Boolean) {
                if (!calisiyor) return
                // Otomatik modda bağlantı hataları gösterilmez (PS5 kapalı olabilir, açılınca kendiliğinden bağlanır)
                if (otomatikMod && hata) return
                katman?.bilgi(mesaj)
                // Başarılı durum mesajını kısa süre sonra gizle (altyazı gelirse zaten değişir)
                ana.postDelayed({ if (sonNormal.isEmpty() && !hata) katman?.gizle() }, 3000)
            }

            override fun okuyucuHazir(okuyucu: ImageReader, yuvMu: Boolean) {
                yuvKare = yuvMu
                okuyucu.setOnImageAvailableListener({ r -> kareGeldi(r) }, h)
                this@CeviriService.okuyucu = okuyucu
            }

            override fun bitti(mesaj: String) {
                Uygulama.mesajKaydet(this@CeviriService, mesaj)
                katman?.bilgi(mesaj)
                ana.postDelayed({ stopSelf() }, 8000)
            }
        })
        ps5 = b
        b.uyandirmaIzni = !otomatikMod
        b.baslat()
        // Oyun otomatik tanıma: PS5'te açık oyuna göre paket seç
        if (ayar.otomatikOyun) runCatching {
            tanima5 = OyunTanima(Ps5Kayit(this).adres) { uyg -> oyunAlgilandi(uyg) }.also { it.baslat() }
        }
        h.postDelayed(tara, 800)
    }

    private fun yakalamayiBaslat(kod: Int, veri: Intent): Boolean {
        val h = isciHandler ?: return false
        return try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val mp = mpm.getMediaProjection(kod, veri)
            if (mp == null) {
                Uygulama.mesajKaydet(this, "Ekran kaydı başlatılamadı. Tekrar Başlat'a basın.")
                return false
            }
            projeksiyon = mp
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    ana.post {
                        if (calisiyor) Uygulama.mesajKaydet(this@CeviriService, "Ekran kaydı sistem tarafından durduruldu.")
                        stopSelf()
                    }
                }
            }, ana)

            val ir = ImageReader.newInstance(yakalaG, yakalaY, PixelFormat.RGBA_8888, 2)
            ir.setOnImageAvailableListener({ r -> kareGeldi(r) }, h)
            okuyucu = ir
            sanalEkran = mp.createVirtualDisplay(
                "tvceviri", yakalaG, yakalaY, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, h
            )
            // İlk kare isteği gibi davran: ilk kare gelince yüzey ayrılır
            kareBekleniyor = true
            kareIstemeZamani = SystemClock.uptimeMillis()
            h.postDelayed(tara, 800)
            true
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Ekran yakalama başlatılamadı", t)
            false
        }
    }

    /** Her ayar aralığında bir kare ister. */
    private val tara: Runnable = object : Runnable {
        override fun run() {
            if (!calisiyor) return
            val h = isciHandler ?: return
            try {
                val simdi = SystemClock.uptimeMillis()
                if (kareBekleniyor && simdi - kareIstemeZamani > KARE_BEKLEME_MS && !surekliMod) {
                    // Bu TV boşta yüzeye kare göndermiyor: yüzeyi bağlı bırak
                    surekliMod = true
                    sanalEkran?.surface = okuyucu?.surface
                    kareBekleniyor = false
                }
                ogrenmeAdimi(simdi)
                val sayfaBekliyor = sayfaIstek || kesifIstek
                if ((sayfaBekliyor || (!duraklatildi && !sayfaGosteriliyor)) && !mesgul && !kareBekleniyor &&
                    modelHazir && (sayfaBekliyor || simdi > cerceveBitis)) {
                    kareBekleniyor = true
                    kareIstemeZamani = simdi
                    if (!surekliMod) sanalEkran?.surface = okuyucu?.surface
                }
            } catch (t: Throwable) {
                kareBekleniyor = false
            }
            val aralik = if (ps5Modu) minOf(ayar.aralikMs, 300) else ayar.aralikMs
            h.postDelayed(this, aralik.toLong())
        }
    }

    /** İşçi iş parçacığında: yeni kare. İstenmediyse hemen bırakılır. */
    private fun kareGeldi(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (t: Throwable) { null } ?: return
        ps5?.sonKareZamani = System.currentTimeMillis() // PS5: görüntü akıyor mu kontrolü için
        if (!kareBekleniyor || mesgul || !calisiyor) { img.close(); return }
        kareBekleniyor = false
        if (!surekliMod) runCatching { sanalEkran?.surface = null } // ekran kopyalamayı durdur
        // Türkçe paket hazır değilse ya da yeşil çerçeve gösteriliyorsa bu kareyi kullanma
        val sayfa = sayfaIstek || kesifIstek
        kesifKaresi = !sayfaIstek && kesifIstek
        kesifIstek = false
        if (!modelHazir || (!sayfa && SystemClock.uptimeMillis() < cerceveBitis)) { img.close(); return }
        sayfaKaresi = sayfa
        if (sayfa) sayfaIstek = false
        var serit: Bitmap? = null
        try {
            serit = if (img.format == android.graphics.ImageFormat.YUV_420_888) yuvSerit(img) else rgbaSerit(img)
        } catch (t: Throwable) {
            serit = null
        } finally {
            img.close()
        }
        if (serit != null) seritiIsle(serit) else { sayfaKaresi = false; kesifKaresi = false }
    }

    private fun seritSinirlari(): Pair<Int, Int> {
        if (sayfaKaresi) return 0 to yakalaY
        val ust = (yakalaY * ayar.bolgeUst / 100).coerceIn(0, yakalaY - 16)
        sonSeritUst = ust
        val alt = (yakalaY * ayar.bolgeAlt / 100).coerceAtMost(yakalaY)
        return ust to (alt - ust).coerceIn(16, yakalaY - ust)
    }

    /** Aynı şerit bitmap'ini yeniden kullan (yükseklik değişirse yeniden oluştur). */
    private fun seritBitmapi(yuk: Int): Bitmap {
        var serit = seritBitmap
        if (serit == null || serit.width != yakalaG || serit.height != yuk) {
            serit?.recycle()
            serit = Bitmap.createBitmap(yakalaG, yuk, Bitmap.Config.ARGB_8888)
            seritBitmap = serit
            seritTuval = Canvas(serit)
            oncekiImza = null
        }
        return serit!!
    }

    /** Ekran kaydı (RGBA) karesinden altyazı şeridi. */
    private fun rgbaSerit(img: android.media.Image): Bitmap {
        val plane = img.planes[0]
        val tamG = plane.rowStride / plane.pixelStride
        val (ust, yukIstenen) = seritSinirlari()
        // Yalnızca altyazı şeridinin satırlarını kopyala (eskiden tüm kare ~8 MB kopyalanıyordu)
        val buf = plane.buffer
        buf.rewind()
        val yuk = minOf(yukIstenen, ((buf.capacity() - ust.toLong() * plane.rowStride) / plane.rowStride).toInt()).coerceAtLeast(16)
        var tam = tamBitmap
        if (tam == null || tam.width != tamG || tam.height != yuk) {
            tam?.recycle()
            tam = Bitmap.createBitmap(tamG, yuk, Bitmap.Config.ARGB_8888)
            tamBitmap = tam
        }
        buf.position(ust * plane.rowStride)
        tam!!.copyPixelsFromBuffer(buf)
        val serit = seritBitmapi(yuk)
        seritTuval!!.drawBitmap(tam, Rect(0, 0, yakalaG, yuk), Rect(0, 0, yakalaG, yuk), null)
        if (!sayfaKaresi) {
            val (sol, sag) = yatay()
            val siyah = siyahBoya
            if (sol > 0) seritTuval!!.drawRect(0f, 0f, sol.toFloat(), yuk.toFloat(), siyah)
            if (sag < yakalaG) seritTuval!!.drawRect(sag.toFloat(), 0f, yakalaG.toFloat(), yuk.toFloat(), siyah)
        }
        return serit
    }

    /** Okunacak yatay aralık (piksel): sol/sağ sınır ayarı. Sayfa çevirisinde tüm genişlik. */
    private fun yatay(): Pair<Int, Int> {
        if (sayfaKaresi) return 0 to yakalaG
        val sol = (yakalaG * ayar.bolgeSol / 100).coerceIn(0, yakalaG - 16)
        val sag = (yakalaG * ayar.bolgeSag / 100).coerceIn(sol + 16, yakalaG)
        return sol to sag
    }

    private var griPiksel: IntArray? = null
    private var yuvSatir: ByteArray? = null
    private val siyahBoya = android.graphics.Paint().apply { color = android.graphics.Color.BLACK }

    /** PS5 (YUV) karesinden altyazı şeridi: yalnızca parlaklık (Y) kanalı, OCR için yeterli. */
    private fun yuvSerit(img: android.media.Image): Bitmap {
        val y = img.planes[0]
        val buf = y.buffer
        val satirAdim = y.rowStride
        val pikselAdim = y.pixelStride
        val kirp = img.cropRect
        val g = minOf(yakalaG, kirp.width())
        val (ust, yuk) = seritSinirlari()
        val serit = seritBitmapi(yuk)
        var piksel = griPiksel
        if (piksel == null || piksel.size != yakalaG * yuk) { piksel = IntArray(yakalaG * yuk); griPiksel = piksel }
        val satir = yuvSatir?.takeIf { it.size >= satirAdim } ?: ByteArray(satirAdim).also { yuvSatir = it }
        val (solS, sagS) = yatay()
        for (j in 0 until yuk) {
            val kaynakSatir = (kirp.top + ust + j).coerceAtMost(kirp.bottom - 1)
            buf.position(kaynakSatir * satirAdim)
            buf.get(satir, 0, minOf(satirAdim, buf.remaining()))
            val o = j * yakalaG
            for (i in 0 until g) {
                val v = if (i < solS || i >= sagS) 0 else satir[(kirp.left + i) * pikselAdim].toInt() and 0xff
                piksel[o + i] = (0xff shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        serit.setPixels(piksel, 0, yakalaG, 0, 0, yakalaG, yuk)
        return serit
    }

    // Bölünmüş ekran ayırıcı çizgisi (görüntüden): titreme olmasın diye art arda karelerle karar verilir
    @Volatile private var bolunmusEkran = false
    private var bolucuGordu = 0
    private var bolucuGormedi = 0
    private var bolucuPiksel: IntArray? = null

    private fun bolucuKontrol(serit: Bitmap) {
        try {
            val g = 48
            val y = serit.height
            val x0 = (serit.width / 2 - g / 2).coerceAtLeast(0)
            if (x0 + g > serit.width || y < 12) return
            var px = bolucuPiksel
            if (px == null || px.size != g * y) { px = IntArray(g * y); bolucuPiksel = px }
            serit.getPixels(px, 0, g, x0, 0, g, y)
            for (i in px.indices) { val p = px[i]; px[i] = (((p shr 16) and 0xff) * 3 + ((p shr 8) and 0xff) * 6 + (p and 0xff)) / 10 }
            if (BolucuAlgilama.var_(px, g, y)) {
                bolucuGordu++; bolucuGormedi = 0
                if (bolucuGordu >= 2) bolunmusEkran = true
            } else {
                bolucuGormedi++; bolucuGordu = 0
                if (bolucuGormedi >= 3) bolunmusEkran = false
            }
        } catch (_: Throwable) { }
    }

    private fun seritiIsle(serit: Bitmap) {
        if (sayfaKaresi) { if (kesifKaresi) kesifOku(serit) else sayfaOku(serit); return }
        bolucuKontrol(serit)
        // Hızlı ön kontrol: bölge değişmediyse OCR'a gerek yok
        val imza = imzaCikar(serit)
        val simdi = SystemClock.uptimeMillis()
        val onceki = oncekiImza
        oncekiImza = imza
        val enParlak = imza.max()
        if (enParlak < 18) { ana.post { siyahKare() }; return }
        if (onceki != null && fark(onceki, imza) < 3 && simdi - sonOcrZamani < ZORUNLU_OCR_MS) {
            ana.post { kareAyni() }
            return
        }

        val t = tanima ?: return
        mesgul = true
        sonOcrZamani = simdi
        // Küçük altyazıları daha doğru okumak için şeridi büyüt (720p/1280 yakalamada 1,6 kat).
        // Yazı zaten büyükse büyütme atlanır: yazı tanıma ~2,5 kat daha az piksel işler.
        val olcek = if (yakalaG <= 1280 && !buyukYazi) 1.6f else 1.0f
        val okunacak = if (olcek > 1f) buyut(serit, olcek) else serit
        try {
            t.process(InputImage.fromBitmap(okunacak, 0))
                .addOnSuccessListener { sonuc ->
                    val ust = sonSeritUst
                    val satirlar = sonuc.textBlocks
                        .flatMap { it.lines }
                        .filter { it.boundingBox != null }
                        // Düşük güvenli (bulanık/parazit) satırları ele
                        .filter { (runCatching { it.confidence }.getOrNull() ?: 1f) >= 0.30f }
                        .sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
                        .map {
                            val k = it.boundingBox!!
                            val r = android.graphics.Rect(
                                (k.left / olcek).toInt(), (k.top / olcek).toInt(),
                                (k.right / olcek).toInt(), (k.bottom / olcek).toInt()
                            )
                            r.offset(0, ust)
                            Satir(it.text.trim(), r)
                        }
                        .filter { satirGecerli(it.metin) }
                    yaziBoyutunuIzle(satirlar, olcek)
                    metinGeldi(satirlar)
                }
                .addOnFailureListener { /* tek kare hatası: sonraki taramada tekrar denenir */ }
                .addOnCompleteListener { mesgul = false }
        } catch (t2: Throwable) {
            mesgul = false
        }
    }

    // Uyarlanır büyütme: son okumalardaki satır yüksekliği (yakalama pikseli)
    @Volatile private var buyukYazi = false
    private var buyukSayac = 0

    private fun yaziBoyutunuIzle(satirlar: List<Satir>, olcek: Float) {
        if (yakalaG > 1280) return
        if (satirlar.isEmpty()) {
            // Büyütmesiz okumada hiç yazı çıkmadıysa küçük yazı kaçmış olabilir: büyütmeye dön
            if (olcek == 1f) { buyukYazi = false; buyukSayac = 0 }
            return
        }
        val yukseklik = satirlar.map { it.kutu.height() }.sorted()[satirlar.size / 2]
        when {
            yukseklik >= 26 -> { buyukSayac++; if (buyukSayac >= 3) buyukYazi = true }
            yukseklik < 22 -> { buyukSayac = 0; buyukYazi = false }
            else -> buyukSayac = 0
        }
    }

    /**
     * Altyazı yerini öğrenme: paketi olmayan (genel / yapay zekâ) oyunda, oyun başına bir kez, ilk dakikalarda
     * 5 sn'de bir sessiz tam ekran okuma yapılır. Yeterli örnek birikince okuma bölgesi kendiliğinden ayarlanır.
     */
    private fun ogrenmeAdimi(simdi: Long) {
        val id = ayar.oyunId
        val gerekli = ayar.otomatikBolge && !duraklatildi && !sayfaGosteriliyor && !uyuyor &&
            (id == "genel" || id.startsWith("yz_")) &&
            !getSharedPreferences("bolge", MODE_PRIVATE).getBoolean("ogrenildi_$id", false)
        if (yakalaG <= 0 || yakalaY <= 0) return
        if (!gerekli) { if (ogrenmeOyun != null && ogrenmeOyun != id) { ogrenme = null; ogrenmeOyun = null }; return }
        if (ogrenmeOyun != id) {
            ogrenmeOyun = id; ogrenme = BolgeOgrenme(yakalaG, yakalaY); ogrenmeBitis = simdi + 8 * 60_000L
            sonKesif = simdi
        }
        if (simdi > ogrenmeBitis) return
        if (simdi - sonKesif >= 5000 && !kesifIstek && !sayfaIstek) { sonKesif = simdi; kesifIstek = true }
    }
    private var sonKesif = 0L

    private fun kesifOku(kare: Bitmap) {
        val t = tanima ?: run { sayfaKaresi = false; kesifKaresi = false; return }
        mesgul = true
        try {
            t.process(InputImage.fromBitmap(kare, 0))
                .addOnSuccessListener { sonuc ->
                    val o = ogrenme ?: return@addOnSuccessListener
                    o.ekle(sonuc.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                        val k = l.boundingBox ?: return@mapNotNull null
                        l.text to BolgeOgrenme.Kutu(k.left, k.top, k.right, k.bottom)
                    })
                    val bolge = o.sonuc() ?: return@addOnSuccessListener
                    ana.post {
                        if (!calisiyor) return@post
                        val id = ogrenmeOyun ?: return@post
                        getSharedPreferences("bolge", MODE_PRIVATE).edit().putBoolean("ogrenildi_$id", true)
                            .putInt("ust_$id", bolge.first).putInt("alt_$id", bolge.second).apply()
                        ogrenme = null
                        ayar.bolgeAlt = 100; ayar.bolgeUst = bolge.first; ayar.bolgeAlt = bolge.second
                        ayarlariUygula()
                        katman?.bilgi("📍 Altyazı yeri bulundu: ekranın %${bolge.first}–%${bolge.second} arası")
                        ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 3000)
                    }
                }
                .addOnCompleteListener { mesgul = false; sayfaKaresi = false; kesifKaresi = false }
        } catch (e: Throwable) {
            mesgul = false; sayfaKaresi = false; kesifKaresi = false
        }
    }

    /** Yeşil tuş: tam ekran karesindeki her satırı ayrı ayrı çevirip kendi yerinde gösterir. */
    private fun sayfaOku(kare: Bitmap) {
        val t = tanima ?: return
        mesgul = true
        try {
            t.process(InputImage.fromBitmap(kare, 0))
                .addOnSuccessListener { sonuc ->
                    val satirlar = sonuc.textBlocks.flatMap { it.lines }
                        .filter { it.boundingBox != null }
                        .map { it.text.trim() to it.boundingBox!! }
                        .filter { (yazi, _) -> yazi.count { it.isLetter() } >= 3 }
                        .take(40)
                    sayfaSonucu(satirlar)
                }
                .addOnFailureListener { ana.post { sayfaBitti("Sayfa okunamadı, tekrar deneyin.") } }
                .addOnCompleteListener { mesgul = false; sayfaKaresi = false }
        } catch (e: Throwable) {
            mesgul = false; sayfaKaresi = false
        }
    }

    private var buyukBitmap: Bitmap? = null

    /** Şeridi büyütür (aynı bitmap yeniden kullanılır, filtreli ölçekleme ile yumuşak kenarlar). */
    private fun buyut(kaynak: Bitmap, olcek: Float): Bitmap {
        val g = (kaynak.width * olcek).toInt()
        val y = (kaynak.height * olcek).toInt()
        var b = buyukBitmap
        if (b == null || b.width != g || b.height != y) {
            b?.recycle()
            b = Bitmap.createBitmap(g, y, Bitmap.Config.ARGB_8888)
            buyukBitmap = b
        }
        val tuval = Canvas(b!!)
        tuval.drawBitmap(kaynak, null, Rect(0, 0, g, y), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return b
    }

    /** Bölgenin 48x12 gri tonlu özeti: değişip değişmediğini çok ucuza anlamak için. */
    private fun imzaCikar(b: Bitmap): IntArray {
        val sx = 48; val sy = 12
        val sonuc = IntArray(sx * sy)
        for (j in 0 until sy) {
            val y = (j * b.height + b.height / 2) / sy
            for (i in 0 until sx) {
                val x = (i * b.width + b.width / 2) / sx
                val p = b.getPixel(x, y)
                sonuc[j * sx + i] = (((p shr 16) and 0xff) * 3 + ((p shr 8) and 0xff) * 6 + (p and 0xff)) / 10
            }
        }
        return sonuc
    }

    private fun fark(a: IntArray, b: IntArray): Int {
        var t = 0
        for (i in a.indices) t += abs(a[i] - b[i])
        return t / a.size
    }

    private fun satirGecerli(s: String): Boolean {
        val harf = s.count { it.isLetter() }
        val dolu = s.count { !it.isWhitespace() }
        // Skor, saat, "HP 100" gibi arayüz yazılarını ele
        return harf >= 2 && dolu > 0 && harf * 2 >= dolu && (harf >= 4 || s.contains(' '))
    }

    // ------------------------------------------------------------------ Metin (ana iş parçacığı)

    /**
     * Satırları ekrandaki yerlerine göre gruplar. Bölünmüş ekranda (iki yarıda ayrı yazı, ortadan geçen
     * satır yok) sol ve sağ ayrı gruptur. Her grupta satırlar anlamına göre parçalanır (bkz. bolumle).
     */
    /**
     * Satırları ekran yarılarına göre gruplar (iki kişilik / bölünmüş ekran).
     *  • Her satır merkezine göre sola ya da sağa atanır; ortayı kesen geniş satırlar (ara sahne altyazısı) ayrı grup olur.
     *  • Yalnızca iki tarafta da yazı varsa bölünmüş sayılır; yoksa tüm satırlar tek grup (normal altyazı).
     * Önceden tek bir satır ortayı biraz aşınca iki oyuncunun cümleleri birbirine karışıp tek cümle gibi çevriliyordu.
     */
    private fun grupla(satirlar: List<Satir>): List<Grup> {
        if (satirlar.isEmpty()) return emptyList()
        val orta = yakalaG / 2
        val payi = yakalaG / 50
        val sx0 = ekranG.toFloat() / yakalaG
        val sy0 = ekranY.toFloat() / yakalaY
        // Görüntüde ayırıcı çizgi var: ekran bölünmüş. Tek oyuncu konuşsa bile yazısı kendi yarısında gösterilir.
        if (bolunmusEkran) {
            return listOf(satirlar.filter { it.kutu.centerX() < orta }, satirlar.filter { it.kutu.centerX() >= orta })
                .filter { it.isNotEmpty() }
                .mapNotNull { kume ->
                    val metin = bolumle(kume.map { it.metin }).joinToString("\n")
                    if (metin.length < 3) return@mapNotNull null
                    val r = android.graphics.Rect(kume[0].kutu)
                    kume.forEach { r.union(it.kutu) }
                    Grup(metin, android.graphics.Rect((r.left * sx0).toInt(), (r.top * sy0).toInt(), (r.right * sx0).toInt(), (r.bottom * sy0).toInt()), true)
                }
        }
        // Ayırıcı görülmedi: yazıların konumuna göre karar ver. Ortayı kesen VE merkezi ortada olan satır = ara sahne altyazısı (merkezi bir yarıdaysa o oyuncunundur)
        val kesen = satirlar.filter {
            it.kutu.left < orta - payi && it.kutu.right > orta + payi && abs(it.kutu.centerX() - orta) < yakalaG * 6 / 100
        }
        val kalan = satirlar - kesen.toSet()
        val sol = kalan.filter { it.kutu.centerX() < orta }
        val sag = kalan.filter { it.kutu.centerX() >= orta }
        val bolunmus = sol.isNotEmpty() && sag.isNotEmpty()
        val kumeler: List<Pair<List<Satir>, Boolean>> =
            if (bolunmus) listOf(sol to true, kesen to false, sag to true).filter { it.first.isNotEmpty() }
            else listOf(satirlar to false)
        val sx = ekranG.toFloat() / yakalaG
        val sy = ekranY.toFloat() / yakalaY
        return kumeler.mapNotNull { (kume, yarim) ->
            val metin = bolumle(kume.map { it.metin }).joinToString("\n")
            if (metin.length < 3) return@mapNotNull null
            val r = android.graphics.Rect(kume[0].kutu)
            kume.forEach { r.union(it.kutu) }
            Grup(metin, android.graphics.Rect((r.left * sx).toInt(), (r.top * sy).toInt(), (r.right * sx).toInt(), (r.bottom * sy).toInt()), yarim)
        }
    }

    private fun tanilamaYaz() {
        if (!ayar.tanilama) return
        katman?.tanilama(
            "Okunan: ${sonOkunan.ifEmpty { "(yazı yok)" }.replace("\n", " / ").take(160)}\n" +
                "Okuma: $sonOcrSure ms • $sonCeviriBilgi • Ekran: ${if (bolunmusEkran) "bölünmüş ◀▶" else "tek"} • Büyütme: ${if (yakalaG <= 1280 && !buyukYazi) "1,6x" else "yok"}"
        )
    }

    private fun metinGeldi(satirlar: List<Satir>) {
        if (!calisiyor) return
        siyahSayac = 0
        val gruplar = grupla(satirlar)
        val metin = gruplar.joinToString("\n") { it.metin }
        if (ayar.tanilama) { sonOkunan = metin; sonOcrSure = SystemClock.uptimeMillis() - sonOcrZamani; tanilamaYaz() }
        val simdi = SystemClock.uptimeMillis()
        if (metin.length < 3) {
            sonOcrBos = true
            adayNormal = null
            kaybolduMu(simdi)
            return
        }
        sonOcrBos = false
        val normal = sadelestir(metin)
        if (normal == sonNormal || benzerlik(normal, sonNormal) > 0.85) {
            sonGorulme = simdi
            adayNormal = null
            return
        }
        // Harf harf yazılan altyazı: yeni metin eskisinin devamıysa bir tarama bekle (ayar açıksa)
        val aday = adayNormal
        if (ayar.bekleOturmasini && aday != null && normal.startsWith(aday) && normal != aday) {
            adayNormal = normal; adayMetin = metin; adayGruplar = gruplar
            return
        }
        if (ayar.bekleOturmasini && aday == null && sonNormal.isNotEmpty() && normal.startsWith(sonNormal)) {
            adayNormal = normal; adayMetin = metin; adayGruplar = gruplar
            return
        }
        onayla(metin, normal, gruplar)
    }

    /** Görüntü değişmedi: bekleyen aday varsa artık oturmuş demektir. */
    private fun kareAyni() {
        if (!calisiyor) return
        siyahSayac = 0
        val simdi = SystemClock.uptimeMillis()
        val aday = adayNormal
        val adayYazi = adayMetin
        if (aday != null && adayYazi != null) { onayla(adayYazi, aday, adayGruplar); return }
        if (sonOcrBos) kaybolduMu(simdi) else if (sonNormal.isNotEmpty()) sonGorulme = simdi
    }

    private fun siyahKare() {
        if (!calisiyor) return
        siyahSayac++
        kaybolduMu(SystemClock.uptimeMillis())
        // ~6 sn boyunca hep siyah: büyük ihtimalle korumalı (DRM) içerik
        if (!ps5Modu && !drmUyarildi && siyahSayac * ayar.aralikMs > 6000) {
            drmUyarildi = true
            katman?.bilgi("Bu ekran okunamıyor (korumalı içerik olabilir: Netflix, Disney+ vb.)")
            ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 5000)
        }
    }

    private fun kaybolduMu(simdi: Long) {
        // Okuma süresi: çeviri en az (1,5 sn + harf başına 55 ms, en çok 7 sn) ekranda kalır
        val okumaSuresi = (1500L + gosterilenUzunluk * 55L).coerceAtMost(7000L)
        if (sonNormal.isNotEmpty() && simdi - sonGorulme > KAYBOLMA_MS && simdi - gosterimZamani > okumaSuresi) {
            sonNormal = ""
            katman?.gizle()
            yerinde?.gizle()
        }
    }

    private fun onayla(metin: String, normal: String, gruplar: List<Grup>) {
        sonNormal = normal
        sonGorulme = SystemClock.uptimeMillis()
        adayNormal = null; adayMetin = null; adayGruplar = emptyList()
        cevir(gruplar, normal)
    }

    /** PS5 modunda (ve konum "ekranın tepesi" değilse) çeviri orijinal altyazının yerinde gösterilir. */
    private fun yerindeMi() = ps5Modu && ayar.konum != 1

    /**
     * Grupları çevirip gösterir. Yapay zekâ açıksa:
     *  • yapay zekâ ve hızlı çeviri AYNI ANDA başlar (sıralı bekleme yok)
     *  • ekranda yalnızca yapay zekâ çevirisi görünür; 1,5 sn içinde gelmezse hızlı çeviri yedek olarak gösterilir
     * Geç kalan (eski altyazıya ait) sonuçlar atılır.
     */
    private fun cevir(gruplar: List<Grup>, normal: String) {
        val parcalar = ArrayList<Pair<Int, String>>() // (grup sırası, parça)
        gruplar.forEachIndexed { gi, g -> g.metin.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { parcalar.add(gi to it) } }
        if (parcalar.isEmpty()) return
        val nesil = ++ceviriNesli
        val baslangic = SystemClock.uptimeMillis()
        geminiOnbellek.get(normal)?.let { hazir ->
            if (hazir.size == parcalar.size) {
                goster(gruplar, parcalar, Array<String?>(hazir.size) { hazir[it] }, normal, "önbellek", baslangic); return
            }
        }
        val ingilizce = parcalar.joinToString(" ") { it.second }
        if (gecmis.lastOrNull() != ingilizce) { gecmis.addLast(ingilizce); while (gecmis.size > 5) gecmis.removeFirst() }

        // Sözlükten ya da zaten Türkçe olan parçalar yapay zekâya gönderilmez
        val profil = OyunProfili.bul(ayar.oyunId)
        val sabit = arrayOfNulls<String>(parcalar.size)
        val atla = BooleanArray(parcalar.size)
        parcalar.forEachIndexed { i, (_, p) ->
            val sozluk = yerelTek(p, profil) ?: Bilesik.bul(p) { yerelTek(it, profil) }
            if (sozluk != null) sabit[i] = sozluk else if (turkceGibi(p)) atla[i] = true
        }
        val bel = bellek()
        parcalar.forEachIndexed { i, (_, p) ->
            if (sabit[i] == null && !atla[i]) {
                val k = sadelestir(p)
                // Yapay zekâyla daha önce çevrilmiş cümle: bellekten anında, yeniden sorma
                if (bel.yapayZekayla(k)) sabit[i] = bel.bul(k)
            }
        }
        val yzListe = parcalar.indices.filter { sabit[it] == null && !atla[it] }

        val anahtar = ayar.yzAnahtar
        val claude = ayar.yzSaglayici == 1
        val yzUygun = ayar.cevirModu == 1 && anahtar.isNotEmpty() &&
            (if (claude) ClaudeCeviri.kullanilabilir else GeminiCeviri.kullanilabilir) && yzListe.isNotEmpty()

        var hizli: Array<String?>? = null      // tamamlanınca dolu
        var yzSonuc: Array<String?>? = null
        var yzBitti = !yzUygun
        var yedekZamani = false                // 1,5 sn doldu mu
        var gosterilen = ""                    // aynı sonucu iki kez çizme

        fun dene() {
            if (nesil != ceviriNesli || !calisiyor) return
            val yz = yzSonuc
            val h = hizli
            when {
                yz != null -> if (gosterilen != "yz") { gosterilen = "yz"; goster(gruplar, parcalar, yz, normal, if (claude) "Claude" else "Gemini", baslangic) }
                h != null && (yzBitti || yedekZamani) -> if (gosterilen == "") {
                    gosterilen = "hizli"; goster(gruplar, parcalar, h, normal, if (yzUygun) "yedek" else "hızlı", baslangic)
                }
            }
        }

        // 1) Yapay zekâ (hemen başlar)
        if (yzUygun) {
            val satirlar = yzListe.map { parcalar[it].second }
            val baglam = gecmis.toList().dropLast(1)
            val geri: (List<String>?) -> Unit = { sonuc ->
                yzBitti = true
                if (sonuc != null) {
                    val yeni = arrayOfNulls<String>(parcalar.size)
                    for (i in parcalar.indices) yeni[i] = sabit[i]
                    if (sonuc.size == yzListe.size) {
                        yzListe.forEachIndexed { k, i ->
                            yeni[i] = sonuc[k]
                            val kk = sadelestir(parcalar[i].second)
                            if (kk.length >= 4) bel.ekle(kk, sonuc[k], yapayZeka = true)
                        }
                    } else {
                        // Satır sayısı tutmadıysa yapay zekâ çıktısının tamamını ilk parçaya koy
                        yeni[yzListe[0]] = sonuc.joinToString("\n")
                    }
                    yzSonuc = yeni
                    if (yeni.indices.all { yeni[it] != null || atla[it] }) geminiOnbellek.put(normal, yeni.map { it ?: "" })
                }
                dene()
            }
            if (claude) ClaudeCeviri.cevir(anahtar, profil, baglam, satirlar, geri)
            else GeminiCeviri.cevir(anahtar, profil, baglam, satirlar, geri)
            ana.postDelayed({ yedekZamani = true; dene() }, 1500)
        }

        // 2) Hızlı çeviri (aynı anda; yapay zekâ yoksa asıl çeviri, varsa yedek)
        val sonuclar = arrayOfNulls<String>(parcalar.size)
        var biten = 0
        parcalar.forEachIndexed { i, (_, parca) ->
            tekCevir(parca) { tr ->
                sonuclar[i] = tr
                biten++
                if (biten == parcalar.size) { hizli = sonuclar; dene() }
            }
        }
    }

    private fun goster(
        gruplar: List<Grup>, parcalar: List<Pair<Int, String>>, sonuclar: Array<String?>, normal: String,
        kaynak: String = "", baslangic: Long = 0L
    ) {
        if (normal != sonNormal || duraklatildi || sayfaGosteriliyor) return
        if (ayar.tanilama && baslangic > 0) {
            sonCeviriBilgi = "Çeviri: $kaynak, ${SystemClock.uptimeMillis() - baslangic} ms"
            tanilamaYaz()
        }
        parcalar.forEachIndexed { i, (_, en) -> sonuclar[i]?.let { tr -> gecmiseEkle(en, tr) } }
        val grupCeviri = gruplar.indices.map { gi ->
            parcalar.indices.filter { parcalar[it].first == gi }.mapNotNull { sonuclar[it] }.joinToString("\n")
        }
        if (grupCeviri.all { it.isEmpty() }) { katman?.gizle(); yerinde?.gizle(); return }
        gosterimZamani = SystemClock.uptimeMillis()
        gosterilenUzunluk = grupCeviri.sumOf { it.length }
        if (yerindeMi()) {
            katman?.gizle()
            try {
                val y = yerinde ?: YerindeKatman(this).also { yerinde = it }
                y.goster(gruplar.indices.filter { grupCeviri[it].isNotEmpty() }.map {
                    YerindeKatman.Parca(gruplar[it].alan, grupCeviri[it], gruplar[it].yarim)
                }, ayar)
            } catch (e: Throwable) {
                Uygulama.hataKaydet(this, "Yerinde gösterim", e)
            }
        } else {
            yerinde?.gizle()
            val orijinal = gruplar.joinToString("\n") { it.metin }
            // Bölünmüş ekranda şerit gösteriminde hangi oyuncunun yazısı olduğu belli olsun: ◀ sol, ▶ sağ
            val ortaX = ekranG / 2
            val satirlar2 = gruplar.indices.filter { grupCeviri[it].isNotEmpty() }.map { gi ->
                val g = gruplar[gi]
                if (!g.yarim) grupCeviri[gi] else (if (g.alan.centerX() < ortaX) "◀ " else "▶ ") + grupCeviri[gi].replace("\n", " ")
            }
            katman?.goster(satirlar2.joinToString("\n"), orijinal)
        }
    }

    /**
     * Tek parçayı çevirir. Sonuç: Türkçe metin, ya da çevrilmemesi gerekiyorsa (zaten Türkçe / başka dil) null.
     * Sıra: oyun sözlüğü → önbellek → Türkçe harf kontrolü → dil tanıma → çeviri.
     */
    private fun tekCevir(parca: String, sonuc: (String?) -> Unit) {
        val profil = OyunProfili.bul(ayar.oyunId)
        duz().bul(parca)?.let { sonuc(it); return }       // kullanıcı düzeltmesi her şeyden önce
        profil.sozlukteBul(parca)?.let { sonuc(it); return }
        // Satırın tamamı bir ad ("Grove Street", "Ghost"): çevrilmeden aynen kalır
        IsimKoruma.tamAd(parca, profil)?.let { sonuc(it); return }
        OyunSozlugu.bul(parca)?.let { sonuc(it); return }
        // Tatoeba: insan çevirisi kısa günlük cümleler (oyun replikleri için)
        GenelPaket.bul(parca)?.let { sonuc(it); return }
        // Birleşik satır: "Get down! They're coming!" / "Okay, let's go." → parçalar sözlükten
        Bilesik.bul(parca) { yerelTek(it, profil) }?.let { sonuc(it); return }
        // Konuşmacı adı ("JOEL: ...", "Mio: ...") çevrilmez; yalnızca konuşma çevrilir
        val konusmaci = KONUSMACI.matchEntire(parca)
        if (konusmaci != null) {
            val ad = konusmaci.groupValues[1].trim()
            val soz = konusmaci.groupValues[2].trim()
            if (soz.count { it.isLetter() } >= 2) {
                tekCevir(soz) { tr -> sonuc(tr?.let { "$ad: $it" }) }
                return
            }
        }
        val anahtar = "p:" + sadelestir(parca)
        val kalici = sadelestir(parca)
        // Kalıcı çeviri belleği: daha önce çevrilmiş cümle anında gelir
        bellek().bul(kalici)?.let { sonuc(it); return }
        onbellek.get(anahtar)?.let { sonuc(if (it == ATLA) null else it); return }
        if (turkceGibi(parca)) { onbellek.put(anahtar, ATLA); sonuc(null); return }
        val c = cevirmen
        val cevrimdisi = {
            if (c == null) sonuc(null) else try {
                c.translate(Argo.duzelt(cumleDuzenle(parca), OyunProfili.bul(ayar.oyunId)))
                    .addOnSuccessListener { tr ->
                        val v = tr.trim()
                        if (v.isEmpty()) sonuc(null) else { onbellek.put(anahtar, v); sonuc(v) }
                    }
                    .addOnFailureListener { e ->
                        if (!ceviriHatasiGosterildi) {
                            ceviriHatasiGosterildi = true
                            Uygulama.hataKaydet(this, "Çeviri hatası", e)
                        }
                        sonuc(null)
                    }
            } catch (e: Throwable) {
                sonuc(null)
            }
        }
        // İnternet varsa önce Google Çeviri (daha kaliteli); hata/yavaşlıkta cihazdaki modele dön
        val cevirYap = {
            if (ayar.cevrimici && CevrimiciCeviri.kullanilabilir) {
                val kaydet: (String) -> Unit = { tr ->
                    onbellek.put(anahtar, tr)
                    if (kalici.length >= 4) bellek().ekle(kalici, tr, yapayZeka = false)
                    sonuc(tr)
                }
                val duz = Argo.duzelt(cumleDuzenle(parca), OyunProfili.bul(ayar.oyunId))
                val maske = IsimKoruma.maskele(duz, profil)
                if (maske == null) {
                    CevrimiciCeviri.cevir(duz) { tr -> if (tr != null) kaydet(tr) else cevrimdisi() }
                } else {
                    // Adlar yer tutucuyla korunur; yer tutucu bozulursa maskesiz çeviriye dön
                    CevrimiciCeviri.cevir(maske.metin) { tr ->
                        val acik = tr?.let { IsimKoruma.ac(it, maske) }
                        if (acik != null) kaydet(acik)
                        else CevrimiciCeviri.cevir(duz) { tr2 -> if (tr2 != null) kaydet(tr2) else cevrimdisi() }
                    }
                }
            } else cevrimdisi()
        }
        val dt = dilTanima
        if (dt == null || acikcaIngilizce(parca)) { cevirYap(); return }
        try {
            dt.identifyLanguage(parca)
                .addOnSuccessListener { dil ->
                    // "und" = emin değil (kısa menü yazıları): Türkçe harf yoksa İngilizce say
                    if (dil == "en" || dil == "und") cevirYap()
                    else { onbellek.put(anahtar, ATLA); sonuc(null) }
                }
                .addOnFailureListener { cevirYap() }
        } catch (e: Throwable) {
            cevirYap()
        }
    }

    private fun turkceGibi(s: String): Boolean = s.any { it in "ğışĞİŞ" }

    /** Yalnızca ASCII harfler ve sık İngilizce kelimeler: dil tanımaya (~20-60 ms) gerek yok. */
    private fun acikcaIngilizce(s: String): Boolean {
        if (s.any { it.code > 127 }) return false
        val kelimeler = s.lowercase().split(Regex("[^a-z']+")).filter { it.isNotEmpty() }
        if (kelimeler.size < 2) return false
        return kelimeler.count { it in SIK_INGILIZCE } >= 1
    }

    /** Kumanda kısayolu (kırmızı): altyazı okumayı durdur / devam ettir. */
    private fun acKapa() {
        if (!calisiyor) return
        duraklatildi = !duraklatildi
        sonNormal = ""; adayNormal = null; adayMetin = null; oncekiImza = null
        yerinde?.gizle()
        katman?.bilgi(if (duraklatildi) "Altyazı çevirisi KAPALI  (açmak için aynı tuşa basın)" else "Altyazı çevirisi AÇIK ✓")
        ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 1500)
    }

    // ------------------------------------------------------------------ Sayfa çevirisi (yeşil tuş)

    private val sayfaKapat = Runnable { sayfayiKapat() }

    private fun sayfaTusu() {
        if (!calisiyor) return
        if (sayfaGosteriliyor) { sayfayiKapat(); return }
        if (!modelHazir) { katman?.bilgi("Türkçe paket henüz hazır değil, biraz bekleyin."); return }
        sayfaGosteriliyor = true
        katman?.bilgi("Sayfa çevriliyor…")
        sayfaIstek = true
        // Ekran kaydı modunda kare isteği açık değilse hemen iste
        if (!surekliMod) runCatching { kareBekleniyor = true; kareIstemeZamani = SystemClock.uptimeMillis(); sanalEkran?.surface = okuyucu?.surface }
        // Belirli sürede sonuç gelmezse vazgeç
        ana.postDelayed({ if (sayfaIstek) { sayfaIstek = false; sayfaBitti("Ekran okunamadı, tekrar deneyin.") } }, 6000)
    }

    /**
     * Yerelde (internete gitmeden) bulunabilen çeviri: oyun sözlüğü, ad, genel sözlük, hazır cümle paketi,
     * çeviri hafızası, önbellek. ATLA = çevrilmeyecek (zaten Türkçe), null = yerelde yok.
     */
    /** Tek parça için yerel sözlük zinciri: düzeltme → oyun paketi → oyun sözlüğü → hazır cümle paketi */
    private fun yerelTek(p: String, profil: OyunProfili): String? =
        duz().bul(p) ?: profil.sozlukteBul(p) ?: OyunSozlugu.bul(p) ?: GenelPaket.bul(p)

    private fun yerelBul(parca: String): String? {
        val profil = OyunProfili.bul(ayar.oyunId)
        duz().bul(parca)?.let { return it }
        profil.sozlukteBul(parca)?.let { return it }
        IsimKoruma.tamAd(parca, profil)?.let { return it }
        OyunSozlugu.bul(parca)?.let { return it }
        GenelPaket.bul(parca)?.let { return it }
        Bilesik.bul(parca) { yerelTek(it, profil) }?.let { return it }
        bellek().bul(sadelestir(parca))?.let { return it }
        onbellek.get("p:" + sadelestir(parca))?.let { return it }
        if (turkceGibi(parca)) return ATLA
        return null
    }

    private fun sayfaSonucu(satirlar: List<Pair<String, android.graphics.Rect>>) {
        if (!calisiyor || !sayfaGosteriliyor) return
        if (satirlar.isEmpty()) { sayfaBitti("Ekranda çevrilecek yazı bulunamadı."); return }
        val nesil = ++ceviriNesli
        val sonuclar = arrayOfNulls<String>(satirlar.size)

        fun ciz() {
            if (nesil != ceviriNesli || !sayfaGosteriliyor) return
            val sx = ekranG.toFloat() / yakalaG
            val sy = ekranY.toFloat() / yakalaY
            val etiketler = satirlar.indices.mapNotNull { j ->
                val tr2 = sonuclar[j]?.takeIf { it != ATLA && !it.equals(satirlar[j].first, ignoreCase = true) }
                    ?: return@mapNotNull null
                val r = satirlar[j].second
                MenuKatman.Etiket(
                    (r.left * sx).toInt(), (r.top * sy).toInt(),
                    (r.width() * sx).toInt(), (r.bottom * sy).toInt(), tr2
                )
            }
            if (etiketler.isEmpty()) { sayfaBitti("Ekrandaki yazılar zaten Türkçe ya da çevrilecek yazı yok."); return }
            katman?.gizle()
            yerinde?.gizle()
            try {
                val k = sayfaKatman ?: MenuKatman(this, ustuneKoy = ps5Modu).also { sayfaKatman = it }
                k.goster(etiketler)
            } catch (e: Throwable) {
                Uygulama.hataKaydet(this, "Sayfa çevirisi gösterilemedi", e)
                sayfaBitti("Sayfa çevirisi gösterilemedi.")
                return
            }
            ana.removeCallbacks(sayfaKapat)
            ana.postDelayed(sayfaKapat, SAYFA_SURESI_MS)
        }

        // 1) Yerelde bulunanlar anında
        val kalan = ArrayList<Int>()
        satirlar.forEachIndexed { i, (yazi, _) ->
            val y = yerelBul(yazi)
            if (y == null) kalan.add(i) else sonuclar[i] = y
        }
        if (kalan.isEmpty()) { ciz(); return }

        // 3) Yedek: satır satır (her biri kendi zincirinden)
        fun tekTek() {
            var biten = 0
            kalan.forEach { i ->
                tekCevir(satirlar[i].first) { tr ->
                    sonuclar[i] = tr
                    biten++
                    if (biten == kalan.size) ciz()
                }
            }
        }

        // 2) Kalanlar TEK istekte (menüde 20-40 satır sırayla beklemesin)
        if (kalan.size >= 2 && ayar.cevrimici && CevrimiciCeviri.kullanilabilir) {
            CevrimiciCeviri.cevirToplu(kalan.map { Argo.duzelt(cumleDuzenle(satirlar[it].first), OyunProfili.bul(ayar.oyunId)) }) { liste ->
                if (nesil != ceviriNesli || !sayfaGosteriliyor) return@cevirToplu
                if (liste == null) { tekTek(); return@cevirToplu }
                kalan.forEachIndexed { k, i ->
                    val tr = liste[k]
                    sonuclar[i] = tr
                    val anahtar = sadelestir(satirlar[i].first)
                    onbellek.put("p:$anahtar", tr)
                    if (anahtar.length >= 4) bellek().ekle(anahtar, tr, yapayZeka = false)
                }
                ciz()
            }
        } else tekTek()
    }

    private fun sayfaBitti(mesaj: String) {
        sayfaGosteriliyor = false
        katman?.bilgi(mesaj)
        ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 2500)
    }

    private fun sayfayiKapat() {
        ana.removeCallbacks(sayfaKapat)
        sayfaIstek = false
        sayfaGosteriliyor = false
        sayfaKatman?.temizle()
        sonNormal = ""; oncekiImza = null // altyazı okumaya temiz başla
    }

    // ------------------------------------------------------------------ Metin yardımcıları

    /**
     * Satırları gruplar: önceki satır noktalama ile bitiyorsa, yeni satır "-" ile başlıyorsa
     * ya da önceki satır kısa bir menü/başlık öğesiyse yeni parça başlar; aksi halde (bölünmüş cümle) birleşir.
     */
    private fun bolumle(satirlar: List<String>): List<String> {
        val parcalar = ArrayList<String>()
        for (ham in satirlar) {
            val s = temizle(listOf(ham))
            if (s.isEmpty() || parcalar.lastOrNull() == s) continue
            val onceki = parcalar.lastOrNull()
            val yeniParca = onceki == null ||
                onceki.last() in ".!?…\":)" ||
                s.startsWith("-") || s.startsWith("–") ||
                (kisaOge(onceki) && s.first().isUpperCase())
            if (yeniParca) parcalar.add(s)
            else {
                val birlesik = if (onceki!!.endsWith("-")) onceki.dropLast(1) + s else "$onceki $s"
                parcalar[parcalar.size - 1] = birlesik
            }
        }
        return parcalar
    }

    /** Menü öğesi gibi kısa satır mı: en fazla 4 kelime ve büyük harfle başlıyor. */
    private fun kisaOge(s: String): Boolean =
        s.split(' ').count { it.isNotBlank() } <= 4 && s.firstOrNull()?.isUpperCase() == true

    /** OCR satırlarını tek cümleye çevirir ve sık OCR hatalarını düzeltir. */
    private fun temizle(satirlar: List<String>): String {
        val tekil = ArrayList<String>()
        for (s in satirlar) if (tekil.lastOrNull() != s) tekil.add(s) // gölge/kopya satırlar
        return tekil.joinToString(" ")
            .replace('|', 'I')
            .replace('’', '\'')
            .replace(Regex("[_~^*#<>{}\\[\\]]"), "")
            .replace(Regex("(\\p{L})- (\\p{L})"), "$1$2") // satır sonu tirelemesi
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAKS_METIN)
    }

    private fun sadelestir(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Oyunlarda sık görülen TAMAMI BÜYÜK HARF altyazı çeviride kötü sonuç verir;
     * normal cümle düzenine çevirir. Konuşmacı adı ("JOEL:") korunur.
     */
    private fun cumleDuzenle(s: String): String {
        val harfler = s.filter { it.isLetter() }
        if (harfler.length < 6 || harfler.count { it.isUpperCase() } * 10 < harfler.length * 7) return s
        val sb = StringBuilder(s.lowercase())
        var basla = true
        for (i in sb.indices) {
            val ch = sb[i]
            if (basla && ch.isLetter()) { sb.setCharAt(i, ch.uppercaseChar()); basla = false }
            if (ch == '.' || ch == '!' || ch == '?' || ch == ':') basla = true
        }
        return sb.toString().replace(Regex("\\bi\\b"), "I")
    }

    /** 0..1 arası benzerlik (OCR titremesini aynı cümle saymak için). */
    private fun benzerlik(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (abs(a.length - b.length) > maxOf(a.length, b.length) / 4) return 0.0
        val onceki = IntArray(b.length + 1) { it }
        val simdiki = IntArray(b.length + 1)
        for (i in 1..a.length) {
            simdiki[0] = i
            for (j in 1..b.length) {
                val maliyet = if (a[i - 1] == b[j - 1]) 0 else 1
                simdiki[j] = minOf(simdiki[j - 1] + 1, onceki[j] + 1, onceki[j - 1] + maliyet)
            }
            System.arraycopy(simdiki, 0, onceki, 0, simdiki.size)
        }
        return 1.0 - onceki[b.length].toDouble() / maxOf(a.length, b.length)
    }

    // ------------------------------------------------------------------ Kapatma

    private var tanima5: OyunTanima? = null
    @Volatile private var uyuyor = false
    /** TV açılınca/ekran açılınca kendiliğinden başladı: sessiz çalış, PS5'i uyandırma */
    @Volatile private var otomatikMod = false

    /** TV bekleme modunda: PS5 bağlantısını ve taramayı bırak (hizmet ayakta kalır). */
    private fun uyu() {
        if (uyuyor || !calisiyor) return
        uyuyor = true
        isciHandler?.removeCallbacks(tara)
        tanima5?.durdur(); tanima5 = null
        runCatching { ps5?.durdur() }
        ps5 = null
        okuyucu = null
        katman?.gizle(); yerinde?.gizle(); sayfaKatman?.temizle()
        sonNormal = ""; oncekiImza = null
    }

    /** TV açıldı: PS5'e yeniden bağlan (PS5 dinlenme modundaysa uyandırılır). */
    private fun uyan() {
        if (!uyuyor || !calisiyor) return
        uyuyor = false
        otomatikMod = true
        ps5BaglantisiniBaslat()
    }

    /** PS5'te açılan oyun değişti: paketi varsa seç (gerekirse indir), yoksa bilgi ver. */
    private fun oyunAlgilandi(uygulama: String) {
        if (!calisiyor) return
        val id = OyunTanima.eslestir(uygulama)
        if (id == null) {
            if (ayar.oyunId != "genel") { ayar.oyunId = "genel"; ayarlariUygula() }
            katman?.bilgi("🎮 $uygulama — paketi yok, genel çeviri. (Oyunlarım > yapay zekâyla ekleyebilirsin)")
            ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 5000)
            return
        }
        if (id == ayar.oyunId) return
        PaketYonetici.ekle(id) { hata ->
            if (!calisiyor || hata != null) return@ekle
            val p = OyunProfili.bul(id)
            ayar.oyunId = p.id
            ayar.bolgeUygula(this, p)
            ayarlariUygula()
            katman?.bilgi("🎮 ${p.ad} algılandı — oyun paketi açık ✓")
            ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 3000)
        }
    }

    override fun onDestroy() {
        calisiyor = false
        tanima5?.durdur(); tanima5 = null
        sunucu?.durdur(); sunucu = null
        gecmisKatman?.kapat()
        ana.removeCallbacksAndMessages(null)
        runCatching { ps5?.durdur() }
        ps5 = null
        ekranKapaliAlici?.let { runCatching { unregisterReceiver(it) } }
        ekranKapaliAlici = null
        val h = isciHandler
        runCatching { okuyucu?.setOnImageAvailableListener(null, null) }
        runCatching { h?.removeCallbacksAndMessages(null) }
        runCatching { sanalEkran?.release() }
        runCatching { projeksiyon?.stop() }
        runCatching { tanima?.close() }
        runCatching { cevirmen?.close() }
        runCatching { dilTanima?.close() }
        dilTanima = null
        duraklatildi = false
        cevirmen = null; tanima = null
        runCatching { katman?.kaldir() }
        runCatching { sayfaKatman?.kaldir() }
        runCatching { yerinde?.kaldir() }
        yerinde = null
        sayfaKatman = null
        katman = null
        // Görüntü belleğini işçi iş parçacığında, son iş bittikten sonra bırak
        if (h != null) {
            h.post {
                runCatching { okuyucu?.close() }
                tamBitmap?.recycle(); tamBitmap = null
                if (!mesgul) { seritBitmap?.recycle(); seritBitmap = null }
                isci?.quitSafely()
            }
        } else {
            runCatching { okuyucu?.close() }
        }
        super.onDestroy()
    }
}
