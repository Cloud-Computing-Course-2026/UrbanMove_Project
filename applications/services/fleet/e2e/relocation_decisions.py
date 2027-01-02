"""F10 decisions with real services and synthetic station and demand fixtures."""
import json
import os
import secrets
import uuid
import tempfile
from pathlib import Path
from contextlib import ExitStack

from zone_search import HTTP, docker, free_port, request, sql, start, wait_for


def exercise(container, urls, admin, producer_secret, station_secret, stations, acknowledgments):
    identity = urls["users"]
    fleet = urls["fleet"] + "/api/v3/fleet"
    login = request("POST", identity + "/auth/login", body=admin)["accessToken"]
    actor = request("GET", identity + "/auth/verify", token=login)["userId"]
    producer = request("POST", identity + "/auth/token",
                       basic="relocation_proposal:" + producer_secret)["access_token"]
    verifier = request("POST", identity + "/auth/token",
                       basic="fleet_relocation:" + station_secret)["access_token"]
    origin, destination = str(uuid.uuid4()), str(uuid.uuid4())
    vehicles = [str(uuid.uuid4()) for _ in range(2)]
    sql(container, "stations", f"""
        INSERT INTO stations(id,name,capacity,occupied) VALUES
          ('{origin}','Origin',2,2), ('{destination}','Destination',1,0);
    """)
    for vehicle in vehicles:
        request("PUT", f"{fleet}/vehicles/{vehicle}", 201, login, {"vehicleType": "BICYCLE"})
        # Test fixture only. No HTTP caller may assert physical occupancy.
        sql(container, "stations", f"""
            INSERT INTO station_observations(movement_id,vehicle_id,station_id,kind,version,observed_at)
            VALUES ('{uuid.uuid4()}','{vehicle}','{origin}','BASELINE',1,'2026-01-01T00:00:00Z');
        """)
        order, evidence = str(uuid.uuid4()), str(uuid.uuid4())
        proposal = f"{fleet}/relocation-proposals/{order}"
        demand = dict(demandWindowId=str(uuid.uuid4()), originStationId=origin,
                      destinationStationId=destination, vehicleType="BICYCLE")
        request("PUT", proposal, 201, producer, demand)
        decision = dict(decision="ACCEPT", vehicleId=vehicle, vehicleVersion=0,
                        responsibleId=actor, evidenceId=evidence)
        tag = f'"proposal-{order}-1"'
        endpoint = proposal + "/decision"
        if vehicle == vehicles[0]:
            first_order = order
            first = request("PUT", endpoint, 201, login, decision, if_match=tag)
            assert first == request("PUT", endpoint, 200, login, decision, if_match=tag)
            assert first["order"] == request("GET", f"{fleet}/relocation-orders/{order}", token=login)
            proof = request("GET", urls["stations"] + f"/api/v1/stations/relocations/{order}/evidence/{evidence}",
                            token=verifier)
            assert proof["current"] and proof["receipt"]["destinationHeld"]
            assert request("GET", f"{fleet}/vehicles/{vehicle}", token=login)["status"] == "ASSIGNED"
        else:
            request("PUT", endpoint, 409, login, decision, if_match=tag)
            assert request("GET", f"{fleet}/vehicles/{vehicle}", token=login)["status"] == "AVAILABLE"
            reject = dict(decision="REJECT", reason="No capacity")
            assert request("PUT", endpoint, 201, login, reject, if_match=tag)["state"] == "REJECTED"
    assert request("GET", fleet + "/relocation-proposals", token=login)["items"] == []
    for version, payload, expected in (
        (1, dict(action="START"), "IN_TRANSIT"),
        (2, dict(action="CANCEL", reason="Route closed"), "RECONCILING"),
        (3, dict(action="RECONCILE", evidenceId=str(uuid.uuid4())), "CANCELLED"),
    ):
        path = f"{fleet}/relocation-orders/{first_order}/commands/{uuid.uuid4()}"
        tag = f'"order-{first_order}-{version}"'
        receipt = request("PUT", path, 201, login, payload, if_match=tag)
        assert receipt["state"] == expected
        assert request("PUT", path, 200, login, payload, if_match=tag) == receipt
        vehicle = request("GET", f"{fleet}/vehicles/{vehicles[0]}", token=login)
        assert vehicle["status"] == ("AVAILABLE" if expected == "CANCELLED" else "ASSIGNED")
    # The cancelled order freed the last slot. Move the other bicycle into it.
    vehicle = vehicles[1]
    order, preparation = str(uuid.uuid4()), str(uuid.uuid4())
    proposal = f"{fleet}/relocation-proposals/{order}"
    request("PUT", proposal, 201, producer, dict(demandWindowId=str(uuid.uuid4()), originStationId=origin,
                                               destinationStationId=destination, vehicleType="BICYCLE"))
    request("PUT", proposal + "/decision", 201, login,
            dict(decision="ACCEPT", vehicleId=vehicle, vehicleVersion=0, responsibleId=actor, evidenceId=preparation),
            if_match=f'"proposal-{order}-1"')
    path = f"{fleet}/relocation-orders/{order}"
    started = request("PUT", f"{path}/commands/{uuid.uuid4()}", 201, login, dict(action="START"),
                      if_match=f'"order-{order}-1"')
    assert started["state"] == "IN_TRANSIT"

    def observe(kind, station, version):
        movement = str(uuid.uuid4())
        stations.stdin.write(f"{movement} {vehicle} {station} {preparation} {kind} {version}\n".encode())
        stations.stdin.flush()

        def committed():
            if stations.poll() is not None:
                raise RuntimeError(f"Stations exited while processing {kind}")
            return (acknowledgments / movement).exists()

        wait_for(kind, committed)

    observe("DEPARTURE", origin, 2)
    command = f"{path}/commands/{uuid.uuid4()}"
    tag = f'"order-{order}-2"'
    complete = dict(action="COMPLETE", evidenceId=str(uuid.uuid4()))
    request("PUT", command, 503, login, complete, if_match=tag)
    assert request("GET", path, token=login) == started
    assert request("GET", f"{fleet}/vehicles/{vehicle}", token=login)["status"] == "ASSIGNED"
    observe("ARRIVAL", destination, 3)
    closed = request("PUT", command, 201, login, complete, if_match=tag)
    assert closed["state"] == "COMPLETED" and closed["version"] == 3
    assert request("PUT", command, 200, login, complete, if_match=tag) == closed
    assert request("GET", path, token=login) == closed
    assert request("GET", f"{fleet}/vehicles/{vehicle}", token=login)["status"] == "AVAILABLE"
    proof = request("GET", urls["stations"] + f"/api/v1/stations/relocations/{order}/evidence/{complete['evidenceId']}",
                    token=verifier)["receipt"]
    assert proof["stationId"] == destination and proof["action"] == "SETTLE_DESTINATION"
    assert proof["vehicleId"] == vehicle and proof["preparationId"] == preparation and not proof["destinationHeld"]
    print("OK: decisions, cancellation, reconciliation, missing arrival, destination settlement and replay")


def main():
    with ExitStack() as stack:
        container = docker("run", "--rm", "-d", "-p", "127.0.0.1::5432", "-e", "POSTGRES_PASSWORD",
                           "postgres:17-alpine", env=dict(os.environ, POSTGRES_PASSWORD=secrets.token_hex(32)))
        stack.callback(docker, "stop", "-t", "2", container)
        db_port = docker("port", container, "5432/tcp").rsplit(":", 1)[1]
        wait_for("PostgreSQL", lambda: docker("exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"))
        common = dict(JWT_SECRET=secrets.token_hex(32), JWT_ISSUER="urbanmove-test")
        admin = dict(email="admin@example.com", password=secrets.token_hex(16))
        producer_secret, station_secret = secrets.token_hex(32), secrets.token_hex(32)
        urls, processes = {}, {}
        for name in ("users", "stations", "fleet"):
            password = secrets.token_hex(32)
            sql(container, "postgres", f"CREATE ROLE {name} LOGIN PASSWORD '{password}'; CREATE DATABASE {name} OWNER {name};")
            port = free_port()
            urls[name] = f"http://127.0.0.1:{port}"
            settings = {"DB_PASSWORD": password}
            if name == "users":
                settings.update(IDENTITY_ADMIN_EMAIL=admin["email"], IDENTITY_ADMIN_PASSWORD=admin["password"],
                                RELOCATION_PROPOSAL_CLIENT_SECRET=producer_secret,
                                FLEET_RELOCATION_CLIENT_SECRET=station_secret)
            if name == "stations":
                acknowledgments = Path(stack.enter_context(tempfile.TemporaryDirectory()))
                settings.update(test_main="com.urbanmove.stations.DockFixture", DOCK_ACK_DIR=str(acknowledgments))
            if name == "fleet":
                settings.update(FLEET_RELOCATION_CLIENT_SECRET=station_secret, FLEET_IDENTITY_URL=urls["users"],
                                FLEET_STATIONS_URL=urls["stations"])
            processes[name] = start(stack, name, port, db_port, common, **settings)
        for name, process in processes.items():
            def ready():
                if process.poll() is not None:
                    raise RuntimeError(f"{name} exited with code {process.returncode}")
                with HTTP.open(urls[name] + "/actuator/health/readiness", timeout=3) as response:
                    return json.load(response)["status"] == "UP"
            wait_for(name, ready)
        exercise(container, urls, admin, producer_secret, station_secret, processes["stations"], acknowledgments)


if __name__ == "__main__":
    main()
