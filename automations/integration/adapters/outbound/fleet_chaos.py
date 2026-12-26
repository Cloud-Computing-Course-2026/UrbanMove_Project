"""Disposable, private Compose project for the Fleet broker outage."""
from base64 import b64encode
from contextlib import contextmanager
import json
import os
from pathlib import Path
from secrets import token_hex
import subprocess
from uuid import UUID
from urllib.request import build_opener, ProxyHandler, Request

from ...domain.fleet_chaos import Delivery

COMPOSE = Path(__file__).with_name("fleet-chaos.compose.yaml")


class ComposeFleet:
    def __init__(self):
        self.project = "ch-flt-01-" + token_hex(8)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("COMPOSE_")}
        self.env.update(CHAOS_DB_PASSWORD=token_hex(24), CHAOS_MQ_PASSWORD=token_hex(24),
                        COMPOSE_DISABLE_ENV_FILE="1")
        self.client = build_opener(ProxyHandler({}))

    def compose(self, *args, timeout=60):
        command = ["docker", "compose", "-p", self.project, "-f", str(COMPOSE), *args]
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
            raise RuntimeError("CH-FLT-01 requiere un motor Docker local")
        print(f"Proyecto desechable {self.project}", flush=True)
        try:
            self.compose("up", "--build", "--wait", "--wait-timeout", "150", timeout=600)
            self.fleet = self.address("fleet", 8103)
            self.broker = self.address("rabbitmq", 15672)
            yield self
        finally:
            flags = ["--volumes"] if remove_test_volumes else []
            self.compose("down", "--rmi", "local", *flags, timeout=120)

    def address(self, service, port):
        host = self.compose("port", service, str(port))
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

    def request(self, path, *, method="GET", body=None, headers=None, broker=False):
        url = (self.broker if broker else self.fleet) + path
        req = Request(url, method=method, headers=headers or {})
        if broker:
            auth = ("pilot:" + self.env["CHAOS_MQ_PASSWORD"]).encode()
            req.add_header("Authorization", "Basic " + b64encode(auth).decode())
        if body is not None:
            req.add_header("Content-Type", "application/json")
            req.data = json.dumps(body).encode()
        with self.client.open(req, timeout=5) as response:
            return json.load(response), response.headers

    def healthy(self):
        try:
            health, _ = self.request("/actuator/health")
            self.request("/api/overview", broker=True)
            return health["status"] == "UP"
        except OSError:
            return False

    def register(self, vehicle):
        self.request("/api/v1/fleet/vehicles/" + vehicle, method="PUT",
                     body={"vehicleType": "BICYCLE"})
        _, headers = self.request("/api/v1/fleet/vehicles/" + vehicle)
        return headers["ETag"]

    def edit(self, vehicle, etag, key, model):
        self.request("/api/v1/fleet/vehicles/" + vehicle, method="PATCH", body={"model": model},
                     headers={"If-Match": etag, "Idempotency-Key": key})

    def read(self, vehicle):
        return self.request("/api/v1/fleet/vehicles/" + vehicle)[0]

    def history(self, vehicle):
        return self.request(f"/api/v1/fleet/vehicles/{vehicle}/history")[0]["items"]

    def outbox(self, vehicle):
        sql = """SELECT event_id, version, attempts, sent_at IS NOT NULL, lease IS NOT NULL
                 FROM fleet_outbox WHERE vehicle_id = '%s' ORDER BY version"""
        rows = self.compose("exec", "-T", "postgres", "psql", "-U", "fleet", "-d", "fleet_test",
                            "-At", "-c", sql % UUID(vehicle), timeout=12)
        return [Delivery(key, int(version), int(attempts), sent == "t", leased == "t")
                for key, version, attempts, sent, leased in
                (line.split("|") for line in rows.splitlines())]

    def messages(self, dead=False):
        queue = "fleet.pilot.dlq" if dead else "fleet.pilot"
        # Peek one more than expected so duplicates cannot hide behind the first two.
        rows, _ = self.request(f"/api/queues/%2F/{queue}/get", broker=True, method="POST",
                               body={"count": 3, "ackmode": "ack_requeue_true", "encoding": "auto"})
        return [json.loads(row["payload"]) for row in rows]
