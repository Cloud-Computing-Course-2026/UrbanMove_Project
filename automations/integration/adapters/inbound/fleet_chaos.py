import argparse
import sys

from ...application.fleet_chaos import run_chaos
from ...application.replica import run_replica


def run(environment, scenario):
    parser = argparse.ArgumentParser(description=scenario)
    parser.add_argument("--remove-test-volumes", action="store_true",
                        help="Retirar solo los volúmenes del proyecto temporal de esta ejecución")
    args = parser.parse_args()
    try:
        with environment.isolated(args.remove_test_volumes) as fleet:
            execute = run_replica if scenario == "CH-FLT-02" else run_chaos
            execute(fleet, lambda line: print(line, flush=True))
    except Exception as error:
        print(f"{scenario} ERROR · {error}", file=sys.stderr)
        return 1
    print(f"{scenario} OK")
    return 0
