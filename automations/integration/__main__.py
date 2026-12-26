import sys

if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] in ("CH-FLT-01", "CH-FLT-02"):
        from .adapters.inbound.fleet_chaos import run
        from .adapters.outbound.fleet_chaos import ComposeFleet

        scenario = sys.argv.pop(1)
        raise SystemExit(run(ComposeFleet(2 if scenario == "CH-FLT-02" else 1), scenario))

    from .adapters.inbound.contracts import run
    from .adapters.outbound.contracts import Repository

    raise SystemExit(run(Repository()))
