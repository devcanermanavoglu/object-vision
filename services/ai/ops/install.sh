#!/bin/zsh
# Servis ve tüneli kullanıcı oturumunda sürekli çalışır hale getirir (çökünce yeniden başlar).
set -euo pipefail
DIR="${0:A:h}"; mkdir -p "$DIR/logs" ~/Library/LaunchAgents
chmod +x "$DIR"/run_*.sh
for name in api tunnel; do
  label="org.depremrisk.$name"; plist=~/Library/LaunchAgents/$label.plist
  cat > "$plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$label</string>
  <key>ProgramArguments</key><array><string>$DIR/run_$name.sh</string></array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>5</integer>
  <key>StandardOutPath</key><string>$DIR/logs/$name.out.log</string>
  <key>StandardErrorPath</key><string>$DIR/logs/$name.err.log</string>
  <key>EnvironmentVariables</key><dict><key>PATH</key><string>/opt/homebrew/bin:/usr/bin:/bin</string></dict>
</dict></plist>
PLIST
  launchctl bootout gui/$(id -u)/$label 2>/dev/null || true
  launchctl bootstrap gui/$(id -u) "$plist"
done
echo "Kuruldu. Durum: launchctl print gui/$(id -u)/org.depremrisk.api | grep state"
