base=%BASE%
for id in %IDS%; do
m="$base/adb/modules/$id"; u="$base/adb/modules_update/$id"
echo "@$id"
[ -d "$m" ] && echo present
[ -e "$m/disable" ] && echo disabled
[ -e "$m/remove" ] && echo remove
[ -d "$u" ] && echo pending
[ -f "$m/module.prop" ] && { cat "$m/module.prop"; echo; } | sed 's/^/prop:/'
[ -f "$u/module.prop" ] && { cat "$u/module.prop"; echo; } | sed 's/^/pprop:/'
done
for d in "$base"/misc/hide_my_applist_*; do
[ -f "$d/config.json" ] || [ -f "$d/status.json" ] || continue
echo "hma:$d"
if [ -f "$d/config.json" ]; then echo hmaconfig:yes; else echo hmaconfig:no; fi
[ -f "$d/status.json" ] && { cat "$d/status.json"; echo; } | sed 's/^/hmastatus:/'
done
true
