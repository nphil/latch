#!/usr/bin/env bash
# Read-only check of the Hardware bridge on the tablet, over Termux sshd (one ssh call). Run it after the restart
# that follows an update. Writes nothing on the tablet.
#
#   tools/bridge-verify.sh            exit 0 when every hook is on, 1 when something is wrong, 2 when the tablet is unreachable
#
# Reads: the installed app version, /data/system/hwbridge/{alive,hooks,active,events} and the Vector module and
# framework logs for this boot.
set -uo pipefail

KEY="${HOME}/.ssh/cody_xiaomipad"
KNOWN="${HOME}/.ssh/known_hosts_xiaomipad"
HOST=u0_a350@192.168.1.35
APP=net.nateshome.rootmanager
REVISION=$(grep -o "HOOK_REVISION = [0-9]*" "$(dirname "$0")/../feature/bridge/src/main/kotlin/net/nateshome/rootmanager/feature/bridge/BridgeModel.kt" | grep -o "[0-9]*$")

out=$(ssh -i "$KEY" -p 8022 -o "UserKnownHostsFile=$KNOWN" -o BatchMode=yes -o ConnectTimeout=15 "$HOST" "su -c '
echo @@uptime; uptime
echo @@app; dumpsys package $APP 2>/dev/null | grep -E \"versionName|versionCode\" | head -n 2
echo @@alive; cat /data/system/hwbridge/alive 2>&1; echo
echo @@hooks; cat /data/system/hwbridge/hooks 2>&1
echo @@active; cat /data/system/hwbridge/active 2>&1
echo @@events; tail -n 20 /data/system/hwbridge/events 2>&1
echo @@loaded; grep -h -e \"Loaded module $APP\" /data/adb/lspd/log/modules_*.log 2>&1 | tail -n 2
echo @@crashes; grep -h \"feature.bridge.hook\" /data/adb/lspd/log/modules_*.log /data/adb/lspd/log/verbose_*.log 2>/dev/null | grep -i -E \"crashed|AbstractMethodError|NoSuchMethod|skipp\" | tail -n 10
echo @@logcat; logcat -d -s hwbridge Vector:E 2>&1 | grep -i -E \"hwbridge|bridge.hook\" | tail -n 15
echo @@end
'" 2>&1) || { echo "tablet not reachable over ssh (is Termux sshd running?)" >&2; echo "$out" >&2; exit 2; }

section() { printf '%s\n' "$out" | awk -v s="@@$1" '$0==s{p=1;next} /^@@/{p=0} p'; }

echo "== app";     section app
echo "== uptime";  section uptime
alive=$(section alive | tr -d '[:space:]')
echo "== alive (hooks started by this boot; want $REVISION): ${alive:-none}"
echo "== hooks";   section hooks
echo "== module loaded by Vector"; section loaded
echo "== hook crashes in the Vector logs (want none)"; section crashes
echo "== bridge lines in logcat"; section logcat
echo "== plugged in now"; section active
echo "== last events"; section events

bad=0
[[ $alive == "$REVISION" ]] || { echo "PROBLEM: alive is '${alive:-none}', not $REVISION: restart not done yet, or the module/scope is off" >&2; bad=1; }
hooks=$(section hooks)
for id in permission serial picker freezer greeze kill attach; do
  line=$(printf '%s\n' "$hooks" | grep "^$id|" | head -n1)
  state=${line#*|}; state=${state%%|*}
  if [[ -z $line ]]; then echo "PROBLEM: no line for hook $id" >&2; bad=1
  elif [[ $state != on ]]; then echo "PROBLEM: hook $id is $state ($line)" >&2; bad=1; fi
done
[[ -z $(section crashes) ]] || { echo "PROBLEM: the Vector logs mention a hook crash (see above)" >&2; bad=1; }
[[ $bad == 0 ]] && echo "OK: all seven hooks are on" || echo "NOT OK" >&2
exit $bad
