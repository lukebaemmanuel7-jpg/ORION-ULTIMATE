import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

export interface OrionSystemRuntimeAdapter {
  diagnose(input: { scope: string; signal?: AbortSignal }): Promise<unknown>;
  inspectConfiguration(input: { keys: string[]; signal?: AbortSignal }): Promise<unknown>;
  prepareMaintenance(input: { operation: string; target: string; signal?: AbortSignal }): Promise<unknown>;
}

export function createOrionMainDomain18Handlers(adapter?: OrionSystemRuntimeAdapter): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-18:Diagnostic système': async (input, context) => {
      if (!adapter) throw new Error('SYSTEM_ADAPTER_UNAVAILABLE');
      const scope = typeof input.scope === 'string' ? input.scope.slice(0, 120) : 'general';
      const result = await adapter.diagnose({ scope, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { diagnosis: result, readOnly: true, persistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-18:Gestion de configuration': async (input, context) => {
      if (!adapter) throw new Error('SYSTEM_ADAPTER_UNAVAILABLE');
      if (!Array.isArray(input.keys) || input.keys.length > 100 ||
          input.keys.some((key) => typeof key !== 'string' || key.length > 120)) {
        throw new Error('CONFIGURATION_KEYS_REQUIRED');
      }
      const result = await adapter.inspectConfiguration({ keys: input.keys as string[], signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { configuration: result, readOnly: true, changesApplied: false, requiresCoreValidation: true };
    },
    'main-domain-18:Maintenance contrôlée': async (input, context) => {
      if (!adapter) throw new Error('SYSTEM_ADAPTER_UNAVAILABLE');
      const operation = typeof input.operation === 'string' ? input.operation.trim() : '';
      const target = typeof input.target === 'string' ? input.target.trim() : '';
      if (!operation || !target || operation.length > 160 || target.length > 240) throw new Error('MAINTENANCE_REQUEST_INVALID');
      const proposal = await adapter.prepareMaintenance({ operation, target, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return {
        proposal,
        executionPerformed: false,
        explicitApprovalRequired: true,
        noDestructiveOperationExecuted: true,
        requiresCoreValidation: true,
      };
    },
  };
}
