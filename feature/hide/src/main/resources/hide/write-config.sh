# Replaces HMA-OSS's config.json with the file written next to it, in place (same inode), so the
# service's file watcher keeps working and the owner and SELinux label stay as they are.
# Exit codes: 3 config changed since it was read, 4 config missing, 5 backup failed,
# 6 new file damaged, 7 write failed (old config restored), 8 read-back differs (old config restored).
d=%DIR%
c="$d/config.json"; e="$d/config.json.edit"; p="$d/config.json.edit.prev"; b="$d/config.json.pre-edit.bak"
sha() { sha256sum < "$1" | cut -d' ' -f1; }
[ -f "$c" ] || exit 4
[ "$(sha "$c")" = %OLDSHA% ] || exit 3
[ -f "$b" ] || cp -p "$c" "$b" || exit 5
cat > "$e" <<'%MARK%'
%JSON%
%MARK%
[ "$(sha "$e")" = %NEWSHA% ] || { rm -f "$e"; exit 6; }
cp -p "$c" "$p" || { rm -f "$e"; exit 5; }
cat "$e" > "$c" || { cat "$p" > "$c"; rm -f "$e" "$p"; exit 7; }
cmp -s "$e" "$c" || { cat "$p" > "$c"; rm -f "$e" "$p"; exit 8; }
rm -f "$e" "$p"
exit 0
