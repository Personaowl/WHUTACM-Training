#!/bin/bash
# Ubuntu, one backend. Only the runtime changes; the existing release JAR stays in place.
set -euo pipefail
umask 077
cd -- "$(dirname -- "$0")"
[[ $EUID == 0 ]]
service=whut-acm.service
name=whut-acm-backend
launcher=/usr/local/lib/whut-acm/run-container.sh
dropin=/etc/systemd/system/whut-acm.service.d/50-container.conf
jar=/opt/whut-acm/training-backend.jar
health=http://127.0.0.1:8080/api/health

healthy() {
    systemctl is-active --quiet "$service" &&
        curl --noproxy '*' -fsS --max-time 4 "$health" 2>/dev/null | grep -q '"database":"UP"'
}

ready() {
    healthy && [[ $(docker inspect -f '{{index .Config.Labels "whut.service"}} {{.State.Health.Status}}' "$name" 2>/dev/null) == "whut-acm healthy" ]]
}

wait_for() {
    local end=$((SECONDS + 100))
    while (( SECONDS < end )); do
        if "$1"; then return 0; fi
        sleep 2
    done
    return 1
}

preflight() {
    [[ ! -e "$dropin" && ! -L "$dropin" ]]
    for unit in docker mysql nginx; do systemctl is-active --quiet "$unit"; done
    systemctl show "$service" -p ExecStart --value | grep -Fq 'path=/usr/bin/java '
    healthy
    local existing
    existing=$(docker ps -aq --filter "name=^/${name}$")
    [[ -z "$existing" ]]
    bash -n run-container.sh
    bash run-container.sh check
    echo "Runtime and JAR preflight passed."
}

native() {
    # Do not start a second scheduler unless the container is confirmed stopped.
    systemctl stop "$service" || return 1
    if [[ -e "$dropin" ]]; then "$launcher" stop || return 1; fi
    local running
    running=$(docker ps -q --filter "name=^/${name}$") || return 1
    [[ -z "$running" ]] || return 1
    if [[ -e "$dropin" ]]; then
        mv -- "$dropin" "$backup/50-container.conf" || return 1
    fi
    systemctl daemon-reload || return 1
    systemctl reset-failed "$service" || true
    systemctl start "$service" || return 1
    wait_for healthy || return 1
    echo "Native Java backend restored and healthy."
}

on_exit() {
    local status=$?
    trap - EXIT
    if (( status != 0 )); then
        echo "Container switch failed; reverting runtime." >&2
        native || echo "Rollback failed: check whut-acm and Docker before any manual start." >&2
    fi
    exit "$status"
}

case "${1:-}" in
    check) ready; echo "Container and database healthy."; exit 0 ;;
    preflight) preflight; exit 0 ;;
    switch|rollback) ;;
    *) echo "Usage: $0 preflight|switch|check|rollback" >&2; exit 2 ;;
esac

exec 9>/run/lock/whut-acm-deploy.lock
flock -n 9 || { echo "Another deployment is running." >&2; exit 1; }
if [[ $1 == switch ]]; then
    preflight
else
    cmp -s 50-container.conf "$dropin"
fi

backup=$(mktemp -d /var/backups/whut-acm/releases/runtime-XXXXXXXX)
echo "Runtime backup: $backup"
if [[ $1 == rollback ]]; then
    native
    exit 0
fi
cp -p "$jar" "$backup/training-backend.jar"
cp -p /etc/systemd/system/whut-acm.service "$backup/"
cp -p /usr/local/sbin/deploy-whut-acm "$backup/"
cmp "$jar" "$backup/training-backend.jar"
/usr/local/sbin/backup-whut-acm-db
install -d -m 0755 /usr/local/lib/whut-acm
if [[ ! -d $(dirname "$dropin") ]]; then install -d -m 0755 "$(dirname "$dropin")"; fi
install -m 0755 run-container.sh "$launcher"
trap on_exit EXIT
trap 'exit 1' INT TERM HUP
systemctl stop "$service"
install -m 0644 50-container.conf "$dropin"
systemctl daemon-reload
systemctl start "$service"
wait_for ready
# A second sample catches processes that exit just after startup.
sleep 5
ready
nginx -t
trap - EXIT INT TERM HUP
echo "Container switch successful."
