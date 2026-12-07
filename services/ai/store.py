"""Kalıcı kayıt (SQLite). Görüntü saklanmaz: yalnız analiz özeti, kullanıcı cevapları ve yanlış tespit bildirimleri.

Cihaz anahtarları düz metin değil SHA-256 özeti olarak tutulur.
"""
import hashlib
import json
import os
import secrets
import sqlite3
import threading
import time
import uuid
from pathlib import Path

DB_PATH = Path(os.environ.get("DB_PATH", Path(__file__).with_name("data.db")))
RETENTION_DAYS = int(os.environ.get("RETENTION_DAYS", "30"))

_lock = threading.Lock()
_db = sqlite3.connect(DB_PATH, check_same_thread=False, isolation_level=None)
_db.execute("PRAGMA journal_mode=WAL")
_db.execute("PRAGMA foreign_keys=ON")
_db.executescript("""
CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY, token_hash TEXT UNIQUE NOT NULL, created_at REAL NOT NULL, revoked INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS analyses (
  id TEXT PRIMARY KEY, device_id TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  created_at REAL NOT NULL, status TEXT NOT NULL, model_version TEXT, rule_version TEXT, verifier TEXT, findings TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS answers (
  analysis_id TEXT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE, finding_id TEXT NOT NULL,
  answer TEXT NOT NULL CHECK (answer IN ('yes','no','unknown')), updated_at REAL NOT NULL,
  PRIMARY KEY (analysis_id, finding_id)
);
CREATE TABLE IF NOT EXISTS reports (
  analysis_id TEXT NOT NULL REFERENCES analyses(id) ON DELETE CASCADE, finding_id TEXT NOT NULL,
  created_at REAL NOT NULL, PRIMARY KEY (analysis_id, finding_id)
);
CREATE INDEX IF NOT EXISTS analyses_device ON analyses(device_id);
CREATE INDEX IF NOT EXISTS analyses_created ON analyses(created_at);
""")


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def register_device() -> tuple[str, str]:
    device_id, token = str(uuid.uuid4()), secrets.token_urlsafe(32)
    with _lock:
        _db.execute("INSERT INTO devices VALUES (?,?,?,0)", (device_id, _hash(token), time.time()))
    return device_id, token


def device_for_token(token: str) -> str | None:
    with _lock:
        row = _db.execute("SELECT id FROM devices WHERE token_hash=? AND revoked=0", (_hash(token),)).fetchone()
    return row[0] if row else None


def revoke_device(device_id: str) -> bool:
    with _lock:
        return _db.execute("UPDATE devices SET revoked=1 WHERE id=?", (device_id,)).rowcount > 0


def delete_device_data(device_id: str) -> None:
    """Cihazın tüm analiz, cevap ve bildirimlerini siler (cascade); anahtar da iptal olur."""
    with _lock:
        _db.execute("DELETE FROM devices WHERE id=?", (device_id,))


def save_analysis(device_id: str, result: dict) -> None:
    findings = [{k: f[k] for k in ("findingId", "title", "category", "priority", "assessmentStatus")} for f in result["findings"]]
    with _lock:
        _db.execute("INSERT INTO analyses VALUES (?,?,?,?,?,?,?,?)",
                    (result["analysisId"], device_id, time.time(), result["status"], result["modelVersion"],
                     result["ruleVersion"], result.get("verifier"), json.dumps(findings, ensure_ascii=False)))


def _owned_finding(device_id: str, analysis_id: str, finding_id: str) -> bool:
    with _lock:
        row = _db.execute("SELECT findings FROM analyses WHERE id=? AND device_id=?", (analysis_id, device_id)).fetchone()
    return bool(row) and any(f["findingId"] == finding_id for f in json.loads(row[0]))


def save_answer(device_id: str, analysis_id: str, finding_id: str, answer: str) -> bool:
    if not _owned_finding(device_id, analysis_id, finding_id):  # başka cihazın kaydına yazılamaz
        return False
    with _lock:
        _db.execute("INSERT INTO answers VALUES (?,?,?,?) ON CONFLICT(analysis_id, finding_id) DO UPDATE SET answer=excluded.answer, updated_at=excluded.updated_at",
                    (analysis_id, finding_id, answer, time.time()))
    return True


def save_report(device_id: str, analysis_id: str, finding_id: str) -> bool:
    if not _owned_finding(device_id, analysis_id, finding_id):
        return False
    with _lock:
        _db.execute("INSERT OR IGNORE INTO reports VALUES (?,?,?)", (analysis_id, finding_id, time.time()))
    return True


def purge_expired() -> int:
    """Saklama süresi dolan analizleri (ve cascade ile cevap/bildirimlerini) siler."""
    with _lock:
        return _db.execute("DELETE FROM analyses WHERE created_at < ?", (time.time() - RETENTION_DAYS * 86400,)).rowcount


def report_stats() -> dict:
    """Yanlış tespit bildirimlerinin sınıf bazında sayısı (model iyileştirme için)."""
    with _lock:
        rows = _db.execute("""SELECT a.findings, r.finding_id FROM reports r JOIN analyses a ON a.id = r.analysis_id""").fetchall()
    counts: dict[str, int] = {}
    for findings, fid in rows:
        title = next((f["title"] for f in json.loads(findings) if f["findingId"] == fid), "?")
        counts[title] = counts.get(title, 0) + 1
    return counts
