"""Portable ORION server composition root."""
from __future__ import annotations
from pathlib import Path
from adapters.adaptive_model_gateway import AdaptiveModelGateway
from adapters.model_gateway import LocalModelGateway
from adapters.resource_monitor import HostResourceMonitor
from api.auth import load_or_create_token
from api.http import serve
from core.orchestrator import OrionServerCore
from persistence.data_layout import DataLayout
from server.config import ServerConfig
from services.capabilities import CapabilityRegistry


def build(config: ServerConfig):
    config.prepare()
    data_layout = DataLayout(config.data_dir)
    data_layout.initialize()
    token = load_or_create_token(config.home)
    source_runtime = Path(__file__).resolve().parents[2] / "source" / "termux-runtime"
    capabilities = CapabilityRegistry(source_runtime, config.data_dir, data_layout=data_layout)
    from orion_bridge_auth import OrionBridgeAuthenticator
    bridge_authenticator = OrionBridgeAuthenticator(config.bridge_secrets_dir or config.home / "secrets")
    if config.model_mode == "adaptive":
        model = AdaptiveModelGateway.from_environment(source_runtime)
    else:
        model = LocalModelGateway(config.model_url, api_key_file=config.model_api_key_file)
    resources = HostResourceMonitor(config.data_dir)
    core = OrionServerCore(capabilities, model, resources=resources)
    core.bridge_authenticator = bridge_authenticator
    return core, token


def main():
    config = ServerConfig.from_environment()
    core, token = build(config)
    print(f"Jeton API local : {config.home / 'secrets' / 'api.token'}")
    print("Le jeton n'est jamais affiché dans la console.")
    serve(config, core, token)


if __name__ == "__main__":
    main()
