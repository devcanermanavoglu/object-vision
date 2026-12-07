#!/bin/zsh
# launchd tarafından çalıştırılır. Anahtarlar ../.env içinde.
set -euo pipefail
cd "${0:A:h}/.."
set -a; source ./.env; set +a
# caffeinate -is: servis çalıştıkça bilgisayar uykuya geçmesin (ekran kapanabilir).
exec /usr/bin/caffeinate -is /opt/homebrew/bin/uv run uvicorn main:app --host 127.0.0.1 --port 8000 --no-access-log
