package com.msabri.tvceviri

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Uygulama içi güncelleme: GitHub'daki "son" sürümün numarasına bakar; yeniyse APK'yı indirip
 * Android'in kendi yükleyicisiyle kurar (Downloader'a gerek kalmaz). Ayarlar korunur (aynı imza).
 */
object Guncelleme {
    private const val ADRES = "https://github.com/msabridogruyol/TV-ceviri/releases/download/son/"
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())

    fun mevcutSurum(context: Context): Long = runCatching {
        val p = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
    }.getOrDefault(0L)

    /** Yeni sürüm varsa numarasını döner (ana iş parçacığında), yoksa null. */
    fun denetle(context: Context, sonuc: (Long?) -> Unit) {
        val mevcut = mevcutSurum(context)
        havuz.execute {
            val yeni = runCatching {
                val b = (URL(ADRES + "surum.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000; readTimeout = 8000; instanceFollowRedirects = true
                }
                try {
                    if (b.responseCode != 200) null
                    else JSONObject(b.inputStream.bufferedReader().readText()).optLong("versionCode", 0L)
                } finally { b.disconnect() }
            }.getOrNull()
            ana.post { sonuc(if (yeni != null && yeni > mevcut) yeni else null) }
        }
    }

    /** Bilinmeyen kaynaktan yükleme izni var mı; yoksa ayar ekranını açar ve false döner. */
    fun izinVarMi(context: Context): Boolean {
        if (context.packageManager.canRequestPackageInstalls()) return true
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return false
    }

    /** APK'yı indirip yükleyiciyi başlatır. ilerleme: yüzde; hata: mesaj (ana iş parçacığında). */
    fun indirVeKur(context: Context, ilerleme: (Int) -> Unit, hata: (String) -> Unit) {
        val uyg = context.applicationContext
        havuz.execute {
            try {
                val b = (URL(ADRES + "tv-ceviri.apk").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 30000; instanceFollowRedirects = true
                }
                if (b.responseCode != 200) error("HTTP ${b.responseCode}")
                val toplam = b.contentLengthLong
                val yukleyici = uyg.packageManager.packageInstaller
                val parametre = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    .apply { setAppPackageName(uyg.packageName) }
                val oturumId = yukleyici.createSession(parametre)
                yukleyici.openSession(oturumId).use { oturum ->
                    b.inputStream.use { girdi ->
                        oturum.openWrite("tv-ceviri.apk", 0, if (toplam > 0) toplam else -1).use { cikti ->
                            val tampon = ByteArray(1 shl 16)
                            var okunan = 0L
                            var sonYuzde = -1
                            while (true) {
                                val n = girdi.read(tampon)
                                if (n <= 0) break
                                cikti.write(tampon, 0, n)
                                okunan += n
                                if (toplam > 0) {
                                    val y = (okunan * 100 / toplam).toInt()
                                    if (y != sonYuzde) { sonYuzde = y; ana.post { ilerleme(y) } }
                                }
                            }
                            oturum.fsync(cikti)
                        }
                    }
                    b.disconnect()
                    val pi = PendingIntent.getBroadcast(
                        uyg, oturumId, Intent(uyg, GuncellemeAlici::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                    oturum.commit(pi.intentSender)
                }
            } catch (e: Throwable) {
                ana.post { hata("Güncelleme indirilemedi: ${e.message ?: "bağlantı hatası"}") }
            }
        }
    }
}

/** Yükleyicinin sonucu: kullanıcı onayı gerekiyorsa onay ekranını açar. */
class GuncellemeAlici : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val onay: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                onay?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Uygulama.mesajKaydet(context, "Güncelleme kurulamadı: " +
                (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "bilinmeyen hata"))
        }
    }
}
