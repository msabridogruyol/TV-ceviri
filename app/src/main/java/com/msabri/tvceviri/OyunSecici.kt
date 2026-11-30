package com.msabri.tvceviri

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Sarı tuşla açılan hızlı oyun seçici (oyun açıkken de çalışır).
 * Sarı / aşağı: sonraki, yukarı: önceki, OK: hemen uygula, geri: iptal. 4 sn dokunulmazsa seçili olan uygulanır.
 * "Genel çeviri" seçilirse oyuna özel paket kullanılmaz; bir oyun seçilirse o oyunun ad/terim paketi,
 * altyazı bölgesi ve çeviri hafızası devreye girer.
 */
class OyunSecici(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val el = Handler(Looper.getMainLooper())
    private var kok: LinearLayout? = null
    private val satirlar = ArrayList<TextView>()
    private var secili = 0
    private var liste = OyunProfili.HEPSI
    private val zamanAsimi = Runnable { uygula() }

    val acik get() = kok != null

    private fun ad(p: OyunProfili) = if (p.id == "genel") "Genel çeviri" else p.ad

    fun ac() {
        if (acik) { ileri(1); return }
        val ayar = Ayarlar(context)
        liste = OyunProfili.HEPSI
        secili = liste.indexOfFirst { it.id == ayar.oyunId }.coerceAtLeast(0)
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val kutu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.argb(238, 14, 14, 26))
                setStroke(dp(2), Color.rgb(234, 179, 8))
            }
        }
        kutu.addView(TextView(context).apply {
            text = "🎮  Çeviri paketi seç"
            setTextColor(Color.rgb(250, 204, 21)); typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); setPadding(0, 0, 0, dp(10))
        })
        satirlar.clear()
        liste.forEach { p ->
            val t = TextView(context).apply {
                text = ad(p)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setPadding(dp(14), dp(8), dp(14), dp(8))
            }
            satirlar.add(t); kutu.addView(t)
        }
        kutu.addView(TextView(context).apply {
            text = "Sarı / ▲▼: değiştir   OK: seç   Geri: iptal"
            setTextColor(Color.argb(170, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(10), 0, 0)
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        runCatching { wm.addView(kutu, lp); kok = kutu }
            .onFailure { Uygulama.hataKaydet(context, "Oyun seçici açılamadı", it); return }
        boya(); sayac()
    }

    fun ileri(yon: Int) {
        secili = (secili + yon).mod(liste.size); boya(); sayac()
    }

    private fun sayac() { el.removeCallbacks(zamanAsimi); el.postDelayed(zamanAsimi, 4000) }

    private fun boya() {
        satirlar.forEachIndexed { i, t ->
            val sec = i == secili
            t.setTextColor(if (sec) Color.BLACK else Color.WHITE)
            t.typeface = if (sec) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            t.text = (if (sec) "▶  " else "     ") + ad(liste[i])
            t.background = if (sec) GradientDrawable().apply {
                cornerRadius = 20f; setColor(Color.rgb(250, 204, 21))
            } else null
        }
    }

    fun uygula() {
        val p = liste[secili]
        val ayar = Ayarlar(context)
        ayar.oyunId = p.id
        ayar.bolgeAlt = 100; ayar.bolgeUst = p.bolgeUst; ayar.bolgeAlt = p.bolgeAlt
        if (CeviriService.calisiyor) runCatching {
            context.startService(Intent(context, CeviriService::class.java).setAction(CeviriService.EYLEM_AYAR_YENILE))
        }
        kapat()
        bildir("✓  " + ad(p))
    }

    fun kapat() {
        el.removeCallbacks(zamanAsimi)
        kok?.let { runCatching { wm.removeView(it) } }
        kok = null
    }

    /** Seçimden sonra 1,5 sn görünen küçük onay. */
    private fun bildir(metin: String) {
        val d = context.resources.displayMetrics.density
        val t = TextView(context).apply {
            text = metin; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding((18 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply { cornerRadius = 40f; setColor(Color.rgb(250, 204, 21)) }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = (40 * d).toInt() }
        runCatching {
            wm.addView(t, lp)
            el.postDelayed({ runCatching { wm.removeView(t) } }, 1500)
        }
    }
}
