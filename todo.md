# Deprem Öncesi Oda İçi Eşya Risk Analizi — TODO

Tarih: 7 Aralık 2026  
Durum: Geliştirme — fotoğraf MVP ve canlı tarama ilk sürümü telefonda test ediliyor  
Geliştirme sırası: Fotoğraf MVP → Video → Canlı kamera

## Amaç ve kapsam

Android uygulaması; yüklenen oda fotoğrafı, video veya canlı kamera görüntüsünde düşme/devrilme açısından kontrol edilmesi gereken eşyaları bulur, kırmızı çerçeveyle işaretler ve gerekçeli kontrol önerileri sunar.

- [ ] Ürünün kapsamını deprem öncesi hazırlık ve yapısal olmayan eşya tehlikeleri olarak tanımla.
- [ ] Bina dayanıklılığı ve kesin devrilme olasılığı hesaplamasını kapsam dışında tut.
- [ ] Görüntüden görülemeyen sabitleme, ağırlık ve bağlantı bilgilerini bilinmiyor olarak sakla.
- [ ] Nesne tespit güvenini risk değerlendirmesinden ayrı göster; tespit skoru devrilme yüzdesi değildir.
- [ ] İşaretlenmeyen bir nesnenin güvenli kabul edilmemesini ürün metinlerinde açıkla.

## Geliştirme günlüğü

Aşama 1 — Fotoğraf MVP prototipi (7 Aralık 2026)
- Python AI servisi (`services/ai/main.py`, FastAPI): YOLO-World açık sözlük tespit, görüntü kalite kontrolü, kural tabanlı risk değerlendirmesi; bulgu başına gerekçe, bilinmeyenler, öneri ve kullanıcı sorusu.
- İlk istemci React Native/Expo (`apps/mobile`); emülatörde fotoğraf → çerçeve → detay akışı doğrulandı.

Aşama 2 — Görsel dil modeli doğrulaması ve ilk ölçüm
- qwen3-vl-30b (Evren LLM) entegrasyonu. Tüm görüntüyle sorma denendi: her kutuyu onayladı, ilişki uydurdu; terk edildi.
- Yöntem: her kutu kırpılıp "bu gerçekten X mi? evet/hayır" diye soruluyor, "hayır" kutular eleniyor (8 paralel çağrı, ~0.6–0.8 sn).
- Kaggle `thepbordin/indoor-object-detection` (107 test görseli, yalnız dolap sınıfı ölçülebildi): P 0.20 → 0.23, yanlış tespit 128 → 88, R 0.62 → 0.52.

Aşama 3 — Test kümesi ve etiketleme altyapısı
- Kaggle Houzz setinden 200 oda fotoğrafı (`data/testset`, CC BY-NC: yalnız dahili test); model ön etiketleri üretildi (1.217 taslak kutu).
- Etiket kontrol aracı (`label_app.py`, http://localhost:8001), yönerge (`data/ETIKETLEME.md`), ölçüm betiği (`eval_testset.py`). İnsan kontrolü bekliyor.

Aşama 4 — Yerel Android (Kotlin + Jetpack Compose)
- Karar: yalnızca Android. İstemci Kotlin/Compose'a taşındı (`apps/android`); Android Studio JBR ile derleniyor, compileSdk 37.1, minSdk 28.
- Galeri (izinsiz Photo Picker), kamera, EXIF uyumlu kutu çizimi, alt panel, "sabit mi?" cevabı, yanlış tespit bildirimi (yalnız ekranda). Parser unit testi.

Aşama 5 — Telefonda test (Cloudflare Quick Tunnel)
- Adlandırılmış tünel kart bilgisi istediği için kullanılmadı; `cloudflared tunnel --url` (Quick Tunnel) ile https erişim.
- API `X-App-Token` paylaşılan anahtarla korunuyor, yalnız 127.0.0.1'i dinliyor. Uygulamada sunucu adresi ayardan değiştirilebiliyor.
- APK: `~/Desktop/DepremRisk.apk` (debug imzalı).

Aşama 6 — Canlı kamera ilk sürümü
- CameraX önizleme + analiz; kareler 640 px JPEG olarak sunucuya, son kare stratejisiyle (kuyruk birikmez), VLM kapalı.
- Emülatörde ~3.7 analiz/sn, ~280 ms. Kutuya dokununca analiz duruyor; 1.5 sn'den eski sonuçlar siliniyor. Yalnız dikey ekran.

Aşama 8 — Yayın mimarisi (aynı gün)
- İnce istemci kararı; cihaz içi LiteRT denemesi kaldırıldı. MPS ile GPU çıkarımı, threadpool, hız sınırı, istek kaydı, canlı kutu takibi ve animasyon, launchd betikleri.

Aşama 7 — Geniş eşya listesi ve öncelik
- 12 sınıf yerine ~70 ev eşyası; kategori (devrilebilir/asılı/cihaz/kırılabilir/ağır/bağlam) ve konuma göre öncelik (yüksek/orta/düşük). rules-0.2.
- Sınıflar arası NMS ile çift sayım giderildi; karışan "wall shelf" çıkarıldı; VLM sorusuna belirsiz sınıflar için açıklama eklendi.
- Uygulamada öncelik rengi (kırmızı/turuncu/sarı) ve sıralama. Kural testleri: `services/ai/test_rules.py`.

## 0. Yayın mimarisi: ince istemci + bilgisayarda backend (tünel) — P0 (sıradaki iş)

Karar (7 Aralık 2026): Uygulama ince istemci; fotoğraf ve canlı analizin tamamı kullanıcının bilgisayarındaki backend'de çalışır ve Cloudflare tüneliyle yayınlanır. Cihaz içi model denendi (LiteRT FP32 50 MB, PyTorch ile eşdeğer sonuç) ve APK'yı şişirdiği için kaldırıldı.

Performans
- [x] Çıkarım Apple GPU'da (MPS): 640 px kare 91 ms → 23 ms; uçtan uca sunucu süresi ~40 ms.
- [x] Çıkarım olay döngüsü dışında (threadpool + model kilidi); yük altında /health 6 ms.
- [x] Canlı kutular kareler arası eşleşip yumuşak kayıyor; kısa kaybolmada titremiyor (`Tracker.kt`, testli).
- [ ] Gerçek telefonda mobil veri ve Wi-Fi üzerinden canlı mod gecikmesini ölç (tünelde şu an ~350–450 ms, ağırlığı ağda).
- [ ] Gecikme yüksekse: kare boyutunu 480 px'e indir veya HTTP yerine WebSocket akışı dene.

Güvenilirlik ve işletim
- [x] İstemci başına hız sınırı (canlı 8 istek/sn; görsel model 12/dk, aşılınca doğrulamasız devam).
- [x] Görüntü içermeyen istek kaydı (durum, kutu sayısı, süre).
- [x] launchd betikleri (`services/ai/ops`): çökünce yeniden başlatma, oturum açılınca başlama, uykuyu engelleme. Kuruldu (7 Aralık 2026, `services/ai/ops/install.sh`); proje `~/Projects/object-vision`'a taşındı.
- [x] Adres keşfi (alan adı olmadan): tünel güncel adresi gizli GitHub gist'ine yazar (`ops/publish_url.sh`, `run_tunnel.sh` otomatik çağırır); uygulama açılışta ve bağlantı koptuğunda adresi gist'ten okur.
- [x] Gist oluşturuldu; APK `-PdiscoveryUrl` ile derlendi (adres `.env` içinde DISCOVERY_URL). Eski adresle başlatılan uygulama güncel adresi buldu.
- [ ] Alan adı alınırsa adlandırılmış tünele geç (`TUNNEL_HOSTNAME`, `TUNNEL_TOKEN`; `run_tunnel.sh` otomatik seçer).
- [x] Açılışta /health kontrolü; ana ekranda hizmet durumu (açık/kapalı/kontrol ediliyor). 502/503/530 ve bağlantı hatasında "hizmet kapalı" mesajı, adres yenileyip bir kez tekrar deneme.

Güvenlik
- [x] Cihaz başına anahtar: ilk açılışta `POST /devices`, SHA-256 özetiyle saklanıyor, `ops/admin.py revoke` ile iptal. Paylaşılan anahtar geçiş için açık (`ALLOW_SHARED_TOKEN`; tüm cihazlar güncellenince 0 yap). Play Integrity şimdilik gerekmiyor.
- [x] Düz HTTP yalnız debug'da (`src/debug/res/xml`); release yalnız HTTPS (`src/release/res/xml`).
- [ ] Sohbette paylaşılan Kaggle, Evren ve Cloudflare tünel anahtarlarını yenile.

Release APK
- [x] Release imzalama anahtarı oluşturuldu: `~/DepremRisk-keys/` (depo dışında).
- [ ] Keystore'u bu bilgisayar dışında da yedekle (şifre yöneticisi/harici disk). Kaybolursa güncelleme yayınlanamaz.
- [x] R8 küçültmeli release derlemesi (44 MB → 3.8 MB), sürüm 0.1.0 (versionCode 1), ikon.
- [ ] Gizlilik metni: fotoğrafın ve canlı karelerin bilgisayardaki sunucuya, kırpıntıların görsel model sağlayıcısına gittiği açıkça yazılsın.

## Bilinen eksikler (7 Aralık 2026)

- [ ] Bilgisayar kapanınca hizmet durur; Quick Tunnel adresi yeniden başlatmada değişir (bölüm 0: sabit adres).
- [ ] Test kümesindeki 200 görselin etiketleri henüz insan kontrolünden geçmedi; doğruluk ölçümü yok.
- [ ] Kaggle ölçümü (indoor-object-detection) yalnızca dolap sınıfını kapsıyor; diğer sınıflar ölçülmedi.
- [ ] Görsel model (qwen3-vl-30b) doğrudan analiz yöntemi ve gemma-4-31b henüz karşılaştırılmadı.
- [x] "Yanlış tespit" bildirimi ve sabitleme cevapları sunucuda kaydediliyor (`answers`, `reports` tabloları).
- [x] Analiz iptali (geri/yeni analizde süren istek iptal ediliyor).
- [ ] Üst üste gelen küçük kutular için yakınlaştırma yok (liste var).
- [ ] Canlı tarama yalnız dikey ekranda çalışıyor; gerçek telefonda gecikme ve pil ölçülmedi.
- [ ] Etiketleme aracı ve test kümesi hâlâ eski 12 sınıfı kullanıyor.
- [ ] Evren LLM'in gönderilen görüntüleri saklayıp saklamadığı bilinmiyor.
- [ ] Eski React Native prototipi (`apps/mobile`) silinmeyi bekliyor.

## Geniş eşya listesi (7 Aralık 2026)

Karar: Sabit 12 sınıf yerine ~70 ev eşyası aranır; her eşya bir risk kategorisine bağlanır (devrilebilir mobilya, asılı, cihaz, kırılabilir, ağır küçük eşya, işaretlenmeyen bağlam eşyası) ve öncelik (yüksek/orta/düşük) konum kurallarıyla belirlenir.

- [x] Kelime listesi ve kategori kuralları (`services/ai/main.py`: VOCAB, CATEGORIES; rules-0.2) ve kural testleri (`test_rules.py`).
- [x] Sınıflar arası çift sayımı engelle (agnostic NMS); karışan "wall shelf" sınıfını çıkar.
- [x] Uygulamada öncelik rengi ve etiketi (kırmızı/turuncu/sarı).
- [ ] Geniş listeyi SUN-RGBD 2D (Kaggle) üzerinde sınıf bazında ölç; sık karışan sınıfları birleştir veya çıkar.
- [ ] Test kümesi etiket aracını (`label_app.py` CLASSES) ve `data/ETIKETLEME.md` yönergesini geniş listeye göre güncelle.
- [ ] Öncelik kurallarını (yüzey üstü, yatak/koltuk üstü) bir uzmanla gözden geçir; düşük öncelikli eşyaların kalabalık yaratıp yaratmadığını kullanıcıyla test et.

## 1. Teknik keşif ve kararlar — P0

Platform kararı (7 Aralık 2026): yalnızca Android; iOS hedeflenmiyor. Mobil: Kotlin + Jetpack Compose (`apps/android`). AI ve API: Python FastAPI (`services/ai`). Kalıcı veri için PostgreSQL ve S3 uyumlu depolama, video aşamasında iş kuyruğu eklenecek; ayrı bir API katmanı ancak ihtiyaç olursa eklenir. React Native/Expo prototipi (`apps/mobile`) Kotlin'e taşındı.

- [ ] Hedef Android sürümlerini (şu an minSdk 28, targetSdk 36) ve düşük/orta/üst seviye test cihazlarını belirle.
- [x] Proje yapısını oluştur: apps/android (Kotlin/Compose), services/ai (FastAPI), data/ (test kümesi ve etiketleme).
- [x] Kamera karelerine erişim (CameraX ImageAnalysis) doğrulandı.
- ~~Cihazda model çalıştırma (MediaPipe/LiteRT)~~ — gerek yok: ince istemci kararı; LiteRT denendi, APK'yı şişirdiği için kaldırıldı.
- ~~MediaPipe uyumlu hafif model adaylarını karşılaştır~~ — gerek yok: cihazda model çalıştırılmıyor.
- [x] Görsel dil modeli gereksinimini örnek oda görüntüleriyle dene; nesne koordinatlarının doğruluğunu ayrıca ölç.
- [x] Cihaz/sunucu sınırı: analizin tamamı sunucuda (bölüm 0).
- [x] Sunucu gecikmesi ölçüldü (~40 ms uçtan uca, MPS). Görüntü saklanmadığı için depolama maliyeti yok.
- [ ] Görsel model (Evren) çağrı maliyetini ölç.

Kabul: En az bir gerçek telefonda fotoğraf → tespit → doğru konumda çerçeve akışı çalışıyor; model/entegrasyon kararı ölçümle kayıt altına alınmış.

## 2. Eşya sınıfları ve veri — P0

- [x] İlk sürüm sınıflarını belirle: dolap, kitaplık/raf ünitesi, televizyon, ayna, tablo, vazo, saksı ve avize adaylarını değerlendir.
- [ ] Hazır modelin kapsamadığı sınıfları ve karıştırdığı nesneleri listele.
- [ ] Gerçek odalardan izinli ve kullanım hakkı belli görüntüler topla.
- [ ] Farklı ışık, açı, mesafe, eşya yoğunluğu ve kısmi görünürlük örnekleri ekle.
- [x] Nesne kutuları, sınıflar ve görünür sahne ilişkileri için etiketleme yönergesi hazırla.
- [ ] Sabitleme durumunu yalnızca doğrulanmış bilgi varsa etiketle; görünmeyen bağlantıları tahminle etiketleme.
- [ ] Eğitim/doğrulama/test verilerini oda veya ev bazında ayır; aynı videonun benzer karelerini farklı kümelere dağıtma.
- [ ] Gerekirse hazır modeli hedef sınıflar için ek eğit (mobil dışa aktarma gerekmiyor: model sunucuda).
- [ ] Veri seti, model ve etiketleme sürümlerini kaydet.

Kabul: Bağımsız test kümesi ve sınıf bazında kaçırma/yanlış tespit raporu hazır.

## 3. Risk kuralları ve belirsizlik — P0

- [ ] AFAD rehberlerini temel alan kontrol maddelerini bir afet hazırlığı/yapısal olmayan risk uzmanıyla incele.
- [x] Nesne tespiti, sahne ilişkisi ve risk değerlendirmesini ayrı bileşenler olarak tasarla.
- [x] Dolap üzerindeki eşya, destek yüzeyi üzerindeki TV ve yatak yakınındaki asılı eşya gibi ilişkileri tanımla.
- [ ] Tek görüntüde ölçek ve perspektif belirsizliğini hesaba kat; piksel yüksekliğini gerçek yükseklik sayma.
- [x] Sonuç durumları: analiz `completed` / `not_assessable`; bulgu `needs_info` / `not_assessable`.
- [x] Her bulguya görünür kanıt, gerekçe, eksik bilgi ve önerilen kontrol alanları ekle.
- [x] Kullanıcıya eşya bazında “Duvara sabit mi?” gibi kısa doğrulama soruları hazırla.
- [x] Kullanıcının “sabit” cevabı kaydediliyor ve "Sabit (beyan)" olarak gösteriliyor; bağlantı yeterliliği doğrulanmış sayılmıyor.
- [x] Yetersiz görüntüde yeniden çekim iste; düşük güvende kesin hüküm üretme.
- [x] Görsel dil modeli kullanılıyorsa çıktısını şemayla doğrula ve çelişkili/uydurulmuş bulguları ele al.

Kabul: Her uyarı açıklanabilir; görünmeyen bilgi bilinmiyor olarak kalır; devrilme yüzdesi üretilmez.

## 4. API, veri modeli ve dosya işlemleri — P0

- [x] Ortak veri sözleşmesi: analysisId, mediaType, status, modelVersion, ruleVersion, detections, findings.
- [x] Tespit alanlarını tanımla: objectId, className, detectionConfidence, bbox ve görüntü boyutları.
- [x] Bbox koordinat uzayını standartlaştır; normalize x/y/width/height için görüntü döndürme ve kırpma kurallarını belirt.
- [x] Bulgu alanları: objectIds, assessmentStatus, reasons, unknowns, recommendation, question; cevaplar ayrı uçla.
- [x] Kalıcı kayıt SQLite ile (`store.py`): devices, analyses, answers, reports. Görüntü saklanmadığı için media_assets yok; PostgreSQL çok kullanıcılı sunucuya geçilirse gerekir.
- [x] Analiz oluşturma, cevap kaydetme, bildirim ve silme uçları. Fotoğraf analizi eşzamanlı olduğu için durum sorgulama ucu gerekmiyor (video aşamasında eklenecek).
- [ ] İş durumları (queued, processing, completed, failed, cancelled): yalnız video aşamasında (bölüm 8) gerekli.
- [x] İçerik doğrulama (geçersiz görüntü 415), 15 MB sınırı (413), düşük çözünürlük reddi, cihaz anahtarıyla erişim. Süre limiti video aşamasında.
- [ ] Zaman aşımı, tekrar deneme ve aynı isteğin tekrar gönderilmesi için tutarlı davranış tasarla.
- [x] Cihaz bazlı yetkilendirme.
- ~~Dosyalara kısa süreli erişim bağlantıları~~ — gerek yok: dosya saklanmıyor.
- [x] Görüntüsüz istek kaydı (durum, kutu sayısı, boyut, süre).

Kabul: Analiz durumu izlenebilir, hatalar anlaşılır, başka oturumun verisine erişilemez.

## 5. Fotoğraf MVP — P0

- [x] Galeriden fotoğraf seçme ve kamerayla fotoğraf çekme ekranlarını oluştur.
- [x] Çekim yönlendirmesi ekle: iyi aydınlatma, net görüntü, eşyaların tamamını kapsayan açı.
- [x] EXIF yönü, görüntü ölçekleme ve önizleme koordinatlarını doğru işle.
- [x] Analiz süreci, hata, iptal ve yeniden deneme ("Tekrar dene").
- [x] Kontrol gerektiren nesnelere kırmızı çerçeve çiz; renk yanında metin/ikon kullan.
- [x] Çerçeveye dokununca gerekçe, bilinmeyenler ve kontrol önerisini aç.
- [x] Bulgu listesi (öncelik sırasıyla).
- [ ] Üst üste gelen küçük kutular için yakınlaştırma.
- [x] Sabitleme sorularına verilen cevaplarla değerlendirmeyi güncelle.
- [x] Yanlış tespit bildirimi (sunucuda kaydediliyor; `ops/admin.py stats`).
- [x] Bulgu yok, nesne tespit edilemedi ve görüntü değerlendirilemedi durumlarını ayır.

Kabul: Kullanıcı fotoğraf yükleyebilir, nesneye hizalı çerçeveleri görebilir ve her bulgunun nedenini anlayabilir.

## 6. Gizlilik ve veri yaşam döngüsü — P0

- [x] Kamera izni ihtiyaç anında isteniyor; galeri izinsiz Photo Picker ile.
- [ ] Sunucuya hangi görüntünün neden gönderileceğini açıkla.
- [x] Görüntüler saklanmıyor; analiz kayıtları 30 gün (`RETENTION_DAYS`), saatlik temizlik.
- [x] "Verilerimi sil" akışı (`DELETE /devices/me`).
- [ ] Yüzler, adresler ve kişisel belgeler için maskeleme ihtiyacını değerlendir.
- ~~Kullanıcı görüntülerini model eğitiminde kullanma izni~~ — gerek yok: görüntü saklanmıyor; ileride toplanırsa geri gelir.
- [ ] Harici AI sağlayıcısı kullanılacaksa saklama ve veri kullanım koşullarını incele.

Kabul: Kullanıcı yükleme ve saklama davranışını bilir; silme işlemi ilgili dosyaları da kapsar.

## 7. Fotoğraf MVP doğrulaması — P0 / sürüm kapısı

- [ ] Sınıf bazında precision, recall ve kutu doğruluğunu ölç.
- [ ] Uzman etiketli örneklerde yanlış uyarı ve kaçırılan tehlikeleri ayrıca ölç.
- [ ] Değerlendirilemedi sonuçlarının oranını raporla.
- [ ] Gecikme, hata oranı ve analiz maliyetini ölç.
- [ ] Farklı cihaz, ekran oranı, fotoğraf yönü ve çözünürlükte kutu hizalamasını test et.
- [ ] Uzmanla birlikte sayısal yayın eşiklerini belirle; ölçüm öncesi doğruluk iddiasında bulunma.
- [ ] Gerçek kullanıcılarla çekim yönergelerini ve bulguların anlaşılmasını test et.

Kabul: Önceden belirlenen kalite eşikleri sağlanmış, kritik başarısızlıklar ve desteklenmeyen koşullar belgelenmiş.

## 8. Video analizi — P1

- [ ] Video seçme, süre/boyut sınırı ve iş ilerleme ekranını ekle.
- [ ] FFmpeg ile yön/çözünürlük/zaman bilgilerini koruyarak kare çıkar.
- [ ] Kare örnekleme sıklığını hız ve nesne kaçırma ölçümlerine göre belirle.
- [ ] BullMQ + Redis ile arka plan video işlerini çalıştır.
- [ ] Nesne takibi ekle; takip kimliklerini güvenilir aralıklarla sınırla ve tekrar sayımları azalt.
- [ ] Bulguları zaman damgası ve ilgili karelerle ilişkilendir.
- [ ] Analiz edilmeyen karelerde kutuları geçerli varsayma; takip/interpolasyon sınırlarını belirle.
- [ ] Oynatma sırasında kutuları zamanla senkronize et.
- [ ] Tekrarlanan sahnelerde bulgu birleştirme, iptal ve başarısız iş temizliğini uygula.

Kabul: Video bulguları doğru zamana bağlanır; kutular nesneleri takip eder; aynı eşya gereksiz biçimde tekrar raporlanmaz.

## 9. Canlı kamera — P2

- [x] İlk sürüm: CameraX kareleri (640 px) sunucuya gidiyor, VLM kapalı; emülatörde ~3.7 analiz/sn, ~280 ms (Quick Tunnel üzerinden).
- ~~Hedef cihazlarda hafif model ve delegate ölçümü~~ — gerek yok: ince istemci; çıkarım sunucuda.
- [x] Kamera önizlemesini analiz döngüsünden ayır; kuyruk birikmesini ve eski kare işlemeyi engelle.
- [x] Nesne takibi ve koordinat yumuşatma (`Tracker.kt`, testli).
- [ ] Kamera döndürme, önizleme kırpma ve ekran boyutunda koordinat dönüşümlerini test et.
- [x] 1.5 sn'den eski kutular kaldırılıyor; her karede yeniden tespit.
- [ ] Ayrıntılı sahne analizini sabit aralıklarla veya “Analiz et” eylemiyle tetikle.
- [x] Nesne kadrajdan çıkınca eski uyarıyı temizle.
- ~~Çevrimdışı özellikleri ayrı belirt~~ — gerek yok: tüm analiz internet gerektiriyor; ana ekranda hizmet durumu gösteriliyor.
- [ ] Pil tüketimi, ısınma, gecikme ve uzun kullanım kararlılığını ölç.
- [ ] Başlangıç performans hedefini en az 5 analiz/sn ve 500 ms altında p95 çerçeve güncelleme gecikmesi olarak dene; cihaz ölçümlerine göre kesinleştir.

Kabul: Desteklenen cihazlarda çerçeveler doğru nesneye hizalanır, gecikme sınırları sağlanır ve eski analiz yeni sahneye taşınmaz.

## 10. Yayın ve bakım — P3

- [ ] Kapalı beta ile gerçek oda çeşitliliğini artır.
- [ ] Model/risk kuralı sürümlerini analiz kayıtlarıyla ilişkilendir.
- [ ] Yeni sürümlerde sabit test kümesiyle gerileme kontrolü yap.
- [ ] Hatalı model sürümünü geri alma ve özellik kapatma mekanizması kur.
- [ ] Google Play izin ve Veri Güvenliği (Data safety) açıklamalarını ve destek kanalını hazırla.
- [ ] İzleme panosuna gecikme, başarısız analiz, maliyet ve kullanıcı geri bildirimlerini ekle.

## MVP tamamlanma kontrolü

- [x] Fotoğraf yükleme ve çekme çalışıyor.
- [ ] Seçilen eşya sınıfları için bağımsız test sonuçları mevcut.
- [ ] Kırmızı çerçeveler doğru koordinatlarda çiziliyor.
- [x] Her uyarıda gerekçe, eksik bilgi ve kontrol önerisi bulunuyor.
- [x] Görüntüden anlaşılamayan sabitleme durumu kullanıcıya soruluyor.
- [x] Hata, belirsizlik ve bulgu bulunamaması ayrı işleniyor.
- [ ] Veri silme ve erişim kontrolleri doğrulanmış.
- [ ] Uzman incelemesi ve önceden belirlenen yayın kriterleri tamamlanmış.

## Başlangıç referansları

- AFAD eşya sabitleme ve deprem öncesi önlemler: https://www.afad.gov.tr/deprem-oncesi-ani-ve-sonrasi-alabileceginiz-onlemleri-biliyor-musunuz
- MediaPipe Object Detector: https://developers.google.com/edge/mediapipe/solutions/vision/object_detector

Not: Referanslar kontrol kurallarının ve teknik keşfin başlangıcıdır. Model/SDK uyumluluğu ve risk önerileri uygulama aşamasında güncel belgeler ve uzman değerlendirmesiyle doğrulanmalıdır.
