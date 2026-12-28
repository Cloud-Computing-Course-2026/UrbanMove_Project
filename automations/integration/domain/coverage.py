"""Qué paquetes son el núcleo de cada servicio y cómo se suma su cobertura (ADR-24)."""
from typing import NamedTuple

DEFAULT_CORE = ("domain", "application")
CORE = {"users": ("model", "tasks"), "rentals": ("model", "service")}


class Counter(NamedTuple):
    covered: int
    missed: int


class PackageCoverage(NamedTuple):
    name: str
    lines: Counter
    branches: Counter


def core_packages(service, packages):
    names = CORE.get(service, DEFAULT_CORE)
    return [package for package in packages if set(package.name.split("/")) & set(names)]


def total(counters):
    counters = list(counters)
    return Counter(sum(c.covered for c in counters), sum(c.missed for c in counters))
