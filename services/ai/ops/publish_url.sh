#!/bin/zsh
# Güncel tünel adresini gizli GitHub gist'ine yazar; uygulama adresi oradan okur.
# Kullanım: publish_url.sh [https://....trycloudflare.com]  (adres verilmezse current_url.txt)
# İlk çalıştırmada gist oluşturur ve kimliğini ../.env içine GIST_ID olarak ekler.
set -euo pipefail
DIR="${0:A:h}"; ENV="$DIR/../.env"
URL="${1:-$(cat "$DIR/current_url.txt" 2>/dev/null || true)}"
[[ "$URL" == https://* ]] || { echo "Geçerli https adresi yok: '$URL'" >&2; exit 1; }
GIST_ID="$(grep -E '^GIST_ID=' "$ENV" 2>/dev/null | cut -d= -f2 || true)"
TMP="$(mktemp -d)/tunnel.json"
printf '{"apiUrl":"%s","updatedAt":"%s"}\n' "$URL" "$(date -u +%FT%TZ)" > "$TMP"
if [[ -z "$GIST_ID" ]]; then
  GIST_ID="$(/opt/homebrew/bin/gh gist create "$TMP" -d 'Deprem Risk sunucu adresi' | tail -1 | sed 's#.*/##')"
  echo "GIST_ID=$GIST_ID" >> "$ENV"
  echo "Gist oluşturuldu: $GIST_ID"
else
  /opt/homebrew/bin/gh gist edit "$GIST_ID" -f tunnel.json "$TMP"
fi
OWNER="$(/opt/homebrew/bin/gh api user -q .login)"
echo "Yayınlandı: $URL"
echo "Uygulama adresi: https://gist.githubusercontent.com/$OWNER/$GIST_ID/raw/tunnel.json"
