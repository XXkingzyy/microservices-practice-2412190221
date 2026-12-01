#!/usr/bin/env bash
set -euo pipefail

base=${GATEWAY_URL:-http://127.0.0.1:8080}
base=${base%/}
: "${AUTH_ADMIN_PASSWORD:?Set AUTH_ADMIN_PASSWORD to your local demo-admin password}"
python=${PYTHON:-python3}
scratch=$(mktemp -d)
worker_stopped=0
compose() { docker compose --profile classroom "$@"; }
cleanup() {
  if [[ "$worker_stopped" == 1 ]]; then
    compose start classroom-notification-service >&2 || true
  fi
  rm -rf "$scratch"
}
trap cleanup EXIT

json() {
  "$python" -c 'import json,sys; print(json.load(sys.stdin)[sys.argv[1]])' "$1" < "$scratch/body"
}

request() {
  local method=$1 path=$2 payload=${3:-} status
  local -a options=(-sS --max-time 15 -X "$method" -o "$scratch/body" -w '%{http_code}')
  [[ -z "${token:-}" ]] || options+=(-H "Authorization: Bearer $token")
  if [[ -n "$payload" ]]; then
    printf '%s' "$payload" > "$scratch/request"
    options+=(-H 'Content-Type: application/json' --data-binary "@$scratch/request")
  fi
  status=$(curl "${options[@]}" "$base$path")
  printf '%s' "$status"
}

require_status() {
  local expected=$1 method=$2 path=$3 payload=${4:-} actual
  actual=$(request "$method" "$path" "$payload")
  if [[ "$actual" != "$expected" ]]; then
    printf 'FAIL %s %s: expected HTTP %s, got %s\n' "$method" "$path" "$expected" "$actual" >&2
    exit 1
  fi
  printf 'PASS %s %s -> HTTP %s\n' "$method" "$path" "$actual"
}

await_result() {
  local path=$1 event_type=$2 field=$3 expected=$4 actual
  for ((attempt=1; attempt<=20; attempt++)); do
    actual=$(request GET "$path")
    if [[ "$actual" == 200 ]]; then
      [[ "$(json eventType)" == "$event_type" && "$(json "$field")" == "$expected" ]] || {
        printf 'FAIL: unexpected event type or entity at %s\n' "$path" >&2; exit 1;
      }
      printf 'PASS GET %s -> HTTP 200 %s eventId=%s\n' "$path" "$event_type" "$(json eventId)"
      return
    fi
    [[ "$actual" == 404 ]] || { printf 'FAIL %s HTTP %s\n' "$path" "$actual" >&2; exit 1; }
    sleep 1
  done
  printf 'FAIL: no consumer result after 20 attempts: %s\n' "$path" >&2
  exit 1
}

payload=$("$python" -c 'import json,os; print(json.dumps(dict(username="demo-admin",password=os.environ["AUTH_ADMIN_PASSWORD"])))')
require_status 200 POST /api/auth/login "$payload"
token=$(json accessToken)
suffix=$("$python" -c 'import uuid; print(uuid.uuid4().hex[:10])')
require_status 201 POST /api/customers "{\"name\":\"Week 11 $suffix\",\"email\":\"week11-$suffix@example.com\",\"phone\":\"13800138000\"}"
customer=$(json id)
require_status 201 POST /api/dishes "{\"name\":\"Week 11 $suffix\",\"category\":\"lunch\",\"price\":18,\"available\":true}"
dish=$(json id)
require_status 404 GET "/api/customers/$customer/order-notifications/unknown-$suffix"
require_status 201 POST /api/orders "{\"customerId\":\"$customer\",\"items\":[{\"dishId\":\"$dish\",\"quantity\":1}]}"
order=$(json id)
await_result "/api/customers/$customer/order-notifications/$order" order.created.v1 orderId "$order"

if [[ "${1:-}" == --classroom || "${1:-}" == --pause-classroom ]]; then
  require_status 201 POST /api/students "{\"studentNumber\":\"w11-$suffix\",\"name\":\"Week 11 Student\",\"major\":\"Software Engineering\"}"
  student=$(json id)
  require_status 201 POST /api/courses "{\"code\":\"w11-$suffix\",\"title\":\"Messaging\",\"instructor\":{\"id\":\"w11-instructor\",\"name\":\"Instructor\",\"email\":\"instructor@example.com\"},\"schedule\":{\"dayOfWeek\":\"MONDAY\",\"startTime\":\"09:00\",\"endTime\":\"10:00\"},\"capacity\":10}"
  course=$(json id)
  require_status 404 GET "/api/students/$student/enrollment-notifications/unknown-$suffix"
  if [[ "${1:-}" == --pause-classroom ]]; then
    require_status 201 POST /api/enrollments "{\"studentId\":\"$student\",\"courseId\":\"$course\"}"
    first_enrollment=$(json id)
    await_result "/api/students/$student/enrollment-notifications/$first_enrollment" enrollment.created.v1 enrollmentId "$first_enrollment"
    require_status 204 DELETE "/api/enrollments/$first_enrollment"
    worker_stopped=1
    compose stop classroom-notification-service
    printf 'PASS notification worker stopped; student service remains online\n'
    require_status 200 GET "/api/students/$student"
  fi
  require_status 201 POST /api/enrollments "{\"studentId\":\"$student\",\"courseId\":\"$course\"}"
  enrollment=$(json id)
  if [[ "${1:-}" == --pause-classroom ]]; then
    read -r count consumers < <(compose exec -T rabbitmq rabbitmqctl -q list_queues name messages_ready consumers |
      awk '$1 == "classroom.enrollment.notification" {gsub(/\r/, "", $3); print $2, $3}')
    if [[ ! "$count" =~ ^[1-9][0-9]*$ || "$consumers" != 0 ]]; then
      printf 'FAIL expected a waiting enrollment event with no consumer, observed ready=%s consumers=%s\n' "$count" "$consumers" >&2; exit 1
    fi
    printf 'PASS queue classroom.enrollment.notification messages_ready=%s consumers=%s\n' "$count" "$consumers"
    compose start classroom-notification-service
    worker_stopped=0
    for ((attempt=1; attempt<=30; attempt++)); do
      status=$(request GET "/api/students/$student/enrollment-notifications/$enrollment")
      [[ "$status" == 200 || "$status" == 404 ]] && break
      sleep 1
    done
  fi
  await_result "/api/students/$student/enrollment-notifications/$enrollment" enrollment.created.v1 enrollmentId "$enrollment"
  require_status 204 DELETE "/api/enrollments/$enrollment"
fi
printf 'PASS all requested message flows\n'
