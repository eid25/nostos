#!/system/bin/sh
# One backup pass. Called by service.sh. Safe to run by hand.
CONF=/data/adb/nostos/nostos.conf
STORE=/sdcard/Nostos
KEEP=3
LIST=""

[ -f "$CONF" ] && . "$CONF"
[ -n "$STORE_OVERRIDE" ] && STORE="$STORE_OVERRIDE"
mkdir -p "$STORE" 2>/dev/null

command -v tar >/dev/null 2>&1 || { echo "nostos: no tar"; exit 1; }
command -v gzip >/dev/null 2>&1 || { echo "nostos: no gzip"; exit 1; }

# Default list: every app that has data, minus system packages.
if [ -z "$LIST" ]; then
  LIST=$(for d in /data/user/0/*; do
           [ -d "$d" ] || continue
           n=${d##*/}
           case "$n" in com.android.*|android|com.google.android.*) continue;; esac
           echo "$n"
         done)
fi

TS=$(date +%Y%m%d-%H%M%S)
for PKG in $LIST; do
  D="/data/user/0/$PKG"
  [ -d "$D" ] || continue
  DEST="$STORE/$PKG/$TS"
  mkdir -p "$DEST/apks" 2>/dev/null || continue
  UIDGID=$(stat -c '%u:%g' "$D" 2>/dev/null)
  MODE=$(stat -c '%a' "$D" 2>/dev/null)
  CTX=$(ls -Zd "$D" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)
  SIZEKB=$(du -sk "$D" 2>/dev/null | cut -f1)
  FREE=$(df -k "$STORE" 2>/dev/null | tail -1 | awk '{print $4}')
  if [ -n "$FREE" ] && [ "${SIZEKB:-0}" -gt 0 ] && [ "$FREE" -lt $((SIZEKB + 4096)) ]; then
    echo "nostos: no space for $PKG"
    rm -rf "$DEST"
    continue
  fi
  am force-stop "$PKG" >/dev/null 2>&1 || true
  tar -cf "$DEST/data.tar" -C /data/user/0 "$PKG" 2>/dev/null && gzip -1 -f "$DEST/data.tar" 2>/dev/null || { rm -rf "$DEST"; continue; }
  if [ -d "/data/user_de/0/$PKG" ]; then
    tar -cf "$DEST/user_de.tar" -C /data/user_de/0 "$PKG" 2>/dev/null && gzip -1 -f "$DEST/user_de.tar" 2>/dev/null
  fi
  CP=$(dumpsys package "$PKG" 2>/dev/null | sed -n 's/^ *codePath=//p' | head -1)
  N=0
  if [ -n "$CP" ] && [ -d "$CP" ]; then
    for f in "$CP"/*.apk; do
      [ -f "$f" ] && cp -f "$f" "$DEST/apks/$(basename "$f")" 2>/dev/null && N=$((N+1))
    done
  fi
  VER=$(dumpsys package "$PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1)
  SHA=$(sha256sum "$DEST/data.tar.gz" 2>/dev/null | cut -d' ' -f1)
  {
    echo "pkg=$PKG"
    echo "label=$PKG"
    echo "uidgid=$UIDGID"
    echo "mode=$MODE"
    echo "ctx=$CTX"
    echo "sizekb=${SIZEKB:-0}"
    echo "napks=$N"
    echo "vercode=$VER"
    echo "sha_data=$SHA"
    echo "ts=$TS"
    echo "source=ksu"
  } > "$DEST/meta.txt"
  echo "nostos: backed up $PKG ($TS)"

  # keep the newest KEEP, never touch marked ones
  n=0
  for d in $(ls -1 "$STORE/$PKG" | sort -r); do
    [ -f "$STORE/$PKG/$d/meta.txt" ] || continue
    n=$((n+1))
    [ "$n" -le "$KEEP" ] && continue
    [ -f "$STORE/$PKG/$d/PINNED" ] && continue
    [ -f "$STORE/$PKG/$d/PREUPDATE" ] && continue
    [ -f "$STORE/$PKG/$d/PRERESTORE" ] && continue
    rm -rf "$STORE/$PKG/$d"
  done
done
echo "nostos: pass done"
