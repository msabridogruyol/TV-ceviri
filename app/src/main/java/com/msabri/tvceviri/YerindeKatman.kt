package com.msabri.tvceviri

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * PS5 modunda altyazı çevirisini orijinal altyazının tam yerinde (üstünü örterek) gösterir.
 * Bölünmüş ekranda her yarının altyazısı kendi yarısında görünür.
 * Görüntü ağdan okunduğu için üstünü örtmek okumayı engellemez.
 */
class YerindeKatman(private val context: Context) {

    data class Parca(val alan: Rect, val metin: String, val yarimEkran: Boolean)

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var kok: FrameLayout? = null
    private val havuz = ArrayList<TextView>()
    private val ekranG = context.resources.displayMetrics.widthPixels

    private fun kur(): FrameLayout {
        kok?.let { return it }
        val f = FrameLayout(context)
        wm.addView(f, WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START })
        kok = f
        return f
    }

    fun goster(parcalar: List<Parca>, ayar: Ayarlar) {
        val f = kur()
        while (havuz.size < parcalar.size) {
            val tv = TextView(context)
            havuz.add(tv)
            f.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        for (i in havuz.indices) {
            val tv = havuz[i]
            if (i >= parcalar.size) { tv.visibility = View.GONE; continue }
            val p = parcalar[i]
            // Genişlik: bölünmüş ekranda yarım ekran, değilse ayardaki şerit genişliği
            val maksG = if (p.yarimEkran) (ekranG * 0.48f).toInt() else ekranG * ayar.seritGenislik / 100
            Gorunum.uygula(tv, ayar, maksG)
            tv.maxLines = maxOf(ayar.maksSatir, p.metin.count { it == '\n' } + 1)
            tv.text = Renklendir.uygula(p.metin, ayar.konusmaciRenk)
            tv.minWidth = minOf(p.alan.width() + 24, maksG)
            // Ölç ve orijinal altyazının ortasına hizala; alt kenarı orijinalin alt kenarına yakın tut
            tv.measure(
                View.MeasureSpec.makeMeasureSpec(maksG, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val g = tv.measuredWidth
            val y = tv.measuredHeight
            val lp = tv.layoutParams as FrameLayout.LayoutParams
            val sinirSol = if (p.yarimEkran && p.alan.centerX() >= ekranG / 2) ekranG / 2 else 0
            val sinirSag = if (p.yarimEkran && p.alan.centerX() < ekranG / 2) ekranG / 2 else ekranG
            lp.leftMargin = (p.alan.centerX() - g / 2).coerceIn(sinirSol, (sinirSag - g).coerceAtLeast(sinirSol))
            lp.topMargin = (p.alan.bottom + 6 - y).coerceAtLeast(0)
            tv.layoutParams = lp
            tv.visibility = View.VISIBLE
        }
    }

    fun gizle() {
        havuz.forEach { if (it.visibility != View.GONE) it.visibility = View.GONE }
    }

    fun kaldir() {
        kok?.let { runCatching { wm.removeView(it) } }
        kok = null
        havuz.clear()
    }
}
