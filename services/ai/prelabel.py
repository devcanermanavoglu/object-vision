"""Test kümesi için örnek seç ve model ön etiketlerini (taslak) üret.

Kullanım: uv run python prelabel.py <houzz images klasörü> <çıktı klasörü>
Çıktı: <çıktı>/images/*.jpg ve <çıktı>/labels.json. Ön etiketler insan kontrolünden geçmeden test verisi değildir.
"""
import json
import random
import shutil
import sys
from pathlib import Path

from PIL import Image

from main import MIN_CONF, model, verify

PLAN = {"bedroom": 80, "living-room": 80, "home-office": 40}  # oda türü -> adet

src, out = Path(sys.argv[1]), Path(sys.argv[2])
(out / "images").mkdir(parents=True, exist_ok=True)
labels_path = out / "labels.json"
labels = json.loads(labels_path.read_text()) if labels_path.exists() else {}
random.seed(42)
for room, n in PLAN.items():
    for f in random.sample(sorted((src / room).iterdir()), n):
        name = f"{room}_{f.stem}.jpg"
        if name in labels:  # insan kontrolünü ezme
            continue
        img = Image.open(f).convert("RGB")
        img.save(out / "images" / name, quality=92)
        res = model.predict(img, conf=MIN_CONF, verbose=False)[0]
        dets = [{"objectId": str(i), "className": res.names[int(c)], "conf": round(cf, 3),
                 "x": b[0], "y": b[1], "w": b[2] - b[0], "h": b[3] - b[1]}
                for i, (b, c, cf) in enumerate(zip(res.boxes.xyxyn.tolist(), res.boxes.cls.tolist(), res.boxes.conf.tolist()))]
        ok = verify(img, dets) or {}
        labels[name] = {"room": room, "source": str(f.relative_to(src)), "reviewed": False,
                        "boxes": [{"cls": d["className"], "x": d["x"], "y": d["y"], "w": d["w"], "h": d["h"],
                                   "origin": "model", "conf": d["conf"], "vlm": ok.get(d["objectId"])} for d in dets]}
        labels_path.write_text(json.dumps(labels, ensure_ascii=False, indent=1))
print(len(labels), "görsel;", sum(len(v["boxes"]) for v in labels.values()), "taslak kutu")
