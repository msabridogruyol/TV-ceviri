package com.msabri.tvceviri

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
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
 * PS5 kurulum sihirbazı. Her açılışta kayıtlı duruma bakar ve sıradaki adımdan devam eder:
 *  1) PS5'i seç   2) PSN hesap kimliği (ikinci hesap)   3) 8 haneli kodla eşleştir   ✓) Tamam
 * Biten adımlar tek satırlık özet olur; yalnızca sıradaki adım açık görünür.
 * PS5'e geçip geri dönünce (TV girişi değişince) aynı adımda, kod kutusu seçili açılır.
 */
class Ps5Activity : Activity() {

    private val ana = Handler(Looper.getMainLooper())
    private lateinit var t: Tasarim
    private lateinit var kayit: Ps5Kayit
    private lateinit var icerik: LinearLayout
    private lateinit var kaydir: ScrollView

    /** Kullanıcı "Değiştir" ile önceki bir adıma döndüyse o adım (0 = duruma göre) */
    private var zorlaAdim = 0
    private var digerAcik = false
    private var gelismisAcik = false

    private var bulDurum: TextView? = null
    private var bulListe: LinearLayout? = null
    private var kesif: DiscoveryService? = null
    private var multicastKilit: WifiManager.MulticastLock? = null
    private var sonBulunanlar: List<DiscoveryHost> = emptyList()

    private var hesapDurum: TextView? = null
    private var eslesmeDurum: TextView? = null
    private var kayitIslemi: Regist? = null
    private var odaklanacak: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t = Tasarim(this)
        kayit = Ps5Kayit(this)
        zorlaAdim = savedInstanceState?.getInt("zorlaAdim", 0) ?: 0
        icerik = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(t.dp(48), t.dp(28), t.dp(48), t.dp(28))
        }
        kaydir = ScrollView(this).apply { addView(icerik) }
        setContentView(FrameLayout(this).apply {
            background = t.zemin()
            addView(kaydir, FrameLayout.LayoutParams(t.dp(980), -1, Gravity.CENTER_HORIZONTAL))
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("zorlaAdim", zorlaAdim)
    }

    override fun onResume() {
        super.onResume()
        // Eşleştirme sürüyorsa ekranı yeniden çizme (durum yazısı kaybolmasın)
        if (kayitIslemi == null) ciz()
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

    // ------------------------------------------------------------ Sihirbaz

    private fun durumAdimi(): Int = when {
        kayit.adres.isEmpty() -> 1
        !Ps5Kayit.hesapIdGecerli(kayit.hesapId) -> 2
        !kayit.eslesmisMi -> 3
        else -> 4
    }

    private fun aktifAdim(): Int = if (zorlaAdim in 1..3) zorlaAdim else durumAdimi()

    /** Ekranı baştan çizer: biten adımlar özet, sıradaki adım açık. */
    private fun ciz() {
        if (isFinishing) return
        kesfiDurdur()
        odaklanacak = null
        bulListe = null; bulDurum = null; hesapDurum = null; eslesmeDurum = null
        icerik.removeAllViews()
        val adim = aktifAdim()

        icerik.addView(t.yazi("PS5 bağlantısı", 28f, 800, Color.WHITE))
        icerik.addView(t.yazi(
            if (adim == 4) "Kurulum tamam ✓" else "Adım $adim / 3",
            14f, 700, if (adim == 4) Tasarim.YESIL else Tasarim.LAVANTA
        ).apply { setPadding(t.dp(2), t.dp(4), 0, t.dp(14)) })

        if (adim == 1) adim1()
        else ozet("1) PS5", "${kayit.ad.ifEmpty { "PS5" }}  •  ${kayit.adres}") { zorlaAdim = 1; ciz() }

        when {
            adim == 2 -> adim2()
            adim > 2 -> ozet("2) PSN hesabı", "Hesap kimliği hazır ✓") { zorlaAdim = 2; ciz() }
            else -> bekleyen("2) PSN hesabı")
        }

        when {
            adim == 3 -> adim3()
            adim > 3 -> ozet("3) Eşleştirme", "Eşleşti ✓") { kayit.eslesmeyiSil(); zorlaAdim = 3; ciz() }
            else -> bekleyen("3) Eşleştir")
        }
        if (adim == 4) bitti()

        gelismis()

        val o = odaklanacak
        ana.post {
            kaydir.scrollTo(0, 0)
            o?.requestFocus()
        }
    }

    private fun ozet(baslik: String, deger: String, degistir: () -> Unit) {
        icerik.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(t.dp(18), t.dp(10), t.dp(14), t.dp(10))
            isFocusable = true
            isClickable = true
            background = t.odakArkaPlan(t.dp(16).toFloat(), Color.argb(22, 255, 255, 255))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = t.dp(8) }
            addView(t.yazi(baslik, 15f, 700, Tasarim.LAVANTA), LinearLayout.LayoutParams(t.dp(170), -2))
            addView(t.yazi(deger, 15f, 600, Tasarim.YESIL), LinearLayout.LayoutParams(0, -2, 1f))
            addView(t.yazi("Değiştir  ›", 13f, 600, Tasarim.SOLUK))
            setOnClickListener { degistir() }
        })
    }

    private fun bekleyen(baslik: String) {
        icerik.addView(t.yazi("$baslik  —  sırada", 14f, 600, Color.argb(110, 255, 255, 255)).apply {
            setPadding(t.dp(18), t.dp(10), 0, t.dp(10))
        })
    }

    // ------------------------------------------------------------ Adım 1: PS5'i seç

    private fun adim1() {
        val k = t.kart("1) PS5'i seçin")
        k.addView(t.yazi("PS5 açık (ya da dinlenme modunda) ve TV ile aynı ağda olmalı. Listede çıkınca seçin.",
            13f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(8)) })
        val durum = t.yazi("Aranıyor…", 14f, 600, Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) }
        bulDurum = durum
        k.addView(durum)
        val liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bulListe = liste
        k.addView(liste)

        k.addView(t.yazi("Listede çıkmazsa IP adresini yazın (PS5: Ayarlar → Ağ → Bağlantı durumu → Bağlantı durumunu görüntüle):",
            12f, 500, Tasarim.SOLUK).apply { setPadding(0, t.dp(10), 0, t.dp(6)) })
        val ip = t.girdi("Örnek: 192.168.1.35").apply { setText(kayit.adres) }
        k.addView(ip)
        k.addView(t.dugme("Bu IP adresini kullan", false) {
            val v = ip.text.toString().trim()
            if (!ipGecerli(v)) { durum.text = "IP adresi geçersiz görünüyor (örnek: 192.168.1.35)"; return@dugme }
            ps5Sec(v, true, null)
        })
        icerik.addView(k)
        sonBulunanlar = emptyList()
        kesfiBaslat()
        odaklanacak = ip
    }

    private fun ps5Sec(adres: String, ps5Mi: Boolean, ad: String?) {
        if (adres != kayit.adres) kayit.eslesmeyiSil()
        kayit.adres = adres
        kayit.ps5Mi = ps5Mi
        if (!ad.isNullOrEmpty()) kayit.ad = ad
        zorlaAdim = 0
        ciz()
    }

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
            bulDurum?.text = "Ağda PlayStation aranıyor…"
        } catch (e: Throwable) {
            bulDurum?.text = "Arama başlatılamadı: ${e.message}. IP adresini elle yazabilirsiniz."
            kayit.gunlukEkle("Arama hatası: ${e.message}")
        }
    }

    private fun kesfiDurdur() {
        runCatching { kesif?.dispose() }
        kesif = null
        runCatching { multicastKilit?.release() }
        multicastKilit = null
    }

    private fun bulunanlariGoster(liste: List<DiscoveryHost>) {
        val l = bulListe ?: return
        if (isFinishing || aktifAdim() != 1) return
        val anahtar = liste.map { "${it.hostAddr}${it.state}" }
        if (anahtar == sonBulunanlar.map { "${it.hostAddr}${it.state}" }) return
        sonBulunanlar = liste
        val ilkKez = l.childCount == 0
        l.removeAllViews()
        bulDurum?.text = if (liste.isEmpty()) "Ağda PlayStation aranıyor… (bulunamazsa IP'yi aşağıya yazın)"
        else "Bulunan konsollar (seçmek için OK):"
        for (h in liste) {
            val adres = h.hostAddr ?: continue
            val durumYazi = when (h.state) {
                DiscoveryHost.State.READY -> "açık"
                DiscoveryHost.State.STANDBY -> "dinlenme modunda"
                else -> "bilinmiyor"
            }
            val tur = if (h.isPS5) "PS5" else "PS4"
            l.addView(t.dugme("${h.hostName ?: tur}  •  $tur  •  $adres  •  $durumYazi", true) {
                ps5Sec(adres, h.isPS5, h.hostName)
            })
        }
        if (ilkKez && l.childCount > 0) l.getChildAt(0).requestFocus()
    }

    // ------------------------------------------------------------ Adım 2: PSN hesap kimliği

    private fun adim2() {
        val k = t.kart("2) PSN hesap kimliği (ikinci hesap)")
        k.addView(t.yazi("Remote Play için PS5'e eklenmiş İKİNCİ bir hesap kullanın (kendi hesabınızla bağlanınca PS5 oturumunuzu o bağlantıya geçirir).\n\n" +
            "1. iPhone kamerasıyla QR kodu okutun, Sony sayfasında ikinci hesabın e-postasıyla giriş yapın.\n" +
            "2. Sayfada 'redirect' yazınca adres çubuğuna dokunun; 'code=' sonrasındaki kodu (& işaretine kadar) aşağıya yazın.\n" +
            "Şifre bu uygulamaya gelmez; yalnızca hesap kimliği alınır.",
            13f, 600, Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) })
        qrKod(PsnGirisActivity.GIRIS_URL, t.dp(220))?.let { qr ->
            k.addView(ImageView(this).apply {
                setImageBitmap(qr)
                setBackgroundColor(Color.WHITE)
                setPadding(t.dp(8), t.dp(8), t.dp(8), t.dp(8))
            }, LinearLayout.LayoutParams(t.dp(236), t.dp(236)).apply { bottomMargin = t.dp(10) })
        }
        val durum = t.yazi("", 14f, 600, Color.WHITE).apply { setPadding(0, 0, 0, t.dp(6)) }
        hesapDurum = durum
        k.addView(durum)
        val kodGirdi = t.girdi("Sony kodu (örnek: iaGdSY) ya da adresin tamamı")
        k.addView(kodGirdi)
        k.addView(t.dugme("Kodu kullan ve kimliği al", true) {
            val ham = kodGirdi.text.toString()
            if (ham.contains("error")) {
                durum.text = "Bu adres hata içeriyor (giriş tamamlanmamış). Sony sayfasında giriş yapıp 'redirect' sayfasının adresini kullanın."
                return@dugme
            }
            val kod = PsnGirisActivity.koduAyikla(ham)
            if (kod.length < 4) { durum.text = "Kod çok kısa görünüyor, kontrol edin."; return@dugme }
            durum.text = "Kimlik alınıyor…"
            durum.setTextColor(Color.WHITE)
            Thread {
                try {
                    val yeni = PsnGirisActivity.kimlikAl(kod)
                    ana.post {
                        // Farklı hesaba geçildiyse eski eşleşme geçersizdir
                        if (yeni != kayit.hesapId) kayit.eslesmeyiSil()
                        kayit.hesapId = yeni
                        zorlaAdim = 0; ciz()
                    }
                } catch (e: Throwable) {
                    ana.post {
                        durum.text = "Alınamadı: ${e.message}"
                        durum.setTextColor(Tasarim.KIRMIZI)
                    }
                }
            }.start()
        })

        k.addView(t.dugme(if (digerAcik) "Diğer yöntemleri gizle  ▲" else "Diğer yöntemler  ▼", false) {
            digerAcik = !digerAcik; ciz()
        })
        if (digerAcik) {
            k.addView(t.dugme("TV'de Sony girişi", false) {
                startActivity(Intent(this, PsnGirisActivity::class.java))
            })
            k.addView(t.yazi("Kimliği elle yazın (12 karakter, genelde '=' ile biter):", 12f, 500, Tasarim.SOLUK)
                .apply { setPadding(0, t.dp(6), 0, t.dp(6)) })
            val elle = t.girdi("Hesap kimliği (Base64)")
            k.addView(elle)
            k.addView(t.dugme("Kimliği kaydet", false) {
                val v = elle.text.toString().trim()
                if (!Ps5Kayit.hesapIdGecerli(v)) {
                    durum.text = "Kimlik geçersiz: 8 baytlık Base64 olmalı (genelde '=' ile biter)"
                    return@dugme
                }
                if (v != kayit.hesapId) kayit.eslesmeyiSil()
                kayit.hesapId = v
                zorlaAdim = 0; ciz()
            })
        }
        icerik.addView(k)
        odaklanacak = kodGirdi
    }

    // ------------------------------------------------------------ Adım 3: Eşleştir

    private fun adim3() {
        val k = t.kart("3) Eşleştir")
        k.addView(t.yazi("1. TV'yi PS5 girişine alın ve PS5'te İKİNCİ HESABA geçin (kod, o an açık olan kullanıcıya bağlanır).\n" +
            "2. PS5'te: Ayarlar → Sistem → Uzaktan Oynatma → Cihazı Bağla. Ekranda 8 haneli kod çıkar (5 dakika geçerli).\n" +
            "3. TV'yi bu uygulamaya geri alın: bu ekran aynen burada, kod kutusu seçili bekliyor olacak.\n" +
            "4. Eşleşince PS5'te kendi hesabınıza dönüp oynayabilirsiniz.",
            13f, 600, Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) })
        val pin = t.girdi("8 haneli kod", sayi = true)
        k.addView(pin)
        val durum = t.yazi("", 14f, 600, Color.WHITE).apply { setPadding(0, 0, 0, t.dp(8)) }
        eslesmeDurum = durum
        k.addView(durum)
        k.addView(t.dugme("Eşleştir", true) { eslestir(pin.text.toString().trim()) })
        icerik.addView(k)
        odaklanacak = pin
    }

    private fun eslestir(pinYazi: String) {
        val adres = kayit.adres
        val hesap = Ps5Kayit.cozB64(kayit.hesapId)
        when {
            adres.isEmpty() -> { eslesmeDurum?.text = "Önce 1. adımda PS5'i seçin."; return }
            hesap == null || hesap.size != RegistInfo.ACCOUNT_ID_SIZE -> { eslesmeDurum?.text = "Önce 2. adımda hesap kimliğini alın."; return }
            pinYazi.length != 8 || pinYazi.any { !it.isDigit() } -> { eslesmeDurum?.text = "Kod 8 haneli olmalı."; return }
        }
        if (kayitIslemi != null) { eslesmeDurum?.text = "Eşleştirme sürüyor, bekleyin…"; return }
        eslesmeDurum?.text = "Eşleştiriliyor…"
        eslesmeDurum?.setTextColor(Color.WHITE)
        kayit.gunlukEkle("Eşleştirme: $adres")
        val seviye = ChiakiLog.Level.INFO.value or ChiakiLog.Level.WARNING.value or ChiakiLog.Level.ERROR.value
        val log = ChiakiLog(seviye) { s, metin ->
            if (s != ChiakiLog.Level.INFO.value) ana.post { kayit.gunlukEkle(ChiakiLog.formatLog(s, metin)) }
        }
        try {
            val bilgi = RegistInfo(
                if (kayit.ps5Mi) Target.PS5_1 else Target.PS4_10,
                adres, false, null, hesap, pinYazi.toInt()
            )
            kayitIslemi = Regist(bilgi, log) { olay ->
                ana.post {
                    val r = kayitIslemi
                    kayitIslemi = null
                    Thread { runCatching { r?.dispose() } }.start()
                    when (olay) {
                        is RegistEventSuccess -> {
                            kayit.registKey = olay.host.rpRegistKey
                            kayit.rpKey = olay.host.rpKey
                            if (olay.host.serverNickname.isNotEmpty()) kayit.ad = olay.host.serverNickname
                            kayit.gunlukEkle("Eşleşti ✓ ${olay.host.serverNickname}")
                            zorlaAdim = 0
                            ciz()
                        }
                        is RegistEventFailed -> {
                            kayit.gunlukEkle("Eşleştirme başarısız")
                            eslesmeDurum?.text = "Eşleştirme başarısız. PS5'te ikinci hesaptayken yeni kod alıp tekrar deneyin. " +
                                "Sürerse 'Gelişmiş' altındaki günlüğün fotoğrafını gönderin."
                            eslesmeDurum?.setTextColor(Tasarim.KIRMIZI)
                        }
                        is RegistEventCanceled -> eslesmeDurum?.text = "Eşleştirme iptal edildi."
                    }
                }
            }
        } catch (e: Throwable) {
            kayitIslemi = null
            eslesmeDurum?.text = "Eşleştirme başlatılamadı: ${e.message}"
            kayit.gunlukEkle("Eşleştirme hatası: ${e.message}")
        }
    }

    // ------------------------------------------------------------ Tamam

    private fun bitti() {
        val k = t.kart()
        k.addView(t.yazi("Kurulum tamam ✓", 22f, 800, Tasarim.YESIL))
        k.addView(t.yazi("PS5'te kendi hesabınıza dönün. Ana ekranda 'Çevrilecek görüntü: PS5' seçili olarak Başlat'a basıp oyuna geçin.",
            14f, 600, Color.WHITE).apply { setPadding(0, t.dp(6), 0, t.dp(12)) })
        val don = t.dugme("Ana ekrana dön", true) {
            kayit.kaynak = 1 // kurulumu biten kullanıcı için kaynağı PS5 yap
            finish()
        }
        k.addView(don)
        icerik.addView(k)
        odaklanacak = don
    }

    // ------------------------------------------------------------ Gelişmiş (gizli)

    private fun gelismis() {
        icerik.addView(t.dugme(if (gelismisAcik) "Gelişmiş ayarları gizle  ▲" else "Gelişmiş ayarlar ve günlük  ▼", false) {
            gelismisAcik = !gelismisAcik; ciz()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = t.dp(16) } })
        if (!gelismisAcik) return
        val k = t.kart("Gelişmiş")
        k.addView(t.yazi("PSN hesabında Remote Play için 4 haneli giriş kodu varsa yazın (yoksa boş bırakın):",
            12f, 500, Tasarim.SOLUK).apply { setPadding(0, 0, 0, t.dp(6)) })
        val giris = t.girdi("Giriş kodu (isteğe bağlı)", sayi = true).apply { setText(kayit.girisKodu) }
        k.addView(giris)
        k.addView(t.dugme("Giriş kodunu kaydet", false) { kayit.girisKodu = giris.text.toString(); ciz() })
        k.addView(t.dugme("Her şeyi sıfırla (kurulumu baştan yap)", false) {
            kayit.eslesmeyiSil(); kayit.adres = ""; kayit.hesapId = ""; zorlaAdim = 0; ciz()
        })
        k.addView(t.yazi("Bağlantı günlüğü (sorun olursa fotoğrafını gönderin):", 12f, 600, Tasarim.LAVANTA)
            .apply { setPadding(0, t.dp(10), 0, t.dp(4)) })
        k.addView(t.yazi(kayit.gunluk().ifEmpty { "(boş)" }, 12f, 500, Tasarim.SOLUK))
        k.addView(t.dugme("Günlüğü temizle", false) { kayit.gunlukTemizle(); ciz() })
        icerik.addView(k)
    }

    // ------------------------------------------------------------ Yardımcılar

    private fun qrKod(metin: String, boyut: Int): android.graphics.Bitmap? = try {
        val m = com.google.zxing.qrcode.QRCodeWriter()
            .encode(metin, com.google.zxing.BarcodeFormat.QR_CODE, boyut, boyut,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width)
            px[y * m.width + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
    } catch (e: Throwable) {
        null
    }

    private fun ipGecerli(ip: String): Boolean {
        val p = ip.split('.')
        return p.size == 4 && p.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }
}
