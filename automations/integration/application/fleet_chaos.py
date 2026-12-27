"""Run the five ADR-24 phases without depending on Docker or a specific broker client."""
from time import monotonic, sleep
from typing import Protocol
from uuid import uuid4

from ..domain.fleet_chaos import CREATED, UPDATED, MODEL, Delivery, check_messages, require


class TestEnvironment(Protocol):
    def healthy(self) -> bool: ...
    def register(self, vehicle: str) -> str: ...
    def lag_alert(self) -> bool: ...
    def stop_broker(self) -> None: ...
    def start_broker(self) -> None: ...
    def edit(self, vehicle: str, etag: str, key: str, model: str) -> None: ...
    def read(self, vehicle: str) -> dict: ...
    def history(self, vehicle: str) -> list: ...
    def outbox(self, vehicle: str) -> list[Delivery]: ...
    def messages(self, dead: bool = False) -> list: ...


def wait_for(probe, reason, timeout=90):
    deadline = monotonic() + timeout
    while True:
        value = probe()
        if value:
            return value
        if monotonic() >= deadline:
            raise TimeoutError(reason)
        sleep(1)


def run_chaos(env: TestEnvironment, report, wait=wait_for):
    vehicle, key = str(uuid4()), str(uuid4())

    def delivery(version):
        rows = env.outbox(vehicle)
        require([r.version for r in rows] == list(range(version + 1)), "Outbox inesperado")
        return rows[-1]

    def persisted():
        current = env.read(vehicle)
        require(current["version"] == 1 and current["model"] == MODEL, "Edición perdida")
        history = env.history(vehicle)
        require([(row["version"], row["operation"]) for row in history] ==
                [(0, "VehicleRegistered"), (1, "VehicleUpdated")], "Historial inesperado")

    report("1/5 · Verificar salud y entrega inicial")
    wait(env.healthy, "Flota o RabbitMQ no disponibles")
    etag = env.register(vehicle)
    wait(lambda: delivery(0).sent, "Alta sin confirmar")
    initial = delivery(0)
    expected = {0: (initial.event_id, CREATED)}
    check_messages(env.messages(), vehicle, expected)

    report("2/5 · Detener únicamente RabbitMQ")
    env.stop_broker()
    try:
        report("3/5 · Editar una vez y verificar persistencia y reintento sin broker")
        env.edit(vehicle, etag, key, MODEL)
        persisted()
        pending = delivery(1)
        require(not pending.sent, "Evento confirmado durante el corte")
        wait(lambda: delivery(1).retry_scheduled(), "No se observó un reintento pendiente")
        wait(env.lag_alert, "La alerta de retraso no se activó")
        report(f"Evento pendiente {pending.event_id} · versión 1")
    finally:
        report("4/5 · Arrancar el mismo RabbitMQ")
        env.start_broker()

    report("5/5 · Verificar recuperación sin reenviar la edición")
    wait(env.healthy, "El sistema no recuperó la salud")
    wait(lambda: delivery(1).sent, "No se recuperó la entrega")
    wait(lambda: not env.lag_alert(), "Alerta activa después de la recuperación")
    final = delivery(1)
    require(final.event_id == pending.event_id and final.attempts >= 2,
            "El reintento no conserva la identidad del evento")
    persisted()
    expected[1] = (pending.event_id, UPDATED)
    check_messages(env.messages(), vehicle, expected)
    require(not env.messages(dead=True), "Mensajes inesperados en DLQ")
    report(f"Evento entregado {final.event_id} · {final.attempts} intentos · 2 mensajes · DLQ vacía")
