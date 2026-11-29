package com.msabri.tvceviri

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * PSN hesap kimliğini (Account ID) bulmak için Sony girişi.
 * Kullanıcı Sony'nin kendi sayfasında giriş yapar; dönen tek kullanımlık kodla yalnızca hesap
 * kimliği alınır ve TV'de saklanır. Şifre bu uygulamaya hiç gelmez, kaydedilmez.
 */
class PsnGirisActivity : Activity() {

    companion object {
        // Sony'nin Remote Play istemcisinin herkese açık kimliği (chiaki-ng ile aynı)
        private const val ISTEMCI = "ba495a24-818c-472b-b12d-ff231c1b5745"
        private const val GIZLI = "mvaiZkRsAsI1IBkY"
        private const val YONLENDIRME = "https://remoteplay.dl.playstation.net/remoteplay/redirect"
        private const val JETON_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/token"
        val GIRIS_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize" +
            "?service_entity=urn:service-entity:psn&response_type=code&client_id=$ISTEMCI" +
            "&redirect_uri=$YONLENDIRME&scope=psn:clientapp&request_locale=tr_TR&ui=pr" +
            "&service_logo=ps&layout_type=popup&smcid=remoteplay&prompt=always&PlatformPrivacyWs1=minimal&"

        /** Sony'nin verdiği tek kullanımlık koddan Remote Play hesap kimliğini (Base64) alır. Ağ işlemi: ana iş parçacığında çağırmayın. */
        fun kimlikAl(kod: String): String {
            val yetki = "Basic " + Base64.encodeToString("$ISTEMCI:$GIZLI".toByteArray(), Base64.NO_WRAP)
            val govde = "grant_type=authorization_code&code=" + URLEncoder.encode(kod.trim(), "UTF-8") +
                "&redirect_uri=" + URLEncoder.encode(YONLENDIRME, "UTF-8") + "&"
            val b1 = (URL(JETON_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000; readTimeout = 15000
                setRequestProperty("Authorization", yetki)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            b1.outputStream.use { it.write(govde.toByteArray()) }
            if (b1.responseCode != 200) throw IllegalStateException("Kod kabul edilmedi (HTTP ${b1.responseCode}). Kodun süresi dolmuş olabilir, yeniden giriş yapın.")
            val jeton = JSONObject(b1.inputStream.bufferedReader().readText()).getString("access_token")
            val b2 = (URL(JETON_URL + "/" + URLEncoder.encode(jeton, "UTF-8")).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 15000
                setRequestProperty("Authorization", yetki)
            }
            if (b2.responseCode != 200) throw IllegalStateException("Hesap bilgisi alınamadı (HTTP ${b2.responseCode})")
            val kullanici = BigInteger(JSONObject(b2.inputStream.bufferedReader().readText()).getString("user_id"))
            // 8 bayt little-endian -> Base64 (Remote Play'in beklediği biçim)
            val bayt = ByteArray(8)
            var v = kullanici
            for (i in 0 until 8) {
                bayt[i] = v.and(BigInteger.valueOf(0xff)).toInt().toByte()
                v = v.shiftRight(8)
            }
            return Base64.encodeToString(bayt, Base64.NO_WRAP)
        }

        /** Kullanıcı kodun yerine tüm adresi yapıştırırsa da çalışsın. */
        fun koduAyikla(girdi: String): String {
            val t = girdi.trim()
            val i = t.indexOf("code=")
            if (i < 0) return t
            return t.substring(i + 5).substringBefore('&').trim()
        }
    }


    private lateinit var durum: TextView
    private var islendi = false
    private val ana = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = Tasarim(this)
        val kok = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = t.zemin()
            setPadding(t.dp(24), t.dp(14), t.dp(24), t.dp(14))
        }
        kok.addView(t.yazi("PSN ile giriş  •  Sadece hesap kimliğiniz alınır, şifreniz kaydedilmez", 16f, 700, Tasarim.LAVANTA))
        durum = t.yazi("Sony giriş sayfası yükleniyor…", 13f, 500, Tasarim.SOLUK).apply {
            setPadding(0, t.dp(4), 0, t.dp(8))
        }
        kok.addView(durum)

        val web = WebView(this)
        try {
            CookieManager.getInstance().removeAllCookies(null)
        } catch (_: Throwable) { }
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                yonlendirmeMi(request?.url?.toString())

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (yonlendirmeMi(url)) view?.stopLoading()
                else super.onPageStarted(view, url, favicon)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!islendi) durum.text = "E-posta ve şifrenizle giriş yapın (OK ile kutuya girip yazın)."
            }
        }
        kok.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(FrameLayout(this).apply { addView(kok) })
        web.loadUrl(GIRIS_URL)
        web.requestFocus()
    }

    /** Sony giriş sonrası kodlu adrese yönlendirir: kodu yakala, sayfayı açma. */
    private fun yonlendirmeMi(url: String?): Boolean {
        if (url == null || !url.startsWith(YONLENDIRME)) return false
        if (islendi) return true
        val kod = Uri.parse(url).getQueryParameter("code")
        if (kod.isNullOrEmpty()) {
            durum.text = "Giriş tamamlanamadı (kod gelmedi). Geri çıkıp tekrar deneyin."
            return true
        }
        islendi = true
        durum.text = "Giriş başarılı, hesap kimliği alınıyor…"
        Thread { hesapKimligiAl(kod) }.start()
        return true
    }

    private fun hesapKimligiAl(kod: String) {
        try {
            val b64 = kimlikAl(kod)
            Ps5Kayit(this).hesapId = b64
            ana.post {
                durum.text = "Hesap kimliği alındı ✓  ($b64)"
                setResult(RESULT_OK)
                ana.postDelayed({ finish() }, 1500)
            }
        } catch (t: Throwable) {
            Uygulama.hataKaydet(this, "PSN girişi", t)
            ana.post {
                islendi = false
                durum.text = "Hesap kimliği alınamadı: ${t.message}. Geri çıkıp tekrar deneyin."
            }
        }
    }
}
