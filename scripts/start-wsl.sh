#!/bin/bash
set -eu
cd /mnt/d/Xiaoman/project
export COMPOSE_PROJECT_NAME=food13 COMPOSE_FILE=compose.yaml:compose.prebuilt.yaml:compose.monitoring.yaml
mkdir -p /root/canteen-cache
if ! docker info >/dev/null 2>&1; then
  nohup dockerd >/root/canteen-cache/daemon.log 2>&1 </dev/null &
  for n in {1..30}; do docker info >/dev/null 2>&1 && break; sleep 1; done
fi
docker info --format 'Docker {{.ServerVersion}}  {{.DockerRootDir}}'
docker start food13-mysql-1 food13-rabbitmq-1 food13-nacos-1 food13-prometheus-1 food13-grafana-1 food13-zipkin-1
for n in {1..60}; do
  if [ "$(docker inspect -f '{{.State.Health.Status}}' food13-mysql-1)" = healthy ] && [ "$(docker inspect -f '{{.State.Health.Status}}' food13-rabbitmq-1)" = healthy ]; then break; fi
  sleep 2
done
python3 - <<'PY'
from urllib.request import urlopen
from urllib.parse import urlencode
from urllib.error import HTTPError
import time,json
pw=next(l.strip().split('=',1)[1] for l in open('.env') if l.startswith('NACOS_PASSWORD='))
def post(url,**kw):
 return json.load(urlopen('http://127.0.0.1:8848/nacos/v3/auth/user/'+url,urlencode(kw).encode(),timeout=4))
for i in range(60):
 try:
  if post('login',username='nacos',password=pw).get('accessToken'):print('Nacos ready');break
 except HTTPError as e:
  if e.code in (401,403):
   try: post('admin',password=pw)
   except HTTPError: pass
 except OSError: pass
 time.sleep(2)
else:raise SystemExit('Nacos login failed')
PY
docker start food13-menu-service-1 food13-menu-service-2 food13-order-service-1 food13-user-service-1 food13-gateway-service-1
for n in {1..60}; do
  if curl -fsS --max-time 4 http://127.0.0.1:8080/api/dishes >/dev/null 2>&1 && curl -fsS --max-time 4 http://127.0.0.1:19090/api/v1/targets | python3 -c 'import json,sys;t=json.load(sys.stdin)["data"]["activeTargets"];sys.exit(not(len(t)>=5 and all(r["health"]=="up" for r in t)))'; then
    docker compose ps
    exit 0
  fi
  sleep 2
done
docker compose ps -a
exit 1
