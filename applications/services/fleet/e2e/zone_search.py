"""F12 smoke test against packaged Identity, Fleet and Geolocation, with private test databases.

From applications/, package the three services with JDK 21, then run:
    ./mvnw -B -pl services/users,services/geolocation,services/fleet -am package -DskipTests
    python services/fleet/e2e/zone_search.py

Requires Docker and Python 3.10+. No persistent data or production credentials are used.
"""

import base64
import json
import os
import secrets
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack
from pathlib import Path


SERVICES = Path(__file__).resolve().parents[2]
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def docker(*args, **kwargs):
    return subprocess.run(["docker", *args], check=True, text=True,
                          stdout=subprocess.PIPE, **kwargs).stdout.strip()


def sql(container, database, query):
    docker("exec", "-i", container, "psql", "-U", "postgres", "-d", database,
           "-v", "ON_ERROR_STOP=1", input=query)


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def wait_for(label, ready):
    for _ in range(90):
        try:
            if ready():
                return
        except (urllib.error.URLError, ConnectionError, TimeoutError, subprocess.CalledProcessError):
            pass
        time.sleep(1)
    raise TimeoutError(f"{label} did not become ready")


def stop(service):
    if service.poll() is None:
        service.terminate()
        try:
            service.wait(timeout=10)
        except subprocess.TimeoutExpired:
            service.kill()
            service.wait()


def start(stack, database, port, db_port, common, *, test_main=None, **settings):
    jar, = (SERVICES / database / "target").glob("*.jar")
    cwd = stack.enter_context(tempfile.TemporaryDirectory())
    env = {key: val for key, val in os.environ.items()
           if key.upper() in {"PATH", "JAVA_HOME", "SYSTEMROOT", "TEMP", "TMP", "HOME", "USERPROFILE"}}
    env.update(common, **settings, PORT=str(port), DB_USER=database,
               DB_URL=f"jdbc:postgresql://127.0.0.1:{db_port}/{database}")
    launch = ["-jar", str(jar)]
    if test_main:
        launch = [f"-Dloader.path={jar.parent / 'test-classes'}", f"-Dloader.main={test_main}",
                  "-cp", str(jar), "org.springframework.boot.loader.launch.PropertiesLauncher"]
    process = subprocess.Popen(
        ["java", "-Xmx384m", *launch, "--server.address=127.0.0.1", f"--server.port={port}"],
        stdin=subprocess.PIPE if test_main else None,
        cwd=cwd, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    if process.stdin:
        stack.callback(process.stdin.close)
    stack.callback(stop, process)
    return process


def request(method, url, expected=200, token=None, body=None, basic=None, if_match=None):
    headers, data = {}, None
    if if_match:
        headers["If-Match"] = if_match
    if token:
        headers["Authorization"] = "Bearer " + token
    if basic:
        headers["Authorization"] = "Basic " + base64.b64encode(basic.encode()).decode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
        data = b"grant_type=client_credentials"
    elif body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        response = HTTP.open(urllib.request.Request(url, data, headers, method=method), timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        if response.status != expected:
            raise AssertionError(f"{method} {url.split('?')[0]} expected {expected}, got {response.status}")
        return json.loads(response.read())


def check_page(page, expected, more=False):
    if [v["id"] for v in page["items"]] != expected or any(v["status"] != "AVAILABLE" for v in page["items"]):
        raise AssertionError("Unexpected vehicle order, availability or membership")
    if bool(page["nextCursor"]) != more:
        raise AssertionError("Unexpected continuation")


def exercise(container, identity, fleet, admin, reservations_secret):
    login = request("POST", identity + "/auth/login", body=admin)["accessToken"]
    service = request("POST", identity + "/auth/token",
                      basic="reservations:" + reservations_secret)["access_token"]
    zone = uuid.uuid4()
    search = f"{fleet}/zones/{zone}/available-vehicles"
    request("GET", search, 401)
    request("GET", search, 403, service)
    request("GET", search, 404, login)
    sql(container, "geolocation", f"""
        INSERT INTO zones(id,name,active,geofence) VALUES ('{zone}','F12',true,
          '{{"type":"Polygon","coordinates":[[[-16,28],[-15,28],[-15,29],[-16,29],[-16,28]]]}}');
    """)
    check_page(request("GET", search, token=login), [])
    print("OK: authentication and unknown vs empty zone")

    ids = sorted(str(uuid.uuid4()) for _ in range(101))
    for vehicle in ids:
        request("PUT", f"{fleet}/vehicles/{vehicle}", 201, login, {"vehicleType": "BICYCLE"})
    # Only the last two candidates match, spanning the 100-ID membership batch boundary.
    sql(container, "geolocation", f"""
        INSERT INTO resource_positions(vehicle_id,latitude,longitude,observed_at) VALUES
          ('{ids[0]}',28.5,-15.5,now() - interval '1 hour'),
          ('{ids[1]}',28.5,-14,now()),
          ('{ids[99]}',28.5,-16,now()), ('{ids[100]}',28.5,-15.5,now());
    """)
    first = request("GET", search + "?limit=1", token=login)
    check_page(first, [ids[99]], True)
    cursor = urllib.parse.urlencode({"cursor": first["nextCursor"]})
    check_page(request("GET", search + "?limit=2&" + cursor, token=login), [ids[100]])
    request("GET", search + "?vehicleType=SCOOTER&" + cursor, 400, login)
    request("GET", search + "?id=" + ids[100] + "&" + cursor, 400, login)
    request("GET", search.replace(str(zone), str(uuid.uuid4())) + "?" + cursor, 400, login)
    altered = cursor[:-1] + ("A" if cursor[-1] != "A" else "B")
    request("GET", search + "?" + altered, 400, login)
    catalog = request("GET", fleet + "/vehicles?limit=1", token=login)
    request("GET", search + "?cursor=" + catalog["nextCursor"], 400, login)
    request("GET", fleet + "/vehicles?" + cursor, 400, login)
    check_page(request("GET", search + "?id=" + ids[99], token=login), [ids[99]])
    for query in ("status=AVAILABLE", "limit=0", "limit=101", "limit=1&limit=1", "unknown=a"):
        request("GET", search + "?" + query, 400, login)
    check_page(request("GET", search + "?vehicleType=SCOOTER", token=login), [])
    print("OK: sparse pagination, stale and outside positions, boundary, cursor and filters")

    with ThreadPoolExecutor(max_workers=2) as pool:
        claim = pool.submit(request, "PUT", f"{fleet}/assignments/{uuid.uuid4()}", 201,
                            service, {"vehicleId": ids[100]})
        concurrent = request("GET", search + "?" + cursor, token=login)
        claim.result()
    # The concurrent search can observe either side of the commit. Later pages must be live.
    check_page(concurrent, [ids[100]] if concurrent["items"] else [])
    check_page(request("GET", search + "?" + cursor, token=login), [])
    check_page(request("GET", search, token=login), [ids[99]])
    print("OK: concurrent assignment and live availability")
    sql(container, "geolocation", f"UPDATE zones SET active=false WHERE id='{zone}'")
    request("GET", search, 404, login)
    sql(container, "geolocation", f"UPDATE zones SET active=true WHERE id='{zone}'")
    return search, login


def main():
    with ExitStack() as stack:
        container = docker("run", "--rm", "-d", "-p", "127.0.0.1::5432", "-e", "POSTGRES_PASSWORD",
                           "postgres:17-alpine", env=dict(os.environ, POSTGRES_PASSWORD=secrets.token_hex(32)))
        stack.callback(docker, "stop", "-t", "2", container)
        db_port = docker("port", container, "5432/tcp").rsplit(":", 1)[1]
        wait_for("PostgreSQL", lambda: docker("exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"))
        common = dict(JWT_SECRET=secrets.token_hex(32), JWT_ISSUER="urbanmove-test")
        admin = dict(email="admin@example.com", password=secrets.token_hex(16))
        fleet_secret, reservations_secret = secrets.token_hex(32), secrets.token_hex(32)
        services, urls = {}, {}
        for name in ("users", "geolocation", "fleet"):
            password = secrets.token_hex(32)
            sql(container, "postgres", f"CREATE ROLE {name} LOGIN PASSWORD '{password}'; CREATE DATABASE {name} OWNER {name};")
            port = free_port()
            urls[name] = f"http://127.0.0.1:{port}"
            settings = {"DB_PASSWORD": password}
            if name == "users":
                settings.update(IDENTITY_ADMIN_EMAIL=admin["email"], IDENTITY_ADMIN_PASSWORD=admin["password"],
                                FLEET_CLIENT_SECRET=fleet_secret, RESERVATIONS_CLIENT_SECRET=reservations_secret)
            elif name == "fleet":
                settings.update(FLEET_CLIENT_SECRET=fleet_secret, FLEET_IDENTITY_URL=urls["users"],
                                FLEET_GEOLOCATION_URL=urls["geolocation"])
            services[name] = start(stack, name, port, db_port, common, **settings)
        for name, process in services.items():
            def ready():
                if process.poll() is not None:
                    raise RuntimeError(f"{name} exited with code {process.returncode}")
                with HTTP.open(urls[name] + "/actuator/health/readiness", timeout=3) as response:
                    return json.load(response)["status"] == "UP"
            wait_for(name, ready)
        search, token = exercise(container, urls["users"], urls["fleet"] + "/api/v3/fleet", admin, reservations_secret)
        stop(services["geolocation"])
        failure = request("GET", search, 503, token)
        if "items" in failure or failure["status"] != 503:
            raise AssertionError("Dependency outage must discard all results")
        print("OK: Geolocation outage returns 503 without partial results")


if __name__ == "__main__":
    main()
