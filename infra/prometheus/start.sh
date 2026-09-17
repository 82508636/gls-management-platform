#!/bin/sh
set -eu

# Values are environment-driven; validate before rendering configuration.
for duration in "$PROMETHEUS_SCRAPE_INTERVAL" "$PROMETHEUS_SCRAPE_TIMEOUT" "$PROMETHEUS_RETENTION_TIME"; do
  printf '%s\n' "$duration" | grep -Eq '^[1-9][0-9]*(ms|s|m|h|d|w|y)$' || {
    echo 'Invalid Prometheus duration (use a positive integer and a unit).' >&2; exit 1;
  }
done
printf '%s\n' "$PROMETHEUS_RETENTION_SIZE" | grep -Eq '^[1-9][0-9]*(MB|GB)$' || {
  echo 'Invalid Prometheus retention size (use a positive integer in MB or GB).' >&2; exit 1;
}

for duration in "$ALERT_FOR" "$ALERT_DOWN_FOR"; do
  printf '%s\n' "$duration" | grep -Eq '^[1-9][0-9]*(s|m|h)$' || exit 1
done
for number in "$ALERT_ERROR_RATIO" "$ALERT_LATENCY_SECONDS" "$ALERT_MEMORY_RATIO" "$ALERT_MIN_REQUEST_RATE"; do
  printf '%s\n' "$number" | grep -Eq '^[0-9]+([.][0-9]+)?$' || exit 1
done
awk -v e="$ALERT_ERROR_RATIO" -v m="$ALERT_MEMORY_RATIO" -v l="$ALERT_LATENCY_SECONDS" -v r="$ALERT_MIN_REQUEST_RATE" 'BEGIN { exit !(e>0 && e<=1 && m>0 && m<=1 && l>0 && r>0) }'
sed -e "s/@FOR@/$ALERT_FOR/g" -e "s/@DOWN_FOR@/$ALERT_DOWN_FOR/g" \
    -e "s/@ERROR@/$ALERT_ERROR_RATIO/g" -e "s/@LATENCY@/$ALERT_LATENCY_SECONDS/g" \
    -e "s/@MEMORY@/$ALERT_MEMORY_RATIO/g" -e "s/@RATE@/$ALERT_MIN_REQUEST_RATE/g" \
    /etc/prometheus/alerts.yml.template > /tmp/alerts.yml
{
  printf 'global:\n  scrape_interval: %s\n  scrape_timeout: %s\n' "$PROMETHEUS_SCRAPE_INTERVAL" "$PROMETHEUS_SCRAPE_TIMEOUT"
  cat /etc/prometheus/targets.yml
  printf '\nrule_files: ["/tmp/alerts.yml"]\n'
} > /tmp/prometheus.yml

/bin/promtool check config /tmp/prometheus.yml
if [ "${1:-}" = '--check' ]; then exit 0; fi
exec /bin/prometheus \
  --config.file=/tmp/prometheus.yml \
  --storage.tsdb.path=/prometheus \
  --storage.tsdb.retention.time="$PROMETHEUS_RETENTION_TIME" \
  --storage.tsdb.retention.size="$PROMETHEUS_RETENTION_SIZE" \
  --storage.tsdb.wal-compression \
  --query.max-concurrency=4 \
  --query.max-samples=500000 \
  --query.timeout=15s \
  --web.listen-address=0.0.0.0:9090
