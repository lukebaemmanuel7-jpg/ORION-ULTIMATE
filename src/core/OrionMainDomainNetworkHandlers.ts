import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

export interface OrionNetworkRuntimeAdapter {
  diagnoseConnectivity(input: { targets: string[]; signal?: AbortSignal }): Promise<unknown>;
  listConnections(input: { signal?: AbortSignal }): Promise<unknown>;
  checkAvailability(input: { target: string; signal?: AbortSignal }): Promise<unknown>;
  isDestinationAllowed(target: string): boolean;
}

export function createOrionMainDomain19Handlers(adapter?: OrionNetworkRuntimeAdapter): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-19:Diagnostic réseau': async (input, context) => {
      if (!adapter) throw new Error('NETWORK_ADAPTER_UNAVAILABLE');
      if (!Array.isArray(input.targets) || input.targets.length > 20 ||
          input.targets.some((target) => typeof target !== 'string' || !adapter.isDestinationAllowed(target))) {
        throw new Error('NETWORK_TARGETS_NOT_AUTHORIZED');
      }
      const result = await adapter.diagnoseConnectivity({ targets: input.targets as string[], signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { diagnosis: result, authorizedTargetsOnly: true, intrusiveDiscovery: false, requiresCoreValidation: true };
    },
    'main-domain-19:Gestion des connexions': async (_input, context) => {
      if (!adapter) throw new Error('NETWORK_ADAPTER_UNAVAILABLE');
      const connections = await adapter.listConnections({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { connections, readOnly: true, connectionChangesApplied: false, requiresCoreValidation: true };
    },
    'main-domain-19:Contrôle de disponibilité': async (input, context) => {
      if (!adapter) throw new Error('NETWORK_ADAPTER_UNAVAILABLE');
      const target = typeof input.target === 'string' ? input.target.trim() : '';
      if (!target || !adapter.isDestinationAllowed(target)) throw new Error('NETWORK_TARGET_NOT_AUTHORIZED');
      const result = await adapter.checkAvailability({ target, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { target, availability: result, authorizedTargetOnly: true, requiresCoreValidation: true };
    },
  };
}
