import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain20Handlers, type OrionHardwareRuntimeAdapter } from '../core/OrionMainDomainHardwareHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 20 — hardware and sensor supervision', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[19];
  const adapter: OrionHardwareRuntimeAdapter = {
    inventory: vi.fn(async () => [{ id: 'device-1' }]),
    listAuthorizedIoTDevices: vi.fn(async () => [{ id: 'iot-1' }]),
    inspectSensors: vi.fn(async () => ({ camera: false, microphone: false })),
  };
  const handlers = createOrionMainDomain20Handlers(adapter, () => ({ camera: false, microphone: false }));
  const context = { taskId: 'hardware-test', requestedBy: 'core' as const };

  it('registers all catalog capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('keeps inventory and IoT integration read-only', async () => {
    const inventory = await handlers['main-domain-20:Inventaire matériel'](
      {}, context, domain,
    ) as Record<string, unknown>;
    const iot = await handlers['main-domain-20:Intégration IoT'](
      {}, context, domain,
    ) as Record<string, unknown>;
    expect(inventory).toMatchObject({ readOnly: true, deviceCommandsIssued: false });
    expect(iot).toMatchObject({ readOnly: true, deviceCommandsIssued: false, requiresExplicitApprovalForControl: true });
  });

  it('reports CORE sensor state without activating sensors', async () => {
    const output = await handlers['main-domain-20:Supervision de capteurs'](
      {}, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ sensorActivationPerformed: false, requiresExplicitConsentForActivation: true });
  });

  it('fails closed for hardware access without an adapter', async () => {
    await expect(createOrionMainDomain20Handlers(undefined, () => ({ camera: false, microphone: false }))['main-domain-20:Inventaire matériel'](
      {}, context, domain,
    )).rejects.toThrow('HARDWARE_ADAPTER_UNAVAILABLE');
  });
});
