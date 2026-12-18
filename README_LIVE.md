# Lumina — Gemini Live

Yeni ana ekran tek Gemini Live WebSocket oturumu kullanır. Eski çoklu model sınıfları geriye uyum ve mevcut testler için kaynakta tutulur; yeni giriş ekranı bunları başlatmaz.

- Tek Gemini API anahtarı, Android Keystore AES-GCM ile saklanır. Mevcut Gemini anahtarı taşınır.
- 16 kHz PCM mikrofon, 24 kHz PCM sesli cevap, transkripsiyon, izinli MediaProjection kareleri (en fazla 1 FPS).
- Cihaz kontrolü ayrı izinle açılır; uygulama veya bildirim üzerinden durdurulur.
- Araçlar: read_screen, click_node, type_text, navigate, open_app. Ekran kimliği ve SafetyGuardian kontrolü vardır. Hassas veya etiketsiz işlemler manuel kalır.
- Ağ kesilmesi, API hatası, timeout ve GoAway oturumu kapatır. Kullanıcı yeniden başlatabilir.
- Tanılama: bağlantı ve araç süresi, başarı durumu, toplam kare ve araç sayısı. API anahtarı veya ekran içeriği bu loglara yazılmaz.
- Ekran ve ses Google'a iletilir. Hassas ekranları paylaşmayın. Kişisel API anahtarı cihazda kullanılır; dağıtılan üretim sürümünde sunucu tabanlı kısa ömürlü token önerilir.

## Cihaz testi
1. API anahtarını gir, Canlı konuş ile bağlantıyı dene.
2. Ekranımı paylaş ile ekran paylaşımını onayla.
3. Cihaz kontrolünü etkinleştir, erişilebilirlik izni ver ve örneğin Saat uygulamasını açmasını iste.
4. Durdur butonunu ve bildirimi dene. Ağ kesintisinde oturumun kapandığını doğrula.
5. Tanılama kayıtlarını kontrol et.

Model erişimi ve kota hesaba bağlıdır. Cihaz ve gerçek API testi gereklidir.
