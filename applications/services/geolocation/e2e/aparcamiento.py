"""Comprobación de aparcamiento con el token real de Viajes, las zonas de la demo y Flota real. Solo biblioteca estándar.

Uso, desde la raíz: python applications/services/geolocation/e2e/aparcamiento.py [fichero de variables, por defecto .env]
Identidad, Geolocalización y Flota deben estar arrancadas con compose.temporal.yaml. El recorrido añade las zonas de la
demo y para PostgreSQL un momento, siempre en ese entorno aparte: nunca toca el habitual.
"""

import json
import subprocess
import uuid
from pathlib import Path

from zonas import ENV_FILE, GEOLOCATION, IDENTITY, SQUARE, ZONES, call, check, login, service_token, settings, wait_for

E2E = Path(__file__).resolve().parent
ROOT = E2E.parents[3]
COMPOSE = ["docker", "compose", "--env-file", ENV_FILE, "-f", str(ROOT / "docker-compose.yml"),
           "-f", str(E2E / "compose.temporal.yaml"), "--profile", "domains"]
PARKING = f"{GEOLOCATION}/api/v1/geolocation/parking-checks"
FLEET = "http://localhost:8103/api/v3/fleet"
CANTERAS = "00000000-0000-0000-0000-000000000002"
RESTRICTED = "00000000-0000-0000-0000-000000000003"


def compose(*command, stdin=None):
    subprocess.run([*COMPOSE, *command], check=True, input=stdin, stdout=subprocess.DEVNULL)


def add_demo_zones():
    compose("exec", "-T", "postgres", "sh", "-c",
            'psql -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d urbanmove_geolocation',
            stdin=(E2E.parent / "demo" / "zones.sql").read_bytes())


def ask(token, body):
    """Devuelve (código, allowed, zoneId, reason). Si no es un 200 no hay respuesta que leer."""
    status, text = call("POST", PARKING, token, body)
    answer = json.loads(text)
    return status, answer.get("allowed"), answer.get("zoneId"), answer.get("reason")


def check_permissions(rentals, variables):
    person = login({"email": variables["IDENTITY_ADMIN_EMAIL"], "password": variables["IDENTITY_ADMIN_PASSWORD"]})
    fleet = service_token("fleet", variables["FLEET_CLIENT_SECRET"])
    body = {"zoneId": CANTERAS}
    check("Sin token no se comprueba", call("POST", PARKING, None, body)[0], 401)
    check("ADMIN no comprueba el aparcamiento", call("POST", PARKING, person, body)[0], 403)
    check("Flota tampoco", call("POST", PARKING, fleet, body)[0], 403)

    vehicles = {"vehicleIds": []}
    membership = f"{ZONES}/{CANTERAS}/vehicle-membership"
    check("Viajes no consulta los vehículos de una zona", call("POST", membership, rentals, vehicles)[0], 403)
    check("Flota sí", call("POST", membership, fleet, vehicles)[0], 200)
    details = {"name": "Viajes", "parkingAllowed": True, "geofence": SQUARE}
    check("Viajes no lista zonas", call("GET", ZONES, rentals)[0], 403)
    check("Viajes no crea zonas", call("POST", ZONES, rentals, details)[0], 403)
    check("Viajes no edita zonas", call("PUT", f"{ZONES}/{CANTERAS}", rentals, details)[0], 403)
    check("Viajes no desactiva zonas", call("PUT", f"{ZONES}/{CANTERAS}/status", rentals, {"active": False})[0], 403)

    # Con un token válido y su permiso, Flota responde que esa asignación no existe. Si lo rechazara, sería 401 o 403.
    assignment = f"{FLEET}/assignments/{uuid.uuid4()}"
    check("Flota sigue aceptando el token de Viajes", call("GET", assignment, rentals)[0], 404)
    check("Flota rechaza a quien no trae token", call("GET", assignment)[0], 401)


def check_answers(rentals):
    check("Punto en Las Canteras", ask(rentals, {"latitude": 28.14, "longitude": -15.43}), (200, True, CANTERAS, None))
    check("Punto donde se solapan dos zonas: gana la que prohíbe",
          ask(rentals, {"latitude": 28.132, "longitude": -15.442}), (200, False, RESTRICTED, "PARKING_NOT_ALLOWED"))
    check("Punto fuera de las zonas", ask(rentals, {"latitude": 0, "longitude": 0}), (200, False, None, "OUTSIDE_ZONES"))
    check("Zona que permite aparcar", ask(rentals, {"zoneId": CANTERAS}), (200, True, CANTERAS, None))
    unknown = str(uuid.uuid4())
    check("Zona que no existe", ask(rentals, {"zoneId": unknown}), (200, False, unknown, "ZONE_NOT_FOUND"))
    check("Petición inválida", ask(rentals, {"zoneId": CANTERAS, "latitude": 0, "longitude": 0})[0], 400)


def check_failure(rentals):
    """Con la base parada no hay ni sí ni no. Al volver, la misma petición obtiene su respuesta."""
    body = {"zoneId": CANTERAS}
    compose("stop", "postgres")
    try:
        check("Base parada: ni sí ni no", ask(rentals, body), (503, None, None, None))
    finally:
        compose("up", "-d", "--no-deps", "--wait", "postgres")
    check("Base recuperada: la misma petición responde", ask(rentals, body), (200, True, CANTERAS, None))


def main():
    variables = settings()
    for url in (f"{IDENTITY}/openapi.yaml", f"{GEOLOCATION}/openapi.yaml", f"{FLEET.split('/api')[0]}/openapi.yaml"):
        wait_for(url)
    add_demo_zones()
    add_demo_zones()
    print("OK     Las zonas de la demo se pueden añadir dos veces")
    rentals = service_token(variables["RENTALS_CLIENT_ID"], variables["RENTALS_CLIENT_SECRET"])
    check_permissions(rentals, variables)
    check_answers(rentals)
    check_failure(rentals)


if __name__ == "__main__":
    main()
