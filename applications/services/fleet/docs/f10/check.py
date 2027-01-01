"""Validate the proposed F10 contracts without publishing them."""
import json
from copy import deepcopy
from pathlib import Path

import yaml
from jsonschema import Draft7Validator, FormatChecker
from openapi_schema_validator import OAS30Validator
from openapi_spec_validator import validate, validate_url

HERE = Path(__file__).resolve().parent
BASE = "../../src/main/resources/static/openapi.yaml"


def read(path):
    return (HERE / path).read_text(encoding="utf-8")


validate_url((HERE / "openapi.yaml").as_uri())
draft = yaml.safe_load(read("openapi.yaml").replace(BASE + "#", "#"))
base = yaml.safe_load(read(BASE))
candidate = deepcopy(base)
for current, additions in [(candidate["paths"], draft["paths"]), *[
    (candidate["components"].setdefault(key, {}), values)
    for key, values in draft["components"].items()
]]:
    for name, value in additions.items():
        assert name not in current or current[name] == value, name
        current[name] = value
candidate["info"]["version"] = "3.2.0"
validate(candidate)


def expand(value):
    if isinstance(value, list):
        return [expand(item) for item in value]
    if isinstance(value, dict):
        if "$ref" in value:
            return expand(candidate["components"]["schemas"][value["$ref"].split("/")[-1]])
        return {key: expand(item) for key, item in value.items()}
    return value


def validator(schema):
    return OAS30Validator(expand(schema), format_checker=OAS30Validator.FORMAT_CHECKER)


count = 0
for path in draft["paths"].values():
    for method, operation in path.items():
        if method == "parameters":
            continue
        submit = operation["operationId"] == "submitRelocation"
        assert operation["x-scopes"] == (["fleet.relocation.propose"] if submit else ["fleet.relocate"])
        if submit:
            assert operation["x-service-subjects"] == ["relocation_proposal"]
        else:
            assert operation["x-subject-type"] == "user"
        responses = operation["responses"]
        examples = [responses["200"]]
        if method == "put":
            examples.extend([operation["requestBody"], responses["201"]])
            assert responses["200"]["content"] == responses["201"]["content"]
        for item in examples:
            media = item["content"]["application/json"]
            validator(media["schema"]).validate(media["example"])
        count += 1
assert count == 6
schemas = draft["components"]["schemas"]
command = validator(schemas["F10Command"])
decision = validator(schemas["F10Decision"])
decision.validate({"decision": "REJECT", "reason": "No capacity"})
command.validate({"action": "CANCEL", "reason": "Location unknown"})
assert not decision.is_valid({"decision": "ACCEPT"})
for action in ("COMPLETE", "RECONCILE", "CANCEL"):
    assert not command.is_valid({"action": action})

channel = yaml.safe_load(read("asyncapi.yaml"))["channels"]["{eventType}"]
message = channel["subscribe"]["message"]
schema = json.loads(read(message["payload"]["$ref"]))
Draft7Validator.check_schema(schema)
events = Draft7Validator(schema, format_checker=FormatChecker())
types = set()
for example in message["examples"]:
    event = example["payload"]
    events.validate(event)
    data = event["data"]
    assert event["subject"] == event["correlationid"] == data["orderId"]
    assert data["originStationId"] != data["destinationStationId"]
    types.add(event["type"])
    invalid = deepcopy(event)
    invalid["data"]["state"] = "AVAILABLE"
    assert not events.is_valid(invalid)
assert types == set(channel["parameters"]["eventType"]["schema"]["enum"])
print(f"Validated {count} additive HTTP operations and {len(types)} event types.")
