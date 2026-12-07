"""Yönetim: uv run python ops/admin.py revoke <deviceId> | stats | purge"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import store  # noqa: E402

cmd = sys.argv[1] if len(sys.argv) > 1 else ""
if cmd == "revoke" and len(sys.argv) == 3:
    print("iptal edildi" if store.revoke_device(sys.argv[2]) else "cihaz yok")
elif cmd == "stats":
    for title, n in sorted(store.report_stats().items(), key=lambda x: -x[1]):
        print(f"{n:5d}  {title}")
elif cmd == "purge":
    print(store.purge_expired(), "analiz silindi")
else:
    sys.exit(__doc__)
