import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain19Handlers, type OrionNetworkRuntimeAdapter } from '../core/OrionMainDomainNetworkHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 19 — network and connectivity', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[18];
  const adapter: OrionNetworkRuntimeAdapter = {
    diagnoseConnectivity: vi.fn(async () => ({ reachable: true })),
    listConnections: vi.fn(async () => [{ id: 'local-loopback' }]),
    checkAvailability: vi.fn(async () => ({ available: true })),
    isDestinationAllowed: (target) => target === '127.0.0.1',
  };
  const handlers = createOrionMainDomain19Handlers(adapter);
  const context = { taskId: 'network-test', requestedBy: 'core' as const };

  it('registers all catalog capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('limits diagnostics to explicitly authorized targets', async () => {
    await expect(handlers['main-domain-19:Diagnostic réseau'](
      { targets: ['unapproved.example'] }, context, domain,
    )).rejects.toThrow('NETWORK_TARGETS_NOT_AUTHORIZED');
    const output = await handlers['main-domain-19:Diagnostic réseau'](
      { targets: ['127.0.0.1'] }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ authorizedTargetsOnly: true, intrusiveDiscovery: false });
  });

  it('keeps connection listing read-only and checks target authorization', async () => {
    const output = await handlers['main-domain-19:Gestion des connexions'](
      {}, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ readOnly: true, connectionChangesApplied: false });
    await expect(handlers['main-domain-19:Contrôle de disponibilité'](
      { target: 'other.example' }, context, domain,
    )).rejects.toThrow('NETWORK_TARGET_NOT_AUTHORIZED');
  });
});
