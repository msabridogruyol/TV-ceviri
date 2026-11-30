# Oyun paketleri

TV Çeviri uygulaması bu klasördeki paketleri "Oyunlarım" ekranından indirir. Paketler yalnızca metindir (JSON).

- `liste.json`: uygulamada görünen oyunlar ve paket sürümleri
- `<id>.json`: oyunun adları (`isimler`, çevrilmez), hazır Türkçe karşılıklar (`sozluk`, küçük harfle), üslup bilgisi (`baglam`), altyazı bölgesi (`bolgeUst`/`bolgeAlt`, ekran yüzdesi)

Paketi güncellemek için dosyayı düzenleyip hem pakette hem `liste.json`'da `surum` değerini bir artırın; TV'ler bir sonraki açılışta yeni sürümü kendiliğinden indirir.
