"""Provider-independent ports for the balanced variant of CH-FLT-02."""
from dataclasses import dataclass
from typing import Protocol
from urllib.parse import urlsplit
from uuid import UUID


@dataclass(frozen=True)
class Route:
    """One successful request, attributed using private test evidence."""
    origin: str
    correlation_id: UUID
    replica: str


class LoadBalancer(Protocol):
    @property
    def origin(self) -> str:
        """Stable HTTPS origin used by the Fleet client for the whole run."""
        ...

    def ready(self) -> frozenset[str]:
        """Opaque identities of healthy targets in this isolated run."""
        ...

    def trace(self, correlation_id: UUID) -> Route:
        """Resolve exactly one response or fail on missing or ambiguous evidence."""
        ...


class ReplicaControl(Protocol):
    def interrupt(self, replica: str) -> None:
        """Interrupt only a verified target owned by this test run."""
        ...

    def restore(self, replica: str) -> None:
        """Restore capacity idempotently. Replacement identities may differ."""
        ...


def verify_window(origin: str, expected: frozenset[str], routes: list[Route],
                  previous: frozenset[UUID] = frozenset()) -> frozenset[UUID]:
    """Check a fresh set of successful probes after convergence, in any order."""
    address = urlsplit(origin)
    if (address.scheme != "https" or not address.hostname or address.username is not None
            or address.path or address.query or address.fragment or address.port == 0):
        raise ValueError("Se requiere un origen HTTPS sin credenciales ni ruta")
    if not expected or any(not replica.strip() for replica in expected):
        raise ValueError("Se requieren destinos identificados")
    if any(route.origin != origin for route in routes):
        raise ValueError("El cliente cambió de origen")
    ids = frozenset(route.correlation_id for route in routes)
    if len(ids) != len(routes) or not ids.isdisjoint(previous):
        raise ValueError("Evidencia de petición repetida")
    if {route.replica for route in routes} != expected:
        raise ValueError("El tráfico observado no coincide con los destinos esperados")
    return previous | ids
