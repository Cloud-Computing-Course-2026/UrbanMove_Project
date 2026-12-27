"""CH-FLT-02. Two processes compete for one vehicle and share only durable state."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from typing import Protocol
from time import monotonic
from uuid import UUID, uuid4

from .balancing import LoadBalancer, ReplicaControl, verify_window

from .fleet_chaos import wait_for
from ..domain.fleet_chaos import require


class Replicas(ReplicaControl, Protocol):
    balancer: LoadBalancer

    def probe(self, vehicle: str) -> UUID: ...
    def healthy(self) -> bool: ...
    def verify_isolation(self) -> None: ...
    def register(self, vehicle: str) -> str: ...
    def assignment(self, operation: str, vehicle=None, release=False) -> tuple[dict, int, UUID]: ...
    def read(self, vehicle: str) -> dict: ...
    def history(self, vehicle: str) -> list: ...


def run_replica(env: Replicas, report):
    edge = env.balancer
    origin = edge.origin
    seen = frozenset()

    def observe(expected):
        nonlocal seen
        started = monotonic()
        routes = []
        for _ in range(12):
            route = edge.trace(env.probe(vehicle))
            routes.append(route)
            if {r.replica for r in routes} == expected:
                break
        seen = verify_window(origin, expected, routes, seen)
        report(f"{origin} · GET 200 · {monotonic() - started:.2f}s · " +
               ", ".join(f"{r.replica}={r.correlation_id}" for r in routes))

    report("1/5 · Verificar réplicas, aislamiento de bases y asignación concurrente")
    wait_for(env.healthy, "Réplicas no disponibles")
    initial = edge.ready()
    require(len(initial) == 2, "Se requieren dos destinos disponibles")
    env.verify_isolation()
    vehicle = str(uuid4())
    env.register(vehicle)
    observe(initial)
    operations = [str(uuid4()), str(uuid4())]
    ready = Barrier(2, timeout=10)

    def compete(index):
        ready.wait()
        _, status, correlation = env.assignment(operations[index], vehicle)
        return status, correlation

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(compete, range(2)))
    statuses = [result[0] for result in results]
    require(sorted(statuses) == [201, 409], f"Resultados inesperados {statuses}")
    winner = statuses.index(201)
    op = operations[winner]
    route = edge.trace(results[winner][1])
    require(route.replica in initial, "Ganador ajeno al ensayo")
    seen = verify_window(origin, frozenset({route.replica}), [route], seen)
    remaining = initial - {route.replica}
    report(f"2/5 · 201 y 409. Apagar {route.replica} tras 201 con {route.correlation_id}")
    try:
        env.interrupt(route.replica)
        wait_for(lambda: edge.ready() == remaining, "El balanceador no retiró al ganador")
        observe(remaining)
        report("3/5 · Consultar y repetir por el mismo origen")
        for payload in (None, vehicle):
            value, status, _ = env.assignment(op, payload)
            require(status == 200 and value["operationId"] == op and value["vehicleId"] == vehicle
                    and value["status"] == "ACTIVE", "Asignación no recuperada")
        require(env.assignment(operations[1 - winner], vehicle)[1] == 409, "Doble asignación")
        require(env.read(vehicle)["version"] == 1, "Reintento duplicado")
        for _ in range(2):
            value, status, _ = env.assignment(op, release=True)
            require(status == 200 and value["status"] == "RELEASED", "Liberación fallida")
        require(env.read(vehicle)["version"] == 2, "Liberación duplicada")
        require(env.assignment(str(uuid4()), vehicle)[1] == 201, "Nueva asignación fallida")
    finally:
        report("4/5 · Reincorporar réplica")
        env.restore(route.replica)
    wait_for(env.healthy, "La réplica no se recuperó")
    restored = edge.ready()
    require(len(restored) == 2 and remaining < restored, "Capacidad no recuperada")
    observe(restored)
    report("5/5 · Liberación tardía y comprobación del historial")
    require(env.assignment(op, release=True)[1] == 200, "Repetición tardía rechazada")
    state = env.read(vehicle)
    require(state["version"] == 3 and state["status"] == "ASSIGNED", "Asignación nueva perdida")
    require([row["operation"] for row in env.history(vehicle)] == [
        "VehicleRegistered", "VehicleAssigned", "VehicleReleased", "VehicleAssigned"
    ], "Historial inconsistente")
