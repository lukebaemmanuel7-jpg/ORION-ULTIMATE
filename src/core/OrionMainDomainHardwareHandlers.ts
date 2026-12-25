import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

export interface OrionHardwareRuntimeAdapter {
  inventory(input: { signal?: AbortSignal }): Promise<unknown>;
  listAuthorizedIoTDevices(input: { signal?: AbortSignal }): Promise<unknown>;
  inspectSensors(input: { signal?: AbortSignal }): Promise<unknown>;
}

export function createOrionMainDomain20Handlers(
  adapter: OrionHardwareRuntimeAdapter | undefined,
  coreSensorState: () => { readonly camera: boolean; readonly microphone: boolean },
): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-20:Inventaire matériel': async (_input, context) => {
      if (!adapter) throw new Error('HARDWARE_ADAPTER_UNAVAILABLE');
      const result = await adapter.inventory({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { inventory: result, readOnly: true, deviceCommandsIssued: false, requiresCoreValidation: true };
    },
    'main-domain-20:Intégration IoT': async (_input, context) => {
      if (!adapter) throw new Error('HARDWARE_ADAPTER_UNAVAILABLE');
      const devices = await adapter.listAuthorizedIoTDevices({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { authorizedDevices: devices, readOnly: true, deviceCommandsIssued: false, requiresExplicitApprovalForControl: true, requiresCoreValidation: true };
    },
    'main-domain-20:Supervision de capteurs': async (_input, context) => {
      const coreSensors = coreSensorState();
      const hardware = adapter ? await adapter.inspectSensors({ signal: context.signal }) : null;
      if (context.signal?.aborted) throw new Error('ABORTED');
      return {
        coreSensors,
        hardwareSensors: hardware,
        adapterAvailable: Boolean(adapter),
        sensorActivationPerformed: false,
        requiresExplicitConsentForActivation: true,
        requiresCoreValidation: true,
      };
    },
  };
}
