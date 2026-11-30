package com.msabri.tvceviri

import android.app.Application
import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Beklenmedik bir çökme olursa sebebini saklar; ana ekranda gösterilir.
 * Böylece TV'ye bağlanmadan hatanın fotoğrafıyla sorunu bulabiliriz.
 */
class Uygulama : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { PaketYonetici.baslat(this) }
        val onceki = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, hata ->
            runCatching { hataKaydet(this, "Çökme", hata) }
            onceki?.uncaughtException(thread, hata)
        }
    }

    companion object {
        fun hataKaydet(context: Context, baslik: String, hata: Throwable?) {
            val sw = StringWriter()
            hata?.printStackTrace(PrintWriter(sw))
            val zaman = SimpleDateFormat("dd.MM HH:mm", Locale("tr")).format(Date())
            val metin = "$zaman • $baslik: ${hata?.javaClass?.simpleName ?: ""} ${hata?.message ?: ""}\n" +
                sw.toString().lineSequence().take(6).joinToString("\n")
            context.getSharedPreferences("hata", Context.MODE_PRIVATE)
                .edit().putString("son", metin.take(1200)).commit()
        }

        fun mesajKaydet(context: Context, mesaj: String) {
            val zaman = SimpleDateFormat("dd.MM HH:mm", Locale("tr")).format(Date())
            context.getSharedPreferences("hata", Context.MODE_PRIVATE)
                .edit().putString("son", "$zaman • $mesaj").apply()
        }

        fun sonHata(context: Context): String? =
            context.getSharedPreferences("hata", Context.MODE_PRIVATE).getString("son", null)

        fun hatayiTemizle(context: Context) =
            context.getSharedPreferences("hata", Context.MODE_PRIVATE).edit().remove("son").apply()
    }
}
