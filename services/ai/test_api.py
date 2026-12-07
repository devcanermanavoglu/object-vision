"""API uçtan uca testleri (geçici veritabanıyla): uv run python test_api.py"""
import io
import os
import tempfile

os.environ["DB_PATH"] = os.path.join(tempfile.mkdtemp(), "t.db")
os.environ["APP_TOKEN"] = "boot"
os.environ["ALLOW_SHARED_TOKEN"] = "0"
os.environ.pop("EVREN_API_KEY", None)  # görsel model çağrılmasın

from fastapi.testclient import TestClient  # noqa: E402
from PIL import Image  # noqa: E402

import main  # noqa: E402

c = TestClient(main.app)
img = io.BytesIO(); Image.open("/private/tmp/claude-501/s/497173401650/scratchpad/imgs/photo-1586023492125-27b2c045efd7.jpg").save(img, "JPEG")
files = lambda: {"file": ("r.jpg", img.getvalue(), "image/jpeg")}

assert c.post("/devices").status_code == 401
assert c.post("/analyses", files=files()).status_code == 401                          # anahtarsız
assert c.post("/analyses", files=files(), headers={"X-App-Token": "boot"}).status_code == 401  # paylaşılan anahtar kapalı

a = c.post("/devices", headers={"X-App-Token": "boot"}).json()
b = c.post("/devices", headers={"X-App-Token": "boot"}).json()
ha, hb = {"X-Device-Token": a["token"]}, {"X-Device-Token": b["token"]}

r = c.post("/analyses?verify_vlm=false", files=files(), headers=ha).json()
f = r["findings"][0]["findingId"]; aid = r["analysisId"]
assert c.put(f"/analyses/{aid}/findings/{f}/answer", json={"answer": "yes"}, headers=ha).status_code == 204
assert c.put(f"/analyses/{aid}/findings/{f}/answer", json={"answer": "maybe"}, headers=ha).status_code == 422
assert c.put(f"/analyses/{aid}/findings/{f}/answer", json={"answer": "no"}, headers=hb).status_code == 404  # başka cihaz
assert c.post(f"/analyses/{aid}/findings/{f}/report", headers=ha).status_code == 204
assert main.store.report_stats() == {r["findings"][0]["title"]: 1}

live = c.post("/analyses?verify_vlm=false&save=false", files=files(), headers=ha).json()
assert c.post(f"/analyses/{live['analysisId']}/findings/{live['findings'][0]['findingId']}/report", headers=ha).status_code == 404  # canlı kare kaydedilmez

assert c.delete("/devices/me", headers=ha).status_code == 204
assert c.post("/analyses", files=files(), headers=ha).status_code == 401  # silinen cihazın anahtarı geçersiz
assert main.store.report_stats() == {}                                    # verisi de silindi
assert main.store.revoke_device(b["deviceId"]) and c.post("/analyses", files=files(), headers=hb).status_code == 401
print("ok")
