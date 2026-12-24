"""Single global admission gate: one active request and at most one waiting."""
from __future__ import annotations
from collections import deque
from contextlib import contextmanager
from threading import Condition, RLock, get_ident
from time import monotonic
from typing import Iterator

class QueueFull(RuntimeError):
    pass

class BoundedCoordinator:
    def __init__(self, wait_timeout: float = 120.0):
        self._cv = Condition(RLock())
        self._active = False
        self._active_name: str | None = None
        self._owner: int | None = None
        self._queue: deque[tuple[object, str, int]] = deque()
        self._completed = 0
        self._failed = 0
        self._wait_timeout = wait_timeout

    @contextmanager
    def slot(self, name: str, priority: int = 1) -> Iterator[None]:
        if priority not in (0, 1, 2):
            raise ValueError("Priorité CORE invalide.")
        owner = get_ident()
        with self._cv:
            if self._owner == owner:
                raise RuntimeError("Une requête ne peut pas ouvrir un second créneau CORE.")
            ticket = object()
            if not self._active and not self._queue:
                self._active = True
                self._owner = owner
                self._active_name = name[:96]
            else:
                if len(self._queue) >= 1:
                    raise QueueFull("CORE est occupé : une demande active et une demande en attente.")
                self._queue.append((ticket, name[:96], priority))
                deadline = monotonic() + self._wait_timeout
                while True:
                    first = bool(self._queue) and self._queue[0][0] is ticket
                    if first and not self._active:
                        self._queue.popleft()
                        self._active = True
                        self._owner = owner
                        self._active_name = name[:96]
                        break
                    remaining = deadline - monotonic()
                    if remaining <= 0:
                        self._queue = deque(item for item in self._queue if item[0] is not ticket)
                        self._cv.notify_all()
                        raise TimeoutError("Délai d'attente CORE dépassé.")
                    self._cv.wait(remaining)
        failed = False
        try:
            yield
        except BaseException:
            failed = True
            raise
        finally:
            with self._cv:
                if failed:
                    self._failed += 1
                else:
                    self._completed += 1
                self._active = False
                self._owner = None
                self._active_name = None
                self._cv.notify_all()

    def status(self) -> dict:
        with self._cv:
            return {
                "policy": "one-active-one-waiting",
                "active": self._active,
                "active_task": self._active_name,
                "waiting": len(self._queue),
                "waiting_tasks": [item[1] for item in self._queue],
                "completed": self._completed,
                "failed": self._failed,
            }
