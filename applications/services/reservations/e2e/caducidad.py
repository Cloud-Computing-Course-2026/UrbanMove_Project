"""Ejecuta la función reservation_expiry, sin modificarla, contra Reservas con Identidad y Flota reales.

Uso, desde la raíz: python applications/services/reservations/e2e/caducidad.py [opciones de docker compose]
Reservas debe estar arrancado con compose.plazo-corto.yaml, para no esperar 15 minutos. Las demás opciones y las
credenciales son las de recorrido.py.
"""

import importlib.util
import json
import os
import subprocess
import time
from pathlib import Path

from recorrido import COMPOSE, RESERVATIONS, call, check, login, new_user, new_vehicle, reserve, settings, vehicle_status, \
    wait_until

HANDLER = Path(__file__).parents[3] / "lambdas" / "reservation_expiry" / "handler.py"


def load_function(token):
    """Importa handler.py con las mismas variables que tendrá desplegada."""
    os.environ["RESERVATIONS_SERVICE_URL"] = RESERVATIONS.split("/api/")[0]
    os.environ["INTERNAL_AUTH_TOKEN"] = token
    spec = importlib.util.spec_from_file_location("reservation_expiry", HANDLER)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run_function(token):
    """Devuelve (código, resultado de Reservas)."""
    answer = load_function(token).lambda_handler({}, None)
    return answer["statusCode"], json.loads(answer["body"]).get("data")


def stored_status(reservation):
    """Lo guardado en la base. La API ya muestra EXPIRED al vencer, aunque la función no haya pasado."""
    query = f"SELECT status FROM reservations WHERE public_id = '{reservation['id']}'"
    return subprocess.run([*COMPOSE, "exec", "-T", "postgres", "psql", "-U", "urbanmove", "-d", "urbanmove_reservations",
                           "-Atc", query], check=True, capture_output=True, text=True).stdout.strip()


def main():
    env = settings()
    token = env["URBANMOVE_INTERNAL_AUTH_TOKEN"]
    admin = login(env["IDENTITY_ADMIN_EMAIL"], env["IDENTITY_ADMIN_PASSWORD"])
    ana, bruno, carla = new_user(), new_user(), new_user()
    vehicle, other_vehicle = new_vehicle(admin), new_vehicle(admin)
    check("Función sin nada vencido", run_function(token), (200, {"expired": 0, "hasMore": False}))
    check("Función con otro token", run_function("otro-token")[0], 401)

    status, reservation = reserve(ana, vehicle)
    check("Reservar", status, 201)
    check("Confirmar", call("POST", f"{RESERVATIONS}/{reservation['id']}/confirm", ana)[0], 200)
    time.sleep(8)
    status, still_valid = reserve(bruno, other_vehicle)
    check("Otra reserva que aún no vence", status, 201)
    wait_until("Vence la primera", lambda: call("GET", f"{RESERVATIONS}/{reservation['id']}", ana)[1]["status"] == "EXPIRED")
    check("Guardada antes de la función", stored_status(reservation), "CONFIRMED")

    started = time.monotonic()
    check("Función con una vencida", run_function(token), (200, {"expired": 1, "hasMore": False}))
    print(f"       ha tardado {time.monotonic() - started:.2f} s")
    check("Repetir la función", run_function(token), (200, {"expired": 0, "hasMore": False}))
    check("Guardada después de la función", stored_status(reservation), "EXPIRED")
    check("La otra sigue igual", stored_status(still_valid), "PENDING")

    wait_until("El reconciliador libera el vehículo", lambda: vehicle_status(admin, vehicle) == "AVAILABLE")
    status, next_reservation = reserve(carla, vehicle)
    check("Otra persona lo reserva", (status, next_reservation["vehicleAssigned"]), (201, True))
    print("Caducidad completa")


if __name__ == "__main__":
    main()
