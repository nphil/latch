#!/usr/bin/env bash
# On-device end-to-end test of the app's update pipeline (Updates tab, Update, Update all, failure path)
# over Termux sshd, ONE ssh call. Needs the tablet awake and unlocked (exit 3 otherwise).
#
#   tools/e2e-update.sh [--app-pkg net.nateshome.rootmanager]
#
# Fixtures: branch `e2e-fixtures` of the app's GitHub repo (brand.properties: repo), folder e2e/ (three harmless dummy modules
# rm_update_probe, rm_update_probe2, rm_update_probe3). The v1 zips are fetched here and sent over stdin;
# the tablet's app fetches the v2 zips itself from raw.githubusercontent.com, as it would for real.
#
# Remote WRITES (each printed first as "[e2e] WRITE: ..."): files under /data/local/tmp/rme2e and the
# Termux staging dir ~/rme2e-in; `magisk --install-module` of the probe v1 zips; removal of
# /data/adb/modules_update/<probe id> and /data/adb/modules/<probe id> and of the app's cached download
# files for those ids only (ids: rm_update_probe, rm_update_probe2, rm_update_probe3). The app itself
# writes while it installs (that is what is tested). Never reboots, never changes settings, never
# touches bootloader, recovery or boot images. A trap removes the probes at the end, pass or fail.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KEY="${HOME}/.ssh/cody_xiaomipad"
KNOWN="${HOME}/.ssh/known_hosts_xiaomipad"
HOST=u0_a350@192.168.1.35
APPPKG=net.nateshome.rootmanager
RAW=https://raw.githubusercontent.com/$(sed -n "s/^repo=//p" "$(cd "$(dirname "$0")/.." && pwd)/brand/brand.properties")/e2e-fixtures/e2e

while [[ $# -gt 0 ]]; do
  case $1 in
    --app-pkg) APPPKG=${2:?}; shift 2 ;;
    *) echo "usage: $0 [--app-pkg <package>]" >&2; exit 2 ;;
  esac
done
[[ $APPPKG =~ ^[A-Za-z0-9._]+$ ]] || { echo "bad package name" >&2; exit 2; }

STAMP=$(date +%Y%m%d-%H%M%S)
OUT="$ROOT/fixtures-private/checks/e2e-update/$STAMP"
mkdir -p "$OUT"
STAGE=$(mktemp -d "${CODY_SCRATCH:-${TMPDIR:-/tmp}}/e2eupd.XXXXXX")
trap 'rm -rf "$STAGE"' EXIT

SSH=(ssh -i "$KEY" -p 8022 -o "UserKnownHostsFile=$KNOWN" -o BatchMode=yes -o ConnectTimeout=15 -o ServerAliveInterval=15 -o ServerAliveCountMax=4)

# ---- v1 zips go in over stdin ----
for z in rm_update_probe-v1 rm_update_probe2-v1 rm_update_probe3-v1; do
  curl -fsS --max-time 60 -o "$STAGE/$z.zip" "$RAW/$z.zip" || { echo "cannot fetch $RAW/$z.zip" >&2; exit 1; }
done

# ---- remote script (runs as root on the tablet) ----
{
  printf 'APPPKG=%q\n' "$APPPKG"
  cat <<'REMOTE_EOF'
IN=$1
exec 3>&1 1>&2   # fd 3 carries the result tar; everything else goes to stderr
W=/data/local/tmp/rme2e
OUT=$W/out
AUDIT=/data/data/$APPPKG/files/audit.log
CACHE=/data/data/$APPPKG/cache/discover
IDS="rm_update_probe rm_update_probe2 rm_update_probe3"
N1="RM Update Probe"; N2="RM Update Probe 2"; N3="RM Update Probe 3"
RES=$OUT/results.tsv
say() { echo "[e2e] $*" >&2; }
wr() { echo "[e2e] WRITE: $*" >&2; }
rd() { timeout 20 nsenter -t 1 -m -- "$@"; }

rm -rf "$W"; mkdir -p "$OUT/screens" "$OUT/ui"
: > "$RES"
pass() { printf 'PASS\t%s\t%s\n' "$1" "${2:-}" >> "$RES"; say "PASS $1 ${2:-}"; }
fail() { printf 'FAIL\t%s\t%s\n' "$1" "${2:-}" >> "$RES"; say "FAIL $1 ${2:-}"; }
skip() { printf 'SKIP\t%s\t%s\n' "$1" "${2:-}" >> "$RES"; say "SKIP $1 ${2:-}"; }
check() { # name cond-result(0=ok) detail
  if [ "$2" -eq 0 ]; then pass "$1" "${3:-}"; else fail "$1" "${3:-}"; fi
}

cleanup_ids() {
  for id in "$@"; do
    case "$id" in rm_update_probe|rm_update_probe2|rm_update_probe3) ;; *) say "refusing to remove $id"; continue ;; esac
    wr "rm -rf /data/adb/modules_update/$id /data/adb/modules/$id and cached downloads for $id"
    rm -rf "/data/adb/modules_update/$id" "/data/adb/modules/$id"
    rd sh -c "rm -f '$CACHE'/${id}-* '$CACHE'/${id}_* '$CACHE'/*${id}-v*.zip*" 2>/dev/null || true
  done
}
finish() {
  rc=$?
  trap - EXIT
  cleanup_ids $IDS
  {
    echo "--- final state ---"
    ls -la /data/adb/modules_update /data/adb/modules 2>&1 | grep -F rm_update_probe || echo "no rm_update_probe* dirs left"
  } > "$OUT/final-state.txt" 2>&1
  cat "$OUT/final-state.txt" >&2
  tar -cf - -C "$OUT" . >&3
  exit $rc
}
trap finish EXIT

# ---- UI helpers ----
dump_ui() { timeout 25 uiautomator dump --windows "$W/ui.xml" >/dev/null 2>&1 || timeout 25 uiautomator dump "$W/ui.xml" >/dev/null 2>&1 || true; }
bounds_of() { # exact text or content-desc
  sed 's/<node/\n<node/g' "$W/ui.xml" | grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" | head -n1 |
    sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p'
}
present() { sed 's/<node/\n<node/g' "$W/ui.xml" | grep -qF -e "text=\"$1\"" -e "content-desc=\"$1\""; }
present_re() { sed 's/<node/\n<node/g' "$W/ui.xml" | grep -qE "(text|content-desc)=\"[^\"]*$1[^\"]*\""; }
wait_node() { # label seconds   -> 0 when found (ui.xml holds that dump)
  _t=0
  while :; do
    dump_ui
    if present "$1"; then return 0; fi
    _t=$((_t + 2)); [ "$_t" -le "$2" ] || return 1
    sleep 2
  done
}
wait_gone() { # label seconds
  _t=0
  while :; do
    dump_ui
    if ! present "$1"; then return 0; fi
    _t=$((_t + 2)); [ "$_t" -le "$2" ] || return 1
    sleep 2
  done
}
tap_node() { # label seconds
  wait_node "$1" "${2:-12}" || { say "no node '$1'"; return 1; }
  set -- $(bounds_of "$1")
  [ -n "${1:-}" ] || return 1
  input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
shot() { timeout 20 screencap -p "$OUT/screens/$1.png" || true; dump_ui; cp "$W/ui.xml" "$OUT/ui/$1.xml" 2>/dev/null || true; }
open_link() { am start -W -a android.intent.action.VIEW -d "rootmanager://$1" "$APPPKG" >/dev/null 2>&1 || am start -W -a android.intent.action.VIEW -d "rootmanager://$1" >/dev/null 2>&1 || true; sleep 2; }
texts_of_ui() { sed 's/<node/\n<node/g' "$W/ui.xml" | grep -oE '(text|content-desc)="[^"]+"' | sed 's/^[a-z-]*="//; s/"$//'; }

# ---- module helpers ----
vcode() { sed -n 's/^versionCode=//p' "$1/module.prop" 2>/dev/null | head -n1; }
audit_count() { # module id -> count of "install module" entries
  n=$(rd cat "$AUDIT" 2>/dev/null | grep -F '"action":"install module"' | grep -cF "\"target\":\"$1\"" || true)
  echo "${n:-0}"
}
cache_files() { rd sh -c "ls -1 '$CACHE' 2>/dev/null | grep -F '$1' | grep -v '\\.id\$'" 2>/dev/null || true; }
seed_v1() { # id zip
  cleanup_ids "$1"
  wr "magisk --install-module $2  (lands in /data/adb/modules_update as installed, reboot pending)"
  timeout 90 magisk --install-module "$W/$2" > "$OUT/seed-$1.txt" 2>&1 || say "seed $1 returned non-zero"
  [ "$(vcode /data/adb/modules_update/$1)" = 1 ]
}

# ---- (a) preconditions ----
wr "files under $W"
for f in rm_update_probe-v1.zip rm_update_probe2-v1.zip rm_update_probe3-v1.zip; do cp "$IN/$f" "$W/$f"; done
chmod 644 "$W"/*.zip
{
  echo "model=$(getprop ro.product.model)"
  echo "android=$(getprop ro.build.version.release) sdk=$(getprop ro.build.version.sdk)"
  echo "magisk=$(magisk -v 2>&1 | head -n1)"
} > "$OUT/device.txt"
cat "$OUT/device.txt" >&2

wake=$(dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*' || true)
lockst=$(dumpsys window 2>/dev/null | grep -iE 'mDreamingLockscreen=true|isKeyguardShowing=true|mShowingLockscreen=true|keyguardShowing=true' | head -n1 || true)
if [ "$wake" != "mWakefulness=Awake" ] || [ -n "$lockst" ]; then
  fail "A1 screen awake and unlocked" "wake='$wake' lock='$lockst'"
  say "PRECONDITION: unlock the tablet and keep the screen on, then run again."
  exit 3
fi
pass "A1 screen awake and unlocked"
if ! pm list packages "$APPPKG" | grep -qx "package:$APPPKG"; then
  fail "A2 app installed" "$APPPKG missing"; exit 3
fi
APPVC=$(dumpsys package "$APPPKG" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -n1)
pass "A2 app installed" "$APPPKG versionCode=$APPVC"
input keyevent KEYCODE_WAKEUP

# clean start, then seed both probes at v1
cleanup_ids $IDS
seed_v1 rm_update_probe rm_update_probe-v1.zip; check "B1 probe1 v1 seeded (modules_update)" $? "versionCode=$(vcode /data/adb/modules_update/rm_update_probe)"
seed_v1 rm_update_probe2 rm_update_probe2-v1.zip; check "B2 probe2 v1 seeded (modules_update)" $? "versionCode=$(vcode /data/adb/modules_update/rm_update_probe2)"
A1_0=$(audit_count rm_update_probe); A2_0=$(audit_count rm_update_probe2); A3_0=$(audit_count rm_update_probe3)
say "audit baseline install-module entries: p1=$A1_0 p2=$A2_0 p3=$A3_0"

# ---- (c) Updates tab offers both ----
open_link discover/updates
tap_node "Check now" 15 || skip "C0 Check now button" "not found; relying on auto refresh"
if wait_node "Update $N1" 90; then c1=0; else c1=1; fi
wait_node "Update $N2" 20 && c2=0 || c2=1
shot c-updates-offered
check "C1 probe1 offered on Updates" $c1 "button 'Update $N1'"
check "C2 probe2 offered on Updates" $c2 "button 'Update $N2'"
[ "$c1" = 0 ] || { say "cannot continue without the offer"; exit 1; }

# ---- (d) single Update on probe 1 ----
tap_node "Update $N1" 10; check "D0 tapped Update probe1" $?
if tap_node "View" 12; then
  sleep 2
  _t=0; got=1
  while [ "$_t" -lt 90 ]; do
    dump_ui
    if present "Reboot to apply" || present "Installed"; then got=0; break; fi
    if present_re "failed"; then break; fi
    _t=$((_t + 3)); sleep 3
  done
  shot d-console
  check "D1 console result card (Installed / Reboot to apply)" $got
  tap_node "Close" 8 || input keyevent KEYCODE_BACK
  sleep 2
else
  skip "D1 console result card" "snackbar 'View' not caught; install runs in background"
fi
# wait for the file whatever the UI did
_t=0; while [ "$_t" -lt 90 ] && [ "$(vcode /data/adb/modules_update/rm_update_probe)" != 2 ]; do sleep 3; _t=$((_t + 3)); done
[ "$(vcode /data/adb/modules_update/rm_update_probe)" = 2 ]; check "D2 modules_update/rm_update_probe/module.prop versionCode=2" $? "now $(vcode /data/adb/modules_update/rm_update_probe)"
sleep 4
dump_ui
if present "Check now"; then
  onupd=0
else
  onupd=1; open_link discover/updates; sleep 2; dump_ui
fi
shot d-updates-after
present "Update $N1" && g=1 || g=0
check "D3 probe1 row gone from Updates (no manual refresh)" "$g" "stayed on Updates after Close: $([ $onupd = 0 ] && echo yes || echo no, reopened link)"
present "Update $N2" && check "D3b probe2 row still offered" 0 || check "D3b probe2 row still offered" 1
if present "Reboot to apply: $N1" || present_re "Reboot to apply"; then pass "D4 Updates shows Reboot to apply banner"; else fail "D4 Updates shows Reboot to apply banner"; fi
open_link modules; sleep 3; shot d-modules
present "Reboot to apply" && check "D5 Modules shows Reboot to apply" 0 || check "D5 Modules shows Reboot to apply" 1
c=$(audit_count rm_update_probe); [ "$c" -eq $((A1_0 + 1)) ]; check "D6 audit: exactly ONE install for probe1" $? "entries $A1_0 -> $c"
cf=$(cache_files rm_update_probe-); n=$(printf '%s' "$cf" | grep -c . || true)
[ "$n" -le 1 ]; check "D7 at most one cached download of probe1" $? "files=$n"
m1=$(rd stat -c %Y "$CACHE/$(printf '%s' "$cf" | head -n1)" 2>/dev/null || echo none)
open_link discover/updates; tap_node "Check now" 10 || true; sleep 8; shot d-updates-reopened
present "Update $N1" && g=1 || g=0
check "D8 reopen + Check now does not offer probe1 again" "$g"
c=$(audit_count rm_update_probe); [ "$c" -eq $((A1_0 + 1)) ]; check "D9 audit still ONE install after reopen" $? "entries=$c"
m2=$(rd stat -c %Y "$CACHE/$(printf '%s' "$cf" | head -n1)" 2>/dev/null || echo none)
[ "$m1" = "$m2" ]; check "D10 cached zip not re-downloaded (mtime unchanged)" $? "$m1 / $m2"

# ---- (e) Update all: probe1 back to v1 plus probe2 ----
seed_v1 rm_update_probe rm_update_probe-v1.zip; check "E0 probe1 re-seeded v1" $?
open_link discover/updates; tap_node "Check now" 10 || true
wait_node "Update $N1" 60 && e1=0 || e1=1; wait_node "Update $N2" 10 && e2=0 || e2=1
shot e-before-update-all
check "E1 both probes offered again" $((e1 + e2))
NUPD=$(texts_of_ui | grep -E '^Update ' | grep -vx 'Update all' | sort -u | grep -c . || true)
say "NOTE: Update all installs every offered update ($NUPD rows), also real modules, as reboot pending"
P1_0=$(audit_count rm_update_probe); P2_0=$(audit_count rm_update_probe2)
tap_node "Update all" 10; check "E2 tapped Update all" $?
if tap_node "View" 15; then
  sleep 2
  _t=0; got=1
  while [ "$_t" -lt 150 ]; do
    dump_ui
    if present_re "[0-9]* updated"; then got=0; break; fi
    if present_re "failed"; then break; fi
    _t=$((_t + 3)); sleep 3
  done
  shot e-console
  s=$(texts_of_ui | grep -cE '^[0-9]+ updated' || true)
  check "E3 console summary line shown" $got "$(texts_of_ui | grep -E '^[0-9]+ updated' | head -n1)"
  [ "$s" -eq 1 ]; check "E4 exactly one summary line" $? "count=$s"
  texts_of_ui | grep -qx "$NUPD updated, reboot to apply"; check "E5 summary reads '$NUPD updated, reboot to apply' (one per offered row)" $?
  tap_node "Close" 8 || input keyevent KEYCODE_BACK
  sleep 2
else
  skip "E3-E5 console summary" "snackbar 'View' not caught"
fi
_t=0; while [ "$_t" -lt 120 ] && { [ "$(vcode /data/adb/modules_update/rm_update_probe)" != 2 ] || [ "$(vcode /data/adb/modules_update/rm_update_probe2)" != 2 ]; }; do sleep 3; _t=$((_t + 3)); done
[ "$(vcode /data/adb/modules_update/rm_update_probe)" = 2 ] && [ "$(vcode /data/adb/modules_update/rm_update_probe2)" = 2 ]; check "E6 both modules_update copies at versionCode=2" $?
sleep 4; dump_ui
present "Check now" || { open_link discover/updates; sleep 2; dump_ui; }
shot e-updates-after
if present "Update $N1" || present "Update $N2"; then fail "E7 both rows gone from Updates"; else pass "E7 both rows gone from Updates"; fi
c1=$(audit_count rm_update_probe); c2=$(audit_count rm_update_probe2)
[ "$c1" -eq $((P1_0 + 1)) ] && [ "$c2" -eq $((P2_0 + 1)) ]; check "E8 audit: one install each" $? "p1 $P1_0->$c1 p2 $P2_0->$c2"
for id in rm_update_probe rm_update_probe2; do
  n=$(cache_files "$id-" | grep -c . || true); [ "$n" -le 1 ]; check "E9 one cached download for $id" $? "files=$n"
done

# ---- (f) failure path: probe3 whose updateJson zipUrl is a 404 ----
cleanup_ids rm_update_probe rm_update_probe2
seed_v1 rm_update_probe3 rm_update_probe3-v1.zip; check "F0 probe3 v1 seeded" $?
open_link discover/updates; tap_node "Check now" 10 || true
wait_node "Update $N3" 90 && f1=0 || f1=1
check "F1 probe3 offered" $f1
if [ "$f1" = 0 ]; then
  tap_node "Update $N3" 10
  wait_node "Try again $N3" 90 && f2=0 || f2=1
  shot f-failed
  check "F2 'Try again $N3' button shown" $f2
  texts_of_ui > "$OUT/f-failed-texts.txt"
  if grep -qiE 'fail|404|not found|could not|http|error|reach' "$OUT/f-failed-texts.txt"; then
    pass "F3 failure reason text shown" "$(grep -iE 'fail|404|not found|could not|http|error|reach' "$OUT/f-failed-texts.txt" | head -n1)"
  else fail "F3 failure reason text shown" "see f-failed-texts.txt"; fi
  [ "$(vcode /data/adb/modules_update/rm_update_probe3)" = 1 ]; check "F4 nothing half-installed (probe3 still versionCode=1)" $? "now $(vcode /data/adb/modules_update/rm_update_probe3)"
  c=$(audit_count rm_update_probe3); [ "$c" -eq "$A3_0" ]; check "F5 no install recorded in audit for probe3" $? "entries $A3_0 -> $c"
  [ "$(vcode /data/adb/modules/rm_update_probe3)" != 2 ]; check "F6 no v2 in live /data/adb/modules/rm_update_probe3 (Magisk keeps the v1 dir with an update flag)" $? "live=$(vcode /data/adb/modules/rm_update_probe3)"
  n=$(cache_files rm_update_probe3- | grep -c . || true); echo "cached probe3 files: $n" >> "$OUT/final-state.txt"
  [ "$n" -eq 0 ]; check "F7 no leftover download for probe3" $? "files=$n"
fi
say "done"
REMOTE_EOF
} > "$STAGE/run.sh"

echo "[e2e] announcement: this run installs three dummy modules (rm_update_probe*) as 'reboot pending', lets the app update them, and removes them again. No reboot, no settings change." >&2

set +e
# shellcheck disable=SC2016  # the remote Termux shell must expand $HOME
tar -cf - -C "$STAGE" . | timeout 1500 "${SSH[@]}" "$HOST" \
  'IN="$HOME/rme2e-in"; rm -rf "$IN"; mkdir -p "$IN" && tar -xf - -C "$IN" && timeout 1400 su -c "sh \"$IN/run.sh\" \"$IN\"" ; rm -rf "$IN"' \
  > "$STAGE/result.tar"
rc=$?
set -e
tar -xf "$STAGE/result.tar" -C "$OUT" 2>/dev/null || { echo "no result tar (rc=$rc)" >&2; exit 1; }

echo
echo "RESULT  assertion"
echo "------  ---------"
if [[ -s $OUT/results.tsv ]]; then
  awk -F'\t' '{ printf "%-6s  %s%s\n", $1, $2, ($3 != "" ? "  [" $3 "]" : "") }' "$OUT/results.tsv"
fi
echo
echo "results and screenshots in $OUT"
[[ $rc -ne 3 ]] || { echo "precondition failed: unlock the tablet and rerun" >&2; exit 3; }
if grep -q '^FAIL' "$OUT/results.tsv" 2>/dev/null || [[ $rc -ne 0 ]]; then exit 1; fi
exit 0
