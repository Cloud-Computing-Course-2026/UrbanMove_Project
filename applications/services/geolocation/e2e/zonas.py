"""Recorrido del catálogo de zonas con los tokens reales de Identidad. Solo usa la biblioteca estándar.

Uso, desde la raíz: python applications/services/geolocation/e2e/zonas.py [fichero de variables, por defecto .env]
Identidad y Geolocalización deben estar arrancadas. La zona que crea queda desactivada al terminar.
"""

import base64
import json
import secrets
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

IDENTITY = "http://localhost:8100"
GEOLOCATION = "http://localhost:8102"
ZONES = f"{GEOLOCATION}/api/v1/geolocation/zones"
ENV_FILE = sys.argv[1] if len(sys.argv) > 1 else ".env"
STARTUP_SECONDS = 120
SQUARE = {"type": "Polygon", "coordinates": [[[-15.42, 28.10], [-15.41, 28.10], [-15.41, 28.11],
                                              [-15.42, 28.11], [-15.42, 28.10]]]}


def call(method, url, token=None, body=None, form=None, basic=None):
    """Devuelve (código, cuerpo). Los errores HTTP no son excepciones."""
    headers, data = {}, None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if basic:
        headers["Authorization"] = "Basic " + base64.b64encode(basic.encode()).decode()
    if body is not None:
        data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
    if form is not None:
        data, headers["Content-Type"] = form.encode(), "application/x-www-form-urlencoded"
    try:
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        with urllib.request.urlopen(request, timeout=20) as response:
            return response.status, response.read().decode()
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode()


def check(description, actual, expected):
    if actual != expected:
        sys.exit(f"FALLO  {description}: se esperaba {expected} y ha sido {actual}")
    print(f"OK     {description}: {actual}")


def wait_for(url):
    deadline = time.monotonic() + STARTUP_SECONDS
    while time.monotonic() < deadline:
        try:
            if call("GET", url)[0] == 200:
                return
        except (urllib.error.URLError, ConnectionError, TimeoutError):
            pass  # Todavía arrancando.
        time.sleep(1)
    sys.exit(f"FALLO  {url} no responde en {STARTUP_SECONDS} s")


def login(credentials):
    status, session = call("POST", f"{IDENTITY}/auth/login", body=credentials)
    check("Login", status, 200)
    return json.loads(session)["accessToken"]


def service_token(client, secret):
    status, grant = call("POST", f"{IDENTITY}/auth/token", form="grant_type=client_credentials",
                         basic=f"{client}:{secret}")
    check(f"Token de {client}", status, 200)
    return json.loads(grant)["access_token"]


def settings():
    lines = Path(ENV_FILE).read_text(encoding="utf-8").splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))


def main():
    variables = settings()
    wait_for(f"{IDENTITY}/openapi.yaml")
    for contract in ("openapi.yaml", "zone-membership.yaml"):
        wait_for(f"{GEOLOCATION}/{contract}")
    print("OK     Los dos contratos se publican en la imagen")

    admin = login({"email": variables["IDENTITY_ADMIN_EMAIL"], "password": variables["IDENTITY_ADMIN_PASSWORD"]})
    person = {"email": f"{uuid.uuid4()}@example.com", "password": secrets.token_hex(16)}
    check("Registro", call("POST", f"{IDENTITY}/auth/register", body=person)[0], 201)
    user = login(person)
    rentals = service_token(variables["RENTALS_CLIENT_ID"], variables["RENTALS_CLIENT_SECRET"])

    details = {"name": f"Prueba {uuid.uuid4()}", "parkingAllowed": True, "geofence": SQUARE}
    check("USER no crea zonas", call("POST", ZONES, user, details)[0], 403)
    status, created = call("POST", ZONES, admin, details)
    check("ADMIN crea una zona", status, 201)
    zone = f"{ZONES}/{json.loads(created)['id']}"
    check("Repetir el alta no la duplica", call("POST", ZONES, admin, details)[0], 409)
    check("USER no ve la zona inactiva", call("GET", zone, user)[0], 404)
    check("USER no activa zonas", call("PUT", f"{zone}/status", user, {"active": True})[0], 403)
    check("ADMIN la activa", call("PUT", f"{zone}/status", admin, {"active": True})[0], 200)
    status, visible = call("GET", zone, user)
    check("USER ve la zona activa", (status, json.loads(visible)["parkingAllowed"]), (200, True))
    check("ADMIN la edita", call("PUT", zone, admin, {**details, "parkingAllowed": False})[0], 200)

    vehicles = {"vehicleIds": []}
    membership = f"{zone}/vehicle-membership"
    check("USER no consulta los vehículos de la zona", call("POST", membership, user, vehicles)[0], 403)
    check("ADMIN tampoco", call("POST", membership, admin, vehicles)[0], 403)
    check("Viajes tampoco", call("POST", membership, rentals, vehicles)[0], 403)
    check("ADMIN la desactiva", call("PUT", f"{zone}/status", admin, {"active": False})[0], 200)


if __name__ == "__main__":
    main()
