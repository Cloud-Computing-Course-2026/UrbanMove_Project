"""Read the active proxy configuration and private evidence in the test project."""
from time import monotonic, sleep
from uuid import UUID

from ...application.balancing import Route


class Nginx:
    def __init__(self, compose):
        self.compose = compose

    def _exec(self, *args):
        return self.compose("exec", "-T", "edge", *args, timeout=10)

    @property
    def origin(self):
        host = self.compose("port", "edge", "8443")
        ip, port = host.rsplit(":", 1)
        if ip != "127.0.0.1" or not port.isdecimal():
            raise RuntimeError("Puerto del balanceador no aislado")
        return "https://localhost:" + port

    def certificate(self):
        return self._exec("cat", "/run/pilot/cert.pem")

    def ready(self):
        active = self._exec("curl", "--max-time", "3", "-fsS", "http://127.0.0.1:8080/ready")
        return frozenset(active.split())

    def trace(self, correlation_id: UUID):
        deadline = monotonic() + 5
        while True:
            rows = self._exec("cat", "/run/pilot/routes").splitlines()
            matches = [row.split() for row in rows if row.startswith(str(correlation_id) + " ")]
            if matches or monotonic() >= deadline:
                break
            sleep(0.1)
        if len(matches) != 1 or len(matches[0]) != 3 or matches[0][1] not in {"r1", "r2"}:
            raise RuntimeError("No hay una réplica inequívoca para esta petición")
        _, replica, status = matches[0]
        if status not in {"200", "201"}:
            raise RuntimeError("Respuesta inesperada al verificar el destino")
        return Route(self.origin, correlation_id, replica)
