"""End-to-end lab check. Creates one customer, dish and order. Does not delete data."""
import base64
import json
import os
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

root = Path(__file__).resolve().parents[1]
cfg = dict(line.split('=', 1) for line in (root / '.env').read_text(encoding='utf-8-sig').splitlines()
           if '=' in line and not line.lstrip().startswith('#'))
cfg.update(os.environ)
gateway = 'http://127.0.0.1:8080'
prom = 'http://127.0.0.1:' + (cfg.get('PROMETHEUS_PORT') or '19090')
grafana = 'http://127.0.0.1:' + (cfg.get('GRAFANA_PORT') or '13000')
zipkin = 'http://127.0.0.1:9411'
services = {'gateway-service', 'order-service', 'menu-service', 'user-service'}


def fetch(url, body=None, **headers):
    req = Request(url, json.dumps(body).encode() if body is not None else None,
                  {'Content-Type': 'application/json', **headers})
    with urlopen(req, timeout=12) as res:
        return json.load(res)


def wait(label, fn):
    end = time.monotonic() + 120
    while time.monotonic() < end:
        try:
            value = fn()
            if value:
                return value
        except (OSError, ValueError) as err:
            if isinstance(err, HTTPError) and err.code in (401, 403):
                raise
        time.sleep(2)
    raise TimeoutError(label)


def query(expr):
    return fetch(prom + '/api/v1/query?' + urlencode({'query': expr}))['data']['result']


def active():
    return fetch(prom + '/api/v1/targets?state=active')['data']['activeTargets']


def count(metric):
    # A restarted Prometheus may retain the previous endpoints for its lookback window.
    current = {(r['labels']['job'], r['labels']['instance']) for r in active()}
    values = [float(row['value'][1]) for row in query(metric)
              if (row['metric']['job'], row['metric']['instance']) in current]
    return sum(values) if values else None


def targets():
    rows = active()
    jobs = [r['labels']['job'] for r in rows if r['health'] == 'up']
    if set(jobs) == services and len(jobs) == len(rows):
        return sorted(jobs)


print('Prometheus UP', wait('scrape targets', targets))
wait('gateway health', lambda: fetch(gateway + '/actuator/health')['status'] == 'UP')
try:
    fetch(gateway + '/actuator/prometheus')
except HTTPError as error:
    if error.code not in (401, 403, 404):
        raise
else:
    raise RuntimeError('Metrics exposed through public gateway')
auth = 'Basic ' + base64.b64encode(('admin:' + cfg['GRAFANA_PASSWORD']).encode()).decode()
panels = fetch(grafana + '/api/dashboards/uid/food-overview', Authorization=auth)['dashboard']['panels']
if len(panels) < 8:
    raise RuntimeError('Incomplete dashboard')
for panel in panels:
    query(panel['targets'][0]['expr'])
print('Grafana panels', len(panels))
metrics = ['food_orders_committed_total', 'food_notifications_total{result="success"}']
before = [count(m) for m in metrics]
if None in before:
    raise RuntimeError('Missing business metrics')
token = wait('login', lambda: fetch(gateway + '/api/auth/login', dict(
    username='demo-admin', password=cfg['AUTH_ADMIN_PASSWORD'])))['accessToken']
headers = {'Authorization': 'Bearer ' + token}
trace = uuid.uuid4().hex
tag = 'obs-' + trace[:10]
customer = fetch(gateway + '/api/customers', dict(name=tag, email=tag+'@example.com', phone='13800138000'), **headers)['id']
dish = fetch(gateway + '/api/dishes', dict(name=tag, category='lab', price=18, available=True), **headers)['id']
order = fetch(gateway + '/api/orders', dict(customerId=customer, items=[dict(dishId=dish, quantity=1)]),
              traceparent='00-'+trace+'-0123456789abcdef-01', **headers)['id']
print('Order', order, 'trace', trace)
wait('notification', lambda: fetch(gateway + f'/api/customers/{customer}/order-notifications/{order}', **headers)['orderId'] == order)
for metric, start in zip(metrics, before):
    wait(metric, lambda: (count(metric) or 0) >= start + 1)
    print(metric, start, '->', count(metric))
def complete_trace():
    rows = fetch(zipkin + '/api/v2/trace/' + trace)
    endpoints = {(s.get('kind'), s.get('localEndpoint', {}).get('serviceName')) for s in rows}
    expected = {('SERVER', service) for service in services}
    expected.update({('PRODUCER', 'order-service'), ('CONSUMER', 'user-service')})
    return rows if expected <= endpoints else None


spans = wait('Zipkin trace including RabbitMQ', complete_trace)
names = {s.get('localEndpoint', {}).get('serviceName') for s in spans}
print('Zipkin', sorted(names), sorted({s.get('kind','INTERNAL') for s in spans}))
if not services <= names:
    raise RuntimeError('Incomplete synchronous trace')
print('PASS', zipkin + '/zipkin/traces/' + trace)
