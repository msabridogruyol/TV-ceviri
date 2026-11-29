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
    private val isciHandler: Handler,
    private val dinleyici: Dinleyici
) {
    interface Dinleyici {
        fun durum(mesaj: String, hata: Boolean)
        fun okuyucuHazir(okuyucu: ImageReader, yuvMu: Boolean)
        fun bitti(mesaj: String)
    }

    companion object {
        const val GENISLIK = 1280
        const val YUKSEKLIK = 720
        private const val MAKS_DENEME = 5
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
            val profil = ConnectVideoProfile.preset(VideoResolutionPreset.RES_720P, VideoFPSPreset.FPS_30, Codec.CODEC_H264)
                .let { ConnectVideoProfile(GENISLIK, YUKSEKLIK, it.maxFPS, it.bitrate, Codec.CODEC_H264) }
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
            GENISLIK, YUKSEKLIK, if (yuv) ImageFormat.YUV_420_888 else PixelFormat.RGBA_8888, 3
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
        if (deneme > MAKS_DENEME) {
            dinleyici.bitti("$mesaj • $MAKS_DENEME deneme başarısız. PS5 açık ve aynı ağda mı?")
            return
        }
        val bekle = 3000L * deneme
        dinleyici.durum("$mesaj • ${bekle / 1000} sn sonra yeniden denenecek ($deneme/$MAKS_DENEME)", true)
        ana.postDelayed({ baglan() }, bekle)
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
