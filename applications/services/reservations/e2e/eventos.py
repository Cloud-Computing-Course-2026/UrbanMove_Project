"""Recorrido de los eventos de Reservas hasta Historial y el lago, con todos los servicios reales.

Uso, desde la raíz: python applications/services/reservations/e2e/eventos.py [opciones de docker compose]
Además de Identidad y Flota deben estar arrancados history-service y analytics-worker, y Reservas con
compose.plazo-corto.yaml. Las opciones y las credenciales son las de recorrido.py.
"""

import json
import subprocess
import sys
import time
from pathlib import Path

from caducidad import run_function, stored_status
from recorrido import COMPOSE, RESERVATIONS, call, cancel, check, login, new_user, new_vehicle, reserve, settings, \
    wait_until

sys.path.insert(0, str(Path(__file__).parents[3] / "lambdas" / "data_marts"))
from pipeline import event_key, normalize  # noqa: E402  Las mismas funciones que deciden la ruta en el lago.

HISTORY = "http://localhost:8111/history/me?size=100"
LAKE = "s3://urbanmove-lake"
QUEUES = {"urbanmove.history.reservations", "urbanmove.analytics.events"}
RESERVED, CANCELLED, EXPIRED = "VEHICLE_RESERVED", "RESERVATION_CANCELLED", "RESERVATION_EXPIRED"


def inside(service, *command):
    return subprocess.run([*COMPOSE, "exec", "-T", service, *command], check=True, capture_output=True,
                          text=True, encoding="utf-8").stdout


def sql(query):
    return inside("postgres", "psql", "-U", "urbanmove", "-d", "urbanmove_reservations", "-qAtc", query).strip()


def queues():
    return {line.split()[0]: int(line.split()[1])
            for line in inside("rabbitmq", "rabbitmqctl", "-q", "list_queues", "name", "messages").splitlines()
            if line.startswith("urbanmove.")}


def activities(token, reservation):
    """Lo que ve el usuario sobre esa reserva, de lo más antiguo a lo más reciente."""
    items = call("GET", HISTORY, token)[1]["items"]
    return [item["activityType"] for item in reversed(items) if item["referenceId"] == reservation["id"]]


def wait_for_activities(description, token, reservation, expected):
    wait_until(description, lambda: activities(token, reservation) == expected and expected)


def readiness():
    """Con el mismo endpoint que usa el healthcheck. Falla si no responde 200."""
    return json.loads(inside("reservations-service", "wget", "-q", "-O-",
                             "http://localhost:8182/actuator/health/readiness"))["status"]


def saved_events(*reservations):
    ids = ",".join(f"'{reservation['id']}'" for reservation in reservations)
    return [json.loads(line) for line in
            sql(f"SELECT payload FROM reservations_outbox WHERE reservation_id IN ({ids})").splitlines()]


def raw_objects(event):
    listing = inside("localstack", "sh", "-c", f"awslocal s3 ls {LAKE}/raw/{event_key(normalize(event))}/ || true")
    return [line.split()[-1] for line in listing.splitlines()]


def check_lake(events):
    for event in events:
        name = event["type"].split(".")[2]
        objects = wait_until(f"{name} en raw/", lambda e=event: raw_objects(e))
        check("Un solo objeto por evento", len(objects), 1)
        stored = inside("localstack", "awslocal", "s3", "cp",
                        f"{LAKE}/raw/{event_key(normalize(event))}/{objects[0]}", "-")
        check("Es el mismo CloudEvent que guardó Reservas", json.loads(stored) == event, True)


def check_broker_outage(token, vehicle):
    """Devuelve la reserva hecha y cancelada mientras RabbitMQ está parado."""
    subprocess.run([*COMPOSE, "stop", "rabbitmq"], check=True)
    status, reservation = reserve(token, vehicle)
    check("Reservar con RabbitMQ parado", (status, reservation["vehicleAssigned"]), (201, True))
    check("Cancelar con RabbitMQ parado", cancel(token, reservation)[0], 200)
    time.sleep(3)
    check("Los dos eventos esperan en la outbox",
          sql(f"SELECT count(*) FROM reservations_outbox WHERE sent_at IS NULL "
              f"AND reservation_id = '{reservation['id']}'"), "2")
    check("Readiness con RabbitMQ parado", readiness(), "UP")
    subprocess.run([*COMPOSE, "start", "rabbitmq"], check=True)
    wait_for_activities("Al volver RabbitMQ no se pierde ninguno", token, reservation, [RESERVED, CANCELLED])
    return reservation


def check_redelivery(tokens_and_reservations):
    """Vacía sent_at, como si el servicio cayera justo después de enviar, y comprueba que nadie duplica."""
    before = [activities(token, reservation) for token, reservation in tokens_and_reservations]
    ids = ",".join(f"'{reservation['id']}'" for _, reservation in tokens_and_reservations)
    sql(f"UPDATE reservations_outbox SET sent_at = NULL, available_at = now() WHERE reservation_id IN ({ids})")
    wait_until("Se reenvían los eventos", lambda: sql("SELECT count(*) FROM reservations_outbox WHERE sent_at IS NULL") == "0")
    wait_until("Los consumidores vacían sus colas", lambda: all(queues()[queue] == 0 for queue in QUEUES))
    time.sleep(3)  # El último mensaje de cada cola puede estar todavía procesándose.
    check("El historial no cambia", [activities(token, reservation) for token, reservation in tokens_and_reservations], before)


def main():
    env = settings()
    wait_until("Historial y el lago tienen su cola", lambda: QUEUES <= queues().keys())
    admin = login(env["IDENTITY_ADMIN_EMAIL"], env["IDENTITY_ADMIN_PASSWORD"])
    ana, bruno = new_user(), new_user()
    first, second = new_vehicle(admin), new_vehicle(admin)

    status, cancelled = reserve(ana, first)
    check("Ana reserva", status, 201)
    check("Ana cancela", cancel(ana, cancelled)[0], 200)
    status, expired = reserve(bruno, second)
    check("Bruno reserva", status, 201)
    wait_for_activities("Historial de Ana", ana, cancelled, [RESERVED, CANCELLED])
    wait_until("Vence la de Bruno",
               lambda: call("GET", f"{RESERVATIONS}/{expired['id']}", bruno)[1]["status"] == "EXPIRED")
    check("La función caduca", run_function(env["URBANMOVE_INTERNAL_AUTH_TOKEN"])[0], 200)
    check("Guardada como caducada", stored_status(expired), "EXPIRED")
    wait_for_activities("Historial de Bruno", bruno, expired, [RESERVED, EXPIRED])
    check("Bruno no ve la de Ana", activities(bruno, cancelled), [])

    recovered = check_broker_outage(ana, first)
    check_redelivery([(ana, cancelled), (bruno, expired), (ana, recovered)])
    check_lake(saved_events(cancelled, expired, recovered))
    check("Ningún mensaje en las colas de fallidos",
          {name: count for name, count in queues().items() if count and name.endswith((".dlq", ".failed"))}, {})
    print("Eventos completos")


if __name__ == "__main__":
    main()
