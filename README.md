# Deprem Öncesi Oda İçi Eşya Risk Analizi (yalnızca Android)

Oda fotoğrafında veya canlı kamera görüntüsünde deprem sırasında düşebilecek ya da devrilebilecek eşyaları bulur. Bu eşyaları önceliğine göre renkli çerçeveyle işaretler ve her biri için gerekçe, bilinmeyenler ve kontrol önerisi verir.

> Tespit güveni devrilme olasılığı değildir. İşaretlenmeyen bir eşya güvenli sayılmamalıdır.

## Yapı

| Klasör | İçerik |
|---|---|
| `services/ai` | FastAPI sunucusu: YOLO-World ile açık sözlük tespit (~70 ev eşyası), qwen3-vl-30b ile kutu doğrulaması, kural tabanlı risk değerlendirmesi, SQLite kayıt (`store.py`) |
| `services/ai/ops` | launchd betikleri: API ve Cloudflare tüneli sürekli çalışır, güncel tünel adresi gizli bir GitHub gist'ine yazılır |
| `apps/android` | Kotlin + Jetpack Compose istemcisi: fotoğraf analizi ve canlı tarama |
| `data/` | Etiketleme yönergesi (`ETIKETLEME.md`) ve test kümesi etiketleri (`testset/labels.json`) |
| `apps/mobile` | Eski React Native prototipi. Kullanılmıyor, silinecek |
| `todo.md` | Yol haritası ve geliştirme günlüğü |

Mimari: Uygulama ince istemcidir. Analizin tamamı bilgisayardaki sunucuda yapılır ve sunucu internete Cloudflare tüneliyle açılır. Uygulama sunucunun güncel adresini gist'ten okur. Bilgisayar kapalıyken veya uykudayken hizmet çalışmaz.

## Gereksinimler

- macOS (launchd betikleri için; sunucu Linux'ta da elle çalışır). Apple Silicon varsa çıkarım GPU'da (MPS) çalışır.
- [Homebrew](https://brew.sh) ile: `brew install uv cloudflared gh`
- `gh auth login` (gist yayını için)
- Android Studio (JDK olarak gömülü JBR kullanılır) ve Android SDK
- Görsel model doğrulaması için Evren LLM erişimi (isteğe bağlı; anahtar yoksa doğrulama atlanır)

## Kurulum

### 1. Sunucu

```bash
git clone <depo-adresi> object-vision
cd object-vision/services/ai
uv sync
```

`services/ai/.env` dosyasını oluşturun. Bu dosya depoya girmez.

```bash
APP_TOKEN=<uzun rastgele değer>        # uygulamanın cihaz kaydı için kullandığı anahtar; örn. openssl rand -hex 32
EVREN_BASE_URL=<https://...>           # görsel model (OpenAI uyumlu /chat/completions)
EVREN_API_KEY=<anahtar>
KAGGLE_API_TOKEN=<anahtar>             # yalnız eval_kaggle.py için
# İsteğe bağlı
ALLOW_SHARED_TOKEN=1                   # eski APK'lar için geçiş; tüm cihazlar güncellenince 0
RETENTION_DAYS=30                      # analiz kayıtlarının saklama süresi
TUNNEL_HOSTNAME= TUNNEL_TOKEN=         # alan adı varsa adlandırılmış tünel; yoksa Quick Tunnel
# GIST_ID ve DISCOVERY_URL ilk publish_url.sh çalıştırmasında eklenir
```

Elle çalıştırıp deneyin. İlk açılışta model ağırlıkları (~375 MB) indirilir.

```bash
set -a && . ./.env && set +a
uv run uvicorn main:app --host 127.0.0.1 --port 8000
curl localhost:8000/health
```

### 2. Sürekli çalışma (launchd + tünel)

```bash
cd services/ai/ops
./publish_url.sh https://example.trycloudflare.com   # yalnız ilk kez: gist'i oluşturur, GIST_ID'yi .env'e yazar
./install.sh                                          # API ve tüneli kurar, hemen başlatır
```

- Servisler oturum açılınca başlar ve çökerse yeniden başlar. `caffeinate` bilgisayarın kendiliğinden uykuya geçmesini engeller.
- Quick Tunnel adresi her başlatmada değişir. `run_tunnel.sh` yeni adresi `current_url.txt` dosyasına ve gist'e yazar.
- Uygulamanın okuyacağı adres: `https://gist.githubusercontent.com/<kullanıcı>/<GIST_ID>/raw/tunnel.json`. Bunu `.env` içine `DISCOVERY_URL` olarak yazın.
- Durum: `launchctl print gui/$(id -u)/org.depremrisk.api | grep state`
- Loglar: `services/ai/ops/logs/`
- Kaldırma: `./uninstall.sh`

> Proje klasörünü taşırsanız önce `./uninstall.sh` çalıştırın. Taşıdıktan sonra `rm -rf services/ai/.venv && uv sync` ve `./install.sh` çalıştırın. `.venv` eski yolu gösterdiği için taşındıktan sonra çalışmaz.

### 3. Android uygulaması

```bash
cd apps/android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest

# Emülatör (sunucu: 10.0.2.2:8000)
./gradlew installDebug -PappToken=<APP_TOKEN>

# Gerçek telefon (tünel üzerinden)
./gradlew assembleDebug -PappToken=<APP_TOKEN> -PdiscoveryUrl=<DISCOVERY_URL>
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Derleme parametreleri:

| Parametre | Anlamı |
|---|---|
| `-PappToken` | Sunucudaki `APP_TOKEN` ile aynı olmalı. Uygulama bununla `/devices` üzerinden kayıt olur ve kendine özgü, iptal edilebilir bir anahtar alır |
| `-PdiscoveryUrl` | Gist adresi. Uygulama açılışta ve bağlantı koptuğunda güncel sunucu adresini buradan okur |
| `-PapiUrl` | Başlangıç sunucu adresi (varsayılan `http://10.0.2.2:8000`). Uygulama ayarından da değiştirilebilir |

Düz HTTP yalnız debug derlemesinde izinlidir (`src/debug/res/xml/network_security.xml`). Release derlemesi yalnız HTTPS kabul eder.

## Testler

```bash
cd services/ai
uv run python test_rules.py && uv run python test_api.py   # kurallar ve API

cd apps/android && ./gradlew testDebugUnitTest        # parser ve kutu takibi
```

## Test kümesi ve ölçüm

Test görselleri (Kaggle Houzz, CC BY-NC, yalnız dahili kullanım) depoya girmez. Görselleri `data/testset/images/` altına koyun. Etiketler `data/testset/labels.json` dosyasındadır.

```bash
cd services/ai
uv run uvicorn label_app:app --port 8001     # etiket kontrol aracı: http://localhost:8001
uv run python eval_testset.py                # onaylı görsellerde sınıf bazında P/R
```

## Yönetim

```bash
cd services/ai
uv run python ops/admin.py stats             # yanlış tespit bildirimleri
uv run python ops/admin.py revoke <deviceId> # cihaz anahtarını iptal et
uv run python ops/admin.py purge             # süresi dolan analizleri sil
```

## API

Tüm uçlar cihaz anahtarı ister (`POST /devices` hariç; o uç `X-App-Token` ister).

| Uç | Açıklama |
|---|---|
| `GET /health` | Sunucu durumu |
| `POST /devices` | Cihaz kaydı; `deviceId` ve `token` döner |
| `DELETE /devices/me` | Cihazın tüm verisini siler |
| `POST /analyses` | multipart `file`. Döner: `status` (`completed` \| `not_assessable`), `detections` (EXIF düzeltilmiş görüntüye göre normalize `x,y,w,h`), `findings` (`reasons`, `unknowns`, `recommendation`, `question`, öncelik), `verifier` |
| `PUT /analyses/{id}/findings/{fid}/answer` | "Sabit mi?" cevabı |
| `POST /analyses/{id}/findings/{fid}/report` | Yanlış tespit bildirimi |
