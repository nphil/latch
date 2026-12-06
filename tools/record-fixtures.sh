#!/usr/bin/env bash
# Records read-only Magisk / Vector / system state from the Xiaomi pad over
# Termux sshd (root via su) into fixtures-private/<date>/.
# Writes nothing on the device: the remote script only prints to stdout.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DATE=$(date +%F)
OUT="$ROOT/fixtures-private/$DATE"
KEY="${HOME}/.ssh/cody_xiaomipad"
KNOWN="${HOME}/.ssh/known_hosts_xiaomipad"
HOST=u0_a350@192.168.1.35

mkdir -p "$OUT"
STREAM="$OUT/_stream.txt"

# Remote script: every command is read-only and its output goes to stdout only.
# Each captured command is framed as "@@FILE <name>" ... "@@RC <name> <exit>".
REMOTE=$(cat <<'REMOTE_EOF'
emit() {
  name=$1; shift
  echo "@@FILE $name"
  "$@" </dev/null 2>&1
  echo "@@RC $name $?"
}

emit magisk_v.txt magisk -v
emit magisk_V.txt magisk -V
emit magisk_c.txt magisk -c
emit magisk_path.txt magisk --path
emit magisk_denylist_ls.txt magisk --denylist ls
emit magisk_denylist_status.txt magisk --denylist status
for t in policies settings strings denylist; do
  emit "magisk_sqlite_$t.txt" magisk --sqlite "SELECT * FROM $t"
done

emit modules_ls.txt ls -la /data/adb/modules
for d in /data/adb/modules/*/; do
  [ -d "$d" ] || continue
  id=$(basename "$d")
  emit "modules/$id/module.prop" cat "$d/module.prop"
  flags=""
  for f in disable remove update skip_mount action.sh service.sh webroot; do
    if [ -e "$d/$f" ]; then flags="$flags $f=yes"; else flags="$flags $f=no"; fi
  done
  emit "modules/$id/flags.txt" echo "$flags"
done

CLI=""
for c in /data/adb/modules/*vector*/cli /data/adb/modules/*lsposed*/cli /data/adb/modules/*/cli; do
  if [ -f "$c" ]; then CLI=$c; break; fi
done
emit vector_cli_path.txt echo "${CLI:-NONE}"
if [ -n "$CLI" ]; then
  emit vector_version.txt "$CLI" -V
  emit vector_help.txt "$CLI" --help
  emit vector_status.json "$CLI" --json status
  skipped=""
  for top in modules scope config db log; do
    emit "vector_help_$top.txt" "$CLI" "$top" --help
    subs=$("$CLI" "$top" --help 2>&1 </dev/null | awk '/^Commands:/{f=1;next} f && /^  [a-z]/{print $1}')
    for s in $subs; do
      case "$top/$s" in
        scope/ls|config/get) continue ;;
      esac
      case $s in
        list|ls|show|get|info|check|stats|version|print|dump|health|status)
          emit "vector_${top}_${s}.json" "$CLI" --json "$top" "$s" ;;
        *) skipped="$skipped $top/$s" ;;
      esac
    done
  done
  for k in verbose-log status-notification; do
    emit "vector_config_get_$(echo "$k" | tr - _).json" "$CLI" --json config get "$k"
  done
  for pkg in $("$CLI" --json modules ls </dev/null 2>&1 | sed -n 's/.*"PACKAGE": "\([^"]*\)".*/\1/p'); do
    emit "vector_scope_ls_$pkg.json" "$CLI" --json scope ls "$pkg"
  done
  emit vector_skipped.txt echo "$skipped"
fi

emit packages_U.txt pm list packages -U
emit getprop_device.txt getprop ro.product.device
emit getprop_sdk.txt getprop ro.build.version.sdk
emit getprop_release.txt getprop ro.build.version.release
emit magisk_log_tail300.txt tail -n 300 /cache/magisk.log
emit magisk_log_rejected.txt grep "request rejected" /cache/magisk.log
REMOTE_EOF
)

# Run the remote script as root by feeding it on stdin.
if ! printf '%s\n' "$REMOTE" | ssh -i "$KEY" -p 8022 -o UserKnownHostsFile="$KNOWN" \
      -o BatchMode=yes -o ConnectTimeout=15 "$HOST" "su -c 'sh -s'" > "$STREAM"; then
  echo "ssh/remote run failed; see $STREAM" >&2
  exit 1
fi
if ! grep -q '^@@RC ' "$STREAM"; then
  echo "no framed output from device; su did not run the script" >&2
  exit 1
fi

# Split the framed stream into one file per command.
: > "$OUT/_exitcodes.txt"
cur=""
while IFS= read -r line || [[ -n $line ]]; do
  case $line in
    "@@FILE "*)
      cur=${line#@@FILE }
      mkdir -p "$OUT/$(dirname "$cur")"
      : > "$OUT/$cur" ;;
    "@@RC "*)
      echo "${line#@@RC }" >> "$OUT/_exitcodes.txt"
      cur="" ;;
    *)
      if [[ -n $cur ]]; then printf '%s\n' "$line" >> "$OUT/$cur"; fi ;;
  esac
done < "$STREAM"

echo "captured $(wc -l < "$OUT/_exitcodes.txt") commands into $OUT"
