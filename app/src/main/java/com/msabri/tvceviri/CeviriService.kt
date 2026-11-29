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
        }
        if (calisiyor) return START_NOT_STICKY

        ps5Modu = intent?.getIntExtra(EK_KAYNAK, 0) == 1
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
        sonBolge = ayar.bolgeUst * 1000 + ayar.bolgeAlt
        ekranOlcusu()

        try {
            katman = Katman(this, ekranY).also {
                it.kur(ayar)
                it.bilgi("TV Çeviri başladı • Türkçe paket hazırlanıyor…")
            }
            cerceveyiGoster(5000)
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
            yakalaG = Ps5Baglanti.GENISLIK; yakalaY = Ps5Baglanti.YUKSEKLIK
            return
        }
        val hedef = if (ayar.netlik == 1) 1920 else 1280
        yakalaG = minOf(hedef, ekranG)
        yakalaY = (ekranY.toLong() * yakalaG / ekranG).toInt()
    }

    private fun cerceveyiGoster(sure: Long) {
        cerceveBitis = SystemClock.uptimeMillis() + sure
        katman?.cerceveGoster(ayar.bolgeUst, ayar.bolgeAlt)
        ana.postDelayed({
            katman?.cerceveGizle()
            if (sonNormal.isEmpty() && modelHazir) katman?.gizle()
        }, sure)
    }

    private fun ayarlariUygula() {
        if (!calisiyor) return
        try {
            katman?.yenile(ayar)
            // Yeşil çerçeveyi yalnızca okuma bölgesi değiştiyse göster (renk vb. değişiminde değil)
            val bolge = ayar.bolgeUst * 1000 + ayar.bolgeAlt
            if (bolge != sonBolge) {
                sonBolge = bolge
                cerceveyiGoster(3000)
                oncekiImza = null // yeni bölge: yeniden oku
            }
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "Ayar uygulanamadı", t)
        }
    }

    private fun ekranKapaninca() {
        // TV bekleme moduna geçince boşuna çalışmasın
        val alici = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { stopSelf() }
        }
        val filtre = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(alici, filtre, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(alici, filtre)
        ekranKapaliAlici = alici
    }

    // ------------------------------------------------------------------ Motorlar

    private fun motorlariHazirla() {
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
        val b = Ps5Baglanti(Ps5Kayit(this), h, object : Ps5Baglanti.Dinleyici {
            override fun durum(mesaj: String, hata: Boolean) {
                if (!calisiyor) return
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
        b.baslat()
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
                if (!duraklatildi && !mesgul && !kareBekleniyor && modelHazir && simdi > cerceveBitis) {
                    kareBekleniyor = true
                    kareIstemeZamani = simdi
                    if (!surekliMod) sanalEkran?.surface = okuyucu?.surface
                }
            } catch (t: Throwable) {
                kareBekleniyor = false
            }
            h.postDelayed(this, ayar.aralikMs.toLong())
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
        if (!modelHazir || SystemClock.uptimeMillis() < cerceveBitis) { img.close(); return }
        var serit: Bitmap? = null
        try {
            serit = if (img.format == android.graphics.ImageFormat.YUV_420_888) yuvSerit(img) else rgbaSerit(img)
        } catch (t: Throwable) {
            serit = null
        } finally {
            img.close()
        }
        if (serit != null) seritiIsle(serit)
    }

    private fun seritSinirlari(): Pair<Int, Int> {
        val ust = (yakalaY * ayar.bolgeUst / 100).coerceIn(0, yakalaY - 16)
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
        var tam = tamBitmap
        if (tam == null || tam.width != tamG || tam.height != yakalaY) {
            tam?.recycle()
            tam = Bitmap.createBitmap(tamG, yakalaY, Bitmap.Config.ARGB_8888)
            tamBitmap = tam
        }
        plane.buffer.rewind()
        tam!!.copyPixelsFromBuffer(plane.buffer)
        val (ust, yuk) = seritSinirlari()
        val serit = seritBitmapi(yuk)
        seritTuval!!.drawBitmap(tam, Rect(0, ust, yakalaG, ust + yuk), Rect(0, 0, yakalaG, yuk), null)
        return serit
    }

    private var griPiksel: IntArray? = null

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
        val satir = ByteArray(satirAdim)
        for (j in 0 until yuk) {
            val kaynakSatir = (kirp.top + ust + j).coerceAtMost(kirp.bottom - 1)
            buf.position(kaynakSatir * satirAdim)
            buf.get(satir, 0, minOf(satirAdim, buf.remaining()))
            val o = j * yakalaG
            for (i in 0 until g) {
                val v = satir[(kirp.left + i) * pikselAdim].toInt() and 0xff
                piksel[o + i] = (0xff shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        serit.setPixels(piksel, 0, yakalaG, 0, 0, yakalaG, yuk)
        return serit
    }

    private fun seritiIsle(serit: Bitmap) {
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
        try {
            t.process(InputImage.fromBitmap(serit, 0))
                .addOnSuccessListener { sonuc ->
                    val satirlar = sonuc.textBlocks
                        .flatMap { it.lines }
                        .sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
                        .map { it.text.trim() }
                        .filter { satirGecerli(it) }
                    metinGeldi(satirlar)
                }
                .addOnFailureListener { /* tek kare hatası: sonraki taramada tekrar denenir */ }
                .addOnCompleteListener { mesgul = false }
        } catch (t2: Throwable) {
            mesgul = false
        }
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

    private fun metinGeldi(satirlar: List<String>) {
        if (!calisiyor) return
        siyahSayac = 0
        val metin = temizle(satirlar)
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
        if (ayar.bekleOturmasini) {
            val aday = adayNormal
            if (aday != null && (aday == normal || benzerlik(aday, normal) > 0.9)) {
                onayla(metin, normal)
            } else {
                adayNormal = normal; adayMetin = metin // bir sonraki taramada aynıysa çevrilecek
            }
        } else {
            onayla(metin, normal)
        }
    }

    /** Görüntü değişmedi: bekleyen aday varsa artık oturmuş demektir. */
    private fun kareAyni() {
        if (!calisiyor) return
        siyahSayac = 0
        val simdi = SystemClock.uptimeMillis()
        val aday = adayNormal
        val adayYazi = adayMetin
        if (aday != null && adayYazi != null) { onayla(adayYazi, aday); return }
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
        if (sonNormal.isNotEmpty() && simdi - sonGorulme > KAYBOLMA_MS) {
            sonNormal = ""
            katman?.gizle()
        }
    }

    private fun onayla(metin: String, normal: String) {
        sonNormal = normal
        sonGorulme = SystemClock.uptimeMillis()
        adayNormal = null; adayMetin = null
        cevir(metin, normal)
    }

    private fun cevir(metin: String, normal: String) {
        onbellek.get(normal)?.let {
            if (it == ATLA) katman?.gizle() else katman?.goster(it, metin)
            return
        }
        // Türkçeye özgü harf varsa (ğ, ı, ş, İ) zaten Türkçedir: dokunma
        if (turkceGibi(metin)) { onbellek.put(normal, ATLA); katman?.gizle(); return }
        val c = cevirmen ?: return
        if (ceviriSuruyor) { bekleyenMetin = metin; return } // sadece en yenisi bekler
        ceviriSuruyor = true
        val dt = dilTanima
        if (dt == null) { ceviriYap(c, metin, normal); return }
        try {
            dt.identifyLanguage(metin)
                .addOnSuccessListener { dil ->
                    // "und" = emin değil (kısa menü yazıları); Türkçe harf yoksa İngilizce say
                    if (dil == "en" || dil == "und") {
                        ceviriYap(c, metin, normal)
                    } else {
                        onbellek.put(normal, ATLA)
                        if (normal == sonNormal) katman?.gizle()
                        ceviriBitti()
                    }
                }
                .addOnFailureListener { ceviriYap(c, metin, normal) }
        } catch (t: Throwable) {
            ceviriYap(c, metin, normal)
        }
    }

    private fun ceviriYap(c: Translator, metin: String, normal: String) {
        try {
            c.translate(cumleDuzenle(metin))
                .addOnSuccessListener { tr ->
                    val sonuc = tr.trim()
                    if (sonuc.isNotEmpty()) {
                        onbellek.put(normal, sonuc)
                        if (normal == sonNormal && calisiyor && !duraklatildi) katman?.goster(sonuc, metin)
                    }
                }
                .addOnFailureListener { e ->
                    if (!ceviriHatasiGosterildi) {
                        ceviriHatasiGosterildi = true
                        Uygulama.hataKaydet(this, "Çeviri hatası", e)
                    }
                }
                .addOnCompleteListener { ceviriBitti() }
        } catch (t: Throwable) {
            ceviriBitti()
        }
    }

    private fun ceviriBitti() {
        ceviriSuruyor = false
        val sira = bekleyenMetin
        bekleyenMetin = null
        if (sira != null && calisiyor) {
            val n = sadelestir(temizle(listOf(sira)))
            if (n == sonNormal) cevir(sira, n)
        }
    }

    private fun turkceGibi(s: String): Boolean = s.any { it in "ğışĞİŞ" }

    /** Kumanda kısayolu: okumayı durdur / devam ettir. */
    private fun acKapa() {
        if (!calisiyor) return
        duraklatildi = !duraklatildi
        sonNormal = ""; adayNormal = null; adayMetin = null; oncekiImza = null; bekleyenMetin = null
        katman?.bilgi(if (duraklatildi) "Çeviri KAPALI  (açmak için aynı tuşa basın)" else "Çeviri AÇIK ✓")
        ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 1500)
    }

    // ------------------------------------------------------------------ Metin yardımcıları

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

    override fun onDestroy() {
        calisiyor = false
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
