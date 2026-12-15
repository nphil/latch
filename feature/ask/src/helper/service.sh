#!/system/bin/sh
# Root request helper (module rootmanager_helper). POSIX sh, runs as root under the engine's busybox ash.
#
# Follows the root engine's log. When an app is refused root, the skip rules below run FIRST, and only
# if none applies does the Ask window open (as root, in the Android user the app belongs to).
#
# Skip rules (PLAN D3):
#   1. not an app uid (app ids 10000..19999 of any user), and not the ADB shell (app id 2000, the USB
#      computer's `adb shell`; root, uid 0, never asks)   -> skip
#   2. $BASE/deny/<key> exists and has not ended           -> skip (remembered deny; the file holds the
#      epoch second the deny ends, 0 or empty: never; an ended one is removed)
#   3. a window opened for <uid> less than 60 s ago        -> skip ($BASE/asked/<uid> holds epoch seconds)
# <key> is the policy key of the uid in the engine's multiuser mode ($BASE/multiuser, one digit, written
# by the app): 0 owner-only (other users' apps are skipped), 1 owner-managed (key = app id, the window
# opens in user 0), 2 user-independent (key = the full uid; also when the file is missing).
#
# Config, written by the app for the active engine: $BASE/ask.conf, one key=value per line.
#   log=/cache/magisk.log                    log file to follow (absolute path)
#   pattern=su: request rejected (<uid>)     text of a refused line; <uid> marks the digits of the uid
#   app=net.nateshome.rootmanager            application id that owns the Ask activity
#
# The log is polled (cheap stat, sleep between polls) instead of `tail -F`, so it behaves the same on
# every busybox/toybox build and survives rotation (new inode) and truncation (smaller size).

BASE=${ASK_BASE:-/data/adb/rootmanager}
CONF=${ASK_CONF:-$BASE/ask.conf}
AM=${ASK_AM:-am}
POLL=${ASK_POLL:-2}
WINDOW=60
PROC=${ASK_PROC:-/proc}
ACTIVITY=net.nateshome.rootmanager.feature.ask.AskActivity
MODE_FILE=${ASK_MODE_FILE:-$BASE/multiuser}
PM=${ASK_PM:-pm}
MAGISK=${ASK_MAGISK:-magisk}
SWEEP_EVERY=${ASK_SWEEP_EVERY:-300}

# Root-use signal (per-use notices). The official Magisk app records every root request in a private
# database; a write to it means "an app just used root". The helper only tells the app (an explicit,
# non-exported broadcast); the app reads the rows. Idle cost is zero: inotifyd blocks in the kernel.
RU_DIR=${ASK_RU_DIR:-/data/user_de/0/com.topjohnwu.magisk/databases}
RU_WAL=sulogs.db-wal
RU_RECEIVER=net.nateshome.rootmanager.app.RootUseReceiver
RU_DEBOUNCE=${ASK_RU_DEBOUNCE:-1.5}
RU_RETRY=${ASK_RU_RETRY:-60}
RU_POLL=${ASK_RU_POLL:-3}
RU_INOTIFYD=${ASK_INOTIFYD:-inotifyd}
RU_TIMEOUT=${ASK_RU_TIMEOUT:-600}
MAIN_PID=$$
RU_NS=

DEF_LOG=/cache/magisk.log
DEF_PATTERN='su: request rejected (<uid>)'
DEF_APP=net.nateshome.rootmanager

LOG=$DEF_LOG
PATTERN=$DEF_PATTERN
APP=$DEF_APP
PRE=
POST=
MODE=2

now() {
	date +%s
}

note() {
	printf '%s %s\n' "$(now)" "$*" >> "$BASE/helper.log" 2>/dev/null
}

# load_conf: sets LOG, PATTERN, APP, PRE, POST. Missing or invalid values keep the Magisk defaults.
load_conf() {
	LOG=$DEF_LOG
	PATTERN=$DEF_PATTERN
	APP=$DEF_APP
	if [ -r "$CONF" ]; then
		while IFS= read -r l || [ -n "$l" ]; do
			case $l in
				log=/*) LOG=${l#log=} ;;
				pattern=*'<uid>'*) PATTERN=${l#pattern=} ;;
				app=*)
					a=${l#app=}
					case $a in
						'' | *[!A-Za-z0-9._]*) ;;
						*) APP=$a ;;
					esac
					;;
			esac
		done < "$CONF"
	fi
	PRE=${PATTERN%%'<uid>'*}
	POST=${PATTERN#*'<uid>'}
}

# load_mode: sets MODE from $MODE_FILE (0, 1 or 2; anything else is 2, the full uid).
load_mode() {
	MODE=2
	_m=
	if [ -r "$MODE_FILE" ]; then
		read -r _m < "$MODE_FILE"
	fi
	case $_m in
		0 | 1) MODE=$_m ;;
	esac
}

# policy_key UID: prints the key the engine stores UID's policy under; fails when the mode has none.
# System uids (app id below 10000, the ADB shell) are stored as the bare app id in every mode, like Magisk.
policy_key() {
	case $MODE in
		0)
			[ $(($1 / 100000)) -eq 0 ] || return 1
			_pk=$1
			;;
		1) _pk=$(($1 % 100000)) ;;
		*) _pk=$1 ;;
	esac
	if [ $((_pk % 100000)) -lt 10000 ]; then
		_pk=$((_pk % 100000))
	fi
	printf '%s\n' "$_pk"
}

# deny_active KEY: a remembered deny that has not ended. An ended marker is removed.
deny_active() {
	[ -e "$BASE/deny/$1" ] || return 1
	_end=
	read -r _end < "$BASE/deny/$1" 2> /dev/null
	case $_end in
		'' | *[!0-9]*) return 0 ;;
	esac
	[ "$_end" -eq 0 ] && return 0
	[ "$_end" -gt "$(now)" ] && return 0
	rm -f "$BASE/deny/$1"
	return 1
}

# app_uid UID: digits only, no leading zeros (printed), at most 9 digits, app id 10000..19999.
app_uid() {
	case $1 in
		'' | *[!0-9]*) return 1 ;;
	esac
	[ "${#1}" -le 9 ] || return 1
	_id=$(($1 % 100000))
	[ "$_id" -ge 10000 ] && [ "$_id" -le 19999 ]
}

# ask_uid UID: a uid that may get a window: an app uid, or the ADB shell (app id 2000 in any user).
ask_uid() {
	app_uid "$1" && return 0
	case $1 in
		'' | *[!0-9]*) return 1 ;;
	esac
	[ "${#1}" -le 9 ] || return 1
	[ $(($1 % 100000)) -eq 2000 ]
}

# secret_word WORD: true when WORD names a secret (the words of the Kotlin CommandPreview).
secret_word() {
	case $1 in
		*[Pp][Aa][Ss][Ss]* | *[Pp][Ww][Dd]* | *[Tt][Oo][Kk][Ee][Nn]* | *[Ss][Ee][Cc][Rr][Ee][Tt]* | *[Kk][Ee][Yy]* | \
			*[Aa][Uu][Tt][Hh]* | *[Cc][Oo][Oo][Kk][Ii][Ee]* | *[Cc][Rr][Ee][Dd]* | *[Bb][Ee][Aa][Rr][Ee][Rr]*) return 0 ;;
	esac
	return 1
}

# redact TEXT: prints TEXT on one line with secret values hidden: `key=value` where the key names a secret,
# and the word after a flag such as --password or after Bearer.
redact() {
	_ro=
	_hide=0
	set -f
	for _w in $1; do
		if [ "$_hide" = 1 ]; then
			_o='***'
			_hide=0
		else
			_o=$_w
			case $_w in
				?*=*)
					_key=${_w%%=*}
					if secret_word "$_key"; then
						_o="$_key=***"
					fi
					;;
				-*)
					_n=${_w#-}
					_n=${_n#-}
					case $_n in
						[Pp] | [Pp][Ww] | [Pp][Aa][Ss][Ss]* | [Pp][Ww][Dd] | [Tt][Oo][Kk][Ee][Nn] | [Ss][Ee][Cc][Rr][Ee][Tt] | [Kk][Ee][Yy] | \
							[Aa][Uu][Tt][Hh]* | [Cc][Oo][Oo][Kk][Ii][Ee] | [Bb][Ee][Aa][Rr][Ee][Rr]) _hide=1 ;;
					esac
					;;
				[Bb][Ee][Aa][Rr][Ee][Rr]) _hide=1 ;;
			esac
		fi
		_ro="${_ro:+$_ro }$_o"
	done
	set +f
	printf '%s' "$_ro"
}

# requester_preview UID: what asked for root, when it can be known: the newest live `su` client of UID and
# the command line of its parent (the shell or program that started it), redacted and cut to 60 characters.
# Prints nothing when there is no such process (a refused client is usually gone by the time the log is
# read), when the parent is unreadable, or when anything fails. At most 24 candidate processes are looked at.
requester_preview() {
	_best=
	_bt=-1
	_c=0
	for _f in $(grep -l "^Uid:[[:space:]]$1[[:space:]]" "$PROC"/[0-9]*/status 2> /dev/null < /dev/null); do
		_c=$((_c + 1))
		[ "$_c" -le 24 ] || break
		_d=${_f%/status}
		_name=
		_pp=
		while read -r _k _v; do
			case $_k in
				Name:) _name=$_v ;;
				PPid:) _pp=$_v ;;
			esac
		done 2> /dev/null < "$_f"
		[ "$_name" = su ] || continue
		case $_pp in
			'' | *[!0-9]*) continue ;;
		esac
		_s=
		read -r _s 2> /dev/null < "$_d/stat"
		set -- ${_s##*) }
		[ $# -ge 20 ] || continue
		shift 19
		case $1 in
			'' | *[!0-9]*) continue ;;
		esac
		if [ "$1" -gt "$_bt" ]; then
			_bt=$1
			_best=$_pp
		fi
	done
	[ -n "$_best" ] && [ "$_best" -gt 1 ] || return 0
	_cmd=$(tr '\000-\037' ' ' 2> /dev/null < "$PROC/$_best/cmdline" | head -c 200)
	redact "$_cmd" | head -c 60
}

# start_window UID: opens the Ask activity as root for the user that owns the uid
# (owner-managed: the owner decides, whoever asked). The extra `via` carries requester_preview when there is one.
start_window() {
	_user=$(($1 / 100000))
	[ "$MODE" = 1 ] && _user=0
	_to=
	if command -v timeout > /dev/null 2>&1; then
		_to="timeout 15"
	fi
	_via=$(requester_preview "$1")
	# stdin is the log stream of read_chunk: keep am away from it.
	# shellcheck disable=SC2086
	if [ -n "$_via" ]; then
		_out=$($_to "$AM" start --user "$_user" -n "$APP/$ACTIVITY" --ei uid "$1" --es via "$_via" 2>&1 < /dev/null)
	else
		_out=$($_to "$AM" start --user "$_user" -n "$APP/$ACTIVITY" --ei uid "$1" 2>&1 < /dev/null)
	fi
	_rc=$?
	case $_out in
		*Error* | *Exception*) _rc=1 ;;
	esac
	if [ "$_rc" -ne 0 ]; then
		# Let the next refused attempt try again instead of waiting out the 60 s rule.
		rm -f "$BASE/asked/$1"
		note "start failed uid=$1 user=$_user rc=$_rc: $(printf '%s' "$_out" | head -n 1)"
	else
		note "asked uid=$1 user=$_user"
	fi
	return 0
}

# handle_uid UID: applies the skip rules, then opens the window.
handle_uid() {
	_u=$1
	while :; do
		case $_u in
			0?*) _u=${_u#0} ;;
			*) break ;;
		esac
	done
	ask_uid "$_u" || return 0
	_k=$(policy_key "$_u") || return 0
	deny_active "$_k" && return 0
	_t=$(now)
	_last=
	if [ -r "$BASE/asked/$_u" ]; then
		read -r _last < "$BASE/asked/$_u"
	fi
	case $_last in
		'' | *[!0-9]*) _last= ;;
	esac
	if [ -n "$_last" ]; then
		_d=$((_t - _last))
		if [ "$_d" -ge 0 ] && [ "$_d" -lt "$WINDOW" ]; then
			return 0
		fi
	fi
	mkdir -p "$BASE/asked"
	printf '%s\n' "$_t" > "$BASE/asked/$_u"
	start_window "$_u"
}

# handle_line LINE: acts on a refused-attempt line, ignores everything else.
handle_line() {
	case $1 in
		*"$PRE"*) ;;
		*) return 0 ;;
	esac
	_rest=${1#*"$PRE"}
	_n=${_rest%%[!0-9]*}
	[ -n "$_n" ] || return 0
	case ${_rest#"$_n"} in
		"$POST"*) ;;
		*) return 0 ;;
	esac
	handle_uid "$_n"
}

# read_chunk FROM TO: runs handle_line on the log bytes [FROM, TO).
read_chunk() {
	tail -c "+$(($1 + 1))" "$LOG" 2> /dev/null | head -c "$(($2 - $1))" |
		while IFS= read -r _line || [ -n "$_line" ]; do
			handle_line "$_line"
		done
}

INO=
OFF=0
SKIP_HISTORY=1
CUR_LOG=

# follow_once: reads what was appended to the log since the last call.
follow_once() {
	if [ "$LOG" != "$CUR_LOG" ]; then
		# New log (config changed): its history is not ours to replay.
		CUR_LOG=$LOG
		INO=
		SKIP_HISTORY=1
	fi
	_cur=$(stat -c '%i %s' "$LOG" 2> /dev/null) || _cur=
	if [ -z "$_cur" ]; then
		# Not there (yet): when it appears, everything in it is new.
		INO=
		OFF=0
		SKIP_HISTORY=0
		return 0
	fi
	# shellcheck disable=SC2086
	set -- $_cur
	_ino=$1
	_size=$2
	case $_size in
		'' | *[!0-9]*) return 0 ;;
	esac
	if [ -z "$INO" ]; then
		if [ "$SKIP_HISTORY" = 1 ]; then
			OFF=$_size
		else
			OFF=0
		fi
	elif [ "$_ino" != "$INO" ] || [ "$_size" -lt "$OFF" ]; then
		# Rotated (new file) or truncated: start at the top of what is there now.
		OFF=0
	fi
	SKIP_HISTORY=0
	INO=$_ino
	if [ "$_size" -gt "$OFF" ]; then
		read_chunk "$OFF" "$_size"
		OFF=$_size
	fi
}

# single_instance: false when another copy of this script is already running.
single_instance() {
	_pidf=$BASE/helper.pid
	if [ -r "$_pidf" ]; then
		read -r _old < "$_pidf"
		case $_old in
			'' | *[!0-9]*) ;;
			*)
				if [ "$_old" != "$$" ] && [ -r "/proc/$_old/cmdline" ] &&
					grep -q rootmanager_helper "/proc/$_old/cmdline" 2> /dev/null; then
					return 1
				fi
				;;
		esac
	fi
	printf '%s\n' "$$" > "$_pidf"
}

# sweep_orphans: deletes every policies row whose uid has no installed package in any user, so a
# reused uid can never inherit root from an uninstalled app. Does nothing when the package list
# cannot be read or holds no uid (a failed read must never look like "nothing is installed").
# A row keyed by an app id (owner-managed mode, below 100000) is kept while any user has that app id.
sweep_orphans() {
	_pl=$($PM list packages -U --user all 2> /dev/null < /dev/null) || {
		note "sweep skipped: package list failed"
		return 0
	}
	_inst=" "
	_apps=" "
	for _w in $_pl; do
		case $_w in
			uid:*)
				_x=${_w#uid:}
				case $_x in
					'' | *[!0-9]*) continue ;;
				esac
				_inst="$_inst$_x "
				_apps="$_apps$((_x % 100000)) "
				;;
		esac
	done
	if [ "$_inst" = " " ]; then
		note "sweep skipped: empty package list"
		return 0
	fi
	_rows=$($MAGISK --sqlite "SELECT uid FROM policies" 2> /dev/null < /dev/null) || return 0
	for _r in $_rows; do
		_u=${_r#uid=}
		case $_u in
			'' | *[!0-9]*) continue ;;
		esac
		while :; do
			case $_u in
				0?*) _u=${_u#0} ;;
				*) break ;;
			esac
		done
		app_uid "$_u" || continue
		case $_inst in *" $_u "*) continue ;; esac
		if [ "$_u" -lt 100000 ]; then
			case $_apps in *" $_u "*) continue ;; esac
		fi
		if $MAGISK --sqlite "DELETE FROM policies WHERE uid=$_u" > /dev/null 2>&1 < /dev/null; then
			note "removed root for uninstalled uid=$_u"
		else
			note "sweep failed to delete uid=$_u"
		fi
	done
}

wait_boot() {
	command -v getprop > /dev/null 2>&1 || return 0
	_n=0
	while [ "$(getprop sys.boot_completed)" != 1 ] && [ "$_n" -lt 200 ]; do
		sleep 3
		_n=$((_n + 1))
	done
}

main() {
	mkdir -p "$BASE/asked" "$BASE/deny" 2> /dev/null
	chmod 700 "$BASE" 2> /dev/null
	single_instance || exit 0
	# New boot: nothing was asked yet. Keep the log small.
	rm -f "$BASE/asked/"* 2> /dev/null
	if [ -f "$BASE/helper.log" ] && [ "$(wc -c < "$BASE/helper.log")" -gt 65536 ]; then
		: > "$BASE/helper.log"
	fi
	wait_boot
	rm -f "$BASE/ru.pending" 2> /dev/null
	root_use_watch &
	_next=0
	while :; do
		load_conf
		load_mode
		follow_once
		_t=$(now)
		if [ "$_t" -ge "$_next" ]; then
			sweep_orphans
			_next=$((_t + SWEEP_EVERY))
		fi
		sleep "$POLL"
	done
}

# root_use_signal: tells the app a root use was recorded (explicit component, no stdin, bounded time).
root_use_signal() {
	load_conf
	_to=
	if command -v timeout > /dev/null 2>&1; then
		_to="timeout 15"
	fi
	# shellcheck disable=SC2086
	$_to "$AM" broadcast --user 0 -n "$APP/$RU_RECEIVER" -f 0x20 > /dev/null 2>&1 < /dev/null
}

# root_use_events: one watcher event per input line. A burst becomes ONE signal: the first event arms a
# timer of $RU_DEBOUNCE seconds, events that arrive while it is armed are dropped, and the signal is sent
# when it fires (so at most one signal per $RU_DEBOUNCE, and the rows written by the burst are all in).
root_use_events() {
	while IFS= read -r _l; do
		[ -e "$BASE/ru.pending" ] && continue
		: > "$BASE/ru.pending"
		(
			sleep "$RU_DEBOUNCE"
			rm -f "$BASE/ru.pending"
			root_use_signal
		) > /dev/null 2>&1 < /dev/null &
	done
}

# root_use_poll: fallback without inotifyd: signals when the log's size or time changes (checked every
# $RU_POLL seconds). The first look sets the baseline. Returns when the folder is gone or the helper died.
root_use_poll() {
	_last=$($RU_NS stat -c '%Y %s' "$RU_DIR/$RU_WAL" 2> /dev/null)
	while $RU_NS test -d "$RU_DIR" && [ -d "$PROC/$MAIN_PID" ]; do
		sleep "$RU_POLL"
		_cur=$($RU_NS stat -c '%Y %s' "$RU_DIR/$RU_WAL" 2> /dev/null)
		if [ "$_cur" != "$_last" ]; then
			_last=$_cur
			root_use_signal
		fi
	done
}

# root_use_watch: runs for the life of the helper. Waits (every $RU_RETRY s) for the recorder's folder to
# exist; then watches it for modifications (`c`: SQLite keeps the log open, so close events never come).
# inotifyd is restarted every $RU_TIMEOUT s so a recorder that was removed and reinstalled is watched again.
root_use_watch() {
	# Other apps' /data/user_de folders exist only in init's mount namespace. Magisk starts service.sh from
	# magiskd (already there); if this copy was started from anywhere else, enter init's namespace per command.
	RU_NS=
	_mine=$(readlink /proc/self/ns/mnt 2> /dev/null)
	_init=$(readlink /proc/1/ns/mnt 2> /dev/null)
	if [ -n "$_mine" ] && [ -n "$_init" ] && [ "$_mine" != "$_init" ] && command -v nsenter > /dev/null 2>&1; then
		RU_NS="nsenter -t 1 -m --"
	fi
	while [ -d "$PROC/$MAIN_PID" ]; do
		_t0=$(now)
		if $RU_NS test -d "$RU_DIR"; then
			if $RU_NS sh -c 'command -v "$1"' sh "$RU_INOTIFYD" > /dev/null 2>&1; then
				_to=
				if command -v timeout > /dev/null 2>&1; then
					_to="timeout $RU_TIMEOUT"
				fi
				# shellcheck disable=SC2086
				$_to $RU_NS "$RU_INOTIFYD" - "$RU_DIR:c" 2> /dev/null | root_use_events
			else
				root_use_poll
			fi
		fi
		# A watcher that ended at once (folder gone, no kernel support) is retried slowly.
		if [ $(($(now) - _t0)) -lt 5 ]; then
			sleep "$RU_RETRY"
		fi
	done
}

# Tests source this file to call the functions above.
if [ -z "${ASK_LIB_ONLY:-}" ]; then
	main
fi
