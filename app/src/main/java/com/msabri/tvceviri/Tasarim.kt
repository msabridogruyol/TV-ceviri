package com.msabri.tvceviri

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** PS5 ve PSN ekranlarının ortak görünümü (ana ekranla aynı stil). */
class Tasarim(private val c: Context) {
    companion object {
        val MOR = Color.rgb(124, 58, 237)
        val MAVI = Color.rgb(37, 99, 235)
        val TURKUAZ = Color.rgb(6, 182, 212)
        val PEMBE = Color.rgb(236, 72, 153)
        val SOLUK = Color.rgb(165, 170, 200)
        val LAVANTA = Color.rgb(196, 181, 253)
        val YESIL = Color.rgb(52, 211, 153)
        val KIRMIZI = Color.rgb(248, 113, 113)
        val SARI = Color.rgb(251, 191, 36)
    }

    private val yog = c.resources.displayMetrics.density
    private val font: Typeface? = runCatching { c.resources.getFont(R.font.montserrat) }.getOrNull()

    fun dp(v: Int) = (v * yog).toInt()

    fun zemin(): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.rgb(15, 10, 40), Color.rgb(30, 27, 75), Color.rgb(12, 30, 60))
    )

    fun yazi(metin: String, sp: Float, agirlik: Int, renk: Int) = TextView(c).apply {
        text = metin
        textSize = sp
        setTextColor(renk)
        font?.let { typeface = it }
        setFontVariationSettings("'wght' $agirlik")
    }

    fun kart(baslik: String? = null): LinearLayout = LinearLayout(c).apply {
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

    fun odakArkaPlan(yaricap: Float, normalRenk: Int): StateListDrawable {
        val odak = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.argb(90, 124, 58, 237), Color.argb(70, 6, 182, 212))
        ).apply { cornerRadius = yaricap; setStroke(dp(2), Color.rgb(167, 139, 250)) }
        val normal = GradientDrawable().apply { cornerRadius = yaricap; setColor(normalRenk) }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), odak)
            addState(intArrayOf(android.R.attr.state_pressed), odak)
            addState(intArrayOf(), normal)
        }
    }

    fun dugme(metin: String, birincil: Boolean, tikla: () -> Unit): TextView =
        yazi(metin, 16f, 700, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isFocusable = true
            isClickable = true
            background = if (birincil) {
                val r = dp(14).toFloat()
                StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused),
                        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(PEMBE, MOR, TURKUAZ))
                            .apply { cornerRadius = r; setStroke(dp(2), Color.WHITE) })
                    addState(intArrayOf(),
                        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(MOR, MAVI))
                            .apply { cornerRadius = r })
                }
            } else odakArkaPlan(dp(14).toFloat(), Color.argb(40, 255, 255, 255))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            setOnClickListener { tikla() }
        }

    /** Kumanda ile yazılabilen metin kutusu (OK'a basınca TV klavyesi açılır). */
    fun girdi(ipucu: String, sayi: Boolean = false): EditText = EditText(c).apply {
        hint = ipucu
        setHintTextColor(Color.argb(120, 255, 255, 255))
        setTextColor(Color.WHITE)
        textSize = 17f
        font?.let { typeface = it }
        isSingleLine = true
        inputType = if (sayi) InputType.TYPE_CLASS_NUMBER
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = odakArkaPlan(dp(12).toFloat(), Color.argb(40, 255, 255, 255))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }
}
