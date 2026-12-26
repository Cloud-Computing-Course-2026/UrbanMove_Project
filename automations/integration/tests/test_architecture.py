"""ADR-25 boundaries for the integration stage."""
import ast
from pathlib import Path
import unittest


def forbidden(source, layer):
    denied = {"adapters", "subprocess", "boto3"}
    if layer == "domain":
        denied.add("application")
    imports = set()
    for node in ast.walk(ast.parse(source)):
        if isinstance(node, (ast.Import, ast.ImportFrom)):
            if isinstance(node, ast.ImportFrom):
                imports.update((node.module or "").split("."))
            for alias in node.names:
                imports.update(alias.name.split("."))
    return imports & denied


class IntegrationArchitecture(unittest.TestCase):
    def test_inward_dependencies(self):
        root = Path(__file__).resolve().parents[1]
        for layer in ("domain", "application"):
            for path in (root / layer).rglob("*.py"):
                with self.subTest(module=path.name):
                    self.assertFalse(forbidden(path.read_text(encoding="utf-8"), layer))

    def test_detects_forbidden_dependencies(self):
        source = """import subprocess as sp
from boto3 import client
from ..adapters.outbound import fleet_chaos
from ..application import contracts"""
        self.assertEqual(forbidden(source, "domain"),
                         {"subprocess", "boto3", "adapters", "application"})
