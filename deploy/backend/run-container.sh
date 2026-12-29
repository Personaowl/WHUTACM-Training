#!/bin/bash
# Root-owned systemd launcher. Only the Docker client runs as root, never the JVM.
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
image=eclipse-temurin:21-jre-jammy@sha256:c49679030e6d840bd2ec87f6f0fe4bef44f788db4b80128c2b09f71563aa1a7f
name=whut-acm-backend
jar=/opt/whut-acm/training-backend.jar
logs=/var/log/whut-acm
cd /

case "${1:-}" in
    stop)
        # Never stop an unrelated container that happens to have the same name.
        if [[ $(docker inspect -f '{{index .Config.Labels "whut.service"}}' "$name" 2>/dev/null) == whut-acm ]]; then
            docker stop -t 40 "$name"
        fi
        exit 0 ;;
    check|start) ;;
    *) echo "Usage: $0 check|start|stop" >&2; exit 2 ;;
esac

[[ -f "$jar" && -s "$jar" && ! -L "$jar" && -d "$logs" && ! -L "$logs" ]]
uid=$(id -u whut-acm)
gid=$(id -g whut-acm)
(( uid != 0 && gid != 0 ))
common=(--rm --pull=never --init --user "$uid:$gid" --read-only
        --cap-drop ALL --security-opt no-new-privileges --pids-limit 512
        --memory 1792m --tmpfs /tmp:rw,nosuid,nodev,size=128m,mode=1777
        --mount "type=bind,src=$jar,dst=/training.jar,readonly"
        --entrypoint java)

if [[ -d /var/lib/whut-status ]]; then
    common+=(--mount type=bind,src=/var/lib/whut-status,dst=/run/whut-status,readonly)
fi

if [[ $1 == check ]]; then
    # No Spring startup, credentials or network, even with the live JAR.
    docker run "${common[@]}" --network none "$image" -Djarmode=tools -jar /training.jar list-layers |
        grep -x application
    exit 0
fi

# systemd has already parsed EnvironmentFile. Never source it or put secrets on the command line.
: "${MYSQL_URL:?}" "${MYSQL_USERNAME:?}" "${MYSQL_PASSWORD:?}" "${CORS_ALLOWED_ORIGINS:?}"
: "${SUPERADMIN_USERNAME:?}" "${SUPERADMIN_PASSWORD:?}"
[[ $SPRING_PROFILES_ACTIVE == prod && ${SERVER_ADDRESS:-127.0.0.1} == 127.0.0.1 && ${SERVER_PORT:-8080} == 8080 ]]
if [[ ${WHUT_REDIS_ENABLED:-false} == true ]]; then : "${WHUT_REDIS_PASSWORD:?}"; fi

exec docker run "${common[@]}" --name "$name" --label whut.service=whut-acm \
    --network host --mount "type=bind,src=$logs,dst=$logs" --workdir "$logs" \
    --log-driver local --log-opt max-size=10m --log-opt max-file=3 \
    --health-cmd 'curl --noproxy "*" -fsS --max-time 4 http://127.0.0.1:8080/api/health | grep -q "\"database\":\"UP\""' \
    --health-start-period 60s --health-interval 15s --health-timeout 5s --health-retries 3 \
    -e SPRING_PROFILES_ACTIVE -e SERVER_ADDRESS=127.0.0.1 -e SERVER_PORT=8080 \
    -e LOGGING_FILE_PATH="$logs" -e TZ=Asia/Shanghai -e HOME=/tmp \
    -e MYSQL_URL -e MYSQL_USERNAME -e MYSQL_PASSWORD -e CORS_ALLOWED_ORIGINS \
    -e SUPERADMIN_USERNAME -e SUPERADMIN_PASSWORD -e ALLOW_INSECURE_HTTP \
    -e CF_TRAINING_API_KEY -e CF_TRAINING_API_SECRET -e WHUT_MONITORING_HISTORY_ENABLED \
    -e ACCESS_TOKEN_TTL_SECONDS -e REFRESH_TOKEN_TTL_SECONDS \
    -e WHUT_RABBIT_ENABLED -e WHUT_RABBIT_PASSWORD \
    -e WHUT_REDIS_ENABLED -e WHUT_REDIS_PASSWORD \
    "$image" -Xms256m -Xmx1024m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError \
    -Djava.awt.headless=true -Duser.timezone=Asia/Shanghai -Duser.home=/tmp -jar /training.jar
