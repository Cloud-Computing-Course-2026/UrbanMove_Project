"""Recorrido de Reservas con Identidad y Flota reales. Solo usa la biblioteca estándar.

Uso, desde la raíz: python applications/services/reservations/e2e/recorrido.py [opciones de docker compose]
Las opciones se usan para parar y arrancar Flota. Las credenciales salen de .env, o del fichero de --env-file.
"""

import base64
import json
import secrets
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

IDENTITY = "http://localhost:8100"
FLEET = "http://localhost:8103/api/v3/fleet"
RESERVATIONS = "http://localhost:8106/api/v1/reservations"
OPTIONS = sys.argv[1:]
COMPOSE = ["docker", "compose", *OPTIONS]
ENV_FILE = OPTIONS[OPTIONS.index("--env-file") + 1] if "--env-file" in OPTIONS else ".env"
# Reintentos de Reservas (hasta 60 s de espera entre ellos) más el arranque de Flota.
RECOVERY_SECONDS = 180


def call(method, url, token=None, body=None, headers=None, form=None):
    """Devuelve (código, cuerpo JSON). Los errores HTTP no son excepciones."""
    headers = dict(headers or {})
    data = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
    if form is not None:
        data, headers["Content-Type"] = form.encode(), "application/x-www-form-urlencoded"
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=40) as response:
            return response.status, json.loads(response.read() or b"null")
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read() or b"null")


def check(description, actual, expected):
    if actual != expected:
        sys.exit(f"FALLO  {description}: se esperaba {expected} y ha sido {actual}")
    print(f"OK     {description}: {actual}")


def wait_until(description, condition):
    started = time.monotonic()
    while time.monotonic() - started < RECOVERY_SECONDS:
        try:
            result = condition()
        except (urllib.error.URLError, ConnectionError, TimeoutError):
            result = None  # Todavía arrancando.
        if result:
            print(f"OK     {description}: {result} ({time.monotonic() - started:.0f} s)")
            return result
        time.sleep(1)
    sys.exit(f"FALLO  {description}: sin resultado en {RECOVERY_SECONDS} s")


def settings():
    lines = Path(ENV_FILE).read_text(encoding="utf-8").splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))


def login(email, password):
    status, session = call("POST", f"{IDENTITY}/auth/login", body={"email": email, "password": password})
    check("Login", status, 200)
    return session["accessToken"]


def new_user():
    email, password = f"{uuid.uuid4()}@example.com", secrets.token_hex(16)
    status, _ = call("POST", f"{IDENTITY}/auth/register", body={"email": email, "password": password})
    check("Registro", status, 201)
    return login(email, password)


def new_vehicle(admin):
    vehicle = str(uuid.uuid4())
    status, _ = call("PUT", f"{FLEET}/vehicles/{vehicle}", admin, {"vehicleType": "BICYCLE"})
    check("Alta de vehículo en Flota", status, 201)
    return vehicle


def vehicle_status(admin, vehicle):
    return call("GET", f"{FLEET}/vehicles/{vehicle}", admin)[1]["status"]


def reserve(token, vehicle, key=None):
    return call("POST", RESERVATIONS, token, {"vehicleId": vehicle}, {"Idempotency-Key": key or str(uuid.uuid4())})


def cancel(token, reservation):
    return call("POST", f"{RESERVATIONS}/{reservation['id']}/cancel", token)


def check_tokens(env):
    check("Sin token", call("GET", f"{RESERVATIONS}/active")[0], 401)
    client = f"{env['RESERVATIONS_CLIENT_ID']}:{env['RESERVATIONS_CLIENT_SECRET']}"
    basic = {"Authorization": "Basic " + base64.b64encode(client.encode()).decode()}
    _, service = call("POST", f"{IDENTITY}/auth/token", headers=basic, form="grant_type=client_credentials")
    check("Token de un servicio", call("GET", f"{RESERVATIONS}/active", service["access_token"])[0], 401)


def check_own_reservation(admin, ana, bruno, vehicle):
    key = str(uuid.uuid4())
    status, reservation = reserve(ana, vehicle, key)
    check("Reservar", (status, reservation["status"], reservation["vehicleAssigned"]), (201, "PENDING", True))
    check("Estado en Flota", vehicle_status(admin, vehicle), "ASSIGNED")
    check("Repetir la misma clave", reserve(ana, vehicle, key), (200, reservation))
    check("Reserva activa", call("GET", f"{RESERVATIONS}/active", ana), (200, reservation))
    check("Reserva ajena", call("GET", f"{RESERVATIONS}/{reservation['id']}", bruno)[0], 404)
    check("Vehículo ocupado", reserve(bruno, vehicle)[1]["code"], "VEHICLE_UNAVAILABLE")
    status, confirmed = call("POST", f"{RESERVATIONS}/{reservation['id']}/confirm", ana)
    check("Confirmar", (status, confirmed["status"]), (200, "CONFIRMED"))
    status, cancelled = cancel(ana, reservation)
    check("Cancelar", (status, cancelled["status"]), (200, "CANCELLED"))
    check("Ya no hay reserva activa", call("GET", f"{RESERVATIONS}/active", ana)[1]["code"], "NO_ACTIVE_RESERVATION")
    check("Liberado al momento en Flota", vehicle_status(admin, vehicle), "AVAILABLE")


def check_simultaneous_requests(admin, ana, bruno, vehicle):
    with ThreadPoolExecutor(2) as threads:
        answers = list(threads.map(lambda token: (token, *reserve(token, vehicle)), (ana, bruno)))
    check("Dos usuarios a la vez", sorted(status for _, status, _ in answers), [201, 409])
    winner, _, reservation = next(answer for answer in answers if answer[1] == 201)
    check("Cancelar la ganadora", cancel(winner, reservation)[0], 200)
    check("Liberado en Flota", vehicle_status(admin, vehicle), "AVAILABLE")


def check_fleet_outage(admin, ana, bruno, requested, held):
    status, held_reservation = reserve(bruno, held)
    check("Reservar antes del corte", status, 201)

    subprocess.run([*COMPOSE, "stop", "fleet-service"], check=True)
    status, pending = reserve(ana, requested)
    check("Reservar con Flota parada", (status, pending["status"], pending["vehicleAssigned"]), (202, "PENDING", False))
    check("Cancelar con Flota parada", cancel(bruno, held_reservation)[0], 200)
    subprocess.run([*COMPOSE, "start", "fleet-service"], check=True)

    def resolved():
        reservation = call("GET", f"{RESERVATIONS}/{pending['id']}", ana)[1]
        return "ASIGNADA" if reservation["vehicleAssigned"] else reservation["status"].replace("PENDING", "")

    outcome = wait_until("La reserva pendiente se resuelve al volver Flota", resolved)
    if outcome == "ASIGNADA":
        check("Cancelar la recuperada", cancel(ana, pending)[0], 200)
    for vehicle in (requested, held):
        wait_until("Ningún vehículo queda retenido", lambda v=vehicle: vehicle_status(admin, v) == "AVAILABLE")


def main():
    env = settings()
    admin = login(env["IDENTITY_ADMIN_EMAIL"], env["IDENTITY_ADMIN_PASSWORD"])
    ana, bruno = new_user(), new_user()
    first, second = new_vehicle(admin), new_vehicle(admin)
    check_tokens(env)
    check_own_reservation(admin, ana, bruno, first)
    check_simultaneous_requests(admin, ana, bruno, first)
    check_fleet_outage(admin, ana, bruno, first, second)
    print("Recorrido completo")


if __name__ == "__main__":
    main()
