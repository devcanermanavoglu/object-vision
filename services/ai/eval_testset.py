"""Onaylanmış test kümesinde sınıf bazında precision/recall (IoU>=0.5), VLM'siz ve VLM'li.

Kullanım: uv run python eval_testset.py [../../data/testset]
"""
import json
import sys
from collections import defaultdict
from pathlib import Path

from PIL import Image

from eval_kaggle import iou
from label_app import CLASSES
from main import MIN_CONF, model, verify

root = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).parent / "../../data/testset")
labels = {k: v for k, v in json.loads((root / "labels.json").read_text()).items() if v["reviewed"]}
if not labels:
    sys.exit("Onaylanmış görsel yok.")


def xyxy(b):
    return (b["x"], b["y"], b["x"] + b["w"], b["y"] + b["h"])


preds_cache = {}
for use_vlm in (False, True):
    st = defaultdict(lambda: {"tp": 0, "fp": 0, "fn": 0})
    for name, e in labels.items():
        if name not in preds_cache:
            img = Image.open(root / "images" / name).convert("RGB")
            res = model.predict(img, conf=MIN_CONF, agnostic_nms=True, verbose=False)[0]
            dets = [{"objectId": str(i), "className": res.names[int(c)], "x": b[0], "y": b[1], "w": b[2] - b[0], "h": b[3] - b[1]}
                    for i, (b, c) in enumerate(zip(res.boxes.xyxyn.tolist(), res.boxes.cls.tolist()))]
            preds_cache[name] = (dets, verify(img, dets) or {})
        dets, ok = preds_cache[name]
        # Test kümesi yalnız CLASSES ile etiketli; diğer sınıflardaki tahminler ölçülemez, sayılmaz.
        preds = [d for d in dets if d["className"] in CLASSES and (not use_vlm or ok.get(d["objectId"]) is not False)]
        used = set()
        for g in e["boxes"]:
            cands = [(iou(xyxy(g), xyxy(p)), i) for i, p in enumerate(preds) if p["className"] == g["cls"] and i not in used]
            best = max(cands, default=(0, -1))
            if best[0] >= 0.5:
                used.add(best[1]); st[g["cls"]]["tp"] += 1
            else:
                st[g["cls"]]["fn"] += 1
        for i, p in enumerate(preds):
            if i not in used:
                st[p["className"]]["fp"] += 1
    print(f"\n{len(labels)} görsel · VLM={'açık' if use_vlm else 'kapalı'}")
    print(f"{'sınıf':14s} {'P':>5s} {'R':>5s} {'tp':>4s} {'fp':>4s} {'fn':>4s}")
    for c, s in sorted(st.items()):
        p = s["tp"] / max(1, s["tp"] + s["fp"]); r = s["tp"] / max(1, s["tp"] + s["fn"])
        print(f"{c:14s} {p:5.2f} {r:5.2f} {s['tp']:4d} {s['fp']:4d} {s['fn']:4d}")
