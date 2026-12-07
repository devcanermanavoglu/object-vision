"""Deprem öncesi eşya risk analizi — AI servisi (fotoğraf MVP).

Tespit (YOLO-World, açık sözlük) + kural tabanlı risk değerlendirmesi ayrı katmanlardır.
Tespit güveni devrilme olasılığı değildir; görünmeyen sabitleme bilgisi "bilinmiyor" kalır.
"""
import base64
import io
import json
import logging
import os
import secrets
import threading
import time
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor

import torch
from fastapi import Body, Depends, FastAPI, File, Header, HTTPException, Request, UploadFile
from fastapi.concurrency import run_in_threadpool
from PIL import Image, ImageOps, ImageStat
from ultralytics import YOLOWorld

import store

MODEL_VERSION = "yolov8s-worldv2"
RULE_VERSION = "rules-0.2"
MAX_BYTES = 15 * 1024 * 1024
MIN_CONF = 0.15

# Risk kategorisi -> (gerekçe, kontrol önerisi, kullanıcı sorusu, temel öncelik)
CATEGORIES = {
    "tall": ("Uzun/ağır mobilya sarsıntıda devrilebilir, içindekiler düşebilir.",
             "L köşebent veya gergi kayışıyla duvara sabitleyin; ağır eşyaları alt bölmelere alın; kapaklara mandal takın.",
             "Duvara sabit mi?", "high"),
    "hanging": ("Asılı eşya sarsıntıda düşebilir veya sallanıp çarpabilir.",
                "Kapalı kanca veya vida-dübelle asın; yatak ve oturma yerlerinin üstünden kaldırın.",
                "Kapalı kanca veya vidayla mı asılı?", "medium"),
    "device": ("Cihaz bulunduğu yüzeyden kayıp düşebilir.",
               "Kayış, braket veya kaydırmaz pedle yüzeye ya da duvara sabitleyin.",
               "Yüzeye veya duvara bağlı mı?", "medium"),
    "breakable": ("Kırılabilir eşya düşüp kırılabilir; cam/seramik parçaları kesiğe yol açabilir.",
                  "Alçak ve kenardan uzak bir yere alın veya müze jeli/yapışkan pedle sabitleyin.",
                  "Sabitlenmiş mi?", "low"),
    "heavy": ("Ağır eşya düşerse yaralayabilir.",
              "Alt raflara veya yere alın; raf kenarına önleyici çıta ekleyin.",
              "Sabitlenmiş mi?", "low"),
}
# Sınıf -> (Türkçe ad, kategori). Kategori None: bulunur ama risk olarak işaretlenmez.
VOCAB = {
    # devrilebilir mobilya ve büyük cihazlar
    "wardrobe": ("Gardırop", "tall"), "cabinet": ("Dolap", "tall"), "bookshelf": ("Kitaplık", "tall"),
    "shelf": ("Raf", "tall"), "dresser": ("Şifonyer", "tall"), "display cabinet": ("Vitrin", "tall"),
    "filing cabinet": ("Dosya dolabı", "tall"), "refrigerator": ("Buzdolabı", "tall"), "floor lamp": ("Ayaklı lamba", "tall"),
    "coat rack": ("Portmanto", "tall"), "washing machine": ("Çamaşır makinesi", "tall"), "water dispenser": ("Su sebili", "tall"),
    "piano": ("Piyano", "tall"), "tall plant": ("Büyük saksı bitkisi", "tall"),
    # asılı eşyalar
    "mirror": ("Ayna", "hanging"), "picture frame": ("Tablo / çerçeve", "hanging"), "chandelier": ("Avize", "hanging"),
    "pendant lamp": ("Sarkıt lamba", "hanging"), "wall clock": ("Duvar saati", "hanging"),  # "wall shelf" dolap/kitaplıkla karıştı; "shelf" kapsıyor
    "air conditioner": ("Klima iç ünitesi", "hanging"), "ceiling fan": ("Tavan vantilatörü", "hanging"),
    "curtain rod": ("Korniş", "hanging"),
    # kayıp düşebilecek cihazlar
    "television": ("Televizyon", "device"), "computer monitor": ("Monitör", "device"), "laptop": ("Dizüstü bilgisayar", "device"),
    "speaker": ("Hoparlör", "device"), "microwave": ("Mikrodalga", "device"), "printer": ("Yazıcı", "device"),
    "desk lamp": ("Masa lambası", "device"), "table lamp": ("Abajur", "device"), "aquarium": ("Akvaryum", "device"),
    "kettle": ("Su ısıtıcı", "device"), "coffee machine": ("Kahve makinesi", "device"), "router": ("Modem", "device"),
    # kırılabilir eşyalar
    "vase": ("Vazo", "breakable"), "bottle": ("Şişe", "breakable"), "glass cup": ("Bardak", "breakable"),
    "wine glass": ("Kadeh", "breakable"), "mug": ("Kupa", "breakable"), "bowl": ("Kase", "breakable"),
    "plate": ("Tabak", "breakable"), "jar": ("Kavanoz", "breakable"), "candle": ("Mum", "breakable"),
    "potted plant": ("Saksı", "breakable"), "figurine": ("Biblo", "breakable"), "teapot": ("Çaydanlık", "breakable"),
    "decorative plate": ("Dekoratif tabak", "breakable"),
    # ağır küçük eşyalar
    "book": ("Kitap", "heavy"), "box": ("Kutu", "heavy"), "storage box": ("Saklama kutusu", "heavy"),
    "suitcase": ("Valiz", "heavy"), "basket": ("Sepet", "heavy"), "dumbbell": ("Dambıl", "heavy"),
    "fire extinguisher": ("Yangın tüpü", "heavy"),
    # risk olarak işaretlenmez; ilişki kuralları ve bağlam için bulunur
    "bed": ("Yatak", None), "sofa": ("Kanepe", None), "armchair": ("Koltuk", None), "chair": ("Sandalye", None),
    "table": ("Masa", None), "desk": ("Çalışma masası", None), "nightstand": ("Komodin", None),
    "tv stand": ("TV ünitesi", None), "kitchen counter": ("Tezgah", None), "coffee table": ("Sehpa", None),
    "rug": ("Halı", None), "keyboard": ("Klavye", None), "computer mouse": ("Fare", None), "pillow": ("Yastık", None),
    "window": ("Pencere", None), "door": ("Kapı", None), "person": ("Kişi", None), "cat": ("Kedi", None), "dog": ("Köpek", None),
}
# Görsel modele sorarken anlamı daraltılması gereken sınıflar; diğerleri adıyla sorulur.
VLM_DESC = {
    "picture frame": "framed picture, painting, canvas, poster or wall art", "shelf": "shelf or shelving unit",
    "cabinet": "cabinet, cupboard or sideboard", "television": "television or large screen",
    "pendant lamp": "hanging ceiling lamp", "potted plant": "potted plant or planter", "box": "box or carton",
}
TALL = {c for c, (_, k) in VOCAB.items() if k == "tall"}
# Üstünde eşya durabilecek yüzeyler; uzun olanların üstü "yüksek" sayılır.
SURFACES = TALL | {"table", "desk", "nightstand", "tv stand", "kitchen counter", "coffee table"}
REST_AREAS = {"bed", "sofa", "armchair"}  # üstüne düşen eşya uyuyan/oturan kişiyi yaralar
PRIORITY = ["low", "medium", "high"]

VLM_MODEL = "qwen3-vl-30b"
VLM_URL = os.environ.get("EVREN_BASE_URL", "").rstrip("/")
VLM_KEY = os.environ.get("EVREN_API_KEY")
log = logging.getLogger("ai")
logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")

# Apple GPU (MPS) CPU'dan ~4 kat hızlı (640 px: 23 ms vs 91 ms); yoksa CUDA, o da yoksa CPU.
DEVICE = "mps" if torch.backends.mps.is_available() else "cuda" if torch.cuda.is_available() else "cpu"
model = YOLOWorld(f"{MODEL_VERSION}.pt")
model.set_classes(list(VOCAB))
# ultralytics tahmin nesnesi iş parçacığı güvenli değil; GPU'yu da sırayla kullanmak en hızlısı.
MODEL_LOCK = threading.Lock()
VLM_POOL = ThreadPoolExecutor(16)


def detect(img: Image.Image):
    with MODEL_LOCK:
        return model.predict(img, conf=MIN_CONF, agnostic_nms=True, device=DEVICE, verbose=False)[0]  # aynı nesne iki sınıfla sayılmasın


detect(Image.new("RGB", (640, 480)))  # ilk isteğin GPU ısınmasını beklemesin


class RateLimiter:
    """İstemci başına jeton kovası. shortcut: bellekte, tek süreç; çok süreçte Redis'e taşı."""

    def __init__(self, rate: float, burst: int):
        self.rate, self.burst, self.buckets, self.lock = rate, burst, {}, threading.Lock()

    def allow(self, key: str) -> bool:
        now = time.monotonic()
        with self.lock:
            tokens, last = self.buckets.get(key, (self.burst, now))
            tokens = min(self.burst, tokens + (now - last) * self.rate)
            ok = tokens >= 1
            self.buckets[key] = (tokens - 1 if ok else tokens, now)
            if len(self.buckets) > 10_000:  # eski istemcileri unut
                self.buckets = {k: v for k, v in self.buckets.items() if now - v[1] < 600}
            return ok


LIVE_LIMIT = RateLimiter(rate=8, burst=16)       # canlı kamera ~4 kare/sn gönderir
VERIFY_LIMIT = RateLimiter(rate=0.2, burst=6)    # görsel model çağrısı ücretli: ~12/dk
REGISTER_LIMIT = RateLimiter(rate=5 / 3600, burst=5)  # IP başına saatte ~5 cihaz kaydı
# Geçiş dönemi: eski APK'lar cihaz anahtarı olmadan paylaşılan anahtarla gelir. Tüm cihazlar güncellenince 0 yap.
ALLOW_SHARED_TOKEN = os.environ.get("ALLOW_SHARED_TOKEN", "1") == "1"


def _purge_loop():
    while True:
        try:
            n = store.purge_expired()
            if n:
                log.info("purge expired analyses=%d", n)
        except Exception:
            log.exception("purge failed")
        time.sleep(3600)


threading.Thread(target=_purge_loop, daemon=True).start()
APP_TOKEN = os.environ.get("APP_TOKEN")  # tünel üzerinden açıkken zorunlu
app = FastAPI(title="Eşya Risk AI")


def quality_issue(img: Image.Image) -> str | None:
    gray = img.convert("L").resize((256, 256))
    if ImageStat.Stat(gray).mean[0] < 35:
        return "Görüntü çok karanlık. Işığı açıp yeniden çekin."
    if min(img.size) < 320:
        return "Çözünürlük çok düşük. Daha yüksek çözünürlükte çekin."
    return None


def overlap_x(a, b) -> float:
    w = min(a["x"] + a["w"], b["x"] + b["w"]) - max(a["x"], b["x"])
    return max(0.0, w) / max(1e-6, min(a["w"], b["w"]))


def _ask_crop(img: Image.Image, d: dict) -> bool | None:
    W, H = img.size
    px, py = d["w"] * 0.15, d["h"] * 0.15  # bağlam için %15 pay
    crop = img.crop((max(0, (d["x"] - px) * W), max(0, (d["y"] - py) * H),
                     min(W, (d["x"] + d["w"] + px) * W), min(H, (d["y"] + d["h"] + py) * H)))
    crop.thumbnail((512, 512))
    buf = io.BytesIO(); crop.save(buf, "JPEG", quality=85)
    body = {"model": VLM_MODEL, "temperature": 0, "max_tokens": 5, "messages": [{"role": "user", "content": [
        {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()}},
        {"type": "text", "text": f"Is the main object in the center of this crop a {VLM_DESC.get(d['className'], d['className'])}, or something a person could reasonably call that (similar furniture, device or decor)? Answer only yes or no."}]}]}
    req = urllib.request.Request(VLM_URL + "/chat/completions", json.dumps(body).encode(),
                                 {"Authorization": f"Bearer {VLM_KEY}", "Content-Type": "application/json"})
    try:
        ans = json.load(urllib.request.urlopen(req, timeout=20))["choices"][0]["message"]["content"].strip().lower()
    except Exception:
        return None
    return True if ans.startswith("yes") else False if ans.startswith("no") else None


def verify(img: Image.Image, dets: list[dict]) -> dict[str, bool | None] | None:
    """Her kutuyu görsel dil modeline ayrı sor. True/False/None(cevap yok). Anahtar yoksa None."""
    if not (VLM_URL and VLM_KEY and dets):
        return None
    return dict(zip((d["objectId"] for d in dets), VLM_POOL.map(lambda d: _ask_crop(img, d), dets)))


def bump(p: str, to: str) -> str:
    return max(p, to, key=PRIORITY.index)


def assess(dets: list[dict], vlm: dict[str, bool | None] | None = None) -> list[dict]:
    supports = [d for d in dets if d["className"] in SURFACES]
    rests = [d for d in dets if d["className"] in REST_AREAS]
    findings = []
    for d in dets:
        c = d["className"]
        name, cat = VOCAB[c]
        if cat is None:
            continue
        reason, rec, question, prio = CATEGORIES[cat]
        reasons, ids = [reason], [d["objectId"]]
        # Üstünde durduğu yüzey: alt kenar yüzeyin üst kenarına yakın ve yatay örtüşme var.
        if cat != "tall":
            for s in supports:
                if s is not d and overlap_x(d, s) > 0.5 and abs((d["y"] + d["h"]) - s["y"]) < 0.06:
                    ids.append(s["objectId"])
                    if s["className"] in TALL:
                        reasons.append(f"{VOCAB[s['className']][0]} üzerinde; yüksekten düşebilir.")
                        prio = bump(prio, "high" if cat in ("device", "heavy") else "medium")
                    else:
                        reasons.append(f"{VOCAB[s['className']][0]} üzerinde; kenara yakınsa kayıp düşebilir.")
        # Yatak/koltuk üstündeki asılı veya yüksekteki eşya.
        if cat in ("hanging", "tall") or len(ids) > 1:
            for b in rests:
                if overlap_x(d, b) > 0.3 and d["y"] + d["h"] <= b["y"] + 0.05:
                    reasons.append(f"{VOCAB[b['className']][0]} üzerine/yakınına düşebilir.")
                    ids.append(b["objectId"])
                    prio = "high"
                    break
        v = (vlm or {}).get(d["objectId"])
        findings.append({
            "findingId": str(uuid.uuid4()),
            "objectIds": ids,
            "title": name,
            "category": cat,
            "priority": prio,
            # Sabitleme görüntüden doğrulanamaz: varsayılan durum "ek bilgi gerekli".
            "assessmentStatus": "needs_info" if d["detectionConfidence"] >= 0.3 or v else "not_assessable",
            "verified": bool(v),
            "reasons": reasons,
            "unknowns": ["Sabitleme durumu", "Ağırlık ve içerik", "Duvar/bağlantı türü"],
            "recommendation": rec,
            "question": question,
        })
    findings.sort(key=lambda f: -PRIORITY.index(f["priority"]))
    return findings


@app.get("/health")
def health():
    return {"ok": True, "modelVersion": MODEL_VERSION, "ruleVersion": RULE_VERSION, "device": DEVICE}


def client_key(request: Request) -> str:
    # Tünel arkasında gerçek istemci IP'si Cloudflare başlığında; yerelde bağlantı adresi.
    return request.headers.get("cf-connecting-ip") or (request.client.host if request.client else "?")


def run_analysis(data: bytes, verify_vlm: bool) -> dict:
    try:
        img = ImageOps.exif_transpose(Image.open(io.BytesIO(data))).convert("RGB")
    except Exception:
        raise HTTPException(415, "Geçerli bir görüntü değil.")
    W, H = img.size
    base = {"analysisId": str(uuid.uuid4()), "mediaType": "photo", "modelVersion": MODEL_VERSION,
            "ruleVersion": RULE_VERSION, "image": {"width": W, "height": H}}
    if issue := quality_issue(img):
        return {**base, "status": "not_assessable", "message": issue, "detections": [], "findings": []}
    res = detect(img)
    dets = []
    for i, (box, cls, conf) in enumerate(zip(res.boxes.xyxyn.tolist(), res.boxes.cls.tolist(), res.boxes.conf.tolist())):
        x1, y1, x2, y2 = box
        # bbox: EXIF düzeltilmiş görüntüye göre normalize (0-1) x, y, w, h
        dets.append({"objectId": f"o{i}", "className": res.names[int(cls)], "detectionConfidence": round(conf, 3),
                     "x": x1, "y": y1, "w": x2 - x1, "h": y2 - y1})
    # Canlı kamera kareleri hız için verify_vlm=false ile gelir.
    risky = [d for d in dets if VOCAB[d["className"]][1]]  # bağlam eşyalarını doğrulatma
    vlm = verify(img, risky) if verify_vlm else None
    if vlm is not None:
        # Görsel model "hayır" dediği kutuları ele; cevapsızları tut.
        dets = [d for d in dets if vlm.get(d["objectId"]) is not False]
    findings = assess(dets, vlm)
    return {**base, "status": "completed", "detections": dets, "findings": findings, "verifier": VLM_MODEL if vlm is not None else None,
            "message": None if findings else "Hedef eşya tespit edilmedi. Bu, odanın güvenli olduğu anlamına gelmez."}


def device_auth(request: Request, x_device_token: str | None = Header(None), x_app_token: str | None = Header(None)) -> str | None:
    """Cihaz anahtarı -> cihaz kimliği. Geçiş döneminde paylaşılan anahtar kabul edilir (kayıt tutulmaz: None)."""
    if x_device_token and (device := store.device_for_token(x_device_token)):
        return device
    if ALLOW_SHARED_TOKEN and APP_TOKEN and secrets.compare_digest(x_app_token or "", APP_TOKEN):
        return None
    raise HTTPException(401, "Yetkisiz istek.")


@app.post("/devices")
def register(request: Request, x_app_token: str | None = Header(None)):
    # Uygulama içindeki anahtar yalnız kayıt için; asıl istekler cihaza özgü, iptal edilebilir anahtarla yapılır.
    if not (APP_TOKEN and secrets.compare_digest(x_app_token or "", APP_TOKEN)):
        raise HTTPException(401, "Yetkisiz istek.")
    if not REGISTER_LIMIT.allow(client_key(request)):
        raise HTTPException(429, "Çok fazla kayıt denemesi.")
    device_id, token = store.register_device()
    log.info("device registered id=%s", device_id)
    return {"deviceId": device_id, "token": token}


@app.delete("/devices/me", status_code=204)
def delete_me(device: str | None = Depends(device_auth)):
    if device is None:
        raise HTTPException(400, "Cihaz kaydı yok.")
    store.delete_device_data(device)
    log.info("device data deleted id=%s", device)


@app.put("/analyses/{analysis_id}/findings/{finding_id}/answer", status_code=204)
def put_answer(analysis_id: str, finding_id: str, body: dict = Body(...), device: str | None = Depends(device_auth)):
    if body.get("answer") not in ("yes", "no", "unknown"):
        raise HTTPException(422, "answer: yes | no | unknown")
    if device is None or not store.save_answer(device, analysis_id, finding_id, body["answer"]):
        raise HTTPException(404, "Analiz bulunamadı.")


@app.post("/analyses/{analysis_id}/findings/{finding_id}/report", status_code=204)
def post_report(analysis_id: str, finding_id: str, device: str | None = Depends(device_auth)):
    if device is None or not store.save_report(device, analysis_id, finding_id):
        raise HTTPException(404, "Analiz bulunamadı.")


@app.post("/analyses")
async def analyze(request: Request, file: UploadFile = File(...), device: str | None = Depends(device_auth),
                  verify_vlm: bool = True, save: bool = True):
    """save=false: canlı kamera kareleri kaydedilmez."""
    t0 = time.perf_counter()
    key = device or client_key(request)
    if not LIVE_LIMIT.allow(key):
        raise HTTPException(429, "Çok fazla istek. Birkaç saniye bekleyin.")
    if verify_vlm and not VERIFY_LIMIT.allow(key):
        verify_vlm = False  # kota dolunca doğrulamasız devam et; kullanıcıyı bekletme
    data = await file.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        raise HTTPException(413, "Dosya 15 MB sınırını aşıyor.")
    # Ağır iş olay döngüsünün dışında: diğer istekler ve /health beklemesin.
    result = await run_in_threadpool(run_analysis, data, verify_vlm)
    if save and device:
        await run_in_threadpool(store.save_analysis, device, result)
    # Görüntü veya içerik loglanmaz; yalnız ölçüm.
    log.info("analysis status=%s dets=%d findings=%d vlm=%s bytes=%d ms=%.0f", result["status"], len(result["detections"]),
             len(result["findings"]), result.get("verifier") is not None, len(data), (time.perf_counter() - t0) * 1000)
    return result
