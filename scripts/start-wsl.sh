#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
export COMPOSE_PROJECT_NAME=foodsplit COMPOSE_FILE=compose.yaml:compose.prebuilt.yaml:compose.monitoring.yaml
if ! docker info >/dev/null 2>&1; then
  mkdir -p /mnt/d/Xiaoman/cache
  nohup dockerd >/mnt/d/Xiaoman/cache/foodsplit-dockerd.log 2>&1 </dev/null &
  for n in {1..40}; do docker info >/dev/null 2>&1 && break; sleep 2; done
fi
docker compose up -d --no-build rabbitmq nacos zipkin prometheus grafana
python3 - <<'PY'
from urllib.request import urlopen
from urllib.parse import urlencode
from urllib.error import HTTPError
import time,json
pw=next(l.strip().split('=',1)[1] for l in open('.env') if l.startswith('NACOS_PASSWORD='))
def post(url,**kw):
 return json.load(urlopen('http://127.0.0.1:18848/nacos/v3/auth/user/'+url,urlencode(kw).encode(),timeout=4))
for i in range(70):
 try:
  if post('login',username='nacos',password=pw).get('accessToken'):print('Nacos ready');break
 except HTTPError as e:
  if e.code in (401,403):
   try: post('admin',password=pw)
   except Exception: pass
 except (OSError,ValueError): pass
 time.sleep(2)
else:raise SystemExit('Nacos login failed')
PY
docker compose up -d --no-build --scale menu-service=2 gateway-service
for n in {1..65}; do
 if curl -fsS --max-time 4 http://127.0.0.1:18081/api/dishes >/dev/null 2>&1 && curl -fsS --max-time 4 http://127.0.0.1:29090/api/v1/targets | python3 -c 'import json,sys;t=json.load(sys.stdin)["data"]["activeTargets"];sys.exit(not(len(t)>=5 and all(r["health"]=="up" for r in t)))'; then
  docker compose ps
  exit 0
 fi
 sleep 2
done
docker compose ps -a; exit 1
