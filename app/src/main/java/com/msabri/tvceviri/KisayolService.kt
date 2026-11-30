package com.msabri.tvceviri

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Kumanda kısayolu. Başka bir uygulama (YouTube, oyun) açıkken de seçilen tuşu yakalar:
 *  • Çeviri çalışıyorsa: aç/kapa (duraklat/devam)
 *  • Çalışmıyorsa: TV Çeviri'yi açıp başlatır (ekran kaydı izni için tek onay ister)
 * Yalnızca seçilen tuşa tepki verir; diğer tüm tuşlar olduğu gibi uygulamaya gider.
 */
class KisayolService : AccessibilityService() {

    private var secici: OyunSecici? = null
    private var ekranAlici: android.content.BroadcastReceiver? = null

    // Erişilebilirlik hizmeti TV açılınca sistemce başlatılır: ekran açılınca çeviri kapalıysa başlat
    override fun onServiceConnected() {
        super.onServiceConnected()
        val a = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { OtomatikBaslat.dene(this@KisayolService, "ekran açıldı") }
        }
        runCatching { registerReceiver(a, android.content.IntentFilter(Intent.ACTION_SCREEN_ON)); ekranAlici = a }
        OtomatikBaslat.dene(this, "kısayol hizmeti")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val ayar = Ayarlar(this)
        val kod = event.keyCode
        if (kod == KeyEvent.KEYCODE_UNKNOWN) return false
        val oyunTusu = kod == ayar.oyunTus
        // Oyun seçici açıkken yön/OK/geri tuşları seçiciye gider, oyuna gitmez
        val s = secici
        if (s != null && s.acik) {
            val ilgili = oyunTusu || kod in listOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK
            )
            if (!ilgili) return false
            if (event.action == KeyEvent.ACTION_DOWN) runCatching {
                when (kod) {
                    KeyEvent.KEYCODE_DPAD_UP -> s.ileri(-1)
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.repeatCount == 0) s.uygula()
                    KeyEvent.KEYCODE_BACK -> if (event.repeatCount == 0) s.kapat()
                    else -> s.ileri(1)
                }
            }
            return true
        }
        if (oyunTusu) {
            if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) runCatching {
                (secici ?: OyunSecici(this).also { secici = it }).ac()
            }.onFailure { Uygulama.hataKaydet(this, "Oyun seçici açılamadı", it) }
            return true
        }
        if (kod == ayar.gecmisTus && CeviriService.calisiyor) {
            if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) runCatching {
                startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_GECMIS))
            }
            return true
        }
        val altyazi = kod == ayar.kisayolTus
        val sayfa = kod == ayar.menuTus
        if (!altyazi && !sayfa) return false
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) {
            runCatching {
                if (sayfa && CeviriService.calisiyor) {
                    startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_SAYFA))
                } else tetikle()
            }.onFailure { Uygulama.hataKaydet(this, "Kısayol çalışmadı", it) }
        }
        return true // tuşu tükettik: alttaki uygulamaya gitmesin
    }

    private fun tetikle() {
        if (CeviriService.calisiyor) {
            startService(Intent(this, CeviriService::class.java).setAction(CeviriService.EYLEM_ACKAPA))
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EK_OTOMATIK_BASLAT, true)
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        secici?.kapat()
        ekranAlici?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    companion object {
        fun etkinMi(context: Context): Boolean {
            val hedef = ComponentName(context, KisayolService::class.java).flattenToString()
            val liste = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return liste.split(':').any { it.equals(hedef, ignoreCase = true) }
        }

        fun tusAdi(kod: Int): String = when (kod) {
            KeyEvent.KEYCODE_PROG_RED -> "Kırmızı tuş"
            KeyEvent.KEYCODE_PROG_GREEN -> "Yeşil tuş"
            KeyEvent.KEYCODE_PROG_YELLOW -> "Sarı tuş"
            KeyEvent.KEYCODE_PROG_BLUE -> "Mavi tuş"
            KeyEvent.KEYCODE_UNKNOWN -> "Atanmadı"
            else -> KeyEvent.keyCodeToString(kod).removePrefix("KEYCODE_")
        }
    }
}
