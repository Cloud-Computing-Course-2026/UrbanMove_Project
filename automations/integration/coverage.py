"""Tabla de cobertura en Markdown: python -m automations.integration.coverage users history"""
import sys

from .adapters.outbound.jacoco import JacocoReports
from .application.coverage import coverage_table

if __name__ == "__main__":
    # GitHub lee el resumen en UTF-8; en Windows la consola puede usar otra codificación.
    sys.stdout.reconfigure(encoding="utf-8")
    print(coverage_table(JacocoReports(), sys.argv[1:]))
