from typing import Protocol

from ..domain.coverage import PackageCoverage, core_packages, total

HEADER = """| Servicio | Núcleo: líneas | Núcleo: ramas | Completo: líneas | Completo: ramas |
| --- | --- | --- | --- | --- |"""


class CoverageReports(Protocol):
    def packages(self, service: str) -> list[PackageCoverage] | None: ...


def coverage_table(reports: CoverageReports, services: list[str]) -> str:
    return "\n".join([HEADER, *(_row(service, reports.packages(service)) for service in services)])


def _row(service, packages):
    if packages is None:
        cells = ["sin informe"] * 4
    else:
        cells = [_percentage(total(counters))
                 for scope in (core_packages(service, packages), packages)
                 for counters in ([p.lines for p in scope], [p.branches for p in scope])]
    return f"| {' | '.join([service, *cells])} |"


def _percentage(counter):
    size = counter.covered + counter.missed
    return f"{100 * counter.covered / size:.1f} % ({counter.covered}/{size})" if size else "no aplica"
