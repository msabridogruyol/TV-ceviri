# TV Çeviri

*Mustafa Sabri Doğruyol tarafından yapılmıştır — İyi Oyunlar!*

Google TV / Android TV için ücretsiz, anlık altyazı çevirmeni. Ekrandaki İngilizce altyazıyı okur (OCR),
cihaz üzerinde Türkçeye çevirir ve ekranın üstünde altyazı şeridi olarak gösterir. İnternet yalnızca
ilk açılışta Türkçe dil paketini (~30 MB) indirmek için gerekir.

## Sürümler
- **Sürüm 1 (bu):** TV'nin kendi uygulamaları (YouTube, Android oyunlar, tarayıcı, IPTV…).
- **Sürüm 2 (planlı):** PS5 — HDMI'daki oyun için arka planda Remote Play ile görüntü alma.

## TV'ye kurulum (TCL Google TV)
1. **Geliştirici seçeneklerini açın:** Ayarlar → Sistem → Hakkında → *Android TV OS derlemesi* satırına 7 kez OK.
2. **Downloader** uygulamasını Play Store'dan kurun (AFTVnews).
3. Ayarlar → Uygulamalar → Güvenlik ve kısıtlamalar → **Bilinmeyen kaynaklar** → Downloader → Açık.
4. Downloader'a şu adresi yazın:
   `https://github.com/msabridogruyol/tv-ceviri/releases/download/son/tv-ceviri.apk`
5. Kurulum bitince **TV Çeviri**'yi açın → *Çeviriyi başlat* →
   - "Diğer uygulamaların üzerinde göster" iznini açın, geri dönüp tekrar *Başlat*'a basın.
   - Ekran kaydı izninde **Şimdi başlat / İzin ver** seçin.
6. YouTube'da İngilizce altyazılı bir video açıp deneyin.

Güncelleme: aynı adresi Downloader'da tekrar açıp kurun (ayarlar korunur).

## Bilinen sınırlar
- Netflix, Disney+, Prime gibi DRM'li içerik ekran kaydında siyah görünür → çevrilemez.
- HDMI girişi (PS5) ekran kaydına girmez → Sürüm 2 gerekir.
- Çeviri kalitesi Google ML Kit çevrimdışı modeline bağlıdır.

## PS5 desteği ve lisans
PS5 Remote Play bağlantısı için açık kaynak [chiaki-ng](https://github.com/streetpea/chiaki-ng) kütüphanesi
(AGPL-3.0) kullanılır; derleme sırasında sabit bir sürümü indirilir. Bu nedenle uygulamanın kaynak kodu da
herkese açıktır. Bu proje Sony Interactive Entertainment tarafından onaylanmamıştır.
