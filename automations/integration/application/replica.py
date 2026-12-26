"""CH-FLT-02. Two processes compete for one vehicle and share only durable state."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from typing import Protocol
from uuid import uuid4

from .fleet_chaos import wait_for
from ..domain.fleet_chaos import require


class Replicas(Protocol):
    def healthy(self) -> bool: ...
    def verify_isolation(self) -> None: ...
    def register(self, vehicle: str) -> str: ...
    def assignment(self, node: int, operation: str, vehicle=None, release=False) -> tuple: ...
    def read(self, vehicle: str) -> dict: ...
    def history(self, vehicle: str) -> list: ...
    def stop_node(self, node: int) -> None: ...
    def restart_node(self, node: int) -> None: ...


def run_replica(env: Replicas, report):
    report("1/5 · Verificar réplicas, aislamiento de bases y asignación concurrente")
    wait_for(env.healthy, "Réplicas no disponibles")
    env.verify_isolation()
    vehicle = str(uuid4())
    env.register(vehicle)
    operations = [str(uuid4()), str(uuid4())]
    ready = Barrier(2, timeout=10)

    def compete(index):
        ready.wait()
        return env.assignment(index, operations[index], vehicle)[1]

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(compete, range(2)))
    require(sorted(results) == [201, 409], f"Resultados inesperados {results}")
    winner = results.index(201)
    survivor = 1 - winner
    op = operations[winner]
    report(f"2/5 · 201 y 409. Apagar réplica {winner + 1} y descartar su respuesta de alta")
    env.stop_node(winner)
    try:
        report("3/5 · Consultar y repetir en la superviviente")
        for payload in (None, vehicle):
            value, status = env.assignment(survivor, op, payload)
            require(status == 200 and value["operationId"] == op and value["vehicleId"] == vehicle
                    and value["status"] == "ACTIVE", "Asignación no recuperada")
        require(env.assignment(survivor, operations[survivor], vehicle)[1] == 409, "Doble asignación")
        require(env.read(vehicle)["version"] == 1, "Reintento duplicado")
        for _ in range(2):
            value, status = env.assignment(survivor, op, release=True)
            require(status == 200 and value["status"] == "RELEASED", "Liberación fallida")
        require(env.read(vehicle)["version"] == 2, "Liberación duplicada")
        require(env.assignment(survivor, str(uuid4()), vehicle)[1] == 201, "Nueva asignación fallida")
    finally:
        report("4/5 · Reincorporar réplica")
        env.restart_node(winner)
    wait_for(env.healthy, "La réplica no se recuperó")
    report("5/5 · Liberación tardía y comprobación del historial")
    require(env.assignment(winner, op, release=True)[1] == 200, "Repetición tardía rechazada")
    state = env.read(vehicle)
    require(state["version"] == 3 and state["status"] == "ASSIGNED", "Asignación nueva perdida")
    require([row["operation"] for row in env.history(vehicle)] == [
        "VehicleRegistered", "VehicleAssigned", "VehicleReleased", "VehicleAssigned"
    ], "Historial inconsistente")
