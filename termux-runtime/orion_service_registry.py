"""CORE-owned catalogue of replaceable ORION service adapters.

A service is a provider used by ORION, never a second identity or orchestrator.
All declared operations are delegated through the single CORE route table.
"""
from __future__ import annotations

import re
from dataclasses import dataclass
from threading import RLock
from typing import Any, Mapping


_NAME = re.compile(r"[a-z][a-z0-9_.-]{1,63}")


@dataclass(frozen=True)
class ServiceDescriptor:
    name: str
    provider: object
    operations: Mapping[str, str]
    capabilities: tuple[str, ...]
    description: str


class OrionServiceRegistry:
    """One service catalogue governed by one OrionCore instance."""

    def __init__(self, core):
        if core is None or not callable(getattr(core, "dispatch", None)):
            raise TypeError("Le registre de services exige le CORE ORION.")
        self._core = core
        self._lock = RLock()
        self._services: dict[str, ServiceDescriptor] = {}
        self._calls: dict[str, int] = {}
        self._failures: dict[str, int] = {}

    def register(
        self, name: str, provider: object, *, operations: Mapping[str, str],
        capabilities=(), description: str = "",
    ) -> None:
        key = str(name or "")
        if not _NAME.fullmatch(key) or provider is None:
            raise ValueError("Déclaration de service ORION invalide.")
        if not isinstance(operations, Mapping) or not operations:
            raise ValueError("Un service doit exposer au moins une opération CORE.")
        normalized = {}
        for operation, route in operations.items():
            operation, route = str(operation or ""), str(route or "")
            if not _NAME.fullmatch(operation) or not _NAME.fullmatch(route):
                raise ValueError("Opération ou route de service invalide.")
            normalized[operation] = route
        core_routes = set(self._core.status().get("routes", ()))
        missing = sorted(set(normalized.values()) - core_routes)
        if missing:
            raise KeyError("Routes CORE absentes pour le service : " + ", ".join(missing))
        declared = tuple(str(item)[:96] for item in capabilities if str(item).strip())
        descriptor = ServiceDescriptor(
            key, provider, dict(normalized), declared, str(description)[:240]
        )
        with self._lock:
            if key in self._services:
                raise ValueError("Service ORION déjà enregistré : " + key)
            self._services[key] = descriptor
            self._calls[key] = 0
            self._failures[key] = 0

    def invoke(self, service: str, operation: str, *args, **kwargs):
        key, action = str(service or ""), str(operation or "")
        with self._lock:
            descriptor = self._services.get(key)
            if descriptor is None:
                raise KeyError("Service ORION inconnu : " + key[:64])
            route = descriptor.operations.get(action)
            if route is None:
                raise KeyError("Opération inconnue pour le service ORION : " + action[:64])
            self._calls[key] += 1
        try:
            return self._core.dispatch(route, *args, **kwargs)
        except BaseException:
            with self._lock:
                self._failures[key] += 1
            raise

    def get_provider(self, service: str) -> object:
        """Return the adapter for host composition; task execution uses invoke()."""
        with self._lock:
            descriptor = self._services.get(str(service or ""))
            if descriptor is None:
                raise KeyError("Service ORION inconnu.")
            return descriptor.provider

    def status(self) -> dict[str, Any]:
        with self._lock:
            services = []
            for name in sorted(self._services):
                item = self._services[name]
                services.append({
                    "name": name,
                    "state": "registered",
                    "description": item.description,
                    "operations": sorted(item.operations),
                    "capabilities": list(item.capabilities),
                    "calls": self._calls[name],
                    "failures": self._failures[name],
                })
            return {
                "owner": "ORION CORE",
                "registry": "single-core-service-registry-v1",
                "count": len(services),
                "services": services,
            }
