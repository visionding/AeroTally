#!/usr/bin/env bash
# Build all backend modules and start the five local services in the background.
# Default SPRING_PROFILES_ACTIVE=memory uses H2 in-memory DB + in-process cache/MQ (no external deps).
# Default profile expects PostgreSQL/Redis/RocketMQ from `make up` or environment overrides.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [ -z "${JAVA_HOME:-}" ] && [ "$(uname -s)" = "Darwin" ] && [ -x /usr/libexec/java_home ]; then
  if jdk21="$(/usr/libexec/java_home -v 21 2>/dev/null)"; then
    export JAVA_HOME="$jdk21"
  fi
fi
if [ -n "${JAVA_HOME:-}" ]; then
  JAVA="$JAVA_HOME/bin/java"
else
  JAVA="java"
fi

RUN_DIR="$ROOT/.data/run"
LOG_DIR="$ROOT/.data/logs"
mkdir -p "$RUN_DIR" "$LOG_DIR"

PROFILE="${SPRING_PROFILES_ACTIVE:-memory}"
echo "backend-up: building jars..."
(cd "$ROOT/backend" && ./mvnw -q -DskipTests package)

start_service() { # name module-dir jar-name health-port
  local name="$1" module_dir="$2" jar_name="$3" port="$4"
  local pidfile="$RUN_DIR/$name.pid"
  if [ -f "$pidfile" ] && kill -0 "$(cat "$pidfile")" 2>/dev/null; then
    echo "backend-up: $name already running (pid $(cat "$pidfile"))"
    return 0
  fi
  local jar="$ROOT/backend/$module_dir/target/$jar_name"
  cp "$jar" "$RUN_DIR/$name.jar"
  nohup env SPRING_PROFILES_ACTIVE="$PROFILE" AUTH_COOKIE_SECURE="${AUTH_COOKIE_SECURE:-false}" \
    "$JAVA" -jar "$RUN_DIR/$name.jar" >"$LOG_DIR/$name.log" 2>&1 &
  echo $! >"$pidfile"
  echo "backend-up: started $name (pid $!, port $port, profile $PROFILE)"
}

start_service iam services/iam-service iam-service-0.1.0.jar 8081
start_service gateway gateway-service gateway-service-0.1.0.jar 8080
start_service navdata services/navdata-service navdata-service-0.1.0.jar 8082
start_service aeroinfo services/aero-info-service aero-info-service-0.1.0.jar 8083
start_service flightplan services/flightplan-service flightplan-service-0.1.0.jar 8084

failed=0
for item in iam:8081 gateway:8080 navdata:8082 aeroinfo:8083 flightplan:8084; do
  name="${item%%:*}"
  port="${item##*:}"
  ok=0
  for _ in $(seq 1 60); do
    if ! kill -0 "$(cat "$RUN_DIR/$name.pid")" 2>/dev/null; then
      break
    fi
    code="$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$port/actuator/health" || true)"
    if [ "$code" = "200" ]; then
      ok=1
      break
    fi
    sleep 1
  done
  if [ "$ok" = "1" ]; then
    echo "backend-up: $name healthy on :$port"
  else
    echo "backend-up: $name FAILED to become healthy; see $LOG_DIR/$name.log" >&2
    tail -n 20 "$LOG_DIR/$name.log" >&2 || true
    failed=1
  fi
done
exit "$failed"
