import unittest
from unittest.mock import create_autospec

from automations.integration.application.replica import Replicas, run_replica


class ReplicaTest(unittest.TestCase):
    def setUp(self):
        env = self.env = create_autospec(Replicas, instance=True)
        env.healthy.return_value = True
        env.read.side_effect = [{"version": 1}, {"version": 2}, {"version": 3, "status": "ASSIGNED"}]
        env.history.return_value = [{"operation": operation} for operation in
                                    ("VehicleRegistered", "VehicleAssigned", "VehicleReleased", "VehicleAssigned")]

    def assign(self, node, operation, vehicle=None, release=False):
        if not self.env.stop_node.called:
            if node == 0:
                self.saved = {"operationId": operation, "vehicleId": vehicle, "status": "ACTIVE"}
                return {}, 201
            self.loser = operation
            return {}, 409
        if release:
            return {"status": "RELEASED"}, 200
        if operation == self.saved["operationId"]:
            return self.saved, 200
        return {}, 409 if operation == self.loser else 201

    def test_recover_and_rejoin(self):
        self.env.assignment.side_effect = self.assign
        run_replica(self.env, lambda _: None)
        self.env.stop_node.assert_called_once_with(0)
        self.env.restart_node.assert_called_once_with(0)
        self.env.verify_isolation.assert_called_once()

    def test_two_winners_fail_before_outage(self):
        self.env.assignment.return_value = {}, 201
        with self.assertRaisesRegex(RuntimeError, "Resultados"):
            run_replica(self.env, lambda _: None)
        self.env.stop_node.assert_not_called()

    def test_missing_assignment_fails_but_restores_process(self):
        self.env.assignment.side_effect = lambda *args: (
            ({}, 404) if self.env.stop_node.called else self.assign(*args))
        with self.assertRaisesRegex(RuntimeError, "recuperada"):
            run_replica(self.env, lambda _: None)
        self.env.restart_node.assert_called_once_with(0)
