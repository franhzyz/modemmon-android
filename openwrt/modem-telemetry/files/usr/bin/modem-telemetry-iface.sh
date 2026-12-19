#!/bin/sh
# Keep "proto modemmanager" interfaces pointed at the modem's CURRENT USB sysfs
# path, and make sure the modem is enabled.
#
# Why this exists: the sysfs path is not stable across boots or replugs. The
# same T99W175 shows up as .../usb3/3-1/3-1.3 after one boot and
# .../usb2/2-1/2-1.3 after another, while /etc/config/network keeps the old
# path. netifd then reports
#   "error: couldn't find modem" / "Device not managed by ModemManager"
# and the interface never comes up.
#
# The script also enables a modem that ModemManager left in "disabled": until
# it is enabled the engine has no modemmanager.device to point at.
#
# Safe to run repeatedly: it writes only when the path differs.

LOG_TAG=modem-telemetry-iface
log() { logger -t "$LOG_TAG" "$1" 2>/dev/null; }

command -v ubus >/dev/null 2>&1 || exit 0
command -v jsonfilter >/dev/null 2>&1 || exit 0
command -v uci >/dev/null 2>&1 || exit 0

DEVICES=/tmp/modem-telemetry-iface.devices.json
# Per-phase wait budget in seconds. At boot ModemManager may probe the modem
# for 20-30 s before it reports a sysfs device; 90 s leaves headroom without
# spinning forever when the engine is absent (each failed ubus call returns
# immediately, so the wait costs almost nothing).
WAIT_LIMIT="${WAIT_LIMIT:-90}"

fetch_devices() {
	ubus call medvemodem devices > "$DEVICES" 2>/dev/null
	grep -q '"device_id"' "$DEVICES" 2>/dev/null
}

# --- 1. wait for the engine to enumerate the modems ----------------------
waited=0
until fetch_devices; do
	[ "$waited" -lt "$WAIT_LIMIT" ] || exit 0
	sleep 1
	waited=$((waited + 1))
done

# --- 2. enable modems ModemManager left disabled -------------------------
count=$(jsonfilter -i "$DEVICES" -e '@.devices[*].device_id' 2>/dev/null | wc -l)
index=0
while [ "$index" -lt "$count" ]; do
	state=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].modemmanager.state" 2>/dev/null)
	object=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].modemmanager.object" 2>/dev/null)
	dev_id=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].device_id" 2>/dev/null)
	if [ "$state" = "disabled" ] && [ -n "$object" ]; then
		mm_index=${object##*/}
		case "$mm_index" in
			''|*[!0-9]*) ;;
			*)
				if mmcli -m "$mm_index" --enable >/dev/null 2>&1; then
					log "enabled $dev_id (modem $mm_index)"
				fi
				;;
		esac
	fi
	index=$((index + 1))
done

# --- 3. wait until a modem reports its sysfs device ----------------------
waited=0
until [ -n "$(jsonfilter -i "$DEVICES" -e '@.devices[*].modemmanager.device' 2>/dev/null)" ]; do
	[ "$waited" -lt "$WAIT_LIMIT" ] || break
	sleep 1
	waited=$((waited + 1))
	fetch_devices
done
fetch_devices

# --- 4. sync the interface path -----------------------------------------
ifaces=$(uci show network 2>/dev/null |
	sed -n 's/^network\.\([A-Za-z0-9_]*\)=interface$/\1/p')
mm_ifaces=""
for iface in $ifaces; do
	[ "$(uci -q get "network.$iface.proto")" = "modemmanager" ] && mm_ifaces="$mm_ifaces $iface"
done
mm_iface_count=0
for iface in $mm_ifaces; do mm_iface_count=$((mm_iface_count + 1)); done

count=$(jsonfilter -i "$DEVICES" -e '@.devices[*].device_id' 2>/dev/null | wc -l)
index=0
changed=""
while [ "$index" -lt "$count" ]; do
	dev_id=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].device_id" 2>/dev/null)
	dev_path=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].modemmanager.device" 2>/dev/null)
	dev_apn=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].connection.apn" 2>/dev/null)
	dev_l3=$(jsonfilter -i "$DEVICES" -e "@.devices[$index].session.netifd.l3_device" 2>/dev/null)
	index=$((index + 1))

	[ -n "$dev_id" ] && [ -n "$dev_path" ] || continue

	target=""
	if [ "$mm_iface_count" = "1" ]; then
		# One modem interface: it belongs to the only modem that has a path.
		target=$(printf '%s' "$mm_ifaces" | tr -d ' ')
	elif [ -n "$dev_apn" ]; then
		# Several modems: match by APN, then by the live netdev.
		for iface in $mm_ifaces; do
			if [ "$(uci -q get "network.$iface.apn")" = "$dev_apn" ]; then
				target=$iface
				break
			fi
		done
		if [ -z "$target" ] && [ -n "$dev_l3" ]; then
			for iface in $mm_ifaces; do
				iface_l3=$(ubus call "network.interface.$iface" status 2>/dev/null |
					jsonfilter -e '@.l3_device' 2>/dev/null)
				if [ -n "$iface_l3" ] && [ "$iface_l3" = "$dev_l3" ]; then
					target=$iface
					break
				fi
			done
		fi
	fi

	[ -n "$target" ] || continue
	current=$(uci -q get "network.$target.device")
	if [ "$current" != "$dev_path" ]; then
		uci set "network.$target.device=$dev_path"
		log "interface $target ($dev_id): '$current' -> '$dev_path'"
		changed="$changed $target"
	fi
done

if [ -n "$changed" ]; then
	uci commit network
	for iface in $changed; do
		ifup "$iface" >/dev/null 2>&1
		log "brought up $iface"
	done
fi

exit 0
