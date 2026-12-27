import unittest
from unittest.mock import Mock
from uuid import uuid4

from automations.integration.adapters.outbound.nginx import Nginx


class NginxTest(unittest.TestCase):
    def setUp(self):
        self.compose = Mock()
        self.edge = Nginx(self.compose)
        self.key = uuid4()

    def test_only_loopback_is_accepted(self):
        self.compose.return_value = "0.0.0.0:443"
        with self.assertRaises(RuntimeError):
            _ = self.edge.origin

    def test_private_status_may_be_empty(self):
        self.compose.side_effect = ["", "r2", "r1 r2"]
        self.assertEqual(self.edge.ready(), frozenset())
        self.assertEqual(self.edge.ready(), {"r2"})
        self.assertEqual(self.edge.ready(), {"r1", "r2"})

    def test_trace_filters_concurrent_responses(self):
        self.compose.side_effect = [f"{uuid4()} r1 409\n{self.key} r2 201", "127.0.0.1:9443"]
        route = self.edge.trace(self.key)
        self.assertEqual(route.origin, "https://localhost:9443")
        self.assertEqual(route.replica, "r2")
        self.assertEqual(route.correlation_id, self.key)

    def test_rejects_ambiguous_failed_and_unidentified_routes(self):
        row = f"{self.key} r2 201"
        for evidence in (f"{row}\n{row}", f"{self.key} r1 503", f"{self.key} unknown 200"):
            self.compose.return_value = evidence
            with self.subTest(evidence=evidence), self.assertRaises(RuntimeError):
                self.edge.trace(self.key)
