import sys

if __name__ == "__main__":
    if sys.argv[1:2] == ["CH-FLT-01"]:
        from .adapters.inbound.fleet_chaos import run
        from .adapters.outbound.fleet_chaos import ComposeFleet

        sys.argv.pop(1)
        raise SystemExit(run(ComposeFleet()))

    from .adapters.inbound.contracts import run
    from .adapters.outbound.contracts import Repository

    raise SystemExit(run(Repository()))
