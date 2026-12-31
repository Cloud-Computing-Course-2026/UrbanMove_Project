import unittest
from unittest.mock import call, create_autospec, Mock
from uuid import UUID

from automations.integration.adapters.outbound.fleet_chaos import ComposeFleet

from automations.integration.application.fleet_chaos import TestEnvironment, run_chaos, wait_for
from automations.integration.domain.fleet_chaos import CREATED, UPDATED, MODEL, Delivery


class AssignmentClient(unittest.TestCase):
    def test_release_replays_the_same_key_and_control_etag(self):
        client = ComposeFleet()
        client.request = Mock(side_effect=[({}, {"ETag": '"original"'}), ({}, 200, None), ({}, 200, None)])
        op = "00000000-0000-4000-8000-000000000001"
        path = "/api/v3/fleet/assignments/" + op
        client.assignment(op, release=True)
        client.assignment(op, release=True)
        read, first, replay = client.request.call_args_list
        self.assertEqual(read, call(path))
        self.assertEqual(first, replay)
        self.assertEqual(first.args, (path + "/release",))
        self.assertEqual(first.kwargs["headers"]["If-Match"], '"original"')
        self.assertEqual(UUID(first.kwargs["headers"]["Idempotency-Key"]).version, 4)


class FleetChaos(unittest.TestCase):
    def setUp(self):
        env = self.env = create_autospec(TestEnvironment, instance=True)
        env.healthy.return_value = True
        env.lag_alert.side_effect = lambda: not env.start_broker.called
        env.register.return_value = '"v0"'
        env.read.return_value = {"model": MODEL, "version": 1}
        env.history.return_value = [{"version": 0, "operation": "VehicleRegistered"},
                                    {"version": 1, "operation": "VehicleUpdated"}]
        self.first = Delivery("a", 0, 1, True, False)
        self.pending = Delivery("b", 1, 1, False, False)
        self.sent = Delivery("b", 1, 2, True, False)
        env.outbox.side_effect = self.rows
        env.messages.side_effect = self.messages

    def rows(self, vehicle):
        if not self.env.edit.called:
            return [self.first]
        return [self.first, self.sent if self.env.start_broker.called else self.pending]

    def messages(self, dead=False):
        if dead:
            return []
        vehicle = self.env.register.call_args.args[0]
        events = [("a", CREATED), ("b", UPDATED)] if self.env.edit.called else [("a", CREATED)]
        return [{"subject": vehicle, "source": "/urbanmove/fleet", "type": kind, "id": key,
                 "data": {"version": version, "vehicleId": vehicle}}
                for version, (key, kind) in enumerate(events)]

    def run_case(self):
        run_chaos(self.env, lambda _: None, lambda probe, reason: wait_for(probe, reason, 0))

    def test_one_edit_and_one_outage(self):
        self.run_case()
        self.env.edit.assert_called_once()
        self.env.stop_broker.assert_called_once()
        self.env.start_broker.assert_called_once()
        self.env.messages.assert_called_with(dead=True)

    def test_unhealthy_system_is_not_stopped(self):
        self.env.healthy.return_value = False
        with self.assertRaises(TimeoutError):
            self.run_case()
        self.env.stop_broker.assert_not_called()

    def test_restart_even_if_edit_fails(self):
        self.env.edit.side_effect = RuntimeError("PATCH")
        with self.assertRaisesRegex(RuntimeError, "PATCH"):
            self.run_case()
        self.env.start_broker.assert_called_once()

    def test_no_attempt_is_not_recovery(self):
        self.pending = Delivery("b", 1, 0, False, False)
        with self.assertRaisesRegex(TimeoutError, "reintento"):
            self.run_case()
        self.env.start_broker.assert_called_once()

    def test_changed_event_id_fails(self):
        self.sent = Delivery("other", 1, 2, True, False)
        with self.assertRaisesRegex(RuntimeError, "identidad"):
            self.run_case()

    def test_duplicate_missing_or_dead_lettered_message_fails(self):
        for fault in ("duplicate", "missing", "dead"):
            with self.subTest(fault=fault):
                self.env.reset_mock()

                def faulty(dead=False):
                    rows = self.messages(dead)
                    if dead:
                        return [{}] if fault == "dead" else []
                    if self.env.edit.called:
                        if fault == "duplicate":
                            return [rows[1], rows[1]]
                        if fault == "missing":
                            return rows[:1]
                    return rows

                self.env.messages.side_effect = faulty
                with self.assertRaises(RuntimeError):
                    self.run_case()
