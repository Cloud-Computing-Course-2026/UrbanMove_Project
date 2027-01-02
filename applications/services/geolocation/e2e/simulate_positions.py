"""Simula la posición de unos pocos vehículos aparcados, mientras Telemetría no la publique. Solo para demo y pruebas.

Uso, desde la raíz, con RabbitMQ y Geolocalización arrancados:
    python applications/services/geolocation/e2e/simulate_positions.py --latitude 28.14 --longitude -15.43 UUID [UUID ...]

Se ejecuta a mano y para solo: por defecto, 5 envíos cada 30 segundos, unos 2 minutos. Los límites son bajos a propósito:
el data lake recibe todos los eventos y recalcula los marts con cada uno. Solo usa la biblioteca estándar: publica con
la API de administración de RabbitMQ, que no sirve para producción.
"""

import argparse
import base64
import json
import time
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path

RABBITMQ = "http://localhost:15672/api"
EVENT_TYPE = "urbanmove.telemetry.VehiclePositionReported.v1"
MAX_VEHICLES = 5
MAX_SENDS = 10


def instant(moment):
    return moment.astimezone(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def position_event(vehicle, latitude, longitude, observed_at=None):
    """El contrato está en docs/vehicle-position/asyncapi.yaml."""
    now = datetime.now(timezone.utc)
    return {
        "specversion": "1.0", "source": "/urbanmove/telemetry", "id": str(uuid.uuid4()), "type": EVENT_TYPE,
        "time": instant(now), "subject": vehicle, "correlationid": str(uuid.uuid4()),
        "datacontenttype": "application/json", "dataschema": "urn:urbanmove:telemetry:vehicle-position:1.0.0",
        "data": {"vehicleId": vehicle, "latitude": latitude, "longitude": longitude,
                 "observedAt": instant(observed_at or now)},
    }


def rabbit(env_file, path, body):
    """Llama a la API de administración con el usuario del fichero de variables."""
    lines = Path(env_file).read_text(encoding="utf-8").splitlines()
    variables = dict(line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))
    user = f"{variables.get('RABBITMQ_DEFAULT_USER', 'urbanmove')}:{variables['RABBITMQ_DEFAULT_PASS']}"
    request = urllib.request.Request(f"{RABBITMQ}/{path}", data=json.dumps(body).encode(), method="POST", headers={
        "Authorization": "Basic " + base64.b64encode(user.encode()).decode(), "Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=10) as response:
        return json.load(response)


def publish(env_file, payload):
    result = rabbit(env_file, "exchanges/%2F/urbanmove.events/publish", {
        "routing_key": EVENT_TYPE, "payload": payload, "payload_encoding": "string",
        "properties": {"delivery_mode": 2, "content_type": "application/cloudevents+json"}})
    if not result["routed"]:
        raise SystemExit("Ninguna cola espera posiciones: arranca Geolocalización con GEOLOCATION_EVENTS_ENABLED=true")


def whole_number(minimum, maximum):
    def parse(text):
        value = int(text)
        if not minimum <= value <= maximum:
            raise argparse.ArgumentTypeError(f"debe estar entre {minimum} y {maximum}")
        return value
    return parse


def main():
    parser = argparse.ArgumentParser(description="Simula la posición de unos pocos vehículos aparcados")
    parser.add_argument("vehicles", nargs="+", type=uuid.UUID, metavar="UUID",
                        help=f"vehículos registrados en Flota, {MAX_VEHICLES} como máximo")
    parser.add_argument("--latitude", type=float, required=True)
    parser.add_argument("--longitude", type=float, required=True)
    parser.add_argument("--sends", type=whole_number(1, MAX_SENDS), default=5, help="envíos por vehículo")
    # La búsqueda deja de ver un vehículo a los 120 s sin señal.
    parser.add_argument("--every", type=whole_number(10, 110), default=30, help="segundos entre envíos")
    parser.add_argument("--env-file", default=".env")
    options = parser.parse_args()
    if len(options.vehicles) > MAX_VEHICLES:
        parser.error(f"como máximo {MAX_VEHICLES} vehículos")

    for send in range(options.sends):
        if send:
            time.sleep(options.every)
        for vehicle in options.vehicles:
            publish(options.env_file, json.dumps(position_event(str(vehicle), options.latitude, options.longitude)))
        print(f"Envío {send + 1} de {options.sends}: {len(options.vehicles)} vehículos", flush=True)


if __name__ == "__main__":
    main()
