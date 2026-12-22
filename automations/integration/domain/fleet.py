"""Conservative evolution rules for the published Fleet v1 contracts (ADR-13)."""
import re

HTTP = "openapi.yaml"
ASYNC = "asyncapi.yaml"
EVENT = "vehicle.v1.schema.json"
FILES = (HTTP, ASYNC, EVENT)
EDITORIAL = {"summary", "description", "example", "examples", "title", "externalDocs"}
MAPS = {"properties", "schemas", "paths", "responses", "headers", "channels",
        "parameters", "content", "securitySchemes", "requestBodies", "messages"}


def version(document):
    value = document["info"]["version"]
    if not isinstance(value, str) or not re.fullmatch(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", value):
        raise ValueError(f"Invalid Fleet version {value!r}")
    return tuple(map(int, value.split(".")))


def differences(old, new, path, *, named_map=False, closed=False):
    """Report wire changes. Additions must be explicitly safe for existing clients."""
    key = path[-1]
    location = " / ".join(path)
    if type(old) is not type(new):
        yield f"{location}: type changed"
    elif isinstance(old, dict):
        for name in sorted(old.keys() | new.keys()):
            if not named_map and (name in EDITORIAL or (path[1:] == ("info",) and name == "version")):
                continue
            child = (*path, name)
            if name not in new:
                yield f"{location} / {name}: removed"
            elif name not in old:
                if named_map and (key in {"paths", "schemas"} or
                                  (key == "properties" and path[0] == HTTP
                                   and (not closed or "requestBody" in path))):
                    continue
                if len(path) == 3 and path[1] == "paths" and name in {
                        "get", "put", "post", "delete", "patch", "head", "options", "trace"}:
                    continue
                if not named_map and name == "parameters" and isinstance(new[name], list) and all(
                        not p.get("required") and "$ref" not in p for p in new[name]):
                    continue
                yield f"{location} / {name}: new constraint or unsupported change"
            else:
                yield from differences(old[name], new[name], child,
                                       named_map=not named_map and name in MAPS,
                                       closed=old.get("additionalProperties") is False)
    elif isinstance(old, list) and key in {"enum", "required"}:
        if sorted(old, key=str) != sorted(new, key=str):
            yield f"{location}: changed values"
    elif isinstance(old, list) and key == "parameters":
        def indexed(items):
            return {p.get("$ref") or (p["in"] + ":" + p["name"]): p for p in items}
        before, after = indexed(old), indexed(new)
        for name, param in before.items():
            if name not in after:
                yield f"{location} / {name}: removed"
            else:
                yield from differences(param, after[name], (*path, name))
        for name in after.keys() - before.keys():
            if after[name].get("required") or "$ref" in after[name]:
                yield f"{location} / {name}: new required or referenced parameter"
    elif old != new:
        yield f"{location}: changed"


def check(before, after):
    issues = []
    for name in FILES:
        old, new = before[name], after[name]
        if name != EVENT:
            previous, current = version(old), version(new)
            if current < previous or current[0] != previous[0]:
                issues.append(f"{name}: keep the existing major version and avoid downgrades")
        issues.extend(differences(old, new, (name,)))
    if issues:
        raise ValueError("Incompatible Fleet contract:\n" + "\n".join(issues))
