package com.msabri.tvceviri

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Mavi tuş: son altyazılar (İngilizce + Türkçe) ve telefondan düzeltme QR kodu. */
class GecmisKatman(private val context: Context) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var kok: LinearLayout? = null
    val acik get() = kok != null

    fun goster(kayitlar: List<Pair<String, String>>, qr: Bitmap?, adres: String?) {
        kapat()
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val kutu = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat(); setColor(Color.argb(240, 12, 10, 30)); setStroke(dp(2), Color.rgb(59, 130, 246))
            }
        }
        val liste = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        liste.addView(TextView(context).apply {
            text = "🕘  Son altyazılar"; setTextColor(Color.rgb(147, 197, 253)); typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); setPadding(0, 0, 0, dp(8))
        })
        if (kayitlar.isEmpty()) liste.addView(TextView(context).apply {
            text = "Henüz çevrilen altyazı yok."; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        })
        kayitlar.take(7).forEach { (en, tr) ->
            liste.addView(TextView(context).apply {
                text = tr; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); maxLines = 3
                setPadding(0, dp(6), 0, 0)
            })
            liste.addView(TextView(context).apply {
                text = en; setTextColor(Color.argb(150, 255, 255, 255)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 2
            })
        }
        liste.addView(TextView(context).apply {
            text = "Mavi tuş: kapat"; setTextColor(Color.argb(140, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(0, dp(10), 0, 0)
        })
        kutu.addView(liste, LinearLayout.LayoutParams((context.resources.displayMetrics.widthPixels * 0.5f).toInt(), -2))
        if (qr != null) {
            val sag = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), 0, 0, 0) }
            sag.addView(ImageView(context).apply { setImageBitmap(qr) }, LinearLayout.LayoutParams(dp(150), dp(150)))
            sag.addView(TextView(context).apply {
                text = "Yanlış çeviri mi?\nTelefonla okut, düzelt"; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(6), 0, 0)
            })
            kutu.addView(sag)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        runCatching { wm.addView(kutu, lp); kok = kutu }
    }

    fun kapat() { kok?.let { runCatching { wm.removeView(it) } }; kok = null }
}
