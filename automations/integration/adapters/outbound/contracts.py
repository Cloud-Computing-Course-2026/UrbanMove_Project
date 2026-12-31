import json
from pathlib import Path
import re
import subprocess

from jsonschema import Draft7Validator
from openapi_schema_validator import OAS30Validator
from openapi_spec_validator import OpenAPIV30SpecValidator
import yaml

from ...domain.fleet import ASYNC, EVENT, FILES, HTTP

STATIC = Path("applications/services/fleet/src/main/resources/static")
F11_DRAFT = Path("applications/services/fleet/docs/f11/openapi.yaml")


def unique(pairs):
    values = {}
    for key, value in pairs:
        if key in values:
            raise ValueError(f"Duplicate key {key}")
        values[key] = value
    return values


class Loader(yaml.SafeLoader):
    def construct_mapping(self, node, deep=False):
        return unique(self.construct_pairs(node, deep=deep))


def references(value):
    if isinstance(value, dict):
        if "$ref" in value:
            yield value["$ref"]
        for nested in value.values():
            yield from references(nested)
    elif isinstance(value, list):
        for nested in value:
            yield from references(nested)


def validate_http_examples(value, components):
    if isinstance(value, list):
        for item in value:
            validate_http_examples(item, components)
    elif isinstance(value, dict):
        if "schema" in value and ("example" in value or "examples" in value):
            # Keep local JSON pointers rooted at the OpenAPI components.
            validator = OAS30Validator({"components": components, **value["schema"]})
            if "example" in value:
                validator.validate(value["example"])
            for example in value.get("examples", {}).values():
                validator.validate(example["value"])
        for nested in value.values():
            validate_http_examples(nested, components)


def message(documents):
    return documents[ASYNC]["channels"]["{eventType}"]["subscribe"]["message"]


class Repository:
    def load(self, revision):
        if revision is not None and not re.fullmatch("[0-9a-f]{40}", revision):
            raise ValueError("Provide the full base commit SHA")
        result = {}
        for name in FILES:
            path = STATIC / name
            if revision is None:
                raw = path.read_text(encoding="utf-8")
            else:
                raw = subprocess.check_output(
                    ["git", "show", f"{revision}:{path.as_posix()}"], encoding="utf-8")
            result[name] = (json.loads(raw, object_pairs_hook=unique) if name == EVENT
                            else yaml.load(raw, Loader=Loader))
        # A coordinated cutover was agreed in PR #76. Use the reviewed contract
        # from the target commit, never a draft supplied by the candidate branch.
        if revision is not None and result[HTTP]["info"]["version"] == "1.4.0":
            raw = subprocess.check_output(
                ["git", "show", f"{revision}:{F11_DRAFT.as_posix()}"], encoding="utf-8")
            api = yaml.load(raw, Loader=Loader)
            if api["info"]["version"] != "3.0.0-draft.2" or api.get("x-status") != "proposed":
                raise ValueError("Expected reviewed Fleet v3 draft.2 in target revision")
            api["info"]["version"] = "3.0.0"
            api["x-status"] = "implemented"
            result[HTTP] = api
        return result

    def validate(self, documents):
        api, events, schema = documents[HTTP], documents[ASYNC], documents[EVENT]
        for ref in references(api):
            if not ref.startswith("#/"):
                raise ValueError(f"{HTTP}: non-local reference {ref}")
        if not api["openapi"].startswith("3.0."):
            raise ValueError("Expected OpenAPI 3.0.x")
        OpenAPIV30SpecValidator(api).validate()
        validate_http_examples(api, api["components"])
        if list(references(schema)) or list(references(events)) != ["./" + EVENT]:
            raise ValueError(f"{ASYNC}: unexpected event references")
        Draft7Validator.check_schema(schema)
        channel = events["channels"]["{eventType}"]
        types = channel["parameters"]["eventType"]["schema"]["enum"]
        payload = message(documents)
        if (events["asyncapi"] != "2.6.0" or not events["info"]["title"]
                or not channel["subscribe"]["operationId"] or not payload["name"]
                or not payload["correlationId"]["location"]
                or payload["payload"]["$ref"] != "./" + EVENT
                or types != schema["properties"]["type"]["enum"]
                or not isinstance(payload["examples"], list) or not payload["examples"]):
            raise ValueError(f"{ASYNC}: invalid Fleet channel, schema or examples")
        self.validate_messages(documents, documents)

    def validate_messages(self, publisher, consumer):
        validator = Draft7Validator(consumer[EVENT], format_checker=Draft7Validator.FORMAT_CHECKER)
        for example in message(publisher)["examples"]:
            event = example["payload"]
            validator.validate(event)
            if event["subject"] != event["data"]["vehicleId"]:
                raise ValueError(f"{ASYNC}: subject differs from vehicleId")
