import { describe, expect, it, vi } from 'vitest';
import {
  createOrionBrowserHardwareAdapter,
  createOrionBrowserNetworkAdapter,
  createOrionBrowserResilienceAdapter,
  createOrionBrowserSystemAdapter,
  createOrionOpenStreetMapMobilityAdapter,
  createOrionHomeAssistantAdapter,
} from '../core/OrionBrowserRuntimeAdapters';

const profile = {
  totalRamBytes: 4 * 1024 ** 3,
  availableRamBytes: 2 * 1024 ** 3,
  availableStorageBytes: 8 * 1024 ** 3,
  cpuCores: 8,
  supportedAbis: ['web'],
  batteryPercent: 75,
  networkAvailable: true,
  userAgent: 'ORION test runtime',
};
const bridge = {
  status: 'ok', runtimeId: 'test-runtime', modelReady: true, sequentialLock: true, sequentialBusy: false,
  memory: { totalMb: 4096, availableMb: 2048 },
  storage: { totalMb: 32768, freeMb: 8192 },
  cpuCores: 8,
};
const snapshot = { profile: () => profile, bridge: () => bridge };

describe('CORE browser runtime adapters', () => {
  it('provides read-only system diagnostics and a strict configuration allowlist', async () => {
    const adapter = createOrionBrowserSystemAdapter(snapshot);
    const diagnosis = await adapter.diagnose({ scope: 'general' }) as Record<string, unknown>;
    expect(diagnosis).toMatchObject({ diagnosticScope: 'READ_ONLY_BROWSER_AND_CONFIGURED_TERMUX_BRIDGE', noSystemCommandsExecuted: true });
    const config = await adapter.inspectConfiguration({ keys: ['runtime.cpuCores', 'bridge.modelReady', 'secrets'] }) as {
      values: Record<string, unknown>; unavailableKeys: string[];
    };
    expect(config.values).toMatchObject({ 'runtime.cpuCores': 8, 'bridge.modelReady': true });
    expect(config.unavailableKeys).toContain('secrets');
  });

  it('restricts network probes to HTTPS allowlisted destinations and respects external-search settings', async () => {
    const disabled = createOrionBrowserNetworkAdapter(() => false);
    expect(disabled.isDestinationAllowed('https://github.com')).toBe(true);
    expect(disabled.isDestinationAllowed('http://github.com')).toBe(false);
    expect(disabled.isDestinationAllowed('https://127.0.0.1')).toBe(false);
    expect(disabled.isDestinationAllowed('https://unknown.example')).toBe(false);
    await expect(disabled.checkAvailability({ target: 'https://github.com' })).rejects.toThrow('EXTERNAL_NETWORK_ACCESS_DISABLED');
  });

  it('exposes browser-visible hardware only and never activates sensors or IoT devices', async () => {
    const adapter = createOrionBrowserHardwareAdapter(snapshot, () => ({ camera: false, microphone: false }));
    const inventory = await adapter.inventory({}) as Record<string, unknown>;
    expect(inventory).toMatchObject({ logicalCpuCores: 8, inventoryScope: 'BROWSER_VISIBLE_DEVICE_METADATA_ONLY', privilegedHardwareEnumeration: false });
    const devices = await adapter.listAuthorizedIoTDevices({}) as Record<string, unknown>;
    expect(devices).toMatchObject({ devices: [], integration: 'NOT_CONFIGURED', noDeviceCommandsIssued: true });
    const sensors = await adapter.inspectSensors({}) as Record<string, unknown>;
    expect(sensors).toMatchObject({ permissionsRequested: false, sensorsActivated: false });
  });

  it('requires external-search permission before sending route locations to third parties', async () => {
    const adapter = createOrionOpenStreetMapMobilityAdapter(() => false);
    await expect(adapter.planRoute({ origin: 'Kinshasa', destination: 'Matadi' })).rejects.toThrow('EXTERNAL_SEARCH_DISABLED');
  });

  it('reads Home Assistant entities with a session-scoped token and never exposes the token', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify([
      { entity_id: 'light.living_room', state: 'on', last_changed: '2026-12-22T10:00:00Z', attributes: { friendly_name: 'Salon', brightness: 180, access_token: 'must-not-leak' } },
      { entity_id: 'sensor.temperature', state: '24', attributes: { unit_of_measurement: '°C', friendly_name: 'Température' } },
    ]), { status: 200, headers: { 'Content-Type': 'application/json' } }));
    vi.stubGlobal('fetch', fetchMock);
    const adapter = createOrionHomeAssistantAdapter(() => ({
      baseUrl: 'http://homeassistant.local:8123', accessToken: 'session-secret-token',
    }));
    expect(adapter).toBeDefined();
    const result = await adapter!.inspectHome({}) as { entities: Array<{ entityId: string; attributes: Record<string, unknown> }> };
    expect(result.entities).toHaveLength(2);
    expect(result.entities[0].attributes).toMatchObject({ friendly_name: 'Salon', brightness: 180 });
    expect(result.entities[0].attributes).not.toHaveProperty('access_token');
    expect(fetchMock.mock.calls[0][1]).toMatchObject({
      headers: { Authorization: 'Bearer session-secret-token' }, redirect: 'error', credentials: 'omit',
    });
    vi.unstubAllGlobals();
  });

  it('rejects insecure non-local Home Assistant URLs and malformed entity identifiers', async () => {
    const insecure = createOrionHomeAssistantAdapter(() => ({
      baseUrl: 'http://home.example.com:8123', accessToken: 'secret',
    }));
    await expect(insecure!.inspectHome({})).rejects.toThrow('HOME_ASSISTANT_NOT_CONFIGURED');
    const local = createOrionHomeAssistantAdapter(() => ({
      baseUrl: 'http://homeassistant.local:8123', accessToken: 'secret',
    }));
    await expect(local!.diagnoseAvailability({ deviceId: '../config' })).rejects.toThrow('HOME_ASSISTANT_ENTITY_ID_INVALID');
  });

  it('prepares backup and restore plans without writing or restoring data', async () => {
    const adapter = createOrionBrowserResilienceAdapter({
      hasExportedBackup: () => false,
      getStorageEstimate: async () => ({ quota: 1000, usage: 250 }),
      getCounts: () => ({ memories: 2, knowledge: 3, tasks: 4 }),
    });
    const state = await adapter.inspectBackupState({}) as Record<string, unknown>;
    expect(state).toMatchObject({ encryptedBackupPreviouslyExportedInThisSession: false, automaticBackup: false });
    const plan = await adapter.prepareBackupPlan({ scope: 'ORION' }) as Record<string, unknown>;
    expect(plan).toMatchObject({ executionPerformed: false, passphraseRequired: true, privateVaultPlaintextExport: false });
    const restore = await adapter.assessRestoreReadiness({}) as Record<string, unknown>;
    expect(restore).toMatchObject({ restorationPerformed: false, passphraseRequired: true, conflictPolicyRequired: true });
  });
});
