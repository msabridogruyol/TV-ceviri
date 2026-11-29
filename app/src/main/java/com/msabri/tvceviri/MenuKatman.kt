package com.msabri.tvceviri

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Menü modu: ekrandaki her yazının Türkçesini kendi yerinde gösteren tam ekran katman.
 *  • PS5 modunda: görüntü ağdan okunduğu için etiket orijinal yazının tam üstüne konur.
 *  • TV ekranı modunda: etiket yazının yanına konur (üstüne konursa OCR orijinali okuyamaz).
 */
class MenuKatman(private val context: Context, private val ustuneKoy: Boolean) {

    data class Etiket(val x: Int, val y: Int, val g: Int, val y2: Int, val metin: String)

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var kok: FrameLayout? = null
    private val havuz = ArrayList<TextView>()
    private val ekranG = context.resources.displayMetrics.widthPixels

    private fun kur(): FrameLayout {
        kok?.let { return it }
        val f = FrameLayout(context)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(f, lp)
        kok = f
        return f
    }

    private fun yeniEtiket(): TextView = TextView(context).apply {
        setTextColor(Color.rgb(255, 241, 118))
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
        setShadowLayer(3f, 0f, 1f, Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = 8f
            setColor(Color.argb(215, 10, 10, 20))
            setStroke(2, Color.argb(160, 167, 139, 250))
        }
        setPadding(10, 2, 10, 4)
    }

    fun goster(etiketler: List<Etiket>) {
        val f = kur()
        while (havuz.size < etiketler.size) {
            val tv = yeniEtiket()
            havuz.add(tv)
            f.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        for (i in havuz.indices) {
            val tv = havuz[i]
            if (i >= etiketler.size) { tv.visibility = View.GONE; continue }
            val e = etiketler[i]
            val yukseklik = (e.y2 - e.y).coerceAtLeast(12)
            tv.text = e.metin
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, (yukseklik * 0.72f).coerceIn(16f, 46f))
            val lp = tv.layoutParams as FrameLayout.LayoutParams
            if (ustuneKoy) {
                lp.leftMargin = (e.x - 6).coerceAtLeast(0)
                lp.topMargin = (e.y - 4).coerceAtLeast(0)
                tv.minWidth = e.g + 12
                tv.maxWidth = (ekranG - lp.leftMargin).coerceAtLeast(200)
            } else {
                // Yazının sağına; ekranın sağ tarafındaysa soluna
                val sag = e.x + e.g + 12
                tv.minWidth = 0
                if (sag < ekranG * 0.70) {
                    lp.leftMargin = sag
                    tv.maxWidth = ekranG - sag
                } else {
                    tv.maxWidth = (e.x - 12).coerceAtLeast(200)
                    lp.leftMargin = (e.x - 12 - tv.maxWidth).coerceAtLeast(0)
                }
                lp.topMargin = (e.y - 4).coerceAtLeast(0)
            }
            tv.layoutParams = lp
            tv.visibility = View.VISIBLE
        }
    }

    fun temizle() {
        havuz.forEach { it.visibility = View.GONE }
    }

    fun kaldir() {
        kok?.let { runCatching { wm.removeView(it) } }
        kok = null
        havuz.clear()
    }
}
