from pathlib import Path
import xml.etree.ElementTree as ElementTree

from ...domain.coverage import Counter, PackageCoverage

SERVICES = Path("applications/services")


class JacocoReports:
    def __init__(self, root=SERVICES):
        self._root = Path(root)

    def packages(self, service):
        if not (self._root / service / "pom.xml").is_file():
            raise ValueError(f"Servicio desconocido: {service}")
        report = self._root / service / "target/site/jacoco/jacoco.xml"
        if not report.is_file():
            return None
        return [self._package(node) for node in ElementTree.parse(report).getroot().iter("package")]

    @staticmethod
    def _package(node):
        counters = {counter.get("type"): Counter(int(counter.get("covered")), int(counter.get("missed")))
                    for counter in node.findall("counter")}
        # JaCoCo omite el contador si el paquete no tiene líneas o ramas.
        empty = Counter(0, 0)
        return PackageCoverage(node.get("name"), counters.get("LINE", empty), counters.get("BRANCH", empty))
