package com.msabri.tvceviri

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Diğer uygulamaların (ve HDMI görüntüsünün) üstünde duran altyazı şeridi.
 * FLAG_SECURE: kendi Türkçe yazımız ekran kaydına girmesin, OCR onu tekrar okumasın.
 */
class Katman(private val context: Context, private val ekranYukseklik: Int) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var kutu: LinearLayout? = null
    private var turkce: TextView? = null
    private var orijinal: TextView? = null
    private var cerceve: View? = null
    private var maksSatir = 3

    private fun tabanParametre(): WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    private var renkAcik = true

    fun kur(ayar: Ayarlar) {
        renkAcik = ayar.konusmaciRenk
        kaldir()
        maksSatir = ayar.maksSatir
        val yaziPx = ayar.yaziBoyutu.toFloat()

        val l = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
        }
        val ekranGenislik = context.resources.displayMetrics.widthPixels
        val tr = TextView(context).apply { Gorunum.uygula(this, ayar, ekranGenislik) }
        val en = TextView(context).apply {
            setTextColor(Color.rgb(255, 235, 130))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, yaziPx * 0.6f)
            setBackgroundColor(Color.argb((ayar.arkaOpaklik * 200 / 100).coerceIn(0, 255), 0, 0, 0))
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
            maxWidth = ekranGenislik * ayar.seritGenislik / 100
            setPadding(20, 4, 20, 6)
            gravity = Gravity.CENTER
            maxLines = 2
            visibility = if (ayar.orijinaliGoster) View.INVISIBLE else View.GONE
        }
        val kapsayici = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        l.addView(tr, kapsayici)
        l.addView(en, LinearLayout.LayoutParams(kapsayici))

        val lp = tabanParametre().apply {
            flags = flags or WindowManager.LayoutParams.FLAG_SECURE
            when {
                ayar.konum == 1 -> {
                    gravity = Gravity.TOP
                    y = (ekranYukseklik * 0.04).toInt()
                }
                ayar.bolgeUst < 20 -> {
                    // Bölge ekranın tepesindeyse üstünde yer yok: bölgenin hemen altına koy
                    gravity = Gravity.TOP
                    y = ekranYukseklik * ayar.bolgeAlt / 100 + 6
                }
                else -> {
                    // Altyazı bölgesinin hemen üstüne yerleş (alttan uzaklık).
                    // Orijinal altyazıyı kapatmıyoruz; kapatırsak OCR onu okuyamaz.
                    gravity = Gravity.BOTTOM
                    y = ekranYukseklik - ekranYukseklik * ayar.bolgeUst / 100 + 6
                }
            }
        }
        wm.addView(l, lp)
        kutu = l; turkce = tr; orijinal = en
    }

    /** Ayarlar değişince şeridi yeni konum/boyutla yeniden kurar; gösterilen metni korur. */
    fun yenile(ayar: Ayarlar) {
        renkAcik = ayar.konusmaciRenk
        val eskiMetin = turkce?.text?.toString()
        val gorunur = kutu?.visibility == View.VISIBLE
        kur(ayar)
        if (gorunur && !eskiMetin.isNullOrEmpty()) goster(eskiMetin, null)
    }

    fun goster(ceviri: String, kaynak: String?) {
        val tr = turkce ?: return
        if (tr.text?.toString() == ceviri && kutu?.visibility == View.VISIBLE) return // gereksiz yeniden çizim yok
        // Alt alta parçalar varsa hepsi görünsün (ayardaki satır sınırının altına düşmeden)
        tr.maxLines = maxOf(maksSatir, ceviri.count { it == '\n' } + 1)
        tr.text = Renklendir.uygula(ceviri, renkAcik)
        orijinal?.let { o ->
            if (o.visibility != View.GONE) {
                o.text = kaynak ?: ""
                o.visibility = if (kaynak.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
            }
        }
        kutu?.visibility = View.VISIBLE
    }

    fun bilgi(mesaj: String) = goster(mesaj, null)

    fun gizle() {
        if (kutu?.visibility != View.GONE) kutu?.visibility = View.GONE
    }

    fun gorunurMu(): Boolean = kutu?.visibility == View.VISIBLE

    /** Taranan bölgeyi birkaç saniye yeşil çerçeveyle gösterir. */
    fun cerceveGoster(ustYuzde: Int, altYuzde: Int, solYuzde: Int = 0, sagYuzde: Int = 100) {
        cerceveGizle()
        val ekranGenislik = context.resources.displayMetrics.widthPixels
        val yukseklik = ekranYukseklik * (altYuzde - ustYuzde) / 100
        val v = object : View(context) {
            private val boya = Paint().apply {
                color = Color.rgb(0, 230, 118); style = Paint.Style.STROKE; strokeWidth = 6f
            }
            override fun onDraw(c: Canvas) {
                c.drawRect(3f, 3f, width - 3f, height - 3f, boya)
            }
        }
        val lp = tabanParametre().apply {
            height = yukseklik
            width = ekranGenislik * (sagYuzde - solYuzde) / 100
            gravity = Gravity.TOP or Gravity.START
            x = ekranGenislik * solYuzde / 100
            y = ekranYukseklik * ustYuzde / 100
        }
        wm.addView(v, lp)
        cerceve = v
    }

    fun cerceveGizle() {
        cerceve?.let { runCatching { wm.removeView(it) } }
        cerceve = null
    }

    private var tanilamaYazi: TextView? = null

    /** Sol üstte küçük tanılama satırı (null: kaldır). */
    fun tanilama(metin: String?) {
        if (metin == null) {
            tanilamaYazi?.let { runCatching { wm.removeView(it) } }
            tanilamaYazi = null
            return
        }
        val tv = tanilamaYazi ?: TextView(context).apply {
            setTextColor(Color.rgb(0, 230, 118))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setBackgroundColor(Color.argb(190, 0, 0, 0))
            setPadding(14, 6, 14, 8)
            maxLines = 3
            val lp = tabanParametre().apply {
                width = WindowManager.LayoutParams.WRAP_CONTENT
                gravity = Gravity.TOP or Gravity.START
                x = 20; y = 20
                flags = flags or WindowManager.LayoutParams.FLAG_SECURE
            }
            wm.addView(this, lp)
            tanilamaYazi = this
        }
        tv.text = metin
    }

    fun kaldir() {
        tanilama(null)
        cerceveGizle()
        kutu?.let { runCatching { wm.removeView(it) } }
        kutu = null; turkce = null; orijinal = null
    }
}
