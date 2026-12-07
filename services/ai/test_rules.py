"""Kural testleri: uv run python test_rules.py"""
from main import assess


def det(i, cls, x, y, w, h, conf=0.8):
    return {"objectId": i, "className": cls, "detectionConfidence": conf, "x": x, "y": y, "w": w, "h": h}


by_title = lambda fs: {f["title"]: f for f in fs}

# Gardırop üstündeki vazo: yüksekten düşer -> orta; masadaki bardak: düşük; sandalye işaretlenmez.
fs = by_title(assess([
    det("w", "wardrobe", 0.1, 0.3, 0.3, 0.6), det("v", "vase", 0.15, 0.2, 0.1, 0.1),
    det("t", "table", 0.5, 0.6, 0.4, 0.3), det("g", "glass cup", 0.6, 0.52, 0.05, 0.08),
    det("c", "chair", 0.5, 0.7, 0.1, 0.2),
]))
assert fs["Gardırop"]["priority"] == "high"
assert fs["Vazo"]["priority"] == "medium" and fs["Vazo"]["objectIds"] == ["v", "w"]
assert fs["Bardak"]["priority"] == "low" and "Masa üzerinde" in fs["Bardak"]["reasons"][1]
assert "Sandalye" not in fs

# Yatağın üstündeki tablo: yüksek öncelik.
fs = by_title(assess([det("b", "bed", 0.2, 0.5, 0.6, 0.4), det("p", "picture frame", 0.4, 0.2, 0.2, 0.15)]))
assert fs["Tablo / çerçeve"]["priority"] == "high"

# Dolap üstündeki TV: yüksek; sıralama önceliğe göre.
fs = assess([det("k", "cabinet", 0.1, 0.5, 0.5, 0.4), det("tv", "television", 0.15, 0.25, 0.4, 0.25), det("m", "mug", 0.8, 0.9, 0.05, 0.05)])
assert [f["priority"] for f in fs] == ["high", "high", "low"]
print("ok")
