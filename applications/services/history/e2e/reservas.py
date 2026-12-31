"""Recorrido de los eventos de Reservas hasta GET /history/me, con Identidad, RabbitMQ y PostgreSQL reales.

Uso, desde la raíz: python applications/services/history/e2e/reservas.py [opciones de docker compose]
Publica en RabbitMQ los ejemplos del AsyncAPI de Reservas, que todavía no publica los suyos. Necesita PyYAML.
Las credenciales salen de .env, o del fichero de --env-file.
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
from pathlib import Path

import yaml

IDENTITY = "http://localhost:8100"
HISTORY = "http://localhost:8111/history/me"
RABBIT = "http://localhost:15672/api"
CONTRACT = Path(__file__).parents[2] / "reservations/src/main/resources/static/asyncapi.yaml"
QUEUE = "urbanmove.history.reservations"
OPTIONS = sys.argv[1:]
COMPOSE = ["docker", "compose", *OPTIONS]
ENV_FILE = OPTIONS[OPTIONS.index("--env-file") + 1] if "--env-file" in OPTIONS else ".env"


def call(method, url, authorization=None, body=None):
    """Devuelve (código, cuerpo JSON). Los errores HTTP no son excepciones."""
    headers = {"Content-Type": "application/json"}
    if authorization:
        headers["Authorization"] = authorization
    data = None if body is None else json.dumps(body).encode()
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


def wait_for(description, read, expected, seconds=90):
    started = time.monotonic()
    while (actual := read()) != expected:
        if time.monotonic() - started > seconds:
            sys.exit(f"FALLO  {description}: se esperaba {expected} y ha sido {actual}")
        time.sleep(1)
    print(f"OK     {description}: {actual} ({time.monotonic() - started:.0f} s)")


def settings():
    lines = Path(ENV_FILE).read_text(encoding="utf-8").splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))


def new_user():
    """Devuelve (identificador, cabecera Authorization)."""
    credentials = {"email": f"{uuid.uuid4()}@example.com", "password": secrets.token_hex(16)}
    check("Registro", call("POST", f"{IDENTITY}/auth/register", body=credentials)[0], 201)
    token = call("POST", f"{IDENTITY}/auth/login", body=credentials)[1]["accessToken"]
    payload = token.split(".")[1]
    claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    return claims["sub"], f"Bearer {token}"


def contract_event(name, user, reservation):
    """El ejemplo del contrato, con el usuario y la reserva de esta prueba."""
    channels = yaml.safe_load(CONTRACT.read_text(encoding="utf-8"))["channels"]
    examples = channels["{eventType}"]["subscribe"]["message"]["examples"]
    event = next(example["payload"] for example in examples if example["name"] == name)
    event.update(id=str(uuid.uuid4()), subject=reservation)
    event["data"].update(userId=user, reservationId=reservation)
    return event


def main():
    env = settings()
    user = env.get("RABBITMQ_DEFAULT_USER", "urbanmove")
    rabbit = "Basic " + base64.b64encode(f"{user}:{env['RABBITMQ_DEFAULT_PASS']}".encode()).decode()

    def publish(event):
        message = {"routing_key": event["type"], "payload": json.dumps(event), "payload_encoding": "string",
                   "properties": {"content_type": "application/cloudevents+json", "delivery_mode": 2}}
        check(f"Publicar {event['type'].split('.')[2]}",
              call("POST", f"{RABBIT}/exchanges/%2F/urbanmove.events/publish", rabbit, message), (200, {"routed": True}))

    def activities(authorization):
        status, page = call("GET", f"{HISTORY}?size=100", authorization)
        return [(item["activityType"], item["referenceId"], item["occurredAt"]) for item in page["items"]] \
            if status == 200 else status

    def kinds(authorization):
        found = activities(authorization)
        return [activity for activity, _, _ in found] if isinstance(found, list) else found

    ana, ana_token = new_user()
    _, bruno_token = new_user()
    wait_for("Alta de Ana por UserRegistered", lambda: kinds(ana_token), ["ACCOUNT_CREATED"])
    wait_for("Alta de Bruno por UserRegistered", lambda: kinds(bruno_token), ["ACCOUNT_CREATED"])

    # La cancelación llega antes que la reserva, y la reserva dos veces.
    first, second = str(uuid.uuid4()), str(uuid.uuid4())
    reserved = contract_event("VehicleReserved", ana, first)
    cancelled = contract_event("ReservationCancelled", ana, first)
    expired = contract_event("ReservationExpired", ana, second)
    for event in (cancelled, reserved, reserved, expired):
        publish(event)
    expected = sorted([("VEHICLE_RESERVED", first, reserved["time"]), ("RESERVATION_CANCELLED", first, cancelled["time"]),
                       ("RESERVATION_EXPIRED", second, expired["time"])], key=lambda entry: entry[2], reverse=True)
    wait_for("Las tres actividades, por fecha del hecho",
             lambda: [entry for entry in activities(ana_token) if entry[0] != "ACCOUNT_CREATED"], expected)
    check("Bruno no ve las reservas de Ana", kinds(bruno_token), ["ACCOUNT_CREATED"])
    check("Sin token", call("GET", HISTORY)[0], 401)

    invalid = contract_event("VehicleReserved", ana, first)
    del invalid["data"]["userId"]
    publish(invalid)

    def dead_letters():
        output = subprocess.run([*COMPOSE, "exec", "-T", "rabbitmq", "rabbitmqctl", "-q", "list_queues", "name", "messages"],
                                check=True, capture_output=True, text=True).stdout
        return dict(line.split() for line in output.splitlines() if line.startswith("urbanmove.history.")).get(f"{QUEUE}.dlq")

    wait_for("El inválido queda en la DLQ", dead_letters, "1")

    subprocess.run([*COMPOSE, "stop", "postgres"], check=True)
    publish(contract_event("VehicleReserved", ana, second))
    time.sleep(3)
    subprocess.run([*COMPOSE, "start", "postgres"], check=True)
    wait_for("El evento recibido con PostgreSQL parado se guarda", lambda: _count(kinds(ana_token)), 5)
    check("Sin más mensajes en la DLQ", dead_letters(), "1")
    print("Recorrido completo")


def _count(found):
    return len(found) if isinstance(found, list) else found


if __name__ == "__main__":
    main()
