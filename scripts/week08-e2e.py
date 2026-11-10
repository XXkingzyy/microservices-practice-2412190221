"""Verify actual Feign requests against a running Week 08 Compose stack."""

import argparse
import json
import re
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from decimal import Decimal


COMPOSE = ["docker", "compose", "--profile", "week08", "--profile", "classroom"]
MENU_SERVICES = ("menu-service", "menu-service-replica")


def compose(*args, capture=False):
    return subprocess.run(
        [*COMPOSE, *args], check=True, capture_output=capture, text=True,
        encoding="utf-8", errors="replace",
    ).stdout


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def request(port, path, method="GET", payload=None, expected=200, quiet=False):
    url = f"http://127.0.0.1:{port}{path}"
    req = urllib.request.Request(
        url,
        data=None if payload is None else json.dumps(payload).encode(),
        headers={"Content-Type": "application/json"},
        method=method,
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as response:
            status, raw = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, raw = error.code, error.read()
    require(status == expected, f"{method} {url}: expected {expected}, got {status}: {raw!r}")
    if expected == 204:
        require(not raw, f"{method} {url}: expected empty body")
        result = None
    else:
        require(bool(raw), f"{method} {url}: expected JSON body")
        result = json.loads(raw)
    if not quiet:
        if isinstance(result, list):
            detail = f"JSON array with {len(result)} records"
        else:
            detail = json.dumps(result, ensure_ascii=False) if result is not None else "empty body"
        print(f"{method} {path} -> {status} {detail}")
    return result


def wait_healthy(port):
    until = time.monotonic() + 90
    while time.monotonic() < until:
        try:
            if request(port, "/actuator/health", quiet=True)["status"] == "UP":
                return
        except (OSError, AssertionError):
            pass
        time.sleep(2)
    raise RuntimeError(f"Service on port {port} is not UP")


def verify_orders():
    for port in (8081, 8082, 8182, 8083):
        wait_healthy(port)
    suffix = uuid.uuid4().hex
    customer = request(8081, "/api/customers", "POST", {
        "name": "week08-" + suffix[:8], "phone": f"139{int(suffix, 16) % 10**8:08d}",
    }, 201)
    dish = request(8082, "/api/dishes", "POST", {
        "name": "week08-" + suffix[:8], "category": "test", "price": 28, "available": True,
    }, 201)
    dish_id = dish["id"]
    payload = {"customerId": customer["id"], "items": [{"dishId": dish_id, "quantity": 2}]}

    def count_orders():
        orders = request(8083, "/api/orders", quiet=True)
        return sum(order["customerId"] == customer["id"] for order in orders)

    before = count_orders()
    for _ in range(4):
        result = request(8083, "/api/orders", "POST", payload, 201)
        require(Decimal(str(result["totalPrice"])) == Decimal("56"), "Incorrect total")
        require(result["items"][0]["dishId"] == dish_id, "Unexpected order item")
    require(count_orders() == before + 4, "Expected four persisted orders")

    logs = compose("logs", "--no-color", "--since", "10m", "order-service", capture=True)
    pattern = rf"Feign dish={re.escape(dish_id)} menu-instance=(menu-[ab])\b"
    observations = re.findall(pattern, logs)
    print(f"Caller-observed menu instances for {dish_id}: {', '.join(observations)}")
    require(set(observations) == {"menu-a", "menu-b"}, "The caller did not reach both instances")

    missing = {"customerId": customer["id"], "items": [{"dishId": "missing-" + suffix, "quantity": 1}]}
    request(8083, "/api/orders", "POST", missing, 404)
    require(count_orders() == before + 4, "Missing dish caused an order write")

    try:
        compose("stop", *MENU_SERVICES)
        error = request(8083, "/api/orders", "POST", payload, 503)
        require("menu-service" in error.get("detail", ""), "Missing dependency error detail")
        require(count_orders() == before + 4, "Unavailable menu caused an order write")
        print(f"PASS: menu outage returned 503, order count stayed {before + 4}")
    finally:
        compose("start", *MENU_SERVICES)
    for port in (8082, 8182):
        wait_healthy(port)
    # Wait for Nacos to propagate the recovered registrations before the next write.
    time.sleep(5)
    request(8083, "/api/orders", "POST", payload, 201)
    require(count_orders() == before + 5, "Recovery did not persist exactly one order")
    print("PASS: order flow, both menu instances, 404, outage and recovery")


def verify_classroom():
    for port in (8091, 8092, 8093):
        wait_healthy(port)
    suffix = uuid.uuid4().hex[:8]
    student = request(8091, "/api/students", "POST", {
        "studentNumber": suffix, "name": "Week08", "major": "Computer Science",
    }, 201)
    course = request(8092, "/api/courses", "POST", {
        "code": suffix, "title": "Week08 Feign", "capacity": 2,
        "instructor": {"id": "t1", "name": "Teacher", "email": "teacher@example.com"},
        "schedule": {"dayOfWeek": "MONDAY", "startTime": "09:00", "endTime": "10:00"},
    }, 201)
    payload = {"studentId": student["id"], "courseId": course["id"]}
    enrollment = request(8093, "/api/enrollments", "POST", payload, 201)
    course_path = f"/api/courses/{course['id']}"
    enrollment_path = f"/api/enrollments/{enrollment['id']}"
    student_path = f"/api/enrollments/student/{student['id']}"
    require(request(8092, course_path)["enrolled"] == 1, "Seat was not reserved")
    try:
        compose("stop", "course-service")
        error = request(8093, enrollment_path, "DELETE", expected=503)
        require("course-service" in error.get("detail", ""), "Missing course dependency error detail")
        require(any(item["id"] == enrollment["id"] for item in request(8093, student_path)),
                "Enrollment was removed despite failed release")
        print("PASS: failed seat release returned 503 and preserved enrollment")
    finally:
        compose("start", "course-service")
    wait_healthy(8092)
    time.sleep(5)
    request(8093, enrollment_path, "DELETE", expected=204)
    require(request(8092, course_path)["enrolled"] == 0, "Seat was not released")
    require(not request(8093, student_path), "Enrollment was not removed")
    print("PASS: Feign enrollment, outage and withdrawal")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--classroom", action="store_true", help="also verify the classroom services")
    parser.add_argument("--classroom-only", action="store_true", help="only verify the classroom services")
    args = parser.parse_args()
    if not args.classroom_only:
        verify_orders()
    if args.classroom or args.classroom_only:
        verify_classroom()
