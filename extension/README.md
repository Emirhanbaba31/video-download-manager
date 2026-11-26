# VDM Video Download Manager — Chrome Eklentisi

Bu eklenti, Google Chrome (ve Chromium tabanlı tarayıcılar) ile VDM masaüstü uygulamasını entegre eder.

## Özellikler

- **Otomatik medya yakalama:** Sekmede oynatılan video, ses, HLS (`.m3u8`) ve DASH (`.mpd`) akışlarını arka planda algılar ve eklenti simgesinde sayısını gösterir.
- **Video üzerinde indir butonu:** Sayfadaki videoların üzerine fareyle geldiğinizde sağ üst köşede **VDM ile indir** butonu görünür.
- **Sağ tık menüsü:** Bağlantı, video, ses, sayfa veya seçili URL üzerine sağ tıklayıp **VDM ile indir** seçeneğini kullanabilirsiniz.
- **Eklenti penceresi (Popup):** VDM bağlantı durumunu gösterir, tek tıkla mevcut sayfayı veya yakalanan medyaları VDM'ye gönderir.

## Kurulum

1. Chrome adres çubuğuna `chrome://extensions` yazıp Enter'a basın.
2. Sağ üstten **Geliştirici modu** (Developer mode) seçeneğini açın.
3. **Paketlenmemiş öğe yükle** (Load unpacked) butonuna tıklayın.
4. Bu `extension` klasörünü seçin (VDM içinde **Ayarlar → Chrome eklentisi → Eklenti klasörünü aç** ile yolu görebilirsiniz).

## Kullanım

- Eklentinin çalışması için **VDM** masaüstü uygulamasının açık olması gerekir (`http://127.0.0.1:8765`).
- VDM kapalıysa eklenti simgesinde kırmızı `!` işareti görünür ve eklenti penceresi uygulamayı açmanızı bildirir.
