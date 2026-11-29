"""Publish Nacos examples and verify the configuration observed by running services."""

import argparse
import base64
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

EXAMPLES = Path(__file__).resolve().parents[1] / "nacos-config"
GROUP = "FOOD_CONFIG"
USER_CONFIG = "user-service.yaml"
TTL = re.compile(r"^([ \t]*jwt-ttl-seconds:)[ \t]*(\d+)[ \t]*$", re.MULTILINE)
SERVICES = {
    "user": "http://127.0.0.1:18081",
    "menu": "http://127.0.0.1:18082",
    "order": "http://127.0.0.1:18083",
}


def request(url, method="GET", query=None, form=None, payload=None, headers=None):
    headers = dict(headers or {})
    data = None
    if query:
        url += "?" + urlencode(query)
    if form is not None:
        data = urlencode(form).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    if payload is not None:
        data = json.dumps(payload).encode()
        headers["Content-Type"] = "application/json"
    with urlopen(Request(url, data=data, headers=headers, method=method), timeout=10) as response:
        return json.load(response)


class Nacos:
    def __init__(self):
        self.url = os.getenv("NACOS_HTTP_URL", "http://127.0.0.1:8848").rstrip("/") + "/nacos/v3"
        login = request(self.url + "/auth/user/login", "POST", form={
            "username": os.getenv("NACOS_USERNAME", "nacos"),
            "password": os.environ["NACOS_PASSWORD"],
        })
        self.headers = {"accessToken": login["accessToken"]}

    def admin(self, path, method="GET", query=None, form=None):
        result = request(self.url + "/admin" + path, method, query, form, headers=self.headers)
        if result["code"] != 0:
            raise RuntimeError(f"Nacos {path} returned code {result['code']}: {result.get('message')}")
        return result["data"]

    def ensure_namespace(self, namespace):
        try:
            self.admin("/core/namespace", query={"namespaceId": namespace})
        except HTTPError as error:
            if error.code != 404:
                raise
            self.admin("/core/namespace", "POST", form={
                "namespaceId": namespace, "namespaceName": namespace,
                "namespaceDesc": "Food ordering configuration",
            })

    def config(self, namespace, group, data_id):
        try:
            return self.admin("/cs/config", query={
                "namespaceId": namespace, "groupName": group, "dataId": data_id,
            })
        except HTTPError as error:
            if error.code != 404:
                raise
            return None

    def publish(self, namespace, group, data_id, content):
        if not self.admin("/cs/config", "POST", form={
            "namespaceId": namespace, "groupName": group, "dataId": data_id,
            "content": content, "type": "yaml",
        }):
            raise RuntimeError(f"Nacos did not publish {namespace}/{group}/{data_id}")


def seed(client, namespace, group, folder):
    for path in sorted((EXAMPLES / folder).glob("*.yaml")):
        if client.config(namespace, group, path.name) is not None:
            print(f"EXISTS {namespace} / {group} / {path.name}")
            continue
        client.publish(namespace, group, path.name, path.read_text(encoding="utf-8"))
        print(f"PUBLISHED {namespace} / {group} / {path.name}")


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def metric(base, name):
    return request(f"{base.rstrip('/')}/actuator/metrics/{name}")["measurements"][0]["value"]


def login_ttl(base):
    login = request(base.rstrip("/") + "/api/auth/login", "POST", payload={
        "username": "demo-user", "password": os.environ["AUTH_USER_PASSWORD"],
    })
    payload = login["accessToken"].split(".")[1]
    claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    ttl = login["expiresIn"]
    require(claims["exp"] - claims["iat"] == ttl, "JWT claims disagree with expiresIn")
    return ttl


def wait_for_ttl(base, expected):
    for attempt in range(30):
        actual = login_ttl(base)
        if actual == expected:
            return actual
        time.sleep(1)
    raise RuntimeError(f"Expected TTL {expected}s, got {actual}s after 30 checks")


def verify(client, namespace, updated):
    bases = {service: os.getenv(f"{service.upper()}_ACTUATOR_BASE", base)
             for service, base in SERVICES.items()}
    login_base = os.getenv("CONFIG_TEST_LOGIN_BASE", bases["user"])
    original = client.config(namespace, GROUP, USER_CONFIG)
    require(original is not None, f"Missing {namespace}/{GROUP}/{USER_CONFIG}")
    old_content = original["content"]
    match = list(TTL.finditer(old_content))
    require(len(match) == 1, "Expected one numeric jwt-ttl-seconds key")
    initial = int(match[0][2])
    require(initial != updated, "Choose a TTL different from the current value")
    common = client.config(namespace, GROUP, "common-mysql.yaml")
    require(common is not None, f"Missing {namespace}/{GROUP}/common-mysql.yaml")
    maximum = re.search(r"^\s*maximum-pool-size:\s*(\d+)\s*$", common["content"], re.MULTILINE)
    require(maximum is not None, "Expected maximum-pool-size in common-mysql.yaml")
    expected_pool = int(maximum[1])
    print(f"Nacos namespace={namespace}, group={GROUP}")
    for service, base in bases.items():
        pool = metric(base, "hikaricp.connections.max")
        require(pool == expected_pool, f"{service} pool maximum {pool} differs from Nacos {expected_pool}")
        print(f"{service}-service actual Hikari maximum: {pool:g}")
    started = metric(bases["user"], "process.start.time")
    before = login_ttl(login_base)
    require(before == initial, f"Initial login TTL {before}s does not match Nacos {initial}s")
    print(f"Before publish: JWT expiresIn={before}s, exp-iat={before}s")
    print(f"JVM start before: {started:.3f}")
    new_content = TTL.sub(lambda key: f"{key[1]} {updated}", old_content)
    client.publish(namespace, GROUP, USER_CONFIG, new_content)
    try:
        after = wait_for_ttl(login_base, updated)
        same_start = metric(bases["user"], "process.start.time")
        require(same_start == started, "user-service restarted during verification")
        print(f"After publish:  JWT expiresIn={after}s, exp-iat={after}s")
        print(f"JVM start after:  {same_start:.3f}")
    finally:
        current = client.config(namespace, GROUP, USER_CONFIG)
        require(current and current["content"] == new_content,
                "Nacos content changed during the test. Preserve the concurrent edit.")
        client.publish(namespace, GROUP, USER_CONFIG, old_content)
    restored = wait_for_ttl(login_base, initial)
    print(f"Restored: JWT expiresIn={restored}s")
    print("PASS: shared configuration loaded, JWT TTL changed without restarting user-service")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["seed", "seed-classroom", "verify"])
    parser.add_argument("--namespace", choices=["dev", "test"],
                        default=os.getenv("FOOD_CONFIG_NAMESPACE", "dev"))
    parser.add_argument("--updated-ttl", type=int, default=600)
    args = parser.parse_args()
    require(args.namespace in ("dev", "test"), "Use dev or test for this verification script")
    require(60 <= args.updated_ttl <= 3600, "TTL must be within 60–3600 seconds")
    client = Nacos()
    if args.action == "seed-classroom":
        seed(client, "public", "DEFAULT_GROUP", "classroom")
    elif args.action == "seed":
        for namespace in ("dev", "test"):
            client.ensure_namespace(namespace)
            seed(client, namespace, GROUP, namespace)
    else:
        verify(client, args.namespace, args.updated_ttl)


if __name__ == "__main__":
    try:
        main()
    except (HTTPError, OSError, KeyError, RuntimeError, ValueError) as error:
        sys.exit(f"FAIL: {error}")
