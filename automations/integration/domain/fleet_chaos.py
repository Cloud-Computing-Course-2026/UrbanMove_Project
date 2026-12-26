"""CH-FLT-01 expectations for one isolated vehicle and a dedicated queue."""
from dataclasses import dataclass

MODEL = "UrbanMove CH-FLT-01"
CREATED = "urbanmove.fleet.VehicleRegistered.v1"
UPDATED = "urbanmove.fleet.VehicleUpdated.v1"


@dataclass(frozen=True)
class Delivery:
    event_id: str
    version: int
    attempts: int
    sent: bool
    leased: bool

    def retry_scheduled(self):
        return not self.sent and self.attempts > 0 and not self.leased


def require(condition, reason):
    if not condition:
        raise RuntimeError(reason)


def check_messages(messages, vehicle, expected):
    require(len(messages) == len(expected), "Faltan mensajes o hay duplicados")
    for event in messages:
        data = event["data"]
        version = data["version"]
        require(event["source"] == "/urbanmove/fleet" and
                event["subject"] == data["vehicleId"] == vehicle, "Vehículo u origen incorrecto")
        require(expected.get(version) == (event["id"], event["type"]),
                "Evento de versión, tipo o identificador inesperado")
    require(len({event["id"] for event in messages}) == len(expected), "Evento duplicado")
