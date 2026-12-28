#!/usr/bin/env bash
# Run once as root on a dedicated, freshly installed Ubuntu Redis instance.
set -euo pipefail
umask 077
conf=/etc/redis/whut-acm.conf
envfile=/etc/whut-acm/redis.env
redis_unit=/etc/systemd/system/redis-server.service.d/whut-acm.conf
app_unit=/etc/systemd/system/whut-acm.service.d/redis.conf
for file in "$conf" "$envfile" "$redis_unit" "$app_unit"; do
    if [[ -e "$file" || -L "$file" ]]; then
        echo "Refusing to overwrite $file" >&2
        exit 1
    fi
done
[[ $EUID == 0 && -d /etc/whut-acm && -f /etc/redis/redis.conf ]]
[[ "$(redis-cli -h 127.0.0.1 --raw DBSIZE)" == 0 ]]
[[ "$(redis-cli --raw INFO keyspace)" != *db* ]]
key=$(openssl rand -hex 32)
digest=$(printf '%s' "$key" | sha256sum | cut -d' ' -f1)
printf 'WHUT_REDIS_ENABLED=true\nWHUT_REDIS_PASSWORD=%s\n' "$key" | install -m 600 /dev/stdin "$envfile"
printf '%s\n' 'include /etc/redis/redis.conf' 'bind 127.0.0.1' 'protected-mode yes' \
    'save ""' 'appendonly no' 'maxmemory 64mb' 'maxmemory-policy allkeys-lru' \
    'user default off' "user whut on #$digest ~whut:rank:* -@all +ping +get +setex" \
    | install -m 640 -g redis /dev/stdin "$conf"
printf '%s\n' '[Service]' 'ExecStart=' \
    "ExecStart=/usr/bin/redis-server $conf --supervised systemd --daemonize no" \
    | install -D -m 644 /dev/stdin "$redis_unit"
systemctl daemon-reload
systemctl restart redis-server.service
export REDISCLI_AUTH="$key"
[[ "$(redis-cli --user whut --raw PING)" == PONG ]]
[[ "$(redis-cli --user whut --raw SETEX whut:rank:probe 8 ready)" == OK ]]
[[ "$(redis-cli --user whut --raw GET whut:rank:probe)" == ready ]]
[[ "$(redis-cli --user whut --raw GET outside:probe)" == NOPERM* ]]
printf '%s\n' '[Service]' "EnvironmentFile=-$envfile" | install -D -m 644 /dev/stdin "$app_unit"
systemctl daemon-reload
echo 'Redis cache ready. Application not restarted.'
