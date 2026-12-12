#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
"${PYTHON:-python3}" -u - <<'PY'
import json, os, subprocess, time, uuid
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.parse import urlencode

cfg = dict(line.split('=',1) for line in Path('.env').read_text(encoding='utf-8-sig').splitlines()
           if '=' in line and not line.startswith('#'))
cfg.update(os.environ)
base = cfg.get('BASE_URL','http://127.0.0.1:8080')
ns = 'http://127.0.0.1:8848/nacos/v3/'
svc = 'menu-service'
tag = 'W12-' + uuid.uuid4().hex[:8]
def check(ok, label):
    if not ok:
        raise RuntimeError(label)

def docker(*args):
    return subprocess.check_output(['docker',*args],text=True,timeout=120).strip()

def wait(label, fn):
    start=time.monotonic()
    tries=0
    while time.monotonic()-start < 150:
        tries+=1
        try:
            result=fn()
            if result:
                print(f'{label} OK  attempts={tries}  elapsed={time.monotonic()-start:.1f}s')
                return result
        except (OSError,ValueError) as e:
            if tries==1: print(label,'waiting',type(e).__name__,getattr(e,'code',''))
        time.sleep(2)
    raise TimeoutError(label)

def api(path,body=None,token=None):
    h={'Content-Type':'application/json'}
    if token: h['Authorization']='Bearer '+token
    req=Request(base+path,json.dumps(body).encode() if body else None,h)
    with urlopen(req,timeout=10) as r:
        return json.load(r),r.headers.get('X-Menu-Instance')

def scale(n):
    print('docker compose up -d --no-deps --scale',svc+'='+str(n),svc)
    docker('compose','up','-d','--no-deps','--scale',svc+'='+str(n),svc)

def ready(n):
    ids=docker('compose','ps','-q',svc).split()
    check(len(ids)==n,'Compose count')
    hosts={}
    for cid in ids:
        ip=docker('inspect','-f','{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}',cid)
        hosts[ip]=cid[:12]
    def registered():
        q=urlencode(dict(serviceName=svc,groupName='PERSONAL_GROUP',accessToken=access,
                         namespaceId=cfg.get('NACOS_NAMESPACE') or 'public'))
        with urlopen(ns+'admin/ns/instance/list?'+q,timeout=6) as r:
            data=json.load(r)['data']
        return {x['ip'] for x in data if x['healthy'] and x['enabled'] and x['port']==8082}==set(hosts)
    wait('Nacos PERSONAL_GROUP@@'+svc,registered)
    print(docker('compose','ps','--format','{{.Name}}  {{.ID}}  {{.State}}',svc))
    for ip,cid in hosts.items(): print('Nacos',cid,ip+':8082 healthy=true')
    return set(hosts.values())

def create(suffix):
    body=dict(name=tag+suffix,category='lab',price=12.5,available=True)
    data,_=api('/api/dishes',body,token)
    check(data.get('id') and all(data.get(k)==v for k,v in body.items()),'POST response')
    print('POST /api/dishes',data['id'],body['name'],'12.50')
    return dict(body,id=data['id'])

def read(row,expected):
    seen=set()
    def query():
        data,host=api('/api/dishes/'+row['id'])
        check(all(data.get(k)==v for k,v in row.items()),'GET field mismatch')
        if host not in seen:
            print('GET',data['id'],data['name'],data['price'],'X-Menu-Instance='+str(host))
        seen.add(host)
        return expected<=seen
    wait('GET via gateway',query)

print('Gateway',base,'| mysql:3306/menudb')
form=urlencode(dict(username=cfg.get('NACOS_USERNAME','nacos'),password=cfg['NACOS_PASSWORD'])).encode()
with urlopen(ns+'auth/user/login',form,timeout=10) as r:
    access=json.load(r)['accessToken']
scale(1)
first,=ready(1)
token=wait('Admin login',lambda:api('/api/auth/login',dict(username='demo-admin',password=cfg['AUTH_ADMIN_PASSWORD']))[0]['accessToken'])
wait('Menu ready',lambda:api('/api/dishes')[0] is not None)
a=create('-A')
read(a,{first})
try:
    scale(2)
    both=ready(2)
    check(first in both,'original container replaced')
    read(a,both)
    print('docker stop',first)
    docker('stop',first)
    remaining=ready(1)
    check(remaining==both-{first},'wrong survivor')
    read(a,remaining)
    b=create('-B')
    check(a['id']!=b['id'],'duplicate ID')
    read(b,remaining)
finally:
    print('docker start',first)
    docker('start',first)
    try:
        ready(2)
    finally:
        scale(1)
last=ready(1)
read(a,last)
read(b,last)
print('PASS | both records and all fields verified')
PY
