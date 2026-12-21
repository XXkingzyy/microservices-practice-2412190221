#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
export COMPOSE_PROJECT_NAME="${COMPOSE_PROJECT_NAME:-foodfourlab}"
export COMPOSE_FILE="${COMPOSE_FILE:-compose.yaml:compose.monitoring.yaml}"
test -f .env || python3 scripts/prepare-four-service-env.py
# No daemon changes and no cross-project stop/restart.
docker info >/dev/null
docker compose config --quiet
docker compose up -d --build mysql-user mysql-menu mysql-order mysql-notification rabbitmq nacos zipkin prometheus grafana
python3 - <<'PY'
import json, os, time
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import urlopen
with open('.env', encoding='utf-8-sig') as f:
    cfg = dict(s.strip().split('=', 1) for s in f if '=' in s and not s.lstrip().startswith('#'))
cfg.update(os.environ)
base = 'http://127.0.0.1:' + cfg.get('FOOD_NACOS_PORT', '38848') + '/nacos/v3/auth/user/'
password = cfg['NACOS_PASSWORD']
def post(path, **data):
    with urlopen(base + path, urlencode(data).encode(), timeout=4) as result:
        return json.load(result)
for _ in range(70):
    try:
        if post('login', username=cfg.get('NACOS_USERNAME', 'nacos'), password=password).get('accessToken'):
            print('Nacos ready')
            break
    except HTTPError as exc:
        if exc.code in (401, 403):
            try:
                post('admin', password=password)
            except (OSError, ValueError):
                pass
    except (OSError, ValueError):
        pass
    time.sleep(2)
else:
    raise SystemExit('Nacos login failed. On an existing volume, use its existing credentials.')
PY
docker compose up -d --build --scale menu-service=2 gateway-service
python3 - <<'PY'
import json, os, time
from urllib.request import urlopen
with open('.env', encoding='utf-8-sig') as f:
    cfg = dict(s.strip().split('=', 1) for s in f if '=' in s and not s.lstrip().startswith('#'))
cfg.update(os.environ)
def get(port, path):
    with urlopen('http://127.0.0.1:' + port + path, timeout=4) as r:
        return json.load(r)
for _ in range(65):
    try:
        targets = get(cfg.get('PROMETHEUS_PORT', '39091'), '/api/v1/targets')['data']['activeTargets']
        jobs = {'gateway-service', 'menu-service', 'notification-service', 'order-service', 'user-service'}
        if (len(targets) == 6 and {t['labels']['job'] for t in targets} == jobs
                and all(t['health'] == 'up' for t in targets)
                and get(cfg.get('FOOD_GATEWAY_PORT', '38081'), '/actuator/health')['status'] == 'UP'):
            print('Gateway UP; all six Prometheus targets UP')
            break
    except (OSError, ValueError):
        pass
    time.sleep(2)
else:
    raise SystemExit('Gateway or metrics did not become healthy; inspect docker compose ps and logs.')
PY
docker compose ps
