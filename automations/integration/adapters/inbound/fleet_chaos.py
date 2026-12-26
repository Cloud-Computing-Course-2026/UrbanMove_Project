import argparse
import sys

from ...application.fleet_chaos import run_chaos


def run(environment):
    parser = argparse.ArgumentParser(description="CH-FLT-01 · Corte y recuperación de RabbitMQ")
    parser.add_argument("--remove-test-volumes", action="store_true",
                        help="Retirar solo los volúmenes del proyecto temporal de esta ejecución")
    args = parser.parse_args()
    try:
        with environment.isolated(args.remove_test_volumes) as fleet:
            run_chaos(fleet, lambda line: print(line, flush=True))
    except Exception as error:
        print(f"CH-FLT-01 ERROR · {error}", file=sys.stderr)
        return 1
    print("CH-FLT-01 OK")
    return 0
