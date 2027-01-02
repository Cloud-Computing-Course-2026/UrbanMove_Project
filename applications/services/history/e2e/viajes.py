"""Recorrido de un viaje hasta GET /history/me, con Viajes, Identidad, RabbitMQ y PostgreSQL reales.

Uso, desde la raíz: python applications/services/history/e2e/viajes.py [opciones de docker compose]
Viajes sigue en demo: acepta cualquier usuario y sus vehículos, zonas y reserva son inventados. Los usuarios son de
Identidad y nuevos en cada ejecución. La reserva de la demo se pone a nombre de uno de ellos con un UPDATE en la base
de Viajes, así que solo se debe ejecutar en un entorno desechable. Necesita PyYAML, como reservas.py.
"""

import base64
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid

from reservas import COMPOSE, call, check, contract_event, new_user, settings

# 127.0.0.1 y no localhost: en Windows, localhost prueba antes IPv6 y cada llamada tarda 2 segundos más.
IDENTITY = "http://127.0.0.1:8100"
RIDES = "http://127.0.0.1:8107"
HISTORY = "http://127.0.0.1:8111/history/me"
RABBIT = "http://127.0.0.1:15672/api"
QUEUE = "urbanmove.history.rides"
BICYCLE = "10000000-0000-0000-0000-000000000001"
RESERVED_SCOOTER = "10000000-0000-0000-0000-000000000002"
DESTINATION = "00000000-0000-0000-0000-000000000002"
RIDE_FIELDS = ("vehicleId", "vehicleType", "reservationId", "originZoneId", "destinationZoneId", "durationSeconds",
               "preliminaryCost")
EVENT_SECONDS = 30
START_SECONDS = 120


def request(method, url, authorization=None, body=None):
    """Como call, pero un servicio que no contesta tampoco es una excepción: devuelve (None, motivo)."""
    try:
        return call(method, url, authorization, body)
    except (urllib.error.URLError, OSError, json.JSONDecodeError) as error:
        return None, repr(error)


def wait_until(description, read, accepts, seconds=EVENT_SECONDS):
    """Repite read hasta que accepts(resultado). Si se agota el tiempo, enseña lo último que se recibió."""
    started = time.monotonic()
    while not accepts(last := read()):
        if time.monotonic() - started > seconds:
            sys.exit(f"FALLO  {description}: tras {seconds} s, lo último recibido fue {last}")
        time.sleep(0.5)
    print(f"OK     {description} ({time.monotonic() - started:.0f} s)")
    return last


def inside(service, *command):
    return subprocess.run([*COMPOSE, "exec", "-T", service, *command], check=True, capture_output=True,
                          text=True).stdout.strip()


def rides_sql(statement):
    return inside("postgres", "sh", "-c", 'psql -qAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d urbanmove_rentals -c "$1"',
                  "sh", statement)


def queues():
    lines = inside("rabbitmq", "rabbitmqctl", "-q", "list_queues", "name", "messages").splitlines()
    return {name: int(messages) for name, messages in (line.split() for line in lines if line.startswith(QUEUE))}


def post_ride(description, url, body, expected_status):
    """Llama a Viajes con una clave de idempotencia nueva y devuelve el viaje."""
    data = json.dumps(body).encode()
    headers = {"Content-Type": "application/json", "Idempotency-Key": str(uuid.uuid4())}
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data, headers, method="POST"), timeout=40) as response:
            status, answer = response.status, json.loads(response.read())
    except urllib.error.HTTPError as error:
        status, answer = error.code, error.read().decode()
    if status != expected_status:
        sys.exit(f"FALLO  {description}: se esperaba {expected_status} y Viajes devolvió {status} {answer}")
    print(f"OK     {description}: {status}")
    return answer


def take_ride(user, vehicle=BICYCLE, reservation=None):
    """Inicia y termina un viaje. Devuelve las dos entradas que debe tener el historial, la más reciente primero."""
    started = post_ride("Iniciar el viaje", f"{RIDES}/rides",
                        {"userId": user, "vehicleId": vehicle, "reservationId": reservation}, 201)
    finished = post_ride("Terminar el viaje", f"{RIDES}/rides/{started['id']}/finish", {"destinationZoneId": DESTINATION}, 200)
    return [expected_entry("RIDE_FINISHED", finished, finished["finishedAt"], finished["currency"]),
            expected_entry("RIDE_STARTED", started, started["startedAt"], None)]


def expected_entry(activity, ride, occurred_at, currency):
    return {"activityType": activity, "referenceId": ride["id"], "occurredAt": occurred_at,
            "ride": {**{field: ride[field] for field in RIDE_FIELDS}, "currency": currency}}


def rides_in(response):
    """Las entradas de viajes de una respuesta de Historial, sin el eventId, que Viajes no devuelve en su API."""
    status, page = response
    if status != 200:
        return None
    return [{key: value for key, value in item.items() if key != "eventId"}
            for item in page["items"] if item["activityType"].startswith("RIDE_")]


def main():
    env = settings()
    user = env.get("RABBITMQ_DEFAULT_USER", "urbanmove")
    rabbit = "Basic " + base64.b64encode(f"{user}:{env['RABBITMQ_DEFAULT_PASS']}".encode()).decode()

    def publish(routing_key, event):
        message = {"routing_key": routing_key, "payload": json.dumps(event), "payload_encoding": "string",
                   "properties": {"delivery_mode": 2}}
        check(f"Publicar {routing_key}", request("POST", f"{RABBIT}/exchanges/%2F/urbanmove.events/publish", rabbit, message),
              (200, {"routed": True}))

    def history(authorization):
        return request("GET", f"{HISTORY}?size=100", authorization)

    def wait_for_rides(description, authorization, expected):
        wait_until(description, lambda: history(authorization), lambda response: rides_in(response) == expected)

    # Los servicios acaban de arrancar: aquí se espera más que a un evento.
    for name, url in (("Identidad", f"{IDENTITY}/openapi.yaml"), ("Viajes", f"{RIDES}/openapi.yaml")):
        wait_until(f"{name} responde", lambda u=url: answers(u), lambda status: status == 200, START_SECONDS)
    wait_until("Historial tiene su cola de viajes", queues, lambda found: QUEUE in found, START_SECONDS)

    ana, ana_token = new_user()
    _, bruno_token = new_user()
    wait_until("Alta de Bruno por UserRegistered", lambda: history(bruno_token),
               lambda response: response[0] == 200 and response[1]["totalItems"] == 1)

    first = take_ride(ana)
    wait_for_rides("El inicio y el fin, con los datos de Viajes", ana_token, first)

    # Como si Viajes cayera justo después de enviar: vuelve a publicar los mismos eventos.
    ride_id = first[0]["referenceId"]
    same_ride = f"payload::jsonb->'data'->>'id' = '{ride_id}'"
    rides_sql(f"UPDATE outbox_events SET published_at = NULL, next_attempt_at = now() WHERE {same_ride}")
    wait_until("Viajes reenvía los dos eventos",
               lambda: rides_sql(f"SELECT count(*) FROM outbox_events WHERE published_at IS NOT NULL AND attempts >= 2 AND {same_ride}"),
               lambda resent: resent == "2")

    # El viaje con reserva pasa por la misma cola después de los repetidos: al verlo, ya se han procesado.
    reservation = str(uuid.uuid4())
    rides_sql(f"UPDATE demo_reservations SET id = '{reservation}', user_id = '{ana}', state = 'CONFIRMED'; "
              f"UPDATE demo_vehicles SET state = 'RESERVED', ride_id = NULL WHERE id = '{RESERVED_SCOOTER}'")
    reserved = contract_event("VehicleReserved", ana, reservation)
    publish(reserved["type"], reserved)
    second = take_ride(ana, RESERVED_SCOOTER, reservation)
    wait_for_rides("El viaje con reserva, y el anterior sin duplicar", ana_token, second + first)
    check("El viaje lleva el identificador de la reserva", {entry["ride"]["reservationId"] for entry in second}, {reservation})
    wait_until("La reserva está en el historial con ese mismo identificador", lambda: history(ana_token),
               lambda response: response[0] == 200 and reservation in
               [item["referenceId"] for item in response[1]["items"] if item["activityType"] == "VEHICLE_RESERVED"])

    subprocess.run([*COMPOSE, "stop", "history-service"], check=True)
    third = take_ride(ana)
    subprocess.run([*COMPOSE, "start", "history-service"], check=True)
    wait_until("Historial vuelve a responder", lambda: history(ana_token), lambda response: response[0] == 200, START_SECONDS)
    wait_for_rides("El viaje hecho con Historial parado no se pierde", ana_token, third + second + first)

    failed_before = queues()[f"{QUEUE}.dlq"]
    publish("RideFinished", {"eventId": str(uuid.uuid4()), "source": "rides", "type": "RideFinished", "schemaVersion": 1,
                             "data": {"userId": ana}})
    wait_until("El inválido queda en la DLQ", queues, lambda found: found[f"{QUEUE}.dlq"] == failed_before + 1)

    wait_for_rides("Ana sigue teniendo sus tres viajes, sin cambios", ana_token, third + second + first)
    status, page = history(bruno_token)
    check("Bruno no ve los viajes de Ana",
          (status, [item["activityType"] for item in page["items"]] if status == 200 else page), (200, ["ACCOUNT_CREATED"]))
    print("Recorrido de viajes completo")


def answers(url):
    """El código HTTP de una dirección que no devuelve JSON, o el motivo por el que no contesta."""
    try:
        with urllib.request.urlopen(url, timeout=5) as response:
            return response.status
    except (urllib.error.URLError, OSError) as error:
        return repr(error)


if __name__ == "__main__":
    main()
