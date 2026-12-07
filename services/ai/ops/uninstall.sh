#!/bin/zsh
for name in api tunnel; do
  launchctl bootout gui/$(id -u)/org.depremrisk.$name 2>/dev/null
  rm -f ~/Library/LaunchAgents/org.depremrisk.$name.plist
done
echo "Kaldırıldı."
