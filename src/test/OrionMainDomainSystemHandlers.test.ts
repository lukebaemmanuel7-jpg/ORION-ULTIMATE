import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain18Handlers, type OrionSystemRuntimeAdapter } from '../core/OrionMainDomainSystemHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 18 — system administration', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[17];
  const adapter: OrionSystemRuntimeAdapter = {
    diagnose: vi.fn(async () => ({ healthy: true })),
    inspectConfiguration: vi.fn(async () => ({ setting: 'safe' })),
    prepareMaintenance: vi.fn(async () => ({ steps: ['review', 'approve'] })),
  };
  const handlers = createOrionMainDomain18Handlers(adapter);
  const context = { taskId: 'system-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('keeps diagnostics and configuration inspection read-only', async () => {
    const diagnosis = await handlers['main-domain-18:Diagnostic système'](
      { scope: 'runtime' }, context, domain,
    ) as Record<string, unknown>;
    const configuration = await handlers['main-domain-18:Gestion de configuration'](
      { keys: ['runtime.mode'] }, context, domain,
    ) as Record<string, unknown>;
    expect(diagnosis.readOnly).toBe(true);
    expect(configuration).toMatchObject({ readOnly: true, changesApplied: false });
  });

  it('prepares maintenance without executing it', async () => {
    const output = await handlers['main-domain-18:Maintenance contrôlée'](
      { operation: 'cleanup', target: 'cache' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      executionPerformed: false,
      explicitApprovalRequired: true,
      noDestructiveOperationExecuted: true,
    });
  });

  it('fails closed when no system adapter is connected', async () => {
    await expect(createOrionMainDomain18Handlers()['main-domain-18:Diagnostic système'](
      {}, context, domain,
    )).rejects.toThrow('SYSTEM_ADAPTER_UNAVAILABLE');
  });
});
