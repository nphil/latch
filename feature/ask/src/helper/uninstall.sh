#!/system/bin/sh
# Module removal: drop the helper's own state. ask.conf stays so a reinstall keeps its setting.
BASE=/data/adb/rootmanager
rm -rf "$BASE/asked" "$BASE/deny" "$BASE/helper.pid" "$BASE/helper.log"
exit 0
