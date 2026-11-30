package com.msabri.tvceviri

import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import com.metallic.chiaki.lib.Codec
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.lib.ConnectVideoProfile
import com.metallic.chiaki.lib.ConnectedEvent
import com.metallic.chiaki.lib.Event
import com.metallic.chiaki.lib.LoginPinRequestEvent
import com.metallic.chiaki.lib.QuitEvent
import com.metallic.chiaki.lib.RumbleEvent
import com.metallic.chiaki.lib.Session
import com.metallic.chiaki.lib.VideoFPSPreset
import com.metallic.chiaki.lib.VideoResolutionPreset

/**
 * PS5'e arka planda Remote Play ile bağlanır; görüntü ekrana değil bir ImageReader'a çözülür.
 * Oyun HDMI'dan normal oynanmaya devam eder. Ses çalınmaz (derlemede kapatıldı), kumanda girdisi gönderilmez.
 *
 * Görüntü biçimi: önce YUV_420_888 (en uyumlu, OCR için gri ton yeter). Bağlandıktan sonra
 * kare gelmezse RGBA_8888'e geçilir. Bağlantı koparsa birkaç kez kendiliğinden yeniden denenir.
 */
class Ps5Baglanti(
    private val kayit: Ps5Kayit,
    yuksekKalite: Boolean,
    private val isciHandler: Handler,
    private val dinleyici: Dinleyici
) {
    interface Dinleyici {
        fun durum(mesaj: String, hata: Boolean)
        fun okuyucuHazir(okuyucu: ImageReader, yuvMu: Boolean)
        fun bitti(mesaj: String)
    }

    /** Görüntü boyutu: 720p (varsayılan) ya da 1080p (küçük altyazılar için) */
    val genislik = if (yuksekKalite) 1920 else 1280
    val yukseklik = if (yuksekKalite) 1080 else 720
    private val cozunurluk = if (yuksekKalite) VideoResolutionPreset.RES_1080P else VideoResolutionPreset.RES_720P

    companion object {
        /** Hızlı denemeler; sonrasında vazgeçmeden yavaş aralıkla denemeye devam edilir */
        private const val HIZLI_DENEME = 5
        private const val YAVAS_ARALIK_MS = 20_000L
        private const val KARE_BEKLEME_MS = 7000L
    }

    private val ana = Handler(Looper.getMainLooper())
    private var oturum: Session? = null
    private var okuyucu: ImageReader? = null
    private var yuvMu = true
    private var durduruluyor = false
    private var deneme = 0
    @Volatile var sonKareZamani = 0L
    private var bagliMi = false

    /** Otomatik (TV açılınca) başlatmada false: PS5 kapalıysa uyandırılmaz, açılması beklenir. */
    @Volatile var uyandirmaIzni = true

    fun baslat() {
        durduruluyor = false
        deneme = 0
        baglan()
    }

    private fun baglan() {
        if (durduruluyor) return
        val registKey = kayit.registKey
        val rpKey = kayit.rpKey
        if (!kayit.eslesmisMi || registKey == null || rpKey == null) {
            dinleyici.bitti("PS5 eşleştirilmemiş. Ana ekranda 'PS5 bağlantısı'ndan eşleştirin.")
            return
        }
        dinleyici.durum("PS5'e bağlanılıyor… (${kayit.ad.ifEmpty { kayit.adres }})", false)
        kayit.gunlukEkle("Bağlanılıyor: ${kayit.adres}")
        try {
            okuyucuKur(yuvMu)
            val profil = ConnectVideoProfile.preset(cozunurluk, VideoFPSPreset.FPS_30, Codec.CODEC_H264)
                .let { ConnectVideoProfile(genislik, yukseklik, it.maxFPS, it.bitrate, Codec.CODEC_H264) }
            val bilgi = ConnectInfo(kayit.ps5Mi, kayit.adres, registKey, rpKey, profil)
            val s = Session(bilgi, null, false)
            s.eventCallback = { olay -> ana.post { olayIsle(olay) } }
            okuyucu?.let { s.setSurface(it.surface) }
            oturum = s
            val hata = s.start()
            if (!hata.isSuccess) {
                kayit.gunlukEkle("Başlatılamadı: $hata")
                kopma("Bağlantı başlatılamadı: $hata")
            }
        } catch (t: Throwable) {
            kayit.gunlukEkle("Hata: ${t.javaClass.simpleName} ${t.message}")
            kopma("Bağlantı kurulamadı: ${t.message}")
        }
    }

    private fun okuyucuKur(yuv: Boolean) {
        val eski = okuyucu
        val ir = ImageReader.newInstance(
            genislik, yukseklik, if (yuv) ImageFormat.YUV_420_888 else PixelFormat.RGBA_8888, 3
        )
        okuyucu = ir
        yuvMu = yuv
        dinleyici.okuyucuHazir(ir, yuv)
        oturum?.setSurface(ir.surface)
        if (eski != null) isciHandler.post { runCatching { eski.close() } }
    }

    private fun olayIsle(olay: Event) {
        if (durduruluyor) return
        when (olay) {
            is ConnectedEvent -> {
                bagliMi = true
                deneme = 0
                kayit.gunlukEkle("Bağlandı ✓")
                dinleyici.durum("PS5'e bağlandı ✓", false)
                val baslangic = System.currentTimeMillis()
                // Kare gelmiyorsa diğer görüntü biçimini dene
                ana.postDelayed({
                    if (!durduruluyor && bagliMi && sonKareZamani < baslangic) {
                        if (yuvMu) {
                            kayit.gunlukEkle("YUV karesi gelmedi, RGBA deneniyor")
                            okuyucuKur(false)
                            ana.postDelayed({
                                if (!durduruluyor && bagliMi && sonKareZamani < baslangic) {
                                    kayit.gunlukEkle("RGBA karesi de gelmedi")
                                    dinleyici.durum("PS5'e bağlı ama görüntü çözülemiyor (günlüğün fotoğrafını gönderin)", true)
                                }
                            }, KARE_BEKLEME_MS)
                        }
                    }
                }, KARE_BEKLEME_MS)
            }
            is LoginPinRequestEvent -> {
                val kod = kayit.girisKodu
                if (kod.isNotEmpty() && !olay.pinIncorrect) {
                    oturum?.setLoginPin(kod)
                } else {
                    kayit.gunlukEkle("Giriş kodu istendi (yanlış: ${olay.pinIncorrect})")
                    durduruluyor = true
                    kapat()
                    dinleyici.bitti(
                        if (olay.pinIncorrect) "PSN Remote Play giriş kodu yanlış. PS5 bağlantısı ekranından düzeltin."
                        else "PS5 bir giriş kodu istiyor. PS5 bağlantısı ekranına 4 haneli kodu girin."
                    )
                }
            }
            is QuitEvent -> {
                bagliMi = false
                val neden = olay.reasonString ?: olay.reason.toString()
                kayit.gunlukEkle("Koptu: $neden")
                kopma("Bağlantı koptu: $neden")
            }
            is RumbleEvent -> Unit
        }
    }

    private fun kopma(mesaj: String) {
        if (durduruluyor) return
        kapat()
        deneme++
        // PS5 dinlenme modundaysa uyandırmayı dene (Remote Play'in kendi uyandırma sinyali)
        if (deneme >= 2 && uyandirmaIzni) uyandir()
        val bekle = if (deneme <= HIZLI_DENEME) 3000L * deneme else YAVAS_ARALIK_MS
        val ek = if (deneme <= HIZLI_DENEME) "($deneme. deneme)" else "(PS5 açılınca kendiliğinden bağlanır)"
        dinleyici.durum("$mesaj • ${bekle / 1000} sn sonra yeniden denenecek $ek", true)
        ana.postDelayed({ baglan() }, bekle)
    }

    private fun uyandir() {
        val anahtar = kayit.registKey ?: return
        try {
            val son = anahtar.indexOfFirst { it == 0.toByte() }.let { if (it >= 0) it else anahtar.size }
            val kimlik = String(anahtar, 0, son, Charsets.UTF_8).toULong(16)
            com.metallic.chiaki.lib.DiscoveryService.wakeup(null, kayit.adres, kimlik, kayit.ps5Mi)
            kayit.gunlukEkle("Uyandırma sinyali gönderildi")
        } catch (t: Throwable) {
            kayit.gunlukEkle("Uyandırma gönderilemedi: ${t.message}")
        }
    }

    private fun kapat() {
        bagliMi = false
        val s = oturum
        oturum = null
        if (s != null) {
            // Native oturum kapatma bekleyebilir: ana iş parçacığını kilitlememek için ayrı iş parçacığında
            Thread {
                // Asıl Chiaki uygulamasıyla aynı sıra: durdur, sonra bekle ve serbest bırak
                runCatching { s.stop() }
                runCatching { s.dispose() }
            }.start()
        }
    }

    fun durdur() {
        durduruluyor = true
        ana.removeCallbacksAndMessages(null)
        kapat()
        val ir = okuyucu
        okuyucu = null
        // Oturum kapanırken kod çözücü kısa bir süre daha yazabilir: okuyucuyu biraz sonra kapat
        if (ir != null) ana.postDelayed({ runCatching { ir.close() } }, 1500)
    }
}
