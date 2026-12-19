# Runs inside the engine's module installer (util_functions.sh): files are already extracted to $MODPATH.
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
set_perm "$MODPATH/bridge.sh" 0 0 0755
