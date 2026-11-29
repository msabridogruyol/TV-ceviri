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

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val tus = Ayarlar(this).kisayolTus
        if (event.keyCode != tus) return false
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) {
            runCatching { tetikle() }.onFailure { Uygulama.hataKaydet(this, "Kısayol çalışmadı", it) }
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
            else -> KeyEvent.keyCodeToString(kod).removePrefix("KEYCODE_")
        }
    }
}
