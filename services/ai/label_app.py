"""Test kümesi etiket kontrol aracı (yerel). Çalıştırma:
uv run uvicorn label_app:app --port 8001   ->  http://localhost:8001
TESTSET ortam değişkeni veri klasörünü değiştirir (varsayılan ../../data/testset).
"""
import json
import os
from pathlib import Path

from fastapi import Body, FastAPI, HTTPException
from fastapi.responses import FileResponse, HTMLResponse

ROOT = Path(os.environ.get("TESTSET", Path(__file__).parent / "../../data/testset")).resolve()
LABELS = ROOT / "labels.json"
CLASSES = ["wardrobe", "cabinet", "bookshelf", "shelf", "television", "mirror", "picture frame",
           "vase", "potted plant", "chandelier", "refrigerator", "bed"]

app = FastAPI()


def load() -> dict:
    return json.loads(LABELS.read_text())


@app.get("/", response_class=HTMLResponse)
def index():
    return (Path(__file__).parent / "label_tool.html").read_text().replace("__CLASSES__", json.dumps(CLASSES))


@app.get("/api/labels")
def labels():
    return load()


@app.get("/img/{name}")
def img(name: str):
    p = (ROOT / "images" / name).resolve()
    if p.parent != (ROOT / "images").resolve() or not p.exists():  # yol gezinmesini engelle
        raise HTTPException(404)
    return FileResponse(p)


@app.put("/api/labels/{name}")
def save(name: str, entry: dict = Body(...)):
    data = load()
    if name not in data:
        raise HTTPException(404)
    boxes = entry.get("boxes", [])
    for b in boxes:
        if b.get("cls") not in CLASSES or not all(0 <= float(b[k]) <= 1 for k in "xywh"):
            raise HTTPException(422, f"Geçersiz kutu: {b}")
    data[name].update(boxes=boxes, reviewed=bool(entry.get("reviewed")), note=entry.get("note", ""))
    tmp = LABELS.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=1))
    tmp.replace(LABELS)  # yarım yazımla dosyayı bozma
    return {"ok": True}
