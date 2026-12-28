from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from automations.integration.adapters.outbound.jacoco import JacocoReports
from automations.integration.application.coverage import coverage_table
from automations.integration.domain.coverage import Counter, PackageCoverage

NONE = Counter(0, 0)


class Reports:
    def __init__(self, packages):
        self._packages = packages

    def packages(self, service):
        return self._packages


class CoverageTable(unittest.TestCase):
    def row(self, service, packages):
        return coverage_table(Reports(packages), [service]).splitlines()[-1]

    def test_core_is_measured_apart_from_the_whole_service(self):
        packages = [PackageCoverage("com/urbanmove/fleet/domain", Counter(9, 1), Counter(3, 1)),
                    PackageCoverage("com/urbanmove/fleet/infrastructure", Counter(1, 9), NONE)]
        self.assertEqual(self.row("fleet", packages),
                         "| fleet | 90.0 % (9/10) | 75.0 % (3/4) | 50.0 % (10/20) | 75.0 % (3/4) |")

    def test_http_layer_of_users_is_not_core(self):
        packages = [PackageCoverage("com/urbanmove/identity/application", Counter(1, 0), NONE)]
        self.assertEqual(self.row("users", packages),
                         "| users | no aplica | no aplica | 100.0 % (1/1) | no aplica |")

    def test_missing_report_is_not_shown_as_a_percentage(self):
        self.assertNotIn("%", self.row("wallet", None))


class JacocoXml(unittest.TestCase):
    def test_reads_package_counters_and_detects_a_missing_report(self):
        with TemporaryDirectory() as root:
            service = Path(root, "fleet")
            (service / "target/site/jacoco").mkdir(parents=True)
            (service / "pom.xml").touch()
            self.assertIsNone(JacocoReports(root).packages("fleet"))
            (service / "target/site/jacoco/jacoco.xml").write_text(
                '<report><package name="a/domain"><class name="A"><counter type="LINE" missed="7" covered="7"/>'
                '</class><counter type="LINE" missed="1" covered="2"/></package></report>', encoding="utf-8")
            self.assertEqual(JacocoReports(root).packages("fleet"),
                             [PackageCoverage("a/domain", Counter(2, 1), NONE)])
            with self.assertRaises(ValueError):
                JacocoReports(root).packages("typo")


if __name__ == "__main__":
    unittest.main()
