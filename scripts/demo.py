"""Local Windows demo launcher for a three-instance foodsplit deployment."""
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.request import urlopen
import webbrowser

root = Path(__file__).resolve().parents[1]
os.chdir(root)
check_only = '--check' in sys.argv
env = dict(line.split('=', 1) for line in Path('.env').read_text(encoding='utf-8-sig').splitlines()
           if '=' in line and not line.lstrip().startswith('#'))
base = 'http://127.0.0.1:' + (env.get('FOOD_GATEWAY_PORT') or '18081') + '/'
prom = 'http://127.0.0.1:' + (env.get('PROMETHEUS_PORT') or '29090')


def get(url):
    with urlopen(url, timeout=4) as response:
        return json.load(response)


def ready():
    try:
        targets = get(prom + '/api/v1/targets')['data']['activeTargets']
        jobs = {t['labels']['job'] for t in targets if t['health'] == 'up'}
        return (len(jobs) >= 4 and sum(t["health"]=="up" for t in targets) >= 5 and get(base+'actuator/health')['status'] == 'UP'
                and isinstance(get(base+'api/dishes'), list))
    except (OSError, ValueError, KeyError):
        return False


if not check_only and not ready():
    print('正在启动 D 盘 Ubuntu24 的食堂容器，请稍候…')
    subprocess.run(['wsl.exe','-d','Ubuntu24','-u','root','--','bash',
                    '/mnt/d/Xiaoman/project/scripts/start-wsl.sh'],check=True)
for _ in range(50):
    if ready():
        break
    time.sleep(2)
else:
    sys.exit('服务未就绪，请检查 Ubuntu24 的 Docker 引擎。首次部署见 docs/monitoring.md。')
keys = {'1':'AUTH_USER_PASSWORD', '2':'AUTH_ADMIN_PASSWORD', '3':'GRAFANA_PASSWORD'}
if not all(env.get(key) for key in keys.values()):
    sys.exit('请检查本地 .env 的三个演示密码。')
print('食堂已就绪', base)
if check_only:
    sys.exit(0)
webbrowser.open_new_tab(base)
print('按数字后回车，密码会复制到剪贴板。请在网页上粘贴，不要在投屏时打开剪贴板历史。')
while True:
    choice = input('1 顾客   2 管理员   3 Grafana   4 再开一个标签页   0 清空剪贴板并退出助手\n> ').strip()
    if choice == '4':
        webbrowser.open_new_tab(base)
    elif choice in keys or choice == '0':
        value = '' if choice == '0' else env[keys[choice]]
        subprocess.run(['clip.exe'], input=value.encode('utf-16le'), check=True)
        if choice == '0':
            break
        print('已复制，请按 Ctrl+V。')
