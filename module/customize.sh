#!/system/bin/sh
# KernelSU installer hook: create the config folder on first install.
mkdir -p /data/adb/nostos
if [ ! -f /data/adb/nostos/nostos.conf ]; then
  cat > /data/adb/nostos/nostos.conf <<'CONF'
# Nostos module settings
HOUR=3
MINUTE=0
KEEP=3
# LIST="com.whatsapp com.telegram.messenger"   # leave empty for all user apps
CONF
fi
ui_print "- Nostos auto backup installed"
ui_print "- Edit /data/adb/nostos/nostos.conf to change the hour or the app list"
