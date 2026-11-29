package com.msabri.tvceviri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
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
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.LruCache
import android.view.WindowManager
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Ekranı yakalar -> altyazı bölgesini keser -> OCR -> EN→TR çeviri -> Katman'da gösterir.
 * Ön plan hizmeti olarak çalışır; uygulamadan çıkınca da devam eder.
 */
class CeviriService : Service() {

    companion object {
        const val EYLEM_DURDUR = "durdur"
        const val EK_KOD = "kod"
        const val EK_VERI = "veri"
        private const val KANAL = "ceviri"
        @Volatile var calisiyor = false
    }

    private val ana = Handler(Looper.getMainLooper())
    private lateinit var isci: HandlerThread
    private lateinit var isciHandler: Handler

    private var projeksiyon: MediaProjection? = null
    private var sanalEkran: VirtualDisplay? = null
    private var okuyucu: ImageReader? = null
    private var katman: Katman? = null
    private lateinit var ayar: Ayarlar

    private var tanima: TextRecognizer? = null
    private var cevirmen: Translator? = null
    private var modelHazir = false

    private var ekranG = 0
    private var ekranY = 0
    private var yakalaG = 0
    private var yakalaY = 0

    @Volatile private var mesgul = false
    private var sonNormal = ""
    private var sonGorulme = 0L
    private var cerceveBitis = 0L
    private val onbellek = LruCache<String, String>(300)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == EYLEM_DURDUR) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (calisiyor) return START_NOT_STICKY

        onPlanaGec()

        val kod = intent?.getIntExtra(EK_KOD, 0) ?: 0
        val veri: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EK_VERI, Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(EK_VERI)
        if (veri == null) { stopSelf(); return START_NOT_STICKY }

        ayar = Ayarlar(this)
        ekranOlcusu()

        katman = Katman(this, ekranY).also {
            it.kur(ayar)
            it.bilgi("TV Çeviri başladı • Türkçe paket hazırlanıyor…")
            it.cerceveGoster(ayar.bolgeUst, ayar.bolgeAlt)
        }
        cerceveBitis = SystemClock.uptimeMillis() + 5000
        ana.postDelayed({ katman?.cerceveGizle(); if (sonNormal.isEmpty()) katman?.gizle() }, 5000)

        isci = HandlerThread("tarama").also { it.start() }
        isciHandler = Handler(isci.looper)

        motorlariHazirla()
        yakalamayiBaslat(kod, veri)
        calisiyor = true
        return START_NOT_STICKY
    }

    private fun onPlanaGec() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(KANAL, "Çeviri", NotificationManager.IMPORTANCE_LOW)
        )
        val durdur = PendingIntent.getService(
            this, 1, Intent(this, CeviriService::class.java).setAction(EYLEM_DURDUR),
            PendingIntent.FLAG_IMMUTABLE
        )
        val bildirim = Notification.Builder(this, KANAL)
            .setContentTitle("TV Çeviri çalışıyor")
            .setContentText("Altyazılar Türkçeye çevriliyor")
            .setSmallIcon(R.drawable.ikon)
            .addAction(Notification.Action.Builder(null, "Durdur", durdur).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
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
        // 1920 genişliğe kadar yakala: altyazı okunacak kadar net, TV'yi yormayacak kadar küçük
        yakalaG = minOf(1920, ekranG)
        yakalaY = ekranY * yakalaG / ekranG
    }

    private fun motorlariHazirla() {
        tanima = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val c = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.TURKISH)
                .build()
        )
        cevirmen = c
        c.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                modelHazir = true
                katman?.bilgi("Hazır ✓ Altyazı bekleniyor…")
                ana.postDelayed({ if (sonNormal.isEmpty()) katman?.gizle() }, 2500)
            }
            .addOnFailureListener { e ->
                katman?.bilgi("Türkçe paket indirilemedi: ${e.message} • İnternet bağlantısını kontrol edin")
            }
    }

    private fun yakalamayiBaslat(kod: Int, veri: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = mpm.getMediaProjection(kod, veri) ?: run { stopSelf(); return }
        projeksiyon = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { ana.post { stopSelf() } }
        }, ana)

        val ir = ImageReader.newInstance(yakalaG, yakalaY, PixelFormat.RGBA_8888, 2)
        okuyucu = ir
        sanalEkran = mp.createVirtualDisplay(
            "tvceviri", yakalaG, yakalaY, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, isciHandler
        )
        isciHandler.postDelayed(tara, 800)
    }

    private val tara: Runnable = object : Runnable {
        override fun run() {
            if (!calisiyor) return
            try {
                if (!mesgul && modelHazir && SystemClock.uptimeMillis() > cerceveBitis) birKare()
            } catch (_: Throwable) {
                mesgul = false
            }
            isciHandler.postDelayed(this, ayar.aralikMs.toLong())
        }
    }

    private fun birKare() {
        val ir = okuyucu ?: return
        val img = ir.acquireLatestImage() ?: return
        val serit: Bitmap
        try {
            val plane = img.planes[0]
            val pikselAdim = plane.pixelStride
            val satirAdim = plane.rowStride
            val tamG = satirAdim / pikselAdim
            val tam = Bitmap.createBitmap(tamG, yakalaY, Bitmap.Config.ARGB_8888)
            tam.copyPixelsFromBuffer(plane.buffer)
            val ust = yakalaY * ayar.bolgeUst / 100
            val alt = yakalaY * ayar.bolgeAlt / 100
            serit = Bitmap.createBitmap(tam, 0, ust, yakalaG, (alt - ust).coerceAtLeast(10))
            if (serit !== tam) tam.recycle()
        } finally {
            img.close()
        }

        mesgul = true
        val t = tanima ?: run { mesgul = false; return }
        t.process(InputImage.fromBitmap(serit, 0))
            .addOnSuccessListener { sonuc ->
                val satirlar = sonuc.textBlocks
                    .flatMap { it.lines }
                    .sortedBy { it.boundingBox?.top ?: 0 }
                    .map { it.text.trim() }
                    .filter { s -> s.count { it.isLetter() } >= 2 }
                metniIsle(satirlar.joinToString(" "))
            }
            .addOnCompleteListener {
                serit.recycle()
                mesgul = false
            }
    }

    private fun metniIsle(hamMetin: String) {
        val metin = temizle(hamMetin)
        val simdi = SystemClock.uptimeMillis()
        if (metin.length < 3) {
            // Altyazı kayboldu: kısa bir süre sonra şeridi gizle
            if (sonNormal.isNotEmpty() && simdi - sonGorulme > 1500) {
                sonNormal = ""
                katman?.gizle()
            }
            return
        }
        val normal = metin.lowercase().filter { it.isLetterOrDigit() }
        if (normal == sonNormal || benzerlik(normal, sonNormal) > 0.85) {
            sonGorulme = simdi
            return
        }
        sonNormal = normal
        sonGorulme = simdi

        onbellek.get(normal)?.let { katman?.goster(it, metin); return }
        cevirmen?.translate(metin)
            ?.addOnSuccessListener { tr ->
                onbellek.put(normal, tr)
                if (normal == sonNormal) katman?.goster(tr, metin)
            }
    }

    /** OCR'ın sık yaptığı hataları temizler. */
    private fun temizle(s: String): String = s
        .replace('|', 'I')
        .replace(Regex("[_~^*#<>]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** 0..1 arası benzerlik (OCR titremesini aynı cümle saymak için). */
    private fun benzerlik(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (kotlin.math.abs(a.length - b.length) > maxOf(a.length, b.length) / 4) return 0.0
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

    override fun onDestroy() {
        calisiyor = false
        runCatching { isciHandler.removeCallbacksAndMessages(null) }
        runCatching { sanalEkran?.release() }
        runCatching { okuyucu?.close() }
        runCatching { projeksiyon?.stop() }
        runCatching { tanima?.close() }
        runCatching { cevirmen?.close() }
        katman?.kaldir()
        if (::isci.isInitialized) isci.quitSafely()
        super.onDestroy()
    }
}
