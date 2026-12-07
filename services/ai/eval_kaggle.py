"""Kaggle thepbordin/indoor-object-detection test kümesinde sınıf bazında precision/recall (IoU>=0.5).

Kullanım: uv run python eval_kaggle.py <veri_klasörü>/test
Yalnızca bizim sınıflarla örtüşen etiketler ölçülür.
"""
import sys
from pathlib import Path

from PIL import Image

from main import model, MIN_CONF, verify

# Kaggle sınıf id -> bizim sınıf grubumuz
GT_MAP = {6: "cabinet", 2: "refrigerator"}
PRED_MAP = {"cabinet": "cabinet", "wardrobe": "cabinet", "bookshelf": "cabinet", "refrigerator": "refrigerator"}


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union else 0.0


def evaluate(split: Path, conf: float, use_vlm: bool):
    stats = {g: {"tp": 0, "fp": 0, "fn": 0} for g in set(GT_MAP.values())}
    for img_path in sorted((split / "images").iterdir()):
        lbl = split / "labels" / (img_path.stem + ".txt")
        gts = []
        for line in lbl.read_text().splitlines() if lbl.exists() else []:
            c, x, y, w, h = line.split()[:5]
            if int(c) in GT_MAP:
                x, y, w, h = map(float, (x, y, w, h))
                gts.append((GT_MAP[int(c)], (x - w / 2, y - h / 2, x + w / 2, y + h / 2)))
        img = Image.open(img_path).convert("RGB")
        res = model.predict(img, conf=conf, verbose=False)[0]
        preds = [(PRED_MAP[res.names[int(c)]], tuple(b), res.names[int(c)])
                 for b, c in zip(res.boxes.xyxyn.tolist(), res.boxes.cls.tolist()) if res.names[int(c)] in PRED_MAP]
        if use_vlm and preds:
            dets = [{"objectId": str(i), "className": n, "x": b[0], "y": b[1], "w": b[2] - b[0], "h": b[3] - b[1]}
                    for i, (_, b, n) in enumerate(preds)]
            ok = verify(img, dets) or {}
            preds = [p for i, p in enumerate(preds) if ok.get(str(i)) is not False]
        preds = [(g, b) for g, b, _ in preds]
        used = set()
        for g, gb in gts:
            best = max(((iou(gb, pb), i) for i, (pg, pb) in enumerate(preds) if pg == g and i not in used), default=(0, -1))
            if best[0] >= 0.5:
                used.add(best[1]); stats[g]["tp"] += 1
            else:
                stats[g]["fn"] += 1
        for i, (pg, _) in enumerate(preds):
            if i not in used:
                stats[pg]["fp"] += 1
    return stats


if __name__ == "__main__":
    split = Path(sys.argv[1])
    for use_vlm in (False, True):
        print(f"conf>={MIN_CONF} vlm={use_vlm}")
        for g, s in evaluate(split, MIN_CONF, use_vlm).items():
            p = s["tp"] / max(1, s["tp"] + s["fp"]); r = s["tp"] / max(1, s["tp"] + s["fn"])
            print(f"  {g:13s} P={p:.2f} R={r:.2f}  tp={s['tp']} fp={s['fp']} fn={s['fn']}")
