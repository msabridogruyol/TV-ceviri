package com.msabri.tvceviri

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.metallic.chiaki.lib.ChiakiLog
import com.metallic.chiaki.lib.DiscoveryHost
import com.metallic.chiaki.lib.DiscoveryService
import com.metallic.chiaki.lib.DiscoveryServiceOptions
import com.metallic.chiaki.lib.Regist
import com.metallic.chiaki.lib.RegistEventCanceled
import com.metallic.chiaki.lib.RegistEventFailed
import com.metallic.chiaki.lib.RegistEventSuccess
import com.metallic.chiaki.lib.RegistInfo
import com.metallic.chiaki.lib.Target
import java.net.InetSocketAddress

/**
 * PS5 kurulumu (bir kez yapılır):
 *  1) PS5'i ağda bul (ya da IP yaz)
 *  2) PSN hesap kimliğini al (Sony girişi ya da elle)
 *  3) PS5'te "Cihazı Bağla" kodunu girip eşleştir
 */
class Ps5Activity : Activity() {

    private val ana = Handler(Looper.getMainLooper())
    private lateinit var t: Tasarim
    private lateinit var kayit: Ps5Kayit

    private lateinit var bulDurum: TextView
    private lateinit var bulListe: LinearLayout
    private lateinit var ipGirdi: EditText
    private lateinit var hesapDurum: TextView
    private lateinit var hesapGirdi: EditText
    private lateinit var eslesmeDurum: TextView
    private lateinit var pinGirdi: EditText
    private lateinit var girisKoduGirdi: EditText
    private lateinit var gunlukYazi: TextView
    private lateinit var ozet: TextView

    private var kesif: DiscoveryService? = null
    private var multicastKilit: WifiManager.MulticastLock? = null
    private var kayitIslemi: Regist? = null
    private var sonBulunanlar: List<DiscoveryHost> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t = Tasarim(this)
        kayit = Ps5Kayit(this)

        val sutun = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(t.dp(48), t.dp(28), t.dp(48), t.dp(28))
        }
        sutun.addView(t.yazi("PS5 bağlantısı", 28f, 800, android.graphics.Color.WHITE))
        ozet = t.yazi("", 14f, 600, Tasarim.LAVANTA).apply { setPadding(t.dp(2), t.dp(4), 0, t.dp(14)) }
        sutun.addView(ozet)

        // ---- 1) PS5'i bul
        val k1 = t.kart("1) PS5'i bul")
        k1.addView(t.yazi("PS5 açık (ya da dinlenme modunda) ve TV ile aynı ağda olmalı. Mümkünse TV'yi kabloyla bağlayın.",
            13f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(8)) })
        bulDurum = t.yazi("Aranıyor…", 14f, 600, android.graphics.Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) }
        k1.addView(bulDurum)
        bulListe = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        k1.addView(bulListe)
        k1.addView(t.yazi("Bulunamazsa IP adresini yazın (PS5: Ayarlar → Sistem → Sistem yazılımı… ya da Ayarlar → Ağ → Bağlantı durumunu görüntüle):",
            12f, 500, Tasarim.SOLUK).apply { setPadding(0, t.dp(8), 0, t.dp(6)) })
        ipGirdi = t.girdi("Örnek: 192.168.1.35").apply { setText(kayit.adres) }
        k1.addView(ipGirdi)
        k1.addView(t.dugme("Bu IP adresini kullan", false) {
            val ip = ipGirdi.text.toString().trim()
            if (!ipGecerli(ip)) { bulDurum.text = "IP adresi geçersiz görünüyor (örnek: 192.168.1.35)"; return@dugme }
            if (ip != kayit.adres) kayit.eslesmeyiSil()
            kayit.adres = ip; kayit.ps5Mi = true
            bulDurum.text = "Seçildi: $ip ✓"
            ozetYaz()
        })
        sutun.addView(k1)

        // ---- 2) PSN hesabı
        val k2 = t.kart("2) PSN hesabı")
        k2.addView(t.yazi("Eşleştirme için PSN hesap kimliği gerekir. En kolayı Sony girişi: şifreniz bu uygulamaya gelmez, yalnızca kimlik numarası alınır. " +
            "Game Caption gibi uygulamalarda olduğu gibi PS5'te kayıtlı ikinci bir hesap kullanmanız önerilir; ana hesap da çalışabilir.",
            13f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(8)) })
        hesapDurum = t.yazi("", 14f, 600, android.graphics.Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) }
        k2.addView(hesapDurum)
        // Yöntem A: telefonda giriş (QR kod) — TV tarayıcısı Sony sayfasını açamazsa en güvenilir yol
        k2.addView(t.yazi("Yöntem A (önerilen): iPhone kamerasıyla QR kodu okutun, açılan Sony sayfasında giriş yapın. " +
            "Giriş bitince sayfa 'redirect' yazar: adres çubuğuna dokunun, en sondaki 'code=' kısmından sonraki kodu aşağıya yazın.",
            13f, 600, android.graphics.Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) })
        val qr = qrKod(PsnGirisActivity.GIRIS_URL, t.dp(220))
        if (qr != null) {
            k2.addView(android.widget.ImageView(this).apply {
                setImageBitmap(qr)
                setBackgroundColor(android.graphics.Color.WHITE)
                setPadding(t.dp(8), t.dp(8), t.dp(8), t.dp(8))
            }, LinearLayout.LayoutParams(t.dp(236), t.dp(236)).apply { bottomMargin = t.dp(10) })
        }
        val kodGirdi = t.girdi("Sony kodu (code= sonrası) ya da adresin tamamı")
        k2.addView(kodGirdi)
        k2.addView(t.dugme("Kodu kullan ve kimliği al", true) {
            val kod = PsnGirisActivity.koduAyikla(kodGirdi.text.toString())
            if (kod.length < 4) { hesapDurum.text = "Kod çok kısa görünüyor, kontrol edin."; return@dugme }
            hesapDurum.text = "Kimlik alınıyor…"
            hesapDurum.setTextColor(android.graphics.Color.WHITE)
            Thread {
                try {
                    val b64 = PsnGirisActivity.kimlikAl(kod)
                    kayit.hesapId = b64
                    ana.post { hesapYaz(); kodGirdi.setText("") }
                } catch (e: Throwable) {
                    ana.post {
                        hesapDurum.text = "Alınamadı: ${e.message}"
                        hesapDurum.setTextColor(Tasarim.KIRMIZI)
                    }
                }
            }.start()
        })
        // Yöntem B: TV'de giriş
        k2.addView(t.dugme("Yöntem B: TV'de Sony girişi", false) {
            startActivity(Intent(this, PsnGirisActivity::class.java))
        })
        k2.addView(t.yazi("Yöntem C: kimliği elle yazın (12 karakter, genelde '=' ile biter; telefonda psn.flipscreen.games ile bulunabilir):", 12f, 500, Tasarim.SOLUK)
            .apply { setPadding(0, t.dp(6), 0, t.dp(6)) })
        hesapGirdi = t.girdi("Hesap kimliği (Base64)")
        k2.addView(hesapGirdi)
        k2.addView(t.dugme("Elle yazılan kimliği kaydet", false) {
            val v = hesapGirdi.text.toString().trim()
            if (!Ps5Kayit.hesapIdGecerli(v)) { hesapDurum.text = "Kimlik geçersiz: 8 baytlık Base64 olmalı (genelde '=' ile biter)"; return@dugme }
            kayit.hesapId = v
            hesapYaz()
        })
        sutun.addView(k2)

        // ---- 3) Eşleştir
        val k3 = t.kart("3) Eşleştir")
        k3.addView(t.yazi("PS5'te: Ayarlar → Sistem → Uzaktan Oynatma → Cihazı Bağla. Ekranda çıkan 8 haneli kodu aşağıya yazın (kod 5 dakika geçerli).",
            13f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(8)) })
        pinGirdi = t.girdi("8 haneli kod", sayi = true)
        k3.addView(pinGirdi)
        eslesmeDurum = t.yazi("", 14f, 600, android.graphics.Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) }
        k3.addView(eslesmeDurum)
        k3.addView(t.dugme("Eşleştir", true) { eslestir() })
        sutun.addView(k3)

        // ---- Diğer
        val k4 = t.kart("Diğer")
        k4.addView(t.yazi("PSN hesabınızda Remote Play için 4 haneli giriş kodu varsa yazın (yoksa boş bırakın):",
            12f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(6)) })
        girisKoduGirdi = t.girdi("Giriş kodu (isteğe bağlı)", sayi = true).apply { setText(kayit.girisKodu) }
        k4.addView(girisKoduGirdi)
        k4.addView(t.dugme("Giriş kodunu kaydet", false) {
            kayit.girisKodu = girisKoduGirdi.text.toString()
            eslesmeDurum.text = "Giriş kodu kaydedildi ✓"
        })
        k4.addView(t.dugme("Eşleşmeyi sil", false) {
            kayit.eslesmeyiSil()
            eslesmeDurum.text = "Eşleşme silindi."
            ozetYaz()
        })
        sutun.addView(k4)

        val k5 = t.kart("Bağlantı günlüğü (sorun olursa fotoğrafını gönderin)")
        gunlukYazi = t.yazi("", 12f, 500, Tasarim.SOLUK)
        k5.addView(gunlukYazi)
        k5.addView(t.dugme("Günlüğü temizle", false) { kayit.gunlukTemizle(); gunlukYaz() })
        sutun.addView(k5)

        val kaydir = ScrollView(this).apply { addView(sutun) }
        setContentView(FrameLayout(this).apply {
            background = t.zemin()
            addView(kaydir, FrameLayout.LayoutParams(t.dp(980), -1, Gravity.CENTER_HORIZONTAL))
        })
    }

    override fun onResume() {
        super.onResume()
        hesapYaz(); ozetYaz(); gunlukYaz()
        kesfiBaslat()
    }

    override fun onPause() {
        super.onPause()
        kesfiDurdur()
    }

    override fun onDestroy() {
        runCatching { kayitIslemi?.stop() }
        runCatching { kayitIslemi?.dispose() }
        kayitIslemi = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ Durum yazıları

    private fun ozetYaz() {
        ozet.text = when {
            kayit.eslesmisMi -> "Eşleşti ✓  ${kayit.ad.ifEmpty { "PS5" }} (${kayit.adres}) • Ana ekranda kaynak: PS5 seçip Başlat'a basın"
            kayit.adres.isNotEmpty() -> "PS5 seçildi (${kayit.adres}) • Sırada: hesap kimliği ve eşleştirme"
            else -> "Henüz kurulmadı • Adımları sırayla yapın"
        }
        ozet.setTextColor(if (kayit.eslesmisMi) Tasarim.YESIL else Tasarim.LAVANTA)
    }

    private fun hesapYaz() {
        val id = kayit.hesapId
        hesapDurum.text = if (Ps5Kayit.hesapIdGecerli(id)) "Hesap kimliği hazır ✓  ($id)" else "Hesap kimliği yok"
        hesapDurum.setTextColor(if (Ps5Kayit.hesapIdGecerli(id)) Tasarim.YESIL else android.graphics.Color.WHITE)
    }

    private fun gunlukYaz() {
        gunlukYazi.text = kayit.gunluk().ifEmpty { "(boş)" }
    }

    // ------------------------------------------------------------ Bulma

    private fun kesfiBaslat() {
        if (kesif != null) return
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastKilit = wifi?.createMulticastLock("tvceviri")?.apply { setReferenceCounted(false); acquire() }
        } catch (_: Throwable) { }
        try {
            kesif = DiscoveryService(
                DiscoveryServiceOptions(16U, 3U, 500U, InetSocketAddress("255.255.255.255", 987))
            ) { liste -> ana.post { bulunanlariGoster(liste) } }
            bulDurum.text = "Ağda PlayStation aranıyor…"
        } catch (t: Throwable) {
            bulDurum.text = "Arama başlatılamadı: ${t.message}. IP adresini elle yazabilirsiniz."
            kayit.gunlukEkle("Arama hatası: ${t.message}")
        }
    }

    private fun kesfiDurdur() {
        runCatching { kesif?.dispose() }
        kesif = null
        runCatching { multicastKilit?.release() }
        multicastKilit = null
    }

    private fun bulunanlariGoster(liste: List<DiscoveryHost>) {
        if (isFinishing) return
        val anahtar = liste.map { "${it.hostAddr}${it.state}" }
        if (anahtar == sonBulunanlar.map { "${it.hostAddr}${it.state}" }) return
        sonBulunanlar = liste
        val odak = currentFocus
        val odakListede = odak != null && odak.parent === bulListe
        bulListe.removeAllViews()
        bulDurum.text = if (liste.isEmpty()) "Ağda PlayStation aranıyor… (bulunamazsa IP'yi elle yazın)"
        else "Bulunan konsollar (seçmek için OK):"
        for (h in liste) {
            val adres = h.hostAddr ?: continue
            val durumYazi = when (h.state) {
                DiscoveryHost.State.READY -> "açık"
                DiscoveryHost.State.STANDBY -> "dinlenme modunda"
                else -> "bilinmiyor"
            }
            val tur = if (h.isPS5) "PS5" else "PS4"
            val secili = adres == kayit.adres
            bulListe.addView(t.dugme("${if (secili) "✓ " else ""}${h.hostName ?: tur}  •  $tur  •  $adres  •  $durumYazi", false) {
                if (adres != kayit.adres) kayit.eslesmeyiSil()
                kayit.adres = adres
                kayit.ps5Mi = h.isPS5
                if (!h.hostName.isNullOrEmpty()) kayit.ad = h.hostName
                ipGirdi.setText(adres)
                sonBulunanlar = emptyList()
                bulunanlariGoster(liste)
                ozetYaz()
            })
        }
        if (odakListede && bulListe.childCount > 0) bulListe.getChildAt(0).requestFocus()
    }

    // ------------------------------------------------------------ Eşleştirme

    private fun eslestir() {
        val adres = kayit.adres
        val hesap = Ps5Kayit.cozB64(kayit.hesapId)
        val pinYazi = pinGirdi.text.toString().trim()
        when {
            adres.isEmpty() -> { eslesmeDurum.text = "Önce 1. adımda PS5'i seçin."; return }
            hesap == null || hesap.size != RegistInfo.ACCOUNT_ID_SIZE -> { eslesmeDurum.text = "Önce 2. adımda hesap kimliğini alın."; return }
            pinYazi.length != 8 || pinYazi.any { !it.isDigit() } -> { eslesmeDurum.text = "Kod 8 haneli olmalı."; return }
        }
        if (kayitIslemi != null) { eslesmeDurum.text = "Eşleştirme sürüyor, bekleyin…"; return }
        eslesmeDurum.text = "Eşleştiriliyor…"
        eslesmeDurum.setTextColor(android.graphics.Color.WHITE)
        kayit.gunlukEkle("Eşleştirme: $adres")
        val gunlukSeviye = ChiakiLog.Level.INFO.value or ChiakiLog.Level.WARNING.value or ChiakiLog.Level.ERROR.value
        val log = ChiakiLog(gunlukSeviye) { seviye, metin ->
            if (seviye != ChiakiLog.Level.INFO.value) ana.post { kayit.gunlukEkle(ChiakiLog.formatLog(seviye, metin)) }
        }
        try {
            val bilgi = RegistInfo(
                if (kayit.ps5Mi) Target.PS5_1 else Target.PS4_10,
                adres, false, null, hesap, pinYazi.toInt()
            )
            kayitIslemi = Regist(bilgi, log) { olay ->
                ana.post {
                    when (olay) {
                        is RegistEventSuccess -> {
                            kayit.registKey = olay.host.rpRegistKey
                            kayit.rpKey = olay.host.rpKey
                            if (olay.host.serverNickname.isNotEmpty()) kayit.ad = olay.host.serverNickname
                            kayit.gunlukEkle("Eşleşti ✓ ${olay.host.serverNickname}")
                            eslesmeDurum.text = "Eşleşti ✓  Artık ana ekranda kaynak olarak PS5'i seçebilirsiniz."
                            eslesmeDurum.setTextColor(Tasarim.YESIL)
                        }
                        is RegistEventFailed -> {
                            kayit.gunlukEkle("Eşleştirme başarısız")
                            eslesmeDurum.text = "Eşleştirme başarısız. Kodu ve hesap kimliğini kontrol edip yeni kodla tekrar deneyin."
                            eslesmeDurum.setTextColor(Tasarim.KIRMIZI)
                        }
                        is RegistEventCanceled -> eslesmeDurum.text = "Eşleştirme iptal edildi."
                    }
                    val r = kayitIslemi
                    kayitIslemi = null
                    Thread { runCatching { r?.dispose() } }.start()
                    ozetYaz(); gunlukYaz()
                }
            }
        } catch (t: Throwable) {
            kayitIslemi = null
            eslesmeDurum.text = "Eşleştirme başlatılamadı: ${t.message}"
            kayit.gunlukEkle("Eşleştirme hatası: ${t.message}")
            gunlukYaz()
        }
    }

    private fun qrKod(metin: String, boyut: Int): android.graphics.Bitmap? = try {
        val m = com.google.zxing.qrcode.QRCodeWriter()
            .encode(metin, com.google.zxing.BarcodeFormat.QR_CODE, boyut, boyut,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width)
            px[y * m.width + x] = if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
    } catch (e: Throwable) {
        null
    }

    private fun ipGecerli(ip: String): Boolean {
        val p = ip.split('.')
        return p.size == 4 && p.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }
}
