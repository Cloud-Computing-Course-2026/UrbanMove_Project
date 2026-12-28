import unittest
from unittest.mock import create_autospec
from uuid import uuid4

from automations.integration.application.balancing import LoadBalancer, Route

from automations.integration.application.replica import Replicas, run_replica


class ReplicaTest(unittest.TestCase):
    def setUp(self):
        env = self.env = create_autospec(Replicas, instance=True)
        edge = env.balancer = create_autospec(LoadBalancer, instance=True)
        edge.origin = "https://fleet.test"
        edge.ready.side_effect = [frozenset({"a", "b"}), frozenset({"a"}), frozenset({"a", "c"})]
        targets = iter(["a", "b", "b", "a", "c", "a"])
        edge.trace.side_effect = lambda key: Route(edge.origin, key, next(targets))
        env.probe.side_effect = lambda vehicle: uuid4()
        env.healthy.return_value = True
        env.read.side_effect = [{"version": 1}, {"version": 2}, {"version": 3, "status": "ASSIGNED"}]
        env.history.return_value = [{"operation": operation} for operation in
                                    ("VehicleRegistered", "VehicleAssigned", "VehicleReleased", "VehicleAssigned")]

    def assign(self, operation, vehicle=None, release=False):
        if not self.env.interrupt.called:
            if not hasattr(self, "saved"):
                self.saved = {"operationId": operation, "vehicleId": vehicle, "status": "ACTIVE"}
                return {}, 201, uuid4()
            self.loser = operation
            return {}, 409, uuid4()
        if release:
            return {"status": "RELEASED"}, 200, uuid4()
        if operation == self.saved["operationId"]:
            return self.saved, 200, uuid4()
        return {}, 409 if operation == self.loser else 201, uuid4()

    def test_recover_and_rejoin(self):
        self.env.assignment.side_effect = self.assign
        run_replica(self.env, lambda _: None)
        self.env.interrupt.assert_called_once_with("b")
        self.env.restore.assert_called_once_with("b")
        self.env.verify_isolation.assert_called_once()

    def test_two_winners_fail_before_outage(self):
        self.env.assignment.return_value = {}, 201, uuid4()
        with self.assertRaisesRegex(RuntimeError, "Resultados"):
            run_replica(self.env, lambda _: None)
        self.env.interrupt.assert_not_called()

    def test_missing_assignment_fails_but_restores_process(self):
        self.env.assignment.side_effect = lambda *args: (
            ({}, 404, uuid4()) if self.env.interrupt.called else self.assign(*args))
        with self.assertRaisesRegex(RuntimeError, "recuperada"):
            run_replica(self.env, lambda _: None)
        self.env.restore.assert_called_once_with("b")

    def test_foreign_winner_never_interrupted(self):
        self.env.assignment.side_effect = self.assign
        targets = iter(["a", "b", "foreign"])
        self.env.balancer.trace.side_effect = lambda key: Route("https://fleet.test", key, next(targets))
        with self.assertRaisesRegex(RuntimeError, "ajeno"):
            run_replica(self.env, lambda _: None)
        self.env.interrupt.assert_not_called()

    def test_restore_even_when_interruption_raises(self):
        self.env.assignment.side_effect = self.assign
        self.env.interrupt.side_effect = RuntimeError("partial failure")
        with self.assertRaisesRegex(RuntimeError, "partial"):
            run_replica(self.env, lambda _: None)
        self.env.restore.assert_called_once_with("b")
