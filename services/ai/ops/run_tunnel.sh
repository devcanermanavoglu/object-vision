#!/bin/zsh
# launchd tarafından çalıştırılır. TUNNEL_TOKEN varsa adlandırılmış tünel (sabit adres), yoksa Quick Tunnel.
set -uo pipefail
DIR="${0:A:h}"  # cd öncesi: göreli $0 sonra yanlış çözülür
cd "$DIR/.."
set -a; source ./.env; set +a
LOG="$DIR/logs/tunnel.log"
if [[ -n "${TUNNEL_HOSTNAME:-}" && -n "${TUNNEL_TOKEN:-}" ]]; then
  exec /opt/homebrew/bin/cloudflared tunnel --no-autoupdate run
fi
unset TUNNEL_TOKEN
# Quick Tunnel adresi her başlatmada değişir; güncel adres current_url.txt'ye yazılır.
/opt/homebrew/bin/cloudflared tunnel --no-autoupdate --url http://localhost:8000 2>&1 | while IFS= read -r line; do
  print -r -- "$line" >> "$LOG"
  if [[ "$line" =~ 'https://[a-z0-9-]+\.trycloudflare\.com' ]]; then
    print -r -- "$MATCH" > "$DIR/current_url.txt"
    "$DIR/publish_url.sh" "$MATCH" >> "$LOG" 2>&1 || print -r -- "gist güncellenemedi" >> "$LOG"
  fi
done
