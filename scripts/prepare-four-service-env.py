"""Create private Compose settings without replacing an existing .env."""
from pathlib import Path
import secrets,base64,re
root=Path(__file__).resolve().parents[1]
template=(root/'.env.example').read_text(encoding='utf-8-sig')
tokens={'NACOS_AUTH_TOKEN','APP_AUTH_JWT_SECRET'}
seen=set(); out=[]
for line in template.splitlines():
    m=re.fullmatch(r'([A-Z][A-Z0-9_]*)=(.*)',line)
    if m:
        key,value=m.groups();seen.add(key)
        if key in tokens:value=base64.b64encode(secrets.token_bytes(48)).decode()
        elif ('PASSWORD' in key or key in {'NACOS_AUTH_IDENTITY_KEY','NACOS_AUTH_IDENTITY_VALUE'}):value=secrets.token_urlsafe(30)
        line=key+'='+value
    out.append(line)
assert {'NACOS_AUTH_TOKEN','APP_AUTH_JWT_SECRET','MYSQL_NOTIFICATION_ROOT_PASSWORD','MYSQL_NOTIFICATION_APP_PASSWORD'}<=seen
with (root/'.env').open('x',encoding='utf8',newline='\n') as f:f.write('\n'.join(out)+'\n')
print('Created a private .env for newly created lab volumes; do not display or share it.')
