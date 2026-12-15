#!/usr/bin/env bash
# Tablet checkpoint over Termux sshd, ONE ssh call per run (files go in over stdin as a tar,
# results come back as a tar on stdout, announcements on stderr).
#
#   tools/tablet-check.sh <checkpoint> [--install] [--reboot]   screens via deep links
#   tools/tablet-check.sh <checkpoint> ask-cases [--reboot]     rootprobe Ask-flow cases
#   tools/tablet-check.sh <checkpoint> after-reboot             read back after the reboot
#
# Remote writes are limited to: `pm install -r` of our two APKs (--install), the Magisk policies
# row for the the app uid and the rootprobe uid (insert / delete), the helper module install
# (--install), and files under /data/local/tmp/rmcheck plus the Termux staging dir ~/rmcheck-in.
# Every write is printed before it happens. The only reboot is a plain `reboot`, after an
# announcement, and only with --reboot. Never touches bootloader, recovery, EDL or boot images.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KEY="${HOME}/.ssh/cody_xiaomipad"
KNOWN="${HOME}/.ssh/known_hosts_xiaomipad"
HOST=u0_a350@192.168.1.35

usage() { echo "usage: $0 <checkpoint> [ask-cases|after-reboot] [--install] [--reboot]" >&2; exit 2; }
[[ $# -ge 1 ]] || usage
CHECKPOINT=$1; shift
MODE=screens; INSTALL=0; REBOOT=0
for a in "$@"; do
  case $a in
    ask-cases|after-reboot) MODE=$a ;;
    --install) INSTALL=1 ;;
    --reboot) REBOOT=1 ;;
    *) usage ;;
  esac
done
[[ $CHECKPOINT =~ ^[A-Za-z0-9._-]+$ ]] || { echo "bad checkpoint name" >&2; exit 2; }
[[ $MODE == screens || $INSTALL == 0 || $MODE == ask-cases ]] || usage
[[ $MODE != after-reboot || $REBOOT == 0 ]] || usage
[[ $MODE != after-reboot || $INSTALL == 0 ]] || usage

STAMP=$(date +%Y%m%d-%H%M%S)
OUT="$ROOT/fixtures-private/checks/$CHECKPOINT/$STAMP-$MODE"
mkdir -p "$OUT"
STAGE=$(mktemp -d "${CODY_SCRATCH:-${TMPDIR:-/tmp}}/tabcheck.XXXXXX")
trap 'rm -f "$STAGE"/* && rmdir "$STAGE"' EXIT

SSH=(ssh -i "$KEY" -p 8022 -o "UserKnownHostsFile=$KNOWN" -o BatchMode=yes -o ConnectTimeout=15)

# ---- files to copy over (same connection) ----
first() { local f; f=$(find "$@" -type f 2>/dev/null | sort | head -n1); printf '%s' "$f"; }
if [[ $MODE != after-reboot ]]; then
  APP=$(first "$ROOT/app/build/outputs/apk/debug" -name '*.apk')
  PROBE=$(first "$ROOT/tools/rootprobe/build/outputs/apk/debug" -name '*.apk')
  ZIP=$(first "$ROOT/feature/ask/build" -name 'rootmanager_helper.zip')
  if [[ $INSTALL == 1 || $MODE == ask-cases ]]; then
    [[ -n $PROBE ]] || { echo "missing rootprobe debug APK" >&2; exit 1; }
  fi
  if [[ $INSTALL == 1 ]]; then
    [[ -n $APP ]] || { echo "missing app debug APK" >&2; exit 1; }
    [[ -n $ZIP ]] || { echo "missing helper zip under feature/ask/build" >&2; exit 1; }
  fi
  [[ -z $APP ]] || cp "$APP" "$STAGE/app.apk"
  [[ -z $PROBE ]] || cp "$PROBE" "$STAGE/probe.apk"
  [[ -z $ZIP ]] || cp "$ZIP" "$STAGE/helper.zip"
fi

# ---- remote script (runs as root) ----
{
  printf 'MODE=%q\nINSTALL=%q\nREBOOT=%q\nAPPPKG=%q\n' "$MODE" "$INSTALL" "$REBOOT" "${APPPKG:-net.nateshome.rootmanager}"
  cat <<'REMOTE_EOF'
IN=$1
W=/data/local/tmp/rmcheck
OUT=$W/out
# APPPKG comes from the local side: net.nateshome.rootmanager (release) or APPPKG=net.nateshome.rootmanager.debug
PROBEPKG=net.nateshome.rootmanager.probe
say() { echo "[tablet-check] $*" >&2; }
write_note() { echo "[tablet-check] WRITE: $*" >&2; }

rm -rf "$W"            # our own scratch dir only
mkdir -p "$OUT/screens"
for f in app.apk probe.apk helper.zip; do
  if [ -f "$IN/$f" ]; then cp "$IN/$f" "$W/$f"; fi
done
chmod 644 "$W"/*.apk "$W"/*.zip 2>/dev/null || true

# read-only facts
{
  echo "model=$(getprop ro.product.model)"
  echo "device=$(getprop ro.product.device)"
  echo "slot=$(getprop ro.boot.slot_suffix)"
  echo "android=$(getprop ro.build.version.release) sdk=$(getprop ro.build.version.sdk)"
  echo "boot_completed=$(getprop sys.boot_completed)"
} > "$OUT/device.txt"
cat "$OUT/device.txt" >&2

uid_of() { pm list packages -U | sed -n "s/^package:$1 uid:\([0-9][0-9]*\).*/\1/p" | head -n1; }
policy_row() { magisk --sqlite "SELECT * FROM policies WHERE uid=$1" 2>&1; }
ensure_row() {   # uid
  cur=$(policy_row "$1")
  if [ -z "$cur" ]; then
    write_note "magisk --sqlite INSERT policies row uid=$1 policy=2 until=0"
    magisk --sqlite "INSERT INTO policies (uid,policy,until,logging,notification) VALUES($1,2,0,1,1)" >&2
  fi
  echo "policy row uid=$1: $(policy_row "$1")" | tee -a "$OUT/policies.txt" >&2
}
del_row() {      # uid
  write_note "magisk --sqlite DELETE FROM policies WHERE uid=$1"
  magisk --sqlite "DELETE FROM policies WHERE uid=$1" >&2
}

dump_ui() { uiautomator dump --windows "$W/ui.xml" >/dev/null 2>&1 || uiautomator dump "$W/ui.xml" >/dev/null 2>&1 || true; }
center_of() {
  sed 's/<node/\n<node/g' "$W/ui.xml" | grep -F "text=\"$1\"" | head -n1 |
    sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p'
}
tap_text() {   # polls up to ~12 s: uiautomator only sees a window once it has focus
  _try=0
  while :; do
    dump_ui
    c=$(center_of "$1")
    [ -z "$c" ] || break
    _try=$((_try + 1))
    if [ "$_try" -ge 6 ]; then say "no node with text '$1'"; return 1; fi
    sleep 1
  done
  set -- $c
  input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
shot() { screencap -p "$OUT/screens/$1.png"; }
has_text() {
  _try=0
  while :; do
    dump_ui
    if grep -qF "text=\"$1\"" "$W/ui.xml"; then return 0; fi
    _try=$((_try + 1))
    [ "$_try" -lt 6 ] || return 1
    sleep 1
  done
}

case "$MODE" in
screens)
  if [ "$INSTALL" = 1 ]; then
    write_note "pm install -r app.apk ($APPPKG)"
    pm install -r "$W/app.apk" >&2
    write_note "pm install -r probe.apk ($PROBEPKG)"
    pm install -r "$W/probe.apk" >&2
  fi
  APPUID=$(uid_of "$APPPKG")
  if [ -z "$APPUID" ]; then say "the app is not installed (use --install)"; exit 3; fi
  echo "app uid=$APPUID" >> "$OUT/device.txt"
  ensure_row "$APPUID"
  if [ "$INSTALL" = 1 ]; then
    write_note "magisk --install-module helper.zip (rootmanager_helper)"
    magisk --install-module "$W/helper.zip" > "$OUT/helper-install.txt" 2>&1 || say "helper install returned non-zero"
  fi
  for x in home root "root/$APPUID" denylist modules modules/rootmanager_helper xposed xposed-logs xposed-settings engine-logs engine-settings sources xposed-store hide "scope/$APPPKG" discover discover/updates discover/browse engines settings setup audit ask-preview; do
    n=$(echo "$x" | tr '/' '_')
    say "deep link rootmanager://$x"
    am start -W -a android.intent.action.VIEW -d "rootmanager://$x" > "$OUT/$n.am.txt" 2>&1 || true
    sleep 3
    shot "$n"
    dump_ui; cp "$W/ui.xml" "$OUT/$n.ui.xml" 2>/dev/null || true
    dumpsys activity top | head -n 40 > "$OUT/$n.top.txt" 2>&1 || true
  done
  pid=$(pidof "$APPPKG" || true)
  echo "pid=$pid" >> "$OUT/device.txt"
  if [ -n "$pid" ]; then logcat -d --pid="$pid" > "$OUT/app.log" 2>&1 || true; fi
  logcat -d -s AndroidRuntime:E > "$OUT/crashes.log" 2>&1 || true
  ;;
ask-cases)
  if [ "$INSTALL" = 1 ]; then
    write_note "pm install -r probe.apk ($PROBEPKG)"
    pm install -r "$W/probe.apk" >&2
  fi
  PUID=$(uid_of "$PROBEPKG")
  if [ -z "$PUID" ]; then say "rootprobe not installed (use --install)"; exit 3; fi
  echo "probe uid=$PUID" >> "$OUT/device.txt"
  SUM=$OUT/ask-summary.txt; : > "$SUM"
  clear_state() {   # helper's per-uid rate-limit and remembered-deny files for the probe uid only
    write_note "rm -f /data/adb/rootmanager/asked/$PUID /data/adb/rootmanager/deny/$PUID"
    rm -f "/data/adb/rootmanager/asked/$PUID" "/data/adb/rootmanager/deny/$PUID"
  }
  run_probe() {   # name
    clear_state
    say "force-stop $APPPKG and $PROBEPKG (the app must not be running)"
    am force-stop "$APPPKG" || true
    am force-stop "$PROBEPKG" || true
    am start -n "$PROBEPKG/.ProbeActivity" >/dev/null 2>&1
    sleep 2
    tap_text "RUN SU -C ID" || echo "$1: probe button not found" >> "$SUM"
    sleep 3
    shot "$1-window"
    if has_text "Remember"; then echo "$1: ask window visible=yes" >> "$SUM"; else echo "$1: ask window visible=NO" >> "$SUM"; fi
    cp "$W/ui.xml" "$OUT/$1-window.ui.xml"
  }
  case_run() {    # name untick(0/1) label   (Remember is ticked by default)
    del_row "$PUID"
    run_probe "$1"
    if [ "$2" = 1 ]; then tap_text "Remember" || echo "$1: Remember not found" >> "$SUM"; sleep 1; fi
    t0=$(date +%s)
    tap_text "$3" || echo "$1: button '$3' not found" >> "$SUM"
    sleep 3
    shot "$1-after"
    dump_ui; cp "$W/ui.xml" "$OUT/$1-after.ui.xml"
    echo "$1: tapped '$3' at epoch $t0; row=[$(policy_row "$PUID")]" >> "$SUM"
  }
  case_run allow_this_time 1 "Allow this time"
  case_run deny_this_time 1 "Deny this time"
  case_run always_allow 0 "Always allow"
  case_run always_deny 0 "Always deny"
  # revoke: start from an always-allow grant, delete the row, the next su must ask again
  case_run revoke_setup 0 "Always allow"
  del_row "$PUID"
  echo "revoke: row after delete=[$(policy_row "$PUID")]" >> "$SUM"
  run_probe revoke_asks_again
  tap_text "Always deny" || echo "revoke_asks_again: button not found" >> "$SUM"
  sleep 3
  shot revoke_asks_again-after
  echo "revoke_asks_again: tapped Always deny; row=[$(policy_row "$PUID")] top=[$(dumpsys activity top | grep -m1 ACTIVITY)]" >> "$SUM"
  # persistent grant for the after-reboot read-back
  case_run persist 0 "Always allow"
  if [ "$REBOOT" != 1 ]; then del_row "$PUID"; fi
  clear_state
  cat "$SUM" >&2
  cat "$SUM" >&2
  ;;
after-reboot)
  PUID=$(uid_of "$PROBEPKG")
  echo "probe uid=$PUID" >> "$OUT/device.txt"
  SUM=$OUT/ask-summary.txt; : > "$SUM"
  echo "after reboot: row=[$(policy_row "$PUID")]" >> "$SUM"
  am force-stop "$PROBEPKG" || true
  am start -n "$PROBEPKG/.ProbeActivity" >/dev/null 2>&1; sleep 2
  tap_text "RUN SU -C ID" || true; sleep 3
  shot after-reboot-probe
  if has_text "Remember"; then echo "after reboot: Ask window appeared (grant did NOT survive)" >> "$SUM"; else echo "after reboot: no Ask window (grant survived)" >> "$SUM"; fi
  grep -o 'uid=[^"]*' "$W/ui.xml" | head -n1 >> "$SUM" || true
  del_row "$PUID"
  cat "$SUM" >&2
  ;;
esac

tar -cf - -C "$OUT" .
if [ "$REBOOT" = 1 ]; then
  say "REBOOTING the tablet now with a plain 'reboot' (no argument). Start Termux sshd afterwards."
  sync; sleep 2; reboot
fi
REMOTE_EOF
} > "$STAGE/run.sh"

if [[ $REBOOT == 1 ]]; then
  echo "ANNOUNCEMENT: the tablet will be rebooted (plain reboot) at the end of this run." >&2
fi

# one connection: tar in -> run as root -> tar out. Staging dir ~/rmcheck-in in Termux.
set +e
# shellcheck disable=SC2016  # the remote Termux shell must expand $HOME, not this one
tar -cf - -C "$STAGE" . | "${SSH[@]}" "$HOST" \
  'IN="$HOME/rmcheck-in"; mkdir -p "$IN" && tar -xf - -C "$IN" && su -c "sh \"$IN/run.sh\" \"$IN\""' \
  > "$STAGE/result.tar"
rc=$?
set -e
if [[ $REBOOT == 1 && $rc -ne 0 && -s $STAGE/result.tar ]]; then rc=0; fi  # ssh drops on reboot
tar -xf "$STAGE/result.tar" -C "$OUT" 2>/dev/null || { echo "no result tar (rc=$rc)" >&2; exit 1; }
[[ $rc -eq 0 ]] || echo "remote exit code $rc (partial results in $OUT)" >&2

if [[ -d $OUT/screens ]] && ls "$OUT"/screens/*.png >/dev/null 2>&1; then
  python3 "$ROOT/tools/contact-sheet.py" "$OUT/screens" "$OUT/sheet" \
    || echo "contact sheet failed (Pillow missing?)" >&2
fi
echo "results in $OUT"
