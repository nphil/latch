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
#            is on. Patterns: vvvv:pppp, vvvv:*, class:cc/ss/pp, and vvvv:pppp:cc/ss/pp or vvvv:*:cc/ss/pp
#            (that device or vendor, only with such an interface). No config: nothing is listed.
#   active   written here: one `vid:pid` line per listed device plugged in now; empty when none.
#   events   appended here and by the hooks: time|event|vid:pid|classes|product|kind|actions
#   listening      written here while the kernel event listener runs: the hook may wait for `ready-*`.
#   ready-BBB-DDD  written here for a listed device (bus BBB, device number DDD) once all its interfaces have
#            been probed and the serial drivers are off them. The system_server hook holds the device back from
#            apps until this file exists (at most a moment), so a browser never sees it while cdc_acm holds it.
# Own state, under $STATE: `saved` (what keep-alive changed, so it can be undone, also after a crash).
#
# Speed: a driver binds a fraction of a second after the device appears and a browser claims the device a few
# milliseconds after Android announces it, so polling cannot win. The kernel's own events do: `uevent` runs this
# script (`bridge.sh uevent`) for every kernel event, and a bind of a serial driver to a listed device is undone
# right there. The loop below stays for everything that is not urgent (attach log, power, keep-alive) and as a
# second chance for the drivers.
#
# Test overrides: BR_SYS BR_DIR BR_STATE BR_PROC BR_PARENT BR_IDLE BR_FAST BR_TICKS BR_CMD BR_SETTINGS BR_AM
# BR_UEVENT (the listener command; empty: none).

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
UNBIND="cdc_acm ftdi_sio usbserial_generic cp210x ch341 pl2303 option qcserial usb_serial_simple"
LISTENING=$DIR/listening
AWAKE_MS=1800000
# How long the loop stays quick after something changed: a driver binds a moment after the device appears.
FAST_SECONDS=4

SEEN=
# Interfaces freed and not yet seen without a driver: one "Freed" event per bind, a rebind is freed again.
FREED=
# Interfaces of listed devices held by a driver that is not ours to take, already logged.
HELD=
IN_UEVENT=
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
				*:*:*)
					# vvvv:pppp:cc/ss/pp or vvvv:*:cc/ss/pp: that device or vendor, only with such an interface.
					case " $CLASSES " in *" ${_pat##*:} "*) ;; *) continue ;; esac
					case ${_pat%:*} in "$1" | "$_vid:*") KIND=$_group; return 0 ;; esac
					;;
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
# CDC control interfaces (class 02) go first: cdc_acm holds the data interface through the control one, so
# freeing interface 0 releases both.
free_interfaces() {
	for _i in "$1/$2":*; do
		[ -d "$_i" ] || continue
		_c=
		read -r _c < "$_i/bInterfaceClass" 2> /dev/null
		[ "$_c" = 02 ] && free_one "$_i" "$3" "$4"
	done
	for _i in "$1/$2":*; do
		[ -d "$_i" ] || continue
		_c=
		read -r _c < "$_i/bInterfaceClass" 2> /dev/null
		[ "$_c" = 02 ] || free_one "$_i" "$3" "$4"
	done
}

# free_one IFDIR ID KIND: one interface. Logs the driver it took off (`unbind:<driver>@<interface>`), why it
# could not (`unbind-failed:<driver>@<interface>:<error>`) or, once, which other driver holds it (`driver:`).
free_one() {
	_if=${1##*/}
	_num=${_if##*.}
	if [ ! -L "$1/driver" ]; then
		case " $FREED " in *" $_if "*) FREED=$(printf ' %s ' $FREED | sed "s| $_if | |") ;; esac
		return 0
	fi
	_t=$(readlink "$1/driver")
	_drv=${_t##*/}
	case " $UNBIND " in
		*" $_drv "*) ;;
		*)
			# usbfs is the browser itself.
			[ "$_drv" = usbfs ] && return 0
			[ -n "$IN_UEVENT" ] && return 0
			case " $HELD " in *" $_if=$_drv "*) return 0 ;; esac
			HELD="$HELD $_if=$_drv"
			event hook "$2" "" "" "$3" "driver:$_drv@$_num"
			return 0
			;;
	esac
	case " $FREED " in *" $_if "*) return 0 ;; esac
	if _err=$({ printf '%s' "$_if" > "$DRIVERS/$_drv/unbind"; } 2>&1); then
		FREED="$FREED $_if"
		event hook "$2" "" "" "$3" "unbind:$_drv@$_num"
	else
		_err=$(printf '%s' "${_err##*: }" | tr -d '|,\r\n')
		event hook "$2" "" "" "$3" "unbind-failed:$_drv@$_num:${_err:-error}"
	fi
}

# ready_mark DEVDIR BUSNUM DEVNUM: tells the system_server hook that a listed device may be shown to apps.
ready_mark() {
	[ -n "$2" ] && [ -n "$3" ] || return 0
	# sysfs says `1`, the kernel event `001`: the same name either way, without leading zeros read as octal.
	_b=${2#"${2%%[!0]*}"}
	_dn=${3#"${3%%[!0]*}"}
	_f=$DIR/$(printf 'ready-%03d-%03d' "${_b:-0}" "${_dn:-0}")
	[ -f "$_f" ] && return 0
	: > "$_f" 2> /dev/null
	chmod 644 "$_f" 2> /dev/null
}

# listed DEVDIR NAME: sets ID, CLASSES and KIND for a device; true when the config lists it.
listed() {
	_v= _p=
	read -r _v < "$1/idVendor" 2> /dev/null
	read -r _p < "$1/idProduct" 2> /dev/null
	[ -n "$_v" ] && [ -n "$_p" ] || return 1
	ID=$_v:$_p
	classes_of "$1" "$2"
	match "$ID"
	[ -n "$KIND" ]
}

# on_uevent: one kernel event (environment from `uevent`). Acts only on USB binds of listed devices.
on_uevent() {
	IN_UEVENT=1
	[ "$SUBSYSTEM" = usb ] || return 0
	case $ACTION:$DEVTYPE in
		bind:usb_interface)
			case " $UNBIND " in *" $DRIVER "*) ;; *) return 0 ;; esac
			_d=$SYS${DEVPATH%/*}
			listed "$_d" "${_d##*/}" || return 0
			free_interfaces "$_d" "${_d##*/}" "$ID" "$KIND"
			;;
		bind:usb_device)
			# Sent after every interface of the device was probed: the last moment a serial driver can appear.
			_d=$SYS$DEVPATH
			listed "$_d" "${_d##*/}" || return 0
			free_interfaces "$_d" "${_d##*/}" "$ID" "$KIND"
			ready_mark "$_d" "$BUSNUM" "$DEVNUM"
			;;
		remove:usb_device)
			[ -n "$BUSNUM" ] && [ -n "$DEVNUM" ] && rm -f "$DIR/ready-$BUSNUM-$DEVNUM"
			;;
	esac
	return 0
}

UEV_PID=

# listen: starts the kernel event listener (again, if it died).
listen() {
	[ -n "$UEVENT" ] || return 0
	if [ -n "$UEV_PID" ] && [ -d "$PROC/$UEV_PID" ]; then return 0; fi
	$UEVENT sh "$0" uevent < /dev/null > /dev/null 2>&1 &
	UEV_PID=$!
	printf '%s\n' "$UEV_PID" > "$LISTENING" 2> /dev/null
	chmod 644 "$LISTENING" 2> /dev/null
}

unlisten() {
	[ -n "$UEV_PID" ] && kill "$UEV_PID" 2> /dev/null
	UEV_PID=
	rm -f "$LISTENING" "$DIR"/ready-* 2> /dev/null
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
		_v= _p= _k= _bus= _dev=
		read -r _v < "$_d/idVendor" 2> /dev/null
		read -r _p < "$_d/idProduct" 2> /dev/null
		read -r _k < "$_d/bDeviceClass" 2> /dev/null
		read -r _bus < "$_d/busnum" 2> /dev/null
		read -r _dev < "$_d/devnum" 2> /dev/null
		[ -n "$_v" ] && [ -n "$_p" ] || continue
		[ "$_k" = 09 ] && continue
		# The device number changes on every plug-in, so a quick unplug and replug counts as a new device.
		_id=$_v:$_p
		_tok=$_n=$_id${_dev:+@$_dev}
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
		_seen="$_seen $_tok"
		case " $SEEN " in
			*" $_tok "*) ;;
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
			# Every pass, not only after a change: a driver can bind again (a device reset, a second probe).
			free_interfaces "$_d" "$_n" "$_id" "$KIND"
			# Interfaces probed (the device has its driver): the hook may let apps see it.
			[ -L "$_d/driver" ] && ready_mark "$_d" "$_bus" "$_dev"
		fi
	done
	for _tok in $SEEN; do
		case " $_seen " in
			*" $_tok "*) ;;
			*)
				_gone=${_tok#*=}
				event detach "${_gone%@*}" "" "" "" ""
				FAST_UNTIL=$(($(now) + FAST_SECONDS))
				;;
		esac
	done
	SEEN=$_seen
	if [ -z "$SEEN" ]; then
		FREED=
		HELD=
		rm -f "$DIR"/ready-* 2> /dev/null
	fi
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
	rm -f "$DIR"/ready-* 2> /dev/null
	trap 'unlisten; keepalive_off; : > "$ACTIVE"; exit 0' TERM INT HUP
	_loops=0
	while [ -d "$PROC/$PARENT" ]; do
		listen
		scan
		_loops=$((_loops + 1))
		if [ "$TICKS" -gt 0 ] && [ "$_loops" -ge "$TICKS" ]; then break; fi
		if [ "$(now)" -le "$FAST_UNTIL" ]; then sleep "$FAST"; else sleep "$IDLE"; fi
	done
	unlisten
	keepalive_off
	: > "$ACTIVE" 2> /dev/null
}

# The listener: Magisk's busybox applet (the script runs in its shell), else the busybox binary itself.
if [ -n "${BR_UEVENT+set}" ]; then
	UEVENT=$BR_UEVENT
elif command -v uevent > /dev/null 2>&1; then
	UEVENT=uevent
elif [ -x /data/adb/magisk/busybox ]; then
	UEVENT="/data/adb/magisk/busybox uevent"
else
	UEVENT=
fi

if [ "${1:-}" = uevent ]; then
	on_uevent
elif [ -z "${BR_LIB_ONLY:-}" ]; then
	main
fi
