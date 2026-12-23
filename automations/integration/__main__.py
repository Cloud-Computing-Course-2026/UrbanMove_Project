from .adapters.inbound.contracts import run
from .adapters.outbound.contracts import Repository

if __name__ == "__main__":
    raise SystemExit(run(Repository()))
