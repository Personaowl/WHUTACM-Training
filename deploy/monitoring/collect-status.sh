#!/bin/bash
# Root-only timer. No Docker socket, SQL, process arguments or environment exposed to the web app.
set -euo pipefail
export LC_ALL=C
umask 077
cd /var/lib/whut-status
containers=(whut-acm-backend whut-cache-redis-1 whut-messaging-rabbit-1
    whut-monitoring-prometheus-1 whut-monitoring-grafana-1 whut-monitoring-node-1 whut-monitoring-probe-1)
{
    date +%s
    timeout 6 docker inspect --type container --format '{{.Name}} {{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "${containers[@]}" || :
    timeout 8 docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' "${containers[@]}" || :
    timeout 10 docker exec whut-messaging-rabbit-1 rabbitmqctl -q list_queues -p whut name messages_ready messages_unacknowledged consumers |
        awk '$1 == "whut.weekly.v1" {print "queue", $2, $3, $4}' || :
    timeout 5 mysql -BN -e "SELECT 'mysql',SUM(COUNT_STAR),ROUND(SUM(SUM_TIMER_WAIT)/NULLIF(SUM(COUNT_STAR),0)/1000000000,2)
        FROM performance_schema.events_statements_summary_by_digest
        WHERE SCHEMA_NAME='whut_training' AND @@performance_schema=1" || :
    awk '/^(MemTotal|MemAvailable):/ {print $1, $2}' /proc/meminfo
    awk 'NR==1 {print "version", $1}' /var/lib/whut-acm-deploy/current || :
    tail -1 /var/lib/whut-acm-deploy/history.log | awk '{print "release", $1, $2, $3, $5, $6}' || :
} > snapshot.tmp
chgrp whut-acm snapshot.tmp
chmod 0640 snapshot.tmp
mv -T snapshot.tmp snapshot
