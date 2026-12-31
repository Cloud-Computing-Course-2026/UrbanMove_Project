"""Disposable, private Compose project for the Fleet broker outage."""
from base64 import b64encode, urlsafe_b64encode
import hmac
import time
from urllib.error import HTTPError
from contextlib import contextmanager
import json
import os
from pathlib import Path
from secrets import token_hex
import ssl
import subprocess
from uuid import UUID, uuid4
from urllib.request import build_opener, HTTPSHandler, HTTPRedirectHandler, ProxyHandler, Request

from ...domain.fleet_chaos import Delivery

COMPOSE = Path(__file__).with_name("fleet-chaos.compose.yaml")


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class ComposeFleet:
    def __init__(self, replicas=1):
        self.release_headers = {}
        self.balancer = None
        self.stopped = None
        self.replicas = replicas
        self.project = f"ch-flt-0{replicas}-" + token_hex(8)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("COMPOSE_")}
        self.env.update(CHAOS_ROOT_PASSWORD=token_hex(24), CHAOS_JWT=token_hex(32), CHAOS_MQ_PASSWORD=token_hex(24),
                        COMPOSE_DISABLE_ENV_FILE="1")
        for line in COMPOSE.with_name("fleet-test-init.sql").read_text().splitlines():
            if line.startswith("\\getenv"):
                self.env[line.split()[-1]] = token_hex(24)
        self.client = build_opener(ProxyHandler({}))

    def compose(self, *args, timeout=60):
        command = ["docker", "compose", "-p", self.project, "-f", str(COMPOSE)]
        if self.balancer:
            command.extend(["-f", str(COMPOSE.with_name("fleet-balancing.compose.yaml"))])
        command.extend(args)
        try:
            return subprocess.run(command, env=self.env, stdout=subprocess.PIPE,
                                  check=True, text=True, timeout=timeout).stdout.strip()
        except subprocess.CalledProcessError as error:
            raise RuntimeError(f"Compose {args[0]} falló ({error.returncode})") from error

    @contextmanager
    def isolated(self, remove_test_volumes):
        endpoint = subprocess.check_output(
            ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"],
            env=self.env, text=True, timeout=15).strip()
        if not all(host.startswith(("unix://", "npipe://")) for host in
                   (endpoint, self.env.get("DOCKER_HOST") or endpoint)):
            raise RuntimeError("El ensayo requiere un motor Docker local")
        print(f"Proyecto desechable {self.project}", flush=True)
        try:
            self.compose("up", "--scale", f"fleet={self.replicas}", "--build", "--wait", "--wait-timeout", "150", timeout=600)
            if self.balancer:
                context = ssl.create_default_context(cadata=self.balancer.certificate())
                self.client = build_opener(ProxyHandler({}), NoRedirect(), HTTPSHandler(context=context))
                self.fleet = self.balancer.origin
                try:
                    self.request("/actuator/health/readiness")
                except HTTPError as error:
                    if error.code != 404:
                        raise
                else:
                    raise RuntimeError("Sonda privada accesible por el balanceador")
            else:
                self.fleet = self.address("fleet", 8103)
            self.broker = self.address("rabbitmq", 15672)
            yield self
        finally:
            flags = ["--volumes"] if remove_test_volumes else []
            self.compose("down", "--rmi", "local", *flags, timeout=120)

    def address(self, service, port, index=1):
        host = self.compose("port", "--index", str(index), service, str(port))
        if not host.startswith("127.0.0.1:") or not host[10:].isdigit():
            raise RuntimeError("Puerto de prueba no aislado")
        return "http://" + host

    def stop_broker(self):
        self.compose("stop", "rabbitmq")
        if self.compose("ps", "--status", "running", "-q", "rabbitmq"):
            raise RuntimeError("RabbitMQ sigue activo")

    def start_broker(self):
        self.compose("start", "rabbitmq", timeout=150)
        self.broker = self.address("rabbitmq", 15672)

    def request(self, path, *, method="GET", body=None, headers=None, broker=False, with_status=False):
        url = (self.broker if broker else self.fleet) + path
        req = Request(url, method=method, headers=headers or {})
        if path.startswith("/api/v3/"):
            req.add_header("Authorization", "Bearer " + self.token("/assignments/" in path))
        if broker:
            auth = ("pilot:" + self.env["CHAOS_MQ_PASSWORD"]).encode()
            req.add_header("Authorization", "Basic " + b64encode(auth).decode())
        if body is not None:
            req.add_header("Content-Type", "application/json")
            req.data = json.dumps(body).encode()
        with self.client.open(req, timeout=5) as response:
            if with_status:
                return json.load(response), response.status, UUID(response.headers["X-Correlation-Id"])
            return json.load(response), response.headers

    def token(self, service):
        # Synthetic clients only. The ephemeral key is unique to this Compose project.
        def encode(data):
            return urlsafe_b64encode(data).rstrip(b"=")
        now = int(time.time())
        payload = {"iss": "urbanmove-local", "aud": ["fleet"], "iat": now, "exp": now + 900,
                   "subject_type": "service" if service else "user",
                   "sub": "reservations" if service else "f3b4e23e-43c7-4e1f-b89e-53adcb630a01",
                   "scope": "fleet.assign fleet.release" if service else "fleet.read fleet.inventory fleet.audit"}
        data = encode(b'{"alg":"HS256","typ":"JWT"}') + b"." + encode(json.dumps(payload).encode())
        signature = hmac.digest(self.env["CHAOS_JWT"].encode(), data, "sha256")
        return (data + b"." + encode(signature)).decode()

    def healthy(self):
        try:
            if self.balancer:
                if len(self.balancer.ready()) != self.replicas:
                    return False
            elif self.request("/actuator/health/readiness")[0]["status"] != "UP":
                return False
            self.request("/api/overview", broker=True)
            return True
        except OSError:
            return False

    def register(self, vehicle):
        self.request("/api/v3/fleet/vehicles/" + vehicle, method="PUT",
                     body={"vehicleType": "BICYCLE"})
        _, headers = self.request("/api/v3/fleet/vehicles/" + vehicle)
        return headers["ETag"]

    def edit(self, vehicle, etag, key, model):
        _, headers = self.request("/api/v3/fleet/vehicles/" + vehicle, method="PATCH", body={"model": model},
                     headers={"If-Match": etag, "Idempotency-Key": key})

        self.edit_trace = headers["X-Correlation-Id"]

    def lag_alert(self):
        value, _ = self.request("/actuator/metrics/fleet.outbox.alert")
        return value["measurements"][0]["value"] == 1

    def read(self, vehicle):
        return self.request("/api/v3/fleet/vehicles/" + vehicle)[0]

    def history(self, vehicle):
        return self.request(f"/api/v3/fleet/vehicles/{vehicle}/history")[0]["items"]

    def outbox(self, vehicle):
        sql = """SELECT event_id, version, attempts, sent_at IS NOT NULL, lease IS NOT NULL
                 FROM fleet_outbox WHERE vehicle_id = '%s' ORDER BY version"""
        rows = self.compose("exec", "-T", "postgres", "psql", "-U", "fleet", "-d", "urbanmove_fleet",
                            "-At", "-c", sql % UUID(vehicle), timeout=12)
        return [Delivery(key, int(version), int(attempts), sent == "t", leased == "t")
                for key, version, attempts, sent, leased in
                (line.split("|") for line in rows.splitlines())]

    def messages(self, dead=False):
        queue = "fleet.pilot.dlq" if dead else "fleet.pilot"
        # Peek one more than expected so duplicates cannot hide behind the first two.
        rows, _ = self.request(f"/api/queues/%2F/{queue}/get", broker=True, method="POST",
                               body={"count": 3, "ackmode": "ack_requeue_true", "encoding": "auto"})
        events = [json.loads(row["payload"]) for row in rows]
        for row, event in zip(rows, events):
            if (event["data"]["version"] == 1 and
                    row["properties"]["correlation_id"] != self.edit_trace):
                raise RuntimeError("Se perdió la correlación HTTP/AMQP")
        return events

    def verify_isolation(self):
        # The same credentials must connect to their own database before testing denial.
        for database in ("urbanmove_reservations", "urbanmove_fleet"):
            probe = """export PGPASSWORD="$RESERVATIONS_DB_PASSWORD"
psql -h 127.0.0.1 -U reservations -d "$1" -Atc 'SELECT 1' 2>&1 || true"""
            output = self.compose("exec", "-T", "postgres", "sh", "-c", probe, "psql", database)
            if database == "urbanmove_reservations" and output != "1":
                raise RuntimeError("Credenciales de prueba de Reservas no verificables")
            if database == "urbanmove_fleet" and "permission denied for database" not in output:
                raise RuntimeError("No se pudo demostrar el aislamiento de Flota")

    def probe(self, vehicle):
        _, headers = self.request("/api/v3/fleet/vehicles/" + vehicle)
        return UUID(headers["X-Correlation-Id"])

    def assignment(self, operation, vehicle=None, release=False):
        path = "/api/v3/fleet/assignments/" + operation
        headers = None
        if release:
            # One release intent per assignment in this exercise. Even a late replay
            # must use the original precondition, not a new GET of the terminal state.
            if operation not in self.release_headers:
                _, control = self.request(path)
                self.release_headers[operation] = {
                    "If-Match": control["ETag"], "Idempotency-Key": str(uuid4())}
            headers = self.release_headers[operation]
            path += "/release"
        try:
            return self.request(path, with_status=True, headers=headers,
                                method="PUT" if release or vehicle else "GET",
                                body={"vehicleId": vehicle} if vehicle else None)
        except HTTPError as error:
            if error.code == 409:
                return {}, error.code, UUID(error.headers["X-Correlation-Id"])
            raise

    def interrupt(self, replica):
        ids = self.compose("ps", "-q", "fleet").splitlines()
        if len(ids) != 2 or replica not in {"r1", "r2"} or self.stopped:
            raise RuntimeError("Destinos de prueba no verificables")
        expected = f"/{self.project}-fleet-{replica[1]}"
        for cid in ids:
            name = subprocess.check_output(["docker", "inspect", "--format", "{{.Name}}", cid],
                                           env=self.env, text=True, timeout=15).strip()
            if name == expected:
                self.stopped = replica, cid
                subprocess.run(["docker", "kill", cid], env=self.env, check=True, timeout=30)
                if set(self.compose("ps", "-q", "fleet").splitlines()) != set(ids) - {cid}:
                    raise RuntimeError("La caída no dejó exactamente una réplica")
                return
        raise RuntimeError("Réplica ganadora no identificada")

    def restore(self, replica):
        if not self.stopped:
            return
        target, cid = self.stopped
        if replica != target:
            raise RuntimeError("Destino de recuperación distinto del interrumpido")
        subprocess.run(["docker", "start", cid], env=self.env, check=True, timeout=45)
        self.stopped = None
