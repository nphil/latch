#!/system/bin/sh
# Hardware bridge worker (part of module rootmanager_helper). POSIX sh, runs as root, started by service.sh.
#
# Watches the USB bus for the devices the app lists (config below) and, for each one while it is plugged in:
#   * frees its interfaces from serial kernel drivers (cdc_acm, ftdi_sio, ...) so a browser can claim them,
#   * keeps USB autosuspend off (power/control = on),
#   * once the first listed device arrives, keeps the chosen browsers out of the background limits and the
#     screen awake, and puts everything back when the last one leaves.
# It never touches interfaces of other classes (keyboards, storage, audio, network, hubs) or drivers outside
# the allowlist. Every attach and detach (hubs excepted) goes to the event log the app shows.
#
# Files, all under $DIR (/data/system/hwbridge, owned by the system process so the hooks can read them):
#   config   written by the app: `browsers=pkg,pkg` and one `<kind>=<pattern>,...` line per device type that
#            is on. Patterns: vvvv:pppp, vvvv:*, class:cc/ss/pp. No config: nothing is listed.
#   active   written here: one `vid:pid` line per listed device plugged in now; empty when none.
#   events   appended here and by the hooks: time|event|vid:pid|classes|product|kind|actions
# Own state, under $STATE: `saved` (what keep-alive changed, so it can be undone, also after a crash).
#
# Test overrides: BR_SYS BR_DIR BR_STATE BR_PROC BR_PARENT BR_IDLE BR_FAST BR_TICKS BR_CMD BR_SETTINGS BR_AM.

SYS=${BR_SYS:-/sys}
DIR=${BR_DIR:-/data/system/hwbridge}
STATE=${BR_STATE:-/data/adb/rootmanager/bridge}
PROC=${BR_PROC:-/proc}
PARENT=${BR_PARENT:-$PPID}
IDLE=${BR_IDLE:-1}
FAST=${BR_FAST:-0.2}
TICKS=${BR_TICKS:-0}
CMD=${BR_CMD:-cmd}
SETTINGS=${BR_SETTINGS:-settings}
AM=${BR_AM:-am}
DEVICES=$SYS/bus/usb/devices
DRIVERS=$SYS/bus/usb/drivers
CONFIG=$DIR/config
ACTIVE=$DIR/active
EVENTS=$DIR/events
SAVED=$STATE/saved
# Kernel drivers that may be taken off an interface of a listed device. Nothing else is ever unbound.
UNBIND="cdc_acm ftdi_sio usbserial_generic cp210x ch341 pl2303"
AWAKE_MS=1800000
# How long the loop stays quick after something changed: a driver binds a moment after the device appears.
FAST_SECONDS=4

SEEN=
FREED=
ACTIVE_NOW=
FAST_UNTIL=0
KIND=
CLASSES=

now() { date +%s; }

# tmo ARGS: runs a command with a time limit when `timeout` exists.
tmo() {
	if command -v timeout > /dev/null 2>&1; then
		timeout 10 "$@"
	else
		"$@"
	fi
}

# event TYPE ID CLASSES PRODUCT KIND ACTIONS
event() {
	printf '%s|%s|%s|%s|%s|%s|%s\n' "$(now)" "$1" "$2" "$3" "$4" "$5" "$6" >> "$EVENTS" 2> /dev/null
}

trim_events() {
	if [ -f "$EVENTS" ] && [ "$(wc -l < "$EVENTS")" -gt 400 ]; then
		tail -n 200 "$EVENTS" > "$STATE/events.tmp" 2> /dev/null && cat "$STATE/events.tmp" > "$EVENTS" 2> /dev/null
		rm -f "$STATE/events.tmp"
	fi
}

# classes_of DEVDIR NAME: sets CLASSES to the `cc/ss/pp` of each interface, space separated.
classes_of() {
	CLASSES=
	for _i in "$1/$2":*; do
		[ -d "$_i" ] || continue
		_c= _s= _p=
		read -r _c < "$_i/bInterfaceClass" 2> /dev/null
		read -r _s < "$_i/bInterfaceSubClass" 2> /dev/null
		read -r _p < "$_i/bInterfaceProtocol" 2> /dev/null
		CLASSES="$CLASSES $_c/$_s/$_p"
	done
	CLASSES=${CLASSES# }
}

# match ID: sets KIND to the config group that lists the device (ID is vid:pid, CLASSES is set), else empty.
match() {
	KIND=
	[ -r "$CONFIG" ] || return 0
	_vid=${1%:*}
	while IFS= read -r _line || [ -n "$_line" ]; do
		case $_line in '' | '#'* | browsers=*) continue ;; esac
		_group=${_line%%=*}
		_rest=${_line#*=},
		while [ "$_rest" != "" ] && [ "$_rest" != , ]; do
			_pat=${_rest%%,*}
			_rest=${_rest#*,}
			case $_pat in
				class:*) case " $CLASSES " in *" ${_pat#class:} "*) KIND=$_group; return 0 ;; esac ;;
				"$1") KIND=$_group; return 0 ;;
				"$_vid":\*) KIND=$_group; return 0 ;;
			esac
		done
	done < "$CONFIG"
	return 0
}

browsers() {
	[ -r "$CONFIG" ] || return 0
	while IFS= read -r _line || [ -n "$_line" ]; do
		case $_line in browsers=*) printf '%s\n' "${_line#browsers=}" | tr ',' ' '; return 0 ;; esac
	done < "$CONFIG"
}

# free_interfaces DEVDIR NAME ID KIND: takes allowlisted kernel drivers off the device's interfaces.
free_interfaces() {
	for _i in "$1/$2":*; do
		[ -L "$_i/driver" ] || continue
		_t=$(readlink "$_i/driver")
		_drv=${_t##*/}
		case " $UNBIND " in
			*" $_drv "*)
				case " $FREED " in *" ${_i##*/} "*) continue ;; esac
				if [ -w "$DRIVERS/$_drv/unbind" ] && printf '%s' "${_i##*/}" > "$DRIVERS/$_drv/unbind" 2> /dev/null; then
					FREED="$FREED ${_i##*/}"
					event hook "$3" "" "" "$4" "unbind:$_drv"
				fi
				;;
		esac
	done
}

# no_autosuspend DEVDIR ID KIND
no_autosuspend() {
	_p=
	read -r _p < "$1/power/control" 2> /dev/null
	[ -w "$1/power/control" ] || return 0
	if [ "$_p" != on ]; then
		printf 'on' > "$1/power/control" 2> /dev/null && event hook "$2" "" "" "$3" "power"
	fi
}

# --- keep-alive -------------------------------------------------------------------------------------------

save() { printf '%s\n' "$1" >> "$SAVED"; }

# appop_mode PKG OP: the current mode of an app op (default, allow, ignore, deny, foreground); no record means default.
appop_mode() {
	_m=$(tmo "$CMD" appops get "$1" "$2" 2> /dev/null | head -n 1)
	_m=${_m##*: }
	_m=${_m%%[; ]*}
	case $_m in allow | ignore | deny | foreground | default) printf '%s' "$_m" ;; *) printf default ;; esac
}

bucket_name() {
	case $1 in 10) echo active ;; 20) echo working_set ;; 30) echo frequent ;; 40) echo rare ;; 45) echo restricted ;; esac
}

keepalive_on() {
	mkdir -p "$STATE" 2> /dev/null
	[ -f "$SAVED" ] || : > "$SAVED"
	for _pkg in $(browsers); do
		# Doze: on the allow list, unless it already is.
		if ! tmo "$CMD" deviceidle whitelist 2> /dev/null | grep -q ",$_pkg,"; then
			tmo "$CMD" deviceidle whitelist "+$_pkg" > /dev/null 2>&1 && save "doze|$_pkg|"
		fi
		# Background limits.
		for _op in RUN_IN_BACKGROUND RUN_ANY_IN_BACKGROUND; do
			_mode=$(appop_mode "$_pkg" "$_op")
			if [ -n "$_mode" ] && [ "$_mode" != allow ]; then
				tmo "$CMD" appops set "$_pkg" "$_op" allow > /dev/null 2>&1 && save "appop|$_pkg|$_op|$_mode"
			fi
		done
		# Standby bucket: active.
		_b=$(tmo "$AM" get-standby-bucket "$_pkg" 2> /dev/null | head -n 1)
		_b=${_b%%[!0-9]*}
		if [ -n "$_b" ] && [ "$_b" -gt 10 ] && [ -n "$(bucket_name "$_b")" ]; then
			tmo "$AM" set-standby-bucket "$_pkg" active > /dev/null 2>&1 && save "bucket|$_pkg||$_b"
		fi
	done
	# Screen: never shorter than 30 minutes while a device is plugged in.
	_t=$(tmo "$SETTINGS" get system screen_off_timeout 2> /dev/null | head -n 1)
	case $_t in '' | *[!0-9]*) ;; *)
		if [ "$_t" -lt "$AWAKE_MS" ]; then
			tmo "$SETTINGS" put system screen_off_timeout "$AWAKE_MS" > /dev/null 2>&1 && save "screen||$AWAKE_MS|$_t"
		fi
		;;
	esac
}

# keepalive_off: puts back what keepalive_on changed. Safe to run when nothing was saved.
keepalive_off() {
	[ -s "$SAVED" ] || { rm -f "$SAVED"; return 0; }
	while IFS='|' read -r _kind _pkg _arg _old || [ -n "$_kind" ]; do
		case $_kind in
			doze) tmo "$CMD" deviceidle whitelist "-$_pkg" > /dev/null 2>&1 ;;
			appop) tmo "$CMD" appops set "$_pkg" "$_arg" "$_old" > /dev/null 2>&1 ;;
			bucket) _n=$(bucket_name "$_old"); [ -n "$_n" ] && tmo "$AM" set-standby-bucket "$_pkg" "$_n" > /dev/null 2>&1 ;;
			screen)
				# Only if the user has not changed it meanwhile.
				_cur=$(tmo "$SETTINGS" get system screen_off_timeout 2> /dev/null | head -n 1)
				[ "$_cur" = "$_arg" ] && tmo "$SETTINGS" put system screen_off_timeout "$_old" > /dev/null 2>&1
				;;
		esac
	done < "$SAVED"
	rm -f "$SAVED"
}

# --- the loop ---------------------------------------------------------------------------------------------

set_active() {
	if [ "$1" = "$ACTIVE_NOW" ]; then return 0; fi
	_was=$ACTIVE_NOW
	ACTIVE_NOW=$1
	: > "$ACTIVE" 2> /dev/null
	for _tok in $ACTIVE_NOW; do
		printf '%s\n' "${_tok#*=}" >> "$ACTIVE" 2> /dev/null
	done
	chmod 644 "$ACTIVE" 2> /dev/null
	if [ -z "$_was" ] && [ -n "$ACTIVE_NOW" ]; then keepalive_on; fi
	for _tok in $ACTIVE_NOW; do
		case " $_was " in *" $_tok "*) ;; *) event hook "${_tok#*=}" "" "" "" "keepalive" ;; esac
	done
	if [ -n "$_was" ] && [ -z "$ACTIVE_NOW" ]; then keepalive_off; fi
}

# scan: one pass over the bus.
scan() {
	_seen=
	_active=
	for _d in "$DEVICES"/*; do
		[ -d "$_d" ] || continue
		_n=${_d##*/}
		case $_n in usb* | *:*) continue ;; esac
		_v= _p= _k=
		read -r _v < "$_d/idVendor" 2> /dev/null
		read -r _p < "$_d/idProduct" 2> /dev/null
		read -r _k < "$_d/bDeviceClass" 2> /dev/null
		[ -n "$_v" ] && [ -n "$_p" ] || continue
		[ "$_k" = 09 ] && continue
		_id=$_v:$_p
		classes_of "$_d" "$_n"
		case " $SEEN " in
			*" $_n="*)
				;;
			*)
				if [ -z "$CLASSES" ]; then
					# Interfaces appear a moment after the device: wait a few passes for them.
					_w=$(printf '%s' "$_n" | tr -c 'A-Za-z0-9' _)
					eval "_c=\${W_$_w:-0}"
					if [ "$_c" -lt 10 ]; then
						eval "W_$_w=\$((_c + 1))"
						FAST_UNTIL=$(($(now) + FAST_SECONDS))
						continue
					fi
				fi
				;;
		esac
		match "$_id"
		_seen="$_seen $_n=$_id"
		case " $SEEN " in
			*" $_n="*) ;;
			*)
				_name=
				read -r _name < "$_d/product" 2> /dev/null
				_name=$(printf '%s' "$_name" | tr -d '|\r' | tr -cd '[:print:]')
				event attach "$_id" "$(printf '%s' "$CLASSES" | tr ' ' ',')" "$_name" "$KIND" ""
				trim_events
				FAST_UNTIL=$(($(now) + FAST_SECONDS))
				;;
		esac
		if [ -n "$KIND" ]; then
			_active="$_active $_n=$_id"
			no_autosuspend "$_d" "$_id" "$KIND"
			# New device or a recent change: drivers bind a moment after the device shows up.
			if [ "$(now)" -le "$FAST_UNTIL" ]; then free_interfaces "$_d" "$_n" "$_id" "$KIND"; fi
		fi
	done
	for _tok in $SEEN; do
		case " $_seen " in
			*" $_tok "*) ;;
			*)
				event detach "${_tok#*=}" "" "" "" ""
				FAST_UNTIL=$(($(now) + FAST_SECONDS))
				;;
		esac
	done
	SEEN=$_seen
	[ -n "$SEEN" ] || FREED=
	set_active "${_active# }"
}

main() {
	mkdir -p "$DIR" "$STATE" 2> /dev/null
	chown 1000:1000 "$DIR" 2> /dev/null
	chmod 755 "$DIR" 2> /dev/null
	# After a crash or a reboot with a device plugged in: put back whatever an earlier run changed.
	keepalive_off
	: > "$ACTIVE" 2> /dev/null
	chmod 644 "$ACTIVE" 2> /dev/null
	_loops=0
	while [ -d "$PROC/$PARENT" ]; do
		scan
		_loops=$((_loops + 1))
		if [ "$TICKS" -gt 0 ] && [ "$_loops" -ge "$TICKS" ]; then break; fi
		if [ "$(now)" -le "$FAST_UNTIL" ]; then sleep "$FAST"; else sleep "$IDLE"; fi
	done
	keepalive_off
	: > "$ACTIVE" 2> /dev/null
}

if [ -z "${BR_LIB_ONLY:-}" ]; then
	main
fi
