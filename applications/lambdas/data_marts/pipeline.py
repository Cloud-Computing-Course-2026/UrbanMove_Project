"""Deterministic event projections shared by local execution and Lambda."""
from collections import Counter
from datetime import datetime, timezone
from decimal import Decimal, InvalidOperation
import hashlib
import json


MARTS = ("mobility", "economy", "maintenance")


def encode(value):
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def normalize(payload):
    event_id = payload.get("eventId") or payload.get("event_id") or payload.get("id")
    event_type = payload.get("type") or payload.get("eventType") or payload.get("event_type")
    timestamp = payload.get("timestamp") or payload.get("time")
    source = payload.get("source")
    if source is None and event_type in {"VehicleReserved", "ReservationCancelled", "ReservationExpired"}:
        source = "reservations"
    if not event_id or not event_type or not timestamp or not source:
        raise ValueError("An event requires id, type, timestamp and source")
    occurred = datetime.fromisoformat(timestamp.replace("Z", "+00:00"))
    if occurred.tzinfo is None:
        raise ValueError("Event timestamp requires an explicit timezone")
    data = payload.get("data")
    if data is None:
        envelope = {"eventId", "event_id", "id", "type", "eventType", "event_type",
                    "timestamp", "time", "source", "schemaVersion", "schema_version",
                    "correlationId", "correlation_id", "specversion"}
        data = {key: value for key, value in payload.items() if key not in envelope}
    if not isinstance(data, dict):
        raise ValueError("Event data must be an object")
    if event_type == "RideFinished":
        if not (data.get("id") or data.get("rideId")):
            raise ValueError("RideFinished requires a ride id")
        try:
            cost = Decimal(str(data.get("preliminaryCost") or 0))
            duration = Decimal(str(data.get("durationSeconds") or 0))
            if not cost.is_finite() or cost < 0:
                raise ValueError("Preliminary cost must be finite and non-negative")
            cost.quantize(Decimal("0.01"))
            if not duration.is_finite() or duration < 0 or duration != duration.to_integral_value():
                raise ValueError("Duration must be a non-negative integer")
        except (InvalidOperation, TypeError) as error:
            raise ValueError("Invalid rental metrics") from error
    return {"eventId": str(event_id), "type": str(event_type), "source": str(source),
            "timestamp": occurred.astimezone(timezone.utc).isoformat(),
            "schemaVersion": payload.get("schemaVersion", payload.get("schema_version", 1)),
            "correlationId": payload.get("correlationId", payload.get("correlation_id")),
            "data": data}


def event_key(event):
    return hashlib.sha256(encode([event["source"], event["eventId"]])).hexdigest()


def aggregate(payloads):
    unique = {}
    for payload in payloads:
        event = normalize(payload)
        key = event_key(event)
        if key in unique and unique[key] != event:
            raise ValueError("Conflicting payloads for the same source/eventId")
        unique[key] = event
    events = sorted(unique.values(), key=lambda event: (event["timestamp"], event_key(event)))
    counts = Counter(event["type"] for event in events)
    rides = {}
    maintenance = []
    for event in events:
        data = event["data"]
        if event["type"] == "RideFinished":
            ride_id = data.get("id") or data.get("rideId")
            if not ride_id:
                raise ValueError("RideFinished requires a ride id")
            rides[str(ride_id)] = data
        if event["type"] in {"VehicleBatteryLow", "VehicleWithdrawnForMaintenance",
                              "VehicleReturnedToService", "MaintenanceOrderCreated",
                              "MaintenanceOrderCompleted", "IncidentReported"}:
            maintenance.append(event)
    costs = {}
    duration = 0
    for data in rides.values():
        cost = Decimal(str(data.get("preliminaryCost") or 0))
        currency = str(data.get("currency") or "EUR")
        costs[currency] = costs.get(currency, Decimal(0)) + cost
        duration += int(data.get("durationSeconds") or 0)
    return {
        "mobility": {"uniqueEvents": len(events), "eventsByType": dict(sorted(counts.items())),
                     "finishedRentals": len(rides), "durationSeconds": duration,
                     "registeredUsers": counts["UserRegistered"],
                     "reservationsCreated": counts["VehicleReserved"],
                     "reservationsCancelled": counts["ReservationCancelled"],
                     "reservationsExpired": counts["ReservationExpired"],
                     "relocationsCompleted": counts["RelocationOrderCompleted"]},
        "economy": {"finishedRentals": len(rides),
                    "preliminaryCostByCurrency": {key: str(value.quantize(Decimal("0.01")))
                                                  for key, value in sorted(costs.items())},
                    "settledPayments": counts["WalletSettled"],
                    "holdsCreated": counts["WalletHoldCreated"],
                    "holdsReleased": counts["WalletHoldReleased"]},
        "maintenance": {"eventsByType": dict(sorted(Counter(event["type"] for event in maintenance).items())),
                        "lowBatteryAlerts": counts["VehicleBatteryLow"],
                        "withdrawals": counts["VehicleWithdrawnForMaintenance"],
                        "returnsToService": counts["VehicleReturnedToService"],
                        "ordersCompleted": counts["MaintenanceOrderCompleted"]}
    }


def materialize(store):
    """Rebuild a complete, content-addressed snapshot; publish a manifest last."""
    payloads = [json.loads(store.read(key)) for key in store.keys("raw/") if key.endswith(".json")]
    marts = aggregate(payloads)
    normalized = {event_key(event): event for event in map(normalize, payloads)}
    for key, event in sorted(normalized.items()):
        store.create(f"trusted/events/{key}.json", encode(event))
    generation = hashlib.sha256(encode(sorted(normalized.values(), key=event_key))).hexdigest()
    keys = {}
    for name in MARTS:
        key = f"curated/{generation}/{name}.json"
        store.create(key, encode({"mart": name, "generation": generation, "data": marts[name]}))
        keys[name] = key
    manifest = {"generation": generation, "marts": keys}
    store.create(f"curated/manifests/{generation}.json", encode(manifest))
    return manifest
