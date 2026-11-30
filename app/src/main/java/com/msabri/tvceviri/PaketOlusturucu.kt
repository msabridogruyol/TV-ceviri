package com.msabri.tvceviri

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Listede olmayan oyun için yapay zekâyla paket oluşturur (kullanıcının ücretsiz Gemini anahtarıyla).
 * Oyunun metni kopyalanmaz; yalnızca adlar ve kısa arayüz/oynanış terimlerinin Türkçesi üretilir.
 *
 * Üç aşama:
 *  1) Araştırma (Google aramalı): wiki/rehberlerden kategorilere göre ad ve terim notları
 *  2) Paketleme (yapılandırılmış JSON çıktısı): notlardan kurallara ve örneklere uygun paket
 *  3) Denetim (cihazda): temizlik, sıradan kelimeleri adlardan ayıklama; eksik kategori varsa tamamlatma
 */
object PaketOlusturucu {
    private val MODELLER = listOf(
        "gemini-3.5-flash", "gemini-3-flash", "gemini-flash-latest",
        "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest"
    )
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())

    /** İlerleme mesajı ve sonuç ana iş parçacığında. Sonuç: (paket, null) ya da (null, hata). */
    fun olustur(anahtar: String, oyunAdi: String, ilerleme: (String) -> Unit, sonuc: (JSONObject?, String?) -> Unit) {
        havuz.execute {
            var hata = "Paket oluşturulamadı, biraz sonra tekrar deneyin."
            var paket: JSONObject? = null
            try {
                ana.post { ilerleme("1/3 İnternette araştırılıyor…") }
                val notlar = arastir(anahtar, oyunAdi)
                ana.post { ilerleme("2/3 Paket hazırlanıyor…") }
                var p = paketle(anahtar, oyunAdi, notlar, null) ?: throw HataMesaji(hata)
                ana.post { ilerleme("3/3 Kontrol ediliyor…") }
                val eksik = eksikler(p)
                if (eksik.isNotEmpty()) {
                    runCatching { paketle(anahtar, oyunAdi, notlar, p to eksik) }.getOrNull()?.let { p = birlestir(p, it) }
                }
                paket = sonHal(p, oyunAdi)
            } catch (e: HataMesaji) { hata = e.message ?: hata } catch (e: Throwable) { hata = "Bağlantı hatası: ${e.message ?: ""}" }
            val p = paket
            ana.post { if (p != null) sonuc(p, null) else sonuc(null, hata) }
        }
    }

    private class HataMesaji(m: String) : Exception(m)

    // ------------------------------------------------------------------ 1) Araştırma

    private fun arastir(anahtar: String, oyunAdi: String): String {
        val istem = """
"$oyunAdi" video oyunu hakkında Google'da araştırma yap: oyunun Fandom/wiki sayfaları, resmi site, rehberler (IGN, GameFAQs vb.).
Bir Türkçe çeviri paketi hazırlanacak; aşağıdaki başlıklar altında KISA notlar çıkar (madde madde, yalnızca adlar ve terimler):

1. Oyunun tam resmi adı, türü, çıkış yılı, platformlar; tek oyunculu mu, bölünmüş ekran mı
2. Ana ve yan karakterler (tam adları ve oyunda kullanılan lakapları)
3. Mekânlar: şehirler, bölgeler, haritalar, binalar
4. Gruplar: çeteler, şirketler, birlikler, ırklar/topluluklar
5. Eşya/silah/araç/yetenek/büyü özel adları (marka ve model adları)
6. Görev, bölüm ya da hikâye perdelerinin adları
7. Oyuna özgü mekanikler, para birimleri, kaynaklar, istatistikler (ör. "Dead Eye", "Honor", "Stamina")
8. Arayüz: ana menü, duraklatma menüsü, ayar sekmeleri, envanter/beceri ekranlarında geçen terimler
9. Ekranda sık çıkan istemler ve bildirimler (ör. "Hold to …", "Mission Failed", "Checkpoint reached")
10. Altyazılar ekranın neresinde çıkıyor (altta ortada mı, konuşmacı adı yazıyor mu)
11. Diyalog üslubu: argo, resmi, esprili, dönem dili (örn. 1899 Vahşi Batı)
12. Çok oyunculu / çevrimiçi ekranlar: modlar, maç sonu, lobi, ilerleme ve kilit açma bildirimleri
13. Adla başlayan bildirim kalıpları (örn. "Bella is hungry", "Arthur's honor increased") — kalıbı adsız not et
14. Bu türdeki oyunlarda sık duyulan kısa konuşma tipleri (telsiz, takım, NPC selamı, tepki) — örnek kalıp olarak

Oyunun diyalog ya da altyazı cümlelerini kopyalama. Bulamadığın başlığı "bilinmiyor" diye geç.
""".trimIndent()
        return uret(anahtar, istem, aramali = true, sema = null)
            ?: uret(anahtar, istem, aramali = false, sema = null)
            ?: throw HataMesaji("Gemini yanıt vermedi. Anahtarı ve interneti kontrol edin.")
    }

    // ------------------------------------------------------------------ 2) Paketleme

    private val ORNEKLER = """
Örnek doğru çeviriler (oyun yerelleştirme geleneği):
- "load game" → "Oyun Yükle", "quit to main menu" → "Ana Menüye Dön", "restart from last checkpoint" → "Son Kontrol Noktasından Başla"
- "hold to revive" → "Canlandırmak için basılı tut", "press to interact" → "Etkileşim için bas"
- "mission failed" → "Görev Başarısız", "objective updated" → "Hedef Güncellendi", "new area discovered" → "Yeni Bölge Keşfedildi"
- "take cover!" → "Siper al!", "we've got company!" → "Misafirimiz var!", "stay sharp" → "Gözünüzü dört açın", "is hungry" → "acıktı"
- "inventory" → "Envanter", "skills" → "Beceriler", "crafting" → "Üretim", "fast travel" → "Hızlı Seyahat", "wanted level" → "Aranma Seviyesi"
- "subtitles" → "Altyazılar", "field of view" → "Görüş Alanı", "invert y-axis" → "Y Eksenini Ters Çevir", "motion blur" → "Hareket Bulanıklığı"
- "assault rifle" → "Taarruz Tüfeği", "health" → "Sağlık", "stamina" → "Dayanıklılık", "ammo" → "Mühimmat"
Yanlış örnekler: "Görev Geçti" (doğrusu "Görev Tamamlandı"), "Hayalet" (Ghost bir karakter adıysa çevrilmez), "Kontrol" (Control menü başlığıysa "Kontroller").
""".trimIndent()

    private fun paketle(anahtar: String, oyunAdi: String, notlar: String, tamamla: Pair<JSONObject, List<String>>?): JSONObject? {
        val ek = if (tamamla == null) "" else """

DİKKAT: Bu bir TAMAMLAMA isteği. Mevcut pakette şu kategoriler eksik ya da zayıf: ${tamamla.second.joinToString(", ")}.
Yalnızca bu kategoriler için YENİ ad ve terimler üret (mevcutları tekrar etme). Mevcut terimlerden bazıları:
${tamamla.first.optJSONArray("terimler")?.let { a -> (0 until minOf(a.length(), 40)).joinToString(", ") { a.getJSONObject(it).optString("en") } } ?: ""}
"""
        val istem = """
Sen deneyimli bir oyun yerelleştirme uzmanısın. "$oyunAdi" için, PS5/TV ekranındaki İngilizce yazıları anlık Türkçeye çeviren
uygulamaya çeviri paketi hazırla. Aşağıdaki araştırma notlarını kullan; notlarda olmayan ama oyunda kesin bulunan
standart menü/ayar terimlerini de ekle.

KURALLAR
- isimler: çevrilmemesi gereken ÖZEL adlar (karakter, mekân, grup, marka, model, görev/bölüm adı). Her biri oyundaki yazımıyla.
  Sıradan İngilizce kelimeleri (Home, Control, Map, Start, Health, Shadow…) asla ad olarak ekleme; tek başına sıradan kelime olan
  lakapları (ör. "Ghost") yalnızca karakter adıysa ekle. Hedef: 120-250 ad.
- terimler: ekranda tek satır olarak görünen kısa İngilizce ifade (1-6 kelime) ve Türkçesi. "en" küçük harf.
  Kategoriler: menu (ana/duraklatma), ayarlar (grafik/ses/kontrol/erişilebilirlik), istem (buton/HUD istemleri;
  buton simgesi okunamayabileceği için "press to open the door" gibi simgesiz yaz), bildirim (görev/hedef/başarım/kilit açma),
  oynanis (mekanikler, istatistikler, kaynaklar, eşya türleri), cok_oyunculu (lobi, mod, maç sonu),
  replik (bu oyunun türünde sık geçen KISA konuşma kalıpları: telsiz/takım çağrıları, tepkiler, NPC selamları, emirler;
  1-8 kelime; oyunun gerçek diyalog cümlelerini kopyalama, türe özgü genel kalıplar yaz).
  Adla başlayan bildirimlerde anahtarı ADSIZ yaz: "is hungry" → "acıktı" (uygulama "Bella is hungry" → "Bella acıktı" yapar).
  Hedef: 250-450 terim; her kategoriden en az 20, replik en az 60.
- Türkçe: oyunun resmi Türkçe sürümü varmış gibi doğal, kısa, tutarlı. Butonlarda emir kipi ("Devam Et", "Kaydet").
  Menü başlıklarında Başlık Düzeni. Özel adları Türkçe terimin içinde aynen bırak. Tırnak, açıklama ekleme.
- argo: oyunda geçen argo, jargon, kısaltma ve uydurma kelimeler (sokak argosu, askerî kısaltmalar, oyun dünyasına özgü
  kelimeler) ve her birinin ANLAŞILIR İNGİLİZCE karşılığı (Türkçe değil). Makine çevirisinden önce uygulanır.
  Örnek: "homie" → "friend", "five-o" → "police", "exfil" → "extraction", "LZ" → "landing zone". 20-80 kelime.
  Anlamı bağlama göre değişen sıradan kelimeleri (piece, ride, heat, actual) ekleme.
- baglam: Türkçe 3-5 cümle: tür, dünya/dönem, ana karakterler ve ilişkileri, diyalog üslubu (argo/resmi/esprili), çeviride dikkat edilecekler.
- bolgeUst/bolgeAlt: altyazının ekran yüksekliğine göre başladığı/bittiği yüzde (genelde 74/96; konuşmacı adı üstte yazıyorsa 70/96).
- Oyunun diyalog/altyazı cümlelerini kopyalama.

$ORNEKLER
$ek
ARAŞTIRMA NOTLARI:
$notlar
""".trimIndent()
        val sema = JSONObject("""
{"type":"OBJECT","properties":{
 "ad":{"type":"STRING"},
 "isimler":{"type":"ARRAY","items":{"type":"STRING"}},
 "terimler":{"type":"ARRAY","items":{"type":"OBJECT","properties":{
   "en":{"type":"STRING"},"tr":{"type":"STRING"},
   "kategori":{"type":"STRING","enum":["menu","ayarlar","istem","bildirim","oynanis","cok_oyunculu","replik"]}},
   "required":["en","tr","kategori"]}},
 "argo":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"kelime":{"type":"STRING"},"anlam":{"type":"STRING"}},"required":["kelime","anlam"]}},
 "baglam":{"type":"STRING"},
 "bolgeUst":{"type":"INTEGER"},"bolgeAlt":{"type":"INTEGER"}},
 "required":["ad","isimler","terimler","baglam","bolgeUst","bolgeAlt"]}
""")
        val metin = uret(anahtar, istem, aramali = false, sema = sema) ?: return null
        val bas = metin.indexOf('{'); val son = metin.lastIndexOf('}')
        if (bas < 0 || son <= bas) return null
        return runCatching { JSONObject(metin.substring(bas, son + 1)) }.getOrNull()
    }

    // ------------------------------------------------------------------ 3) Denetim

    private val KATEGORILER = listOf("menu", "ayarlar", "istem", "bildirim", "oynanis", "replik")

    private fun eksikler(p: JSONObject): List<String> {
        val t = p.optJSONArray("terimler") ?: JSONArray()
        val sayac = HashMap<String, Int>()
        for (i in 0 until t.length()) t.optJSONObject(i)?.optString("kategori")?.let { sayac[it] = (sayac[it] ?: 0) + 1 }
        val l = KATEGORILER.filter { (sayac[it] ?: 0) < (if (it == "replik") 40 else 12) }.toMutableList()
        if ((p.optJSONArray("isimler")?.length() ?: 0) < 60) l.add("isimler (özel adlar)")
        return l
    }

    private fun birlestir(a: JSONObject, b: JSONObject): JSONObject {
        val isim = a.optJSONArray("isimler") ?: JSONArray()
        b.optJSONArray("isimler")?.let { for (i in 0 until it.length()) isim.put(it.get(i)) }
        val ter = a.optJSONArray("terimler") ?: JSONArray()
        b.optJSONArray("terimler")?.let { for (i in 0 until it.length()) ter.put(it.get(i)) }
        return a.put("isimler", isim).put("terimler", ter)
    }

    /** Sıradan kelimeler: ad listesine girerse cümlelerde çeviriyi bozar. */
    private val SIRADAN = hashSetOf(
        "home", "control", "controls", "map", "menu", "start", "options", "settings", "continue", "health", "ammo",
        "shield", "armor", "shadow", "fire", "water", "earth", "wind", "light", "dark", "night", "day", "gold",
        "silver", "iron", "stone", "wood", "king", "queen", "boss", "chief", "doctor", "captain", "sergeant", "the",
        "story", "mission", "missions", "quest", "quests", "chapter", "level", "game", "online", "store", "shop",
        "camp", "town", "city", "house", "bank", "bar", "church", "school", "hospital", "police", "army", "help",
        "back", "select", "cancel", "yes", "no", "ok", "play", "pause", "save", "load", "exit", "quit", "new",
        "bear", "wolf", "horse", "dog", "cat", "rabbit", "fish", "bird", "deer", "money", "cash", "time", "life",
        "death", "hope", "faith", "honor", "power", "strength", "speed", "skill", "skills", "weapon", "weapons"
    )

    private fun sonHal(o: JSONObject, oyunAdi: String): JSONObject? {
        val ad = o.optString("ad").ifBlank { oyunAdi }.trim().take(60)
        val sozluk = JSONObject()
        val t = o.optJSONArray("terimler") ?: JSONArray()
        for (i in 0 until t.length()) {
            val x = t.optJSONObject(i) ?: continue
            val en = x.optString("en").trim().lowercase().trimEnd('.', '!', ':')
            val tr = x.optString("tr").trim().trim('"', '“', '”')
            if (en.length !in 2..60 || tr.isEmpty() || tr.length > 80) continue
            if (tr.equals(en, ignoreCase = true) && en.contains(' ')) continue // çevrilmemiş
            if (!sozluk.has(en)) sozluk.put(en, tr)
        }
        val isimler = LinkedHashSet<String>()
        o.optJSONArray("isimler")?.let { a ->
            for (i in 0 until a.length()) {
                val n = a.optString(i).trim().trim('"')
                if (n.length !in 2..60) continue
                if (n.lowercase() in SIRADAN) continue
                if (sozluk.has(n.lowercase())) continue           // aynı şey sözlükte Türkçesiyle var
                if (n.first().isLowerCase()) continue             // özel ad büyük harfle başlar
                isimler.add(n)
            }
        }
        if (isimler.size < 5 && sozluk.length() < 15) return null
        val ust = o.optInt("bolgeUst", 74).coerceIn(40, 90)
        val alt = o.optInt("bolgeAlt", 96).coerceIn(ust + 8, 100)
        val id = "yz_" + ad.lowercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
            .replace(Regex("_+"), "_").trim('_').take(40)
        return JSONObject()
            .put("id", id).put("ad", ad).put("surum", 1)
            .put("isimler", JSONArray(isimler.toList())).put("sozluk", sozluk)
            .put("baglam", o.optString("baglam", "Bir video oyunu.").take(1200))
            .put("bolgeUst", ust).put("bolgeAlt", alt)
            .put("argo", JSONObject().apply {
                o.optJSONArray("argo")?.let { a ->
                    for (i in 0 until a.length()) {
                        val x = a.optJSONObject(i) ?: continue
                        val k = x.optString("kelime").trim(); val v = x.optString("anlam").trim()
                        if (k.length in 2..30 && v.length in 2..60 && !k.equals(v, true) && k.lowercase() !in SIRADAN) put(k, v)
                    }
                }
            })
            .put("kaynak", "yapay_zeka")
    }

    // ------------------------------------------------------------------ Gemini isteği

    /** Metin üretir; model yoksa/kota dolduysa sıradaki modeli dener. Arama ya da şema desteklenmezse null. */
    private fun uret(anahtar: String, istem: String, aramali: Boolean, sema: JSONObject?): String? {
        val ayar = JSONObject().put("temperature", 0.3).put("maxOutputTokens", 24000)
        if (sema != null) ayar.put("responseMimeType", "application/json").put("responseSchema", sema)
        val govde = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", istem)))))
            .put("generationConfig", ayar)
        if (aramali) govde.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        var kota = false
        for (model in MODELLER) {
            val b = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true
                connectTimeout = 8000; readTimeout = 150_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", anahtar)
            }
            try {
                b.outputStream.use { it.write(govde.toString().toByteArray(Charsets.UTF_8)) }
                when (b.responseCode) {
                    200 -> {}
                    401, 403 -> throw HataMesaji("Gemini anahtarı geçersiz. Ayarlar > Yapay zekâ kartından anahtarı kontrol edin.")
                    429 -> { kota = true; continue }
                    400 -> { if (aramali) return null else continue }
                    else -> continue
                }
                val yanit = JSONObject(b.inputStream.bufferedReader(Charsets.UTF_8).readText())
                val parcalar = yanit.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                val metin = StringBuilder()
                for (i in 0 until parcalar.length()) {
                    val parca = parcalar.getJSONObject(i)
                    if (parca.optBoolean("thought", false)) continue
                    metin.append(parca.optString("text", ""))
                }
                if (metin.isNotBlank()) return metin.toString()
            } finally {
                b.disconnect()
            }
        }
        if (kota) throw HataMesaji("Gemini'nin ücretsiz kotası şu an dolu. Birkaç dakika sonra tekrar deneyin.")
        return null
    }
}
