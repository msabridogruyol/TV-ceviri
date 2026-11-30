package com.msabri.tvceviri

import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Evdeki Wi-Fi'da çalışan küçük düzeltme sayfası. Telefonla QR okutulunca açılır:
 * son çevrilen satırlar listelenir, yanlış olan düzeltilir ya da "aynen bırak" denir.
 * Yalnızca yerel ağdan, QR'daki gizli anahtarla erişilir; internete hiçbir şey gitmez.
 */
class DuzeltmeSunucu(
    private val gecmis: () -> List<Pair<String, String>>,        // (ingilizce, türkçe) yeni→eski
    private val depo: () -> Duzeltmeler,
    private val oyunAdi: () -> String,
    private val kaydedildi: (String, String) -> Unit
) {
    private var soket: ServerSocket? = null
    val anahtar: String = (1..8).map { "abcdefghjkmnpqrstuvwxyz23456789"[SecureRandom().nextInt(31)] }.joinToString("")
    var adres: String? = null
        private set

    fun baslat() {
        if (soket != null) return
        for (port in 8765..8775) {
            val s = runCatching { ServerSocket(port) }.getOrNull() ?: continue
            soket = s
            val ip = yerelIp() ?: run { runCatching { s.close() }; soket = null; return }
            adres = "http://$ip:$port/?k=$anahtar"
            thread(name = "duzeltme", isDaemon = true) {
                while (!s.isClosed) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { isle(c) }; runCatching { c.close() } }
                }
            }
            return
        }
    }

    fun durdur() { runCatching { soket?.close() }; soket = null }

    private fun yerelIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun isle(c: Socket) {
        c.soTimeout = 8000
        // Başlıklar ve gövde BAYT olarak okunur: Content-Length bayt sayısıdır; Türkçe harfler (ğ, ş…) UTF-8'de
        // 2 bayt olduğundan karakter saymak gövdeyi eksik bekletip isteği zaman aşımına düşürürdü.
        val g = java.io.BufferedInputStream(c.getInputStream())
        fun satirOku(): String? {
            val b = java.io.ByteArrayOutputStream()
            while (true) {
                val x = g.read()
                if (x < 0) return if (b.size() == 0) null else b.toString("UTF-8")
                if (x == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
                if (b.size() > 8192) return null
                b.write(x)
            }
        }
        val ilk = satirOku() ?: return
        val (yontem, yol) = ilk.split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "/") }
        var uzunluk = 0
        while (true) {
            val l = satirOku() ?: break
            if (l.isEmpty()) break
            if (l.lowercase().startsWith("content-length:")) uzunluk = l.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val govde = if (uzunluk in 1..65536) {
            val b = ByteArray(uzunluk); var o = 0
            while (o < uzunluk) { val n = g.read(b, o, uzunluk - o); if (n < 0) break; o += n }
            String(b, 0, o, Charsets.UTF_8)
        } else ""
        val sorgu = yol.substringAfter('?', "").split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        if (sorgu["k"] != anahtar) { yanit(c, 403, "text/plain", "Yetkisiz: QR kodu tekrar okutun."); return }
        val yer = yol.substringBefore('?')
        when {
            yontem == "GET" && yer == "/" -> yanit(c, 200, "text/html; charset=utf-8", SAYFA)
            yontem == "GET" && yer == "/veri" -> {
                val d = depo()
                val o = JSONObject().put("oyun", oyunAdi())
                    .put("gecmis", JSONArray().apply { gecmis().forEach { (e, t) -> put(JSONObject().put("en", e).put("tr", t).put("duz", d.bul(e) != null)) } })
                    .put("duzeltmeler", JSONArray().apply { d.liste().forEach { (e, t) -> put(JSONObject().put("en", e).put("tr", t)) } })
                yanit(c, 200, "application/json; charset=utf-8", o.toString())
            }
            yontem == "POST" && yer == "/kaydet" -> {
                val o = JSONObject(govde)
                val en = o.optString("en").trim(); val tr = o.optString("tr").trim()
                if (en.isNotEmpty() && tr.isNotEmpty() && tr.length <= 300) { depo().ekle(en, tr); kaydedildi(en, tr) }
                yanit(c, 200, "application/json", "{\"ok\":true}")
            }
            yontem == "POST" && yer == "/sil" -> {
                depo().sil(JSONObject(govde).optString("en")); yanit(c, 200, "application/json", "{\"ok\":true}")
            }
            else -> yanit(c, 404, "text/plain", "Yok")
        }
    }

    private fun yanit(c: Socket, kod: Int, tur: String, metin: String) {
        val b = metin.toByteArray(Charsets.UTF_8)
        val o = c.getOutputStream()
        o.write("HTTP/1.1 $kod OK\r\nContent-Type: $tur\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        o.write(b); o.flush()
    }

    companion object {
        private val SAYFA = """<!doctype html><html lang="tr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>TV Çeviri • Düzelt</title>
<style>
:root{color-scheme:dark}body{margin:0;font-family:-apple-system,system-ui,sans-serif;background:#0f0a28;color:#fff}
header{padding:16px;background:linear-gradient(135deg,#7c3aed,#2563eb)}h1{margin:0;font-size:20px}header p{margin:4px 0 0;opacity:.85;font-size:13px}
main{padding:12px}.k{background:#1b1540;border-radius:14px;padding:12px;margin-bottom:10px}
.en{font-size:13px;color:#c4b5fd;margin-bottom:6px}textarea{width:100%;box-sizing:border-box;border-radius:10px;border:1px solid #4c3d99;background:#0f0a28;color:#fff;font-size:16px;padding:8px;min-height:44px}
.b{display:flex;gap:8px;margin-top:8px}button{flex:1;border:0;border-radius:10px;padding:10px;font-size:15px;font-weight:600;color:#fff;background:#7c3aed}
button.g{background:#334155}.ok{color:#34d399;font-size:12px;margin-top:6px;display:none}.etiket{font-size:11px;color:#34d399}
h2{font-size:15px;margin:18px 4px 8px;color:#c4b5fd}.bos{opacity:.7;padding:16px;text-align:center}
</style></head><body>
<header><h1>TV Çeviri • Düzelt</h1><p id="oyun">Yükleniyor…</p></header>
<main><div id="liste"></div><h2>Kayıtlı düzeltmeler</h2><div id="duz"></div></main>
<script>
const k=new URLSearchParams(location.search).get('k');
const esc=s=>s.replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
async function yukle(){
 const r=await fetch('/veri?k='+k);const d=await r.json();
 document.getElementById('oyun').textContent='Oyun: '+d.oyun+' • Yanlış çeviriyi düzeltip Kaydet\'e basın';
 const l=document.getElementById('liste');
 l.innerHTML=d.gecmis.length?'':'<div class="bos">Henüz çevrilen satır yok. Oyunda altyazı çıkınca burada görünür.</div>';
 d.gecmis.forEach((x,i)=>{const e=document.createElement('div');e.className='k';
  e.innerHTML='<div class="en">'+esc(x.en)+(x.duz?' <span class="etiket">✓ düzeltildi</span>':'')+'</div><textarea>'+esc(x.tr)+'</textarea>'+
  '<div class="b"><button>Kaydet</button><button class="g">Çevirme, aynen bırak</button></div><div class="ok">Kaydedildi ✓ TV bundan sonra böyle gösterecek</div>';
  const [kay,ayn]=e.querySelectorAll('button');
  kay.onclick=()=>gonder(x.en,e.querySelector('textarea').value,e);
  ayn.onclick=()=>gonder(x.en,x.en,e);l.appendChild(e)});
 const dz=document.getElementById('duz');
 dz.innerHTML=d.duzeltmeler.length?'':'<div class="bos">Kayıtlı düzeltme yok.</div>';
 d.duzeltmeler.forEach(x=>{const e=document.createElement('div');e.className='k';
  e.innerHTML='<div class="en">'+esc(x.en)+'</div><div>'+esc(x.tr)+'</div><div class="b"><button class="g">Sil</button></div>';
  e.querySelector('button').onclick=async()=>{await fetch('/sil?k='+k,{method:'POST',body:JSON.stringify({en:x.en})});yukle()};dz.appendChild(e)});
}
async function gonder(en,tr,e){await fetch('/kaydet?k='+k,{method:'POST',body:JSON.stringify({en,tr})});e.querySelector('.ok').style.display='block';setTimeout(yukle,900)}
yukle();
</script></body></html>"""
    }
}
