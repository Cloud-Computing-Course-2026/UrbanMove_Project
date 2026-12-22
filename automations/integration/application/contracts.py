from typing import Protocol

from ..domain.fleet import check


class Contracts(Protocol):
    def load(self, revision: str | None) -> dict: ...
    def validate(self, documents: dict) -> None: ...
    def validate_messages(self, publisher: dict, consumer: dict) -> None: ...


def verify(source: Contracts, revision: str):
    previous, current = source.load(revision), source.load(None)
    for documents in (previous, current):
        source.validate(documents)
    check(previous, current)
    # New readers must handle stored events and old readers must handle new sends.
    source.validate_messages(previous, current)
    source.validate_messages(current, previous)
    return tuple(current)
