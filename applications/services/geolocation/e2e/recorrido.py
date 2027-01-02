"""De principio a fin: el simulador envía una posición, Geolocalización la guarda y Flota encuentra el vehículo.

Uso, desde la raíz: python applications/services/geolocation/e2e/recorrido.py [fichero de variables, por defecto .env]
Identidad, Geolocalización, Flota y RabbitMQ deben estar arrancados con compose.temporal.yaml. Crea una zona, que queda
desactivada al terminar, y cuatro vehículos. Al final para RabbitMQ un momento, siempre en ese entorno aparte.
"""

import json
import subprocess
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

from aparcamiento import compose
from simulate_positions import position_event, publish, rabbit
from zonas import ENV_FILE, GEOLOCATION, IDENTITY, SQUARE, ZONES, call, check, login, settings, wait_for

FLEET = "http://localhost:8103/api/v3/fleet"
DEAD_LETTERS = "queues/%2F/urbanmove.geolocation.vehicle-positions.dlq/get"
SIMULATOR = Path(__file__).resolve().with_name("simulate_positions.py")
INSIDE = (28.105, -15.415)
OUTSIDE = (28.5, -15.415)


def found(admin, zone):
    status, page = call("GET", f"{FLEET}/zones/{zone}/available-vehicles", admin)
    return sorted(vehicle["id"] for vehicle in json.loads(page)["items"]) if status == 200 else status


def check_soon(description, read, expected):
    """El evento es asíncrono: se espera unos segundos a que se vea su efecto."""
    deadline = time.monotonic() + 30
    while read() != expected and time.monotonic() < deadline:
        time.sleep(0.5)
    check(description, read(), expected)


def dead_letter():
    messages = rabbit(ENV_FILE, DEAD_LETTERS, {"count": 1, "ackmode": "ack_requeue_false", "encoding": "auto"})
    return messages[0]["payload"] if messages else None


def send(event):
    publish(ENV_FILE, json.dumps(event))


def check_broker_failure(admin, zone, vehicle):
    """Una posición espera en la cola, RabbitMQ se para y Geolocalización arranca sin él. Al volver, la recibe."""
    compose("stop", "geolocation-service")
    send(position_event(vehicle, *INSIDE))
    compose("stop", "rabbitmq")
    try:
        compose("up", "-d", "--no-deps", "geolocation-service")
        wait_for(f"{GEOLOCATION}/openapi.yaml")
        check("Sin RabbitMQ, Geolocalización responde", call("GET", f"{ZONES}/{zone}", admin)[0], 200)
        check("La posición pendiente aún no ha llegado", vehicle in found(admin, zone), False)
    finally:
        compose("up", "-d", "--no-deps", "--wait", "rabbitmq")
    check_soon("Al volver RabbitMQ, recibe la posición pendiente", lambda: vehicle in found(admin, zone), True)


def main():
    variables = settings()
    for url in (f"{IDENTITY}/openapi.yaml", f"{GEOLOCATION}/openapi.yaml", "http://localhost:8103/openapi.yaml"):
        wait_for(url)
    admin = login({"email": variables["IDENTITY_ADMIN_EMAIL"], "password": variables["IDENTITY_ADMIN_PASSWORD"]})

    details = {"name": f"Recorrido {uuid.uuid4()}", "parkingAllowed": True, "geofence": SQUARE}
    status, created = call("POST", ZONES, admin, details)
    check("ADMIN crea una zona", status, 201)
    zone = json.loads(created)["id"]
    check("ADMIN la activa", call("PUT", f"{ZONES}/{zone}/status", admin, {"active": True})[0], 200)
    vehicle, second, third, pending = vehicles = [str(uuid.uuid4()) for _ in range(4)]
    for new in vehicles:
        check("Flota registra un vehículo", call("PUT", f"{FLEET}/vehicles/{new}", admin, {"vehicleType": "BICYCLE"})[0], 201)
    check("Sin posición, Flota no lo encuentra", found(admin, zone), [])

    subprocess.run([sys.executable, str(SIMULATOR), vehicle, "--latitude", str(INSIDE[0]), "--longitude", str(INSIDE[1]),
                    "--sends", "1", "--env-file", ENV_FILE], check=True)
    check_soon("El simulador envía su posición y Flota lo encuentra", lambda: found(admin, zone), [vehicle])

    # La cola va en orden: cuando se ve el segundo vehículo, la posición atrasada del primero ya se ha procesado.
    send(position_event(vehicle, *OUTSIDE, observed_at=datetime.now(timezone.utc) - timedelta(seconds=60)))
    invalid = json.dumps(position_event(vehicle, 91, 0))
    publish(ENV_FILE, invalid)
    send(position_event(second, *INSIDE))
    check_soon("Ni una posición atrasada ni una inválida molestan", lambda: found(admin, zone), sorted([vehicle, second]))
    check("La inválida está en la DLQ", dead_letter(), invalid)
    check("Y es la única", dead_letter(), None)

    moved = position_event(vehicle, *OUTSIDE)
    send(moved)
    check_soon("Al salir de la zona deja de aparecer", lambda: found(admin, zone), [second])
    send(position_event(vehicle, *INSIDE))
    send(moved)
    send(position_event(third, *INSIDE))
    check_soon("Un evento repetido no cambia nada", lambda: found(admin, zone), sorted([vehicle, second, third]))
    check("Los repetidos no son errores", dead_letter(), None)
    check_broker_failure(admin, zone, pending)
    check("ADMIN desactiva la zona", call("PUT", f"{ZONES}/{zone}/status", admin, {"active": False})[0], 200)


if __name__ == "__main__":
    main()
