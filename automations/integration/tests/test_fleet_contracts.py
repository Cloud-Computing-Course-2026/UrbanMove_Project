from copy import deepcopy
import unittest

from jsonschema.exceptions import ValidationError

from automations.integration.adapters.outbound.contracts import Repository, message
from automations.integration.application.contracts import verify
from automations.integration.domain.fleet import ASYNC, EVENT, FILES, HTTP


class Candidate(Repository):
    """Use the real validators without changing files or relying on a Git checkout."""

    def __init__(self):
        self.base = super().load(None)
        self.current = deepcopy(self.base)

    def load(self, revision):
        return self.base if revision else self.current


class FleetContracts(unittest.TestCase):
    def setUp(self):
        self.source = Candidate()
        self.api = self.source.current[HTTP]
        self.vehicle = self.api["components"]["schemas"]["Vehicle"]
        self.paths = self.api["paths"]
        self.catalog = self.paths["/api/v3/fleet/vehicles"]["get"]
        self.events = self.source.current[ASYNC]
        self.payload = self.source.current[EVENT]["properties"]["data"]

    def verify(self):
        return verify(self.source, "base")

    def bump_minor(self):
        major, minor, _ = self.api["info"]["version"].split(".")
        self.api["info"]["version"] = f"{major}.{int(minor) + 1}.0"

    def test_existing_contracts_and_new_optional_output(self):
        self.assertEqual(self.verify(), FILES)
        self.bump_minor()
        self.vehicle["properties"]["color"] = {"type": "string"}
        self.assertEqual(self.verify(), FILES)

    def test_new_operation_and_optional_query(self):
        self.bump_minor()
        self.paths["/api/v3/fleet/types"] = {"get": {
            "operationId": "types", "responses": {"200": {"description": "Types"}}}}
        self.catalog["parameters"].append({"in": "query", "name": "color", "schema": {"type": "string"}})
        self.assertEqual(self.verify(), FILES)

    def test_required_response_field_removed(self):
        self.vehicle["required"].remove("status")
        del self.vehicle["properties"]["status"]
        with self.assertRaisesRegex(ValueError, "status: removed"):
            self.verify()

    def test_type_change(self):
        self.vehicle["properties"]["version"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "version / type"):
            self.verify()

    def test_optional_input_on_closed_request(self):
        patch = self.paths["/api/v3/fleet/vehicles/{id}"]["patch"]
        body = patch["requestBody"]["content"]["application/json"]["schema"]
        body["properties"]["color"] = {"type": "string"}
        self.bump_minor()
        self.assertEqual(self.verify(), FILES)

    def test_removed_endpoint(self):
        del self.paths["/api/v3/fleet/vehicles"]
        with self.assertRaisesRegex(ValueError, "vehicles: removed"):
            self.verify()

    def test_required_query_parameter(self):
        self.catalog["parameters"][0]["required"] = True
        with self.assertRaisesRegex(ValueError, "required"):
            self.verify()

    def test_new_authentication(self):
        self.api["components"]["securitySchemes"] = {"jwt": {"type": "http", "scheme": "bearer"}}
        self.api["security"] = [{"jwt": []}]
        with self.assertRaisesRegex(ValueError, "security:"):
            self.verify()

    def test_response_code_removed(self):
        del self.catalog["responses"]["400"]
        with self.assertRaisesRegex(ValueError, "400: removed"):
            self.verify()

    def test_reordering_and_editorial_changes_are_safe(self):
        self.catalog["parameters"].reverse()
        self.vehicle["required"].reverse()
        self.catalog["description"] = "Catalog"
        self.assertEqual(self.verify(), FILES)

    def test_major_bump_does_not_bypass_v3(self):
        self.api["info"]["version"] = "4.0.0"
        with self.assertRaisesRegex(ValueError, "major"):
            self.verify()

    def test_release_cannot_lose_assignment_precondition(self):
        release = self.paths["/api/v3/fleet/assignments/{operationId}/release"]["put"]
        release["parameters"] = [p for p in release["parameters"] if "$ref" not in p]
        with self.assertRaisesRegex(ValueError, "IfMatch: removed"):
            self.verify()

    def test_changed_handoff_scope_is_breaking(self):
        route = "/api/v3/fleet/assignments/{operationId}/handoffs/{handoffId}"
        self.paths[route]["put"]["x-scopes"] = ["fleet.release"]
        with self.assertRaisesRegex(ValueError, "x-scopes"):
            self.verify()

    def test_changed_relocation_client_is_breaking(self):
        route = "/api/v3/fleet/relocation-proposals/{proposalId}"
        self.paths[route]["put"]["x-service-subjects"] = ["relocation_demand"]
        with self.assertRaisesRegex(ValueError, "x-service-subjects"):
            self.verify()

    def test_event_routes_must_match_schema(self):
        self.events["channels"]["{eventType}"]["parameters"]["eventType"]["schema"]["enum"].pop()
        with self.assertRaisesRegex(ValueError, "channel"):
            self.verify()

    def test_event_reference_must_resolve_locally(self):
        message(self.source.current)["payload"]["$ref"] = "missing.json"
        with self.assertRaisesRegex(ValueError, "references"):
            self.verify()

    def test_correlation_change(self):
        message(self.source.current)["correlationId"]["location"] = "$message.payload#/id"
        with self.assertRaisesRegex(ValueError, "correlationId"):
            self.verify()

    def test_closed_event_cannot_gain_an_optional_field(self):
        self.payload["properties"]["color"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "color"):
            self.verify()

    def test_removed_optional_event_field(self):
        del self.payload["properties"]["workOrderId"]
        with self.assertRaisesRegex(ValueError, "workOrderId"):
            self.verify()

    def test_all_examples_must_validate(self):
        examples = message(self.source.current)["examples"]
        invalid = deepcopy(examples[0])
        invalid["payload"]["data"]["version"] = -1
        examples.append(invalid)
        with self.assertRaises(ValidationError):
            self.verify()

    def test_http_example_with_invalid_page(self):
        response = self.catalog["responses"]["200"]["content"]["application/json"]
        response["example"]["items"] = [{"id": "incomplete"}]
        with self.assertRaises(ValidationError):
            self.verify()

    def test_property_named_description_is_part_of_the_contract(self):
        original = self.source.base[HTTP]["components"]["schemas"]["Vehicle"]
        original["properties"]["description"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "description: removed"):
            self.verify()

    def test_strict_http_consumer_rejects_new_fields(self):
        original = self.source.base[HTTP]["components"]["schemas"]["Vehicle"]
        original["additionalProperties"] = self.vehicle["additionalProperties"] = False
        self.vehicle["properties"]["color"] = {"type": "string"}
        with self.assertRaisesRegex(ValueError, "color"):
            self.verify()

    def test_missing_revision_is_not_a_pass(self):
        with self.assertRaisesRegex(ValueError, "SHA"):
            Repository().load("")
