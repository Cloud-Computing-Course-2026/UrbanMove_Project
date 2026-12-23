import argparse
import sys

from ...application.contracts import verify


def run(source):
    parser = argparse.ArgumentParser(description="Check Fleet contracts against a Git commit")
    parser.add_argument("--base", required=True, help="Full SHA of the reference commit")
    args = parser.parse_args()
    try:
        files = verify(source, args.base)
    except Exception as error:
        print(f"Fleet contracts failed against {args.base}: {error}", file=sys.stderr)
        return 1
    print(f"Fleet contracts compatible with {args.base}: {', '.join(files)}")
    return 0
