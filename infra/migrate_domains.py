"""Non-destructive upgrade of an existing PostgreSQL cluster using server-side clones.

Run the plan first. --apply requires the source databases to have no open sessions.
The original databases are retained as rollback copies. Domain bootstrap scripts must
be mounted in the selected container as in docker-compose.yml.
"""
import argparse
import os
import subprocess


def query(container, user, sql):
    result = subprocess.run(
        ["docker", "exec", "-i", container, "psql", "-X", "-v", "ON_ERROR_STOP=1",
         "-U", user, "-d", "postgres", "-At", "-c", sql],
        check=True, capture_output=True, text=True)
    return result.stdout.strip()


def identifier(value):
    return '"' + value.replace('"', '""') + '"'


def migrate(container, user, apply=False):
    databases = set(query(container, user, "SELECT datname FROM pg_database").splitlines())
    mapping = {"urbanmove_users": ["urbanmove_identity"],
               "urbanmove_rentals": ["urbanmove_rides", "rides"]}
    plan = []
    for target, candidates in mapping.items():
        present = [name for name in candidates if name in databases]
        if target in databases:
            if present:
                print(f"{target} already exists; original stores retained: {', '.join(present)}")
            continue
        if len(present) > 1:
            raise RuntimeError(f"Multiple sources for {target}; select a single source cluster")
        if present:
            source = present[0]
            # Preflight the entire plan before writing anything.
            active = query(container, user,
                "SELECT count(*) FROM pg_stat_activity WHERE datname = '" + source
                + "' AND pid <> pg_backend_pid()")
            if int(active):
                raise RuntimeError(f"Stop applications connected to {source} before cloning")
            plan.append((source, target))
    for source, target in plan:
        print(f"Clone {source} -> {target}; keep {source} for rollback")
        if apply:
            query(container, user, f"CREATE DATABASE {identifier(target)} TEMPLATE {identifier(source)}")
    if apply:
        # Idempotent role and store initialization; also grants access to cloned tables.
        subprocess.run(["docker", "exec", container, "sh",
                        "/docker-entrypoint-initdb.d/10-domains.sh"], check=True)
    return plan


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--container", default="urbanmove-postgres")
    parser.add_argument("--user", default=os.environ.get("POSTGRES_USER", "urbanmove"))
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    migrate(args.container, args.user, args.apply)
