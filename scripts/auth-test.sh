#!/usr/bin/env bash
set -euo pipefail

base_url=${GATEWAY_URL:-http://127.0.0.1:8080}
base_url=${base_url%/}
: "${AUTH_USER_PASSWORD:?Set AUTH_USER_PASSWORD to the configured demo-user password}"
: "${AUTH_ADMIN_PASSWORD:?Set AUTH_ADMIN_PASSWORD to the configured demo-admin password}"
python=${PYTHON:-python3}
temp_dir=$(mktemp -d)
trap 'rm -rf "$temp_dir"' EXIT

request() {
  local expected=$1 label=$2 method=$3 path=$4
  shift 4
  local actual
  if ! actual=$(curl -sS --max-time 15 -o "$temp_dir/body.json" -w '%{http_code}' \
      -X "$method" "$base_url$path" "$@"); then
    printf 'FAIL %s: connection or request error\n' "$label" >&2
    exit 1
  fi
  if [[ "$actual" != "$expected" ]]; then
    printf 'FAIL %s: expected HTTP %s, got %s\n' "$label" "$expected" "$actual" >&2
    exit 1
  fi
  printf 'PASS %s: HTTP %s\n' "$label" "$actual"
}

login() {
  local username=$1 env_name=$2 expected_role=$3
  "$python" -c 'import json, os, sys; print(json.dumps({"username":sys.argv[1],"password":os.environ[sys.argv[2]]}))' \
    "$username" "$env_name" > "$temp_dir/credentials.json"
  request 200 "login $username ($expected_role)" POST /api/auth/login \
    -H 'Content-Type: application/json' --data-binary "@$temp_dir/credentials.json"
  token=$("$python" -c 'import json,sys; data=json.load(open(sys.argv[1], encoding="utf-8")); assert data["tokenType"] == "Bearer" and data["role"] == sys.argv[2] and data["expiresIn"] > 0; token=data["accessToken"]; assert len(token.split(".")) == 3; print(token)' \
    "$temp_dir/body.json" "$expected_role")
}

request 200 'gateway health' GET /actuator/health
request 200 'menu route' GET /api/dishes
request 401 'orders without token (spoofed headers ignored)' GET /api/orders \
  -H 'X-User-Id: fake-admin' -H 'X-User-Role: ADMIN'
login demo-user AUTH_USER_PASSWORD USER
request 200 'users route with USER token' GET /api/customers -H "Authorization: Bearer $token"
request 200 'orders route with USER token' GET /api/orders -H "Authorization: Bearer $token"
request 403 'USER denied menu write (spoofed ADMIN ignored)' POST /api/dishes \
  -H "Authorization: Bearer $token" -H 'X-User-Role: ADMIN' -H 'Content-Type: application/json' -d '{}'
request 401 'invalid token rejected' GET /api/orders -H 'Authorization: Bearer invalid'
login demo-admin AUTH_ADMIN_PASSWORD ADMIN
request 400 'ADMIN allowed through to menu payload validation' POST /api/dishes \
  -H "Authorization: Bearer $token" -H 'Content-Type: application/json' -d '{}'
if [[ "${CHECK_CLASSROOM:-0}" == 1 ]]; then
  request 401 'students without token' POST /api/students
  "$python" -c 'import json,uuid; print(json.dumps({"studentNumber":"w09-"+uuid.uuid4().hex[:10],"name":"Week 09 Test","major":"Software Engineering"}))' > "$temp_dir/student.json"
  request 201 'student created through gateway' POST /api/students \
    -H "Authorization: Bearer $token" -H 'Content-Type: application/json' --data-binary "@$temp_dir/student.json"
  student_id=$("$python" -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8"))["id"])' "$temp_dir/body.json")
  request 200 'student read through gateway' GET "/api/students/$student_id" -H "Authorization: Bearer $token"
fi
printf 'PASS all gateway/auth checks\n'
