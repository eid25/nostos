#!/system/bin/sh
# KernelSU runs this at boot as root. It waits for the configured hour,
# runs one backup pass, then waits for the next day.
MODDIR=${0%/*}
CONF=/data/adb/nostos/nostos.conf
HOUR=3
MINUTE=0

# Give the system a moment to finish booting.
sleep 60

while true; do
  [ -f "$CONF" ] && . "$CONF"
  NOW=$(date +%s)
  TARGET=$(date -d "$(date +%Y-%m-%d) $HOUR:$MINUTE:00" +%s 2>/dev/null)
  if [ -z "$TARGET" ]; then
    # toybox date has no -d on some ROMs: fall back to a simple hour compare
    CURH=$(date +%H)
    CURM=$(date +%M)
    if [ "$CURH" = "$HOUR" ] && [ "$CURM" -lt 5 ]; then
      sh "$MODDIR/backup.sh"
      sleep 300
    fi
    sleep 600
    continue
  fi
  [ "$TARGET" -le "$NOW" ] && TARGET=$((TARGET + 86400))
  WAIT=$((TARGET - NOW))
  sleep "$WAIT"
  sh "$MODDIR/backup.sh"
  sleep 120
done
