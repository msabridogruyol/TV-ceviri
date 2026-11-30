package com.msabri.tvceviri

/**
 * Altyazının ekrandaki yerini öğrenir: birkaç saniyede bir tam ekran okunur, altyazıya benzeyen satırların
 * (cümle gibi, ekranın alt kısmında, ortada ya da bir yarının ortasında) yükseklikleri toplanır.
 * Yeterli örnek birikince üst/alt sınır yüzde olarak hesaplanır. Menü yazıları ve HUD büyük ölçüde elenir.
 */
class BolgeOgrenme(private val genislik: Int, private val yukseklik: Int) {
    data class Kutu(val sol: Int, val ust: Int, val sag: Int, val alt: Int)

    private val ustler = ArrayList<Int>()
    private val altlar = ArrayList<Int>()
    var ornekSayisi = 0
        private set

    /** Bir tam ekran okumasının satırlarını ekler. */
    fun ekle(satirlar: List<Pair<String, Kutu>>) {
        var eklendi = false
        for ((metin, k) in satirlar) {
            if (!altyaziGibi(metin, k)) continue
            ustler.add(k.ust * 100 / yukseklik); altlar.add(k.alt * 100 / yukseklik); eklendi = true
        }
        if (eklendi) ornekSayisi++
    }

    private fun altyaziGibi(metin: String, k: Kutu): Boolean {
        val kelime = metin.trim().split(Regex("\\s+")).count { w -> w.count { it.isLetter() } >= 2 }
        if (kelime < 3 || metin.length < 12) return false
        if (metin.count { it.isLowerCase() } < metin.count { it.isLetter() } / 2) return false // BÜYÜK HARF başlık/menü
        val merkezY = (k.ust + k.alt) / 2
        if (merkezY < yukseklik * 45 / 100) return false                                     // altyazılar alt yarıda
        val cx = (k.sol + k.sag) / 2
        val ortada = kotlin.math.abs(cx - genislik / 2) < genislik * 18 / 100
        val solYari = kotlin.math.abs(cx - genislik / 4) < genislik * 12 / 100
        val sagYari = kotlin.math.abs(cx - genislik * 3 / 4) < genislik * 12 / 100
        return ortada || solYari || sagYari
    }

    /** Yeterli örnek varsa (üst%, alt%) döner. */
    fun sonuc(): Pair<Int, Int>? {
        if (ornekSayisi < 4 || ustler.size < 8) return null
        val u = ustler.sorted(); val a = altlar.sorted()
        val ust = (u[u.size / 10] - 3).coerceIn(30, 92)
        val alt = (a[a.size - 1 - a.size / 10] + 3).coerceIn(ust + 10, 100)
        return ust to alt
    }
}
