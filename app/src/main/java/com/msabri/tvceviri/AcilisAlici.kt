package com.msabri.tvceviri

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** TV açılınca (ya da uygulama güncellenince) PS5 çevirisini kendiliğinden başlatır. */
class AcilisAlici : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        OtomatikBaslat.dene(context, "açılış")
    }
}

object OtomatikBaslat {
    /** Koşullar uygunsa (ayar açık, PS5 eşli, üst katman izni var) PS5 modunda hizmeti başlatır. */
    fun dene(context: Context, neden: String) {
        if (CeviriService.calisiyor) return
        runCatching {
            val ayar = Ayarlar(context)
            if (!ayar.otomatikBaslat) return
            val kayit = Ps5Kayit(context)
            if (kayit.kaynak != 1 || kayit.registKey == null || kayit.adres.isBlank()) return
            if (!Settings.canDrawOverlays(context)) return
            context.startForegroundService(
                Intent(context, CeviriService::class.java).putExtra(CeviriService.EK_KAYNAK, 1)
                    .putExtra(CeviriService.EK_OTOMATIK, true)
            )
        }.onFailure { Uygulama.hataKaydet(context, "Otomatik başlatma ($neden)", it) }
    }
}
