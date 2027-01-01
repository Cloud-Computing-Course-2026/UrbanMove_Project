"""Validate published Fleet and Geolocation operations against the F12 proposal."""

import json
from copy import deepcopy
from pathlib import Path

import yaml
from openapi_schema_validator import OAS30Validator
from openapi_spec_validator import validate_url

HERE = Path(__file__).resolve().parent
BASE = "../../src/main/resources/static/openapi.yaml"
GEO = HERE / "../../../geolocation/docs/zone-membership.yaml"
ROUTE = "/api/v3/fleet/zones/{zoneId}/available-vehicles"


def load(path):
    validate_url(path.resolve().as_uri())
    return yaml.safe_load(path.read_text(encoding="utf-8"))


def check(schema, example):
    OAS30Validator(schema, format_checker=OAS30Validator.FORMAT_CHECKER).validate(example)


def main():
    base = load(HERE / BASE)
    draft = load(HERE / "openapi.yaml")
    geo = load(GEO)
    assert base["x-status"] == geo["x-status"] == "implemented"
    assert set(draft["paths"]) == {ROUTE}
    expected = json.loads(json.dumps(draft["paths"][ROUTE]["get"]).replace(BASE + "#", "#"))
    operation = base["paths"][ROUTE]["get"]
    for field in ("operationId", "x-scopes", "parameters", "responses"):
        assert operation[field] == expected[field], f"F12 drift in {field}"
    catalog = base["paths"]["/api/v3/fleet/vehicles"]["get"]
    assert operation["x-scopes"] == catalog["x-scopes"] == ["fleet.read"]
    filters = {p["name"]: p["schema"] for p in catalog["parameters"] if p["name"] != "status"}
    assert {p["name"]: p["schema"] for p in operation["parameters"] if p["in"] == "query"} == filters

    schemas = base["components"]["schemas"]
    page = deepcopy(schemas["VehiclePage"])
    page["properties"]["items"]["items"] = schemas["Vehicle"]
    result = operation["responses"]["200"]["content"]["application/json"]
    assert result["schema"]["$ref"] == "#/components/schemas/VehiclePage"
    check(page, result["example"])
    example = json.loads((HERE / "README.md").read_text(encoding="utf-8").split("```json")[1].split("```")[0])
    check(page, example)
    assert all(item["status"] == "AVAILABLE" for item in example["items"])

    post = geo["paths"]["/api/v1/geolocation/zones/{zoneId}/vehicle-membership"]["post"]
    assert post["x-scopes"] == ["geolocation.membership.read"]
    assert post["x-service-subjects"] == ["fleet"]
    request = post["requestBody"]["content"]["application/json"]["example"]
    response = post["responses"]["200"]["content"]["application/json"]["example"]
    for batch in (request, response):
        check(geo["components"]["schemas"]["VehicleIds"], batch)
    matches = response["vehicleIds"]
    assert matches == [v for v in request["vehicleIds"] if v in matches]
    assert matches == [item["id"] for item in example["items"]]
    print("Validated published F12 contracts, scopes, filters and examples.")


if __name__ == "__main__":
    main()
