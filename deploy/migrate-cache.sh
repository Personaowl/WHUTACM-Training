#!/usr/bin/env bash
# Dedicated Ubuntu host previously configured by setup-redis.sh.
set -euo pipefail
umask 077
cd -- "$(dirname -- "$0")"
[[ $EUID == 0 && -f /etc/whut-acm/redis.env ]]
root=/opt/whut-cache
native=/etc/redis/whut-acm.conf
unset WHUT_CACHE_PORT
compose=(docker compose -f "$root/compose.cache.yaml")
test_stack=(env WHUT_CACHE_PORT=16379 docker compose -p whut-cache-check -f "$root/compose.cache.yaml")

check() (
    local port=$1 key="whut:rank:probe:$(openssl rand -hex 8)"
    [[ "$(redis-cli --raw -h 127.0.0.1 -p "$port" ping)" == NOAUTH* ]]
    export REDISCLI_AUTH
    REDISCLI_AUTH=$(sed -n 's/^WHUT_REDIS_PASSWORD=//p' /etc/whut-acm/redis.env)
    [[ -n "$REDISCLI_AUTH" ]]
    local cli=(redis-cli --raw -h 127.0.0.1 -p "$port" --user whut)
    [[ "$("${cli[@]}" PING)" == PONG ]]
    [[ "$("${cli[@]}" SETEX "$key" 10 ready)" == OK ]]
    [[ "$("${cli[@]}" GET "$key")" == ready ]]
    [[ "$("${cli[@]}" GET outside:probe)" == NOPERM* ]]
    echo "Redis on $port: authentication, TTL write, read and ACL checks passed"
)

prepare() {
    systemctl is-active --quiet redis-server
    check 6379
    [[ ! -e "$root" && ! -L "$root" ]]
    grep -qx 'save ""' "$native"
    grep -qx 'appendonly no' "$native"
    grep -Eq '^user whut on #[a-f0-9]{64} ~whut:rank:\* -@all \+ping \+get \+setex$' "$native"
    grep -qx 'user default off' "$native"
    install -d -m 700 "$root"
    install -m 600 compose.cache.yaml "$root/"
    install -m 700 migrate-cache.sh "$root/"
    # Only hashed ACL entries; parent directory is root-only on the host.
    grep -E '^user (default off$|whut on #)' "$native" | install -m 644 /dev/stdin "$root/users.acl"
    "${compose[@]}" config -q
}

probe() (
    trap '"${test_stack[@]}" down --timeout 5' EXIT
    "${test_stack[@]}" up -d --wait --wait-timeout 40
    check 16379
)

restore() {
    "${compose[@]}" down --timeout 5
    systemctl enable --now redis-server.service
    check 6379
}

switch_cache() (
    systemctl is-active --quiet redis-server
    systemctl is-enabled --quiet redis-server
    check 6379
    probe
    trap 'trap - EXIT; restore' EXIT
    systemctl stop redis-server.service
    "${compose[@]}" up -d --wait --wait-timeout 40
    check 6379
    curl -fsS --max-time 8 http://127.0.0.1:8080/api/health | grep -q '"status":"UP"'
    systemctl disable redis-server.service
    trap - EXIT
    echo "Docker Redis active; native Redis retained for rollback."
)

case "${1:-}" in
    prepare) prepare ;;
    probe) probe ;;
    switch) switch_cache ;;
    check) check 6379 ;;
    rollback) restore ;;
    *) echo "Usage: bash migrate-cache.sh prepare|probe|switch|check|rollback" >&2; exit 2 ;;
esac
