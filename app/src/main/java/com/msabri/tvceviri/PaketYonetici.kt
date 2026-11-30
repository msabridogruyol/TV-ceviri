package com.msabri.tvceviri

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Oyun paketleri: "Oyunlarım" listesine eklenen oyunun ad/terim paketi GitHub deposundan (yalnızca JSON metin)
 * indirilir ve TV'de saklanır. Yeni oyun ya da paket güncellemesi için uygulamayı yeniden kurmak gerekmez.
 *  • Uygulamanın içinde gelen (yerleşik) paketler internet olmadan da çalışır; depoda daha yeni sürümü varsa o kullanılır.
 *  • Paket yalnızca metindir (adlar, sözlük, altyazı bölgesi); çalıştırılabilir bir şey indirilmez.
 */
object PaketYonetici {
    private const val ADRES = "https://raw.githubusercontent.com/msabridogruyol/TV-ceviri/main/paketler/"
    private val havuz = Executors.newSingleThreadExecutor()
    private val ana = Handler(Looper.getMainLooper())

    data class Bilgi(val id: String, val ad: String, val surum: Int, val aciklama: String)

    private lateinit var dizin: File
    private lateinit var tercih: android.content.SharedPreferences
    @Volatile private var indirilen: Map<String, Pair<Int, OyunProfili>> = emptyMap()
    @Volatile var uzakListe: List<Bilgi> = emptyList()
        private set
    @Volatile private var hazir = false

    fun baslat(context: Context) {
        if (hazir) return
        dizin = File(context.filesDir, "paketler").apply { mkdirs() }
        tercih = context.getSharedPreferences("paketler", Context.MODE_PRIVATE)
        val m = HashMap<String, Pair<Int, OyunProfili>>()
        dizin.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            runCatching { val (s, p) = coz(JSONObject(f.readText())); m[p.id] = s to p }
        }
        indirilen = m
        tercih.getString("liste", null)?.let { runCatching { uzakListe = listeCoz(JSONArray(it)) } }
        hazir = true
    }

    /** Kullanıcının eklediği oyunlar (ilk açılışta öncelikli üç oyun). */
    fun oyunlarim(): List<String> {
        if (!hazir) return listOf("gta5", "mw2", "sims4")
        return (tercih.getString("oyunlarim", null) ?: "gta5,mw2,sims4").split(',').filter { it.isNotBlank() }
    }

    private fun oyunlarimKaydet(l: List<String>) = tercih.edit().putString("oyunlarim", l.distinct().joinToString(",")).apply()

    fun ekliMi(id: String) = id in oyunlarim()

    /** Bir oyunun kullanılacak profili: indirilen (daha yeniyse) ya da yerleşik. */
    fun profil(id: String): OyunProfili? {
        val yerlesik = OyunProfili.YERLESIK.firstOrNull { it.id == id }
        val ind = if (hazir) indirilen[id] else null
        val yerlesikSurum = OyunProfili.YERLESIK_SURUM[id] ?: 0
        return when {
            ind != null && (yerlesik == null || ind.first > yerlesikSurum) -> ind.second
            else -> yerlesik
        }
    }

    /** Seçicilerde görünen liste: Genel + kullanıcının eklediği oyunlar. */
    fun secilebilir(): List<OyunProfili> = listOf(OyunProfili.GENEL) + oyunlarim().mapNotNull { profil(it) }

    /** "Oyunlarım" ekranı için tüm oyunlar: yerleşikler + depodakiler. */
    fun tumOyunlar(): List<Bilgi> {
        val l = LinkedHashMap<String, Bilgi>()
        OyunProfili.YERLESIK.forEach { l[it.id] = Bilgi(it.id, it.ad, OyunProfili.YERLESIK_SURUM[it.id] ?: 1, "Uygulamanın içinde") }
        uzakListe.forEach { l[it.id] = it }
        // Yapay zekâyla oluşturulan (yalnızca bu TV'de olan) paketler
        indirilen.values.forEach { (s, p) -> if (p.id !in l) l[p.id] = Bilgi(p.id, p.ad + "  ✨", s, "Yapay zekâ") }
        return l.values.toList()
    }

    /** Oyunu ekler; paketi yoksa ya da depoda yenisi varsa indirir. Sonuç ana iş parçacığında: null = başarılı, değilse hata mesajı. */
    fun ekle(id: String, sonuc: (String?) -> Unit) {
        val uzak = uzakListe.firstOrNull { it.id == id }
        val elde = indirilen[id]?.first ?: (OyunProfili.YERLESIK_SURUM[id] ?: -1)
        if (uzak == null || uzak.surum <= elde) {
            if (profil(id) == null) { sonuc("Paket bulunamadı. İnterneti kontrol edip tekrar deneyin."); return }
            oyunlarimKaydet(oyunlarim() + id); sonuc(null); return
        }
        havuz.execute {
            val hata = try {
                val metin = getir(ADRES + "$id.json")
                val (s, p) = coz(JSONObject(metin))
                require(p.id == id) { "paket kimliği uyuşmuyor" }
                File(dizin, "$id.json").writeText(metin)
                indirilen = indirilen + (id to (s to p))
                null
            } catch (e: Throwable) {
                if (profil(id) != null) null // indirilemedi ama yerleşik var: onunla devam
                else "Paket indirilemedi: internet bağlantısını kontrol edin."
            }
            ana.post {
                if (hata == null) oyunlarimKaydet(oyunlarim() + id)
                sonuc(hata)
            }
        }
    }

    /** Yapay zekânın oluşturduğu paketi kaydeder, Oyunlarım'a ekler; profili döner. */
    fun yerelKaydet(json: JSONObject): OyunProfili {
        val (s, p) = coz(json)
        File(dizin, "${p.id}.json").writeText(json.toString())
        indirilen = indirilen + (p.id to (s to p))
        oyunlarimKaydet(oyunlarim() + p.id)
        return p
    }

    fun cikar(id: String) {
        oyunlarimKaydet(oyunlarim() - id)
    }

    /** Depodaki oyun listesini yeniler; eklenmiş oyunların yeni sürümleri varsa sessizce indirir. */
    fun guncelle(bitti: () -> Unit = {}) {
        if (!hazir) return
        havuz.execute {
            try {
                val metin = getir(ADRES + "liste.json")
                uzakListe = listeCoz(JSONArray(metin))
                tercih.edit().putString("liste", metin).apply()
                for (b in uzakListe) {
                    if (b.id !in oyunlarim()) continue
                    val elde = indirilen[b.id]?.first ?: (OyunProfili.YERLESIK_SURUM[b.id] ?: -1)
                    if (b.surum <= elde) continue
                    runCatching {
                        val m = getir(ADRES + "${b.id}.json")
                        val (s, p) = coz(JSONObject(m))
                        if (p.id == b.id) { File(dizin, "${b.id}.json").writeText(m); indirilen = indirilen + (b.id to (s to p)) }
                    }
                }
            } catch (_: Throwable) { }
            ana.post(bitti)
        }
    }

    private fun getir(url: String): String {
        val b = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 10000
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            if (b.responseCode != 200) error("HTTP ${b.responseCode}")
            val metin = b.inputStream.use { it.readBytes() }
            require(metin.size < 2_000_000) { "paket çok büyük" }
            return String(metin, Charsets.UTF_8)
        } finally { b.disconnect() }
    }

    private fun listeCoz(a: JSONArray): List<Bilgi> = (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Bilgi(o.getString("id"), o.getString("ad"), o.optInt("surum", 1), o.optString("aciklama", ""))
    }

    private fun coz(o: JSONObject): Pair<Int, OyunProfili> {
        val isim = o.optJSONArray("isimler") ?: JSONArray()
        val soz = o.optJSONObject("sozluk") ?: JSONObject()
        val sozluk = HashMap<String, String>()
        soz.keys().forEach { k -> sozluk[k.trim().lowercase()] = soz.getString(k) }
        val p = OyunProfili(
            id = o.getString("id"),
            ad = o.getString("ad"),
            isimler = (0 until isim.length()).map { isim.getString(it) },
            sozluk = sozluk,
            baglam = o.optString("baglam", "Bir video oyunu."),
            bolgeUst = o.optInt("bolgeUst", 74).coerceIn(0, 94),
            bolgeAlt = o.optInt("bolgeAlt", 96).coerceIn(6, 100),
            argo = HashMap<String, String>().apply {
                o.optJSONObject("argo")?.let { a -> a.keys().forEach { k -> a.optString(k).takeIf { it.isNotBlank() }?.let { put(k.trim(), it) } } }
            }
        )
        return o.optInt("surum", 1) to p
    }
}
