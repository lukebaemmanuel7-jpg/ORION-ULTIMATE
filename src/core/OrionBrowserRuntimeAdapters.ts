import type { OrionSystemRuntimeAdapter } from './OrionMainDomainSystemHandlers';
import { FilesetResolver, ObjectDetector } from '@mediapipe/tasks-vision';
import type { OrionVisualRuntimeAdapter, OrionVisualAnalysisResult } from './OrionMainDomainVisualHandlers';
import type { OrionNetworkRuntimeAdapter } from './OrionMainDomainNetworkHandlers';
import type { OrionHardwareRuntimeAdapter } from './OrionMainDomainHardwareHandlers';
import type { OrionMobilityRuntimeAdapter, OrionResilienceRuntimeAdapter, OrionHomeRuntimeAdapter } from './OrionMainDomainRemainingHandlers';
import type { OrionRuntimeProfile } from './types';

type RuntimeSnapshot = {
  profile: () => OrionRuntimeProfile | null;
  bridge: () => {
    status: string;
    runtimeId: string;
    modelReady: boolean;
    sequentialLock: boolean;
    sequentialBusy: boolean;
    memory: { totalMb: number | null; availableMb: number | null };
    storage: { totalMb: number | null; freeMb: number | null };
    cpuCores: number;
  } | null;
};

const NETWORK_ALLOWLIST = new Set([
  'github.com',
  'www.wikipedia.org',
  'wikipedia.org',
  'library.kiwix.org',
  'download.kiwix.org',
  'router.project-osrm.org',
  'valhalla1.openstreetmap.de',
  'photon.komoot.io',
]);

function abortIfNeeded(signal?: AbortSignal): void {
  if (signal?.aborted) throw new Error('ABORTED');
}
function safeKey(key: string): boolean {
  return /^[a-zA-Z][a-zA-Z0-9_.-]{0,63}$/.test(key);
}
function allowedUrl(raw: string): URL | null {
  try {
    const url = new URL(raw);
    if (url.protocol !== 'https:' || url.username || url.password || url.port ||
        !NETWORK_ALLOWLIST.has(url.hostname.toLowerCase())) return null;
    return url;
  } catch {
    return null;
  }
}
async function boundedFetch(url: URL, signal?: AbortSignal, timeoutMs = 5_000, method: 'GET' | 'HEAD' = 'GET'): Promise<Response> {
  abortIfNeeded(signal);
  const controller = new AbortController();
  const timer = globalThis.setTimeout(() => controller.abort(), timeoutMs);
  const relay = () => controller.abort();
  signal?.addEventListener('abort', relay, { once: true });
  try {
    return await fetch(url.toString(), { method, redirect: 'error', credentials: 'omit', cache: 'no-store', signal: controller.signal });
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener('abort', relay);
  }
}



const VISION_MODEL_PATH = '/models/efficientdet_lite0.tflite';
const VISION_WASM_PATH = '/mediapipe/wasm';

export function createOrionBrowserVisualAdapter(onCameraState?: (active: boolean) => void): OrionVisualRuntimeAdapter {
  let detectorPromise: Promise<ObjectDetector> | null = null;
  const getDetector = (): Promise<ObjectDetector> => {
    if (!detectorPromise) {
      detectorPromise = (async () => {
        const response = await fetch(VISION_MODEL_PATH, { cache: 'force-cache', credentials: 'same-origin' });
        if (!response.ok) throw new Error('VISION_MODEL_NOT_INSTALLED: exécuter scripts/download-orion-vision-model.sh');
        const fileset = await FilesetResolver.forVisionTasks(VISION_WASM_PATH);
        return ObjectDetector.createFromOptions(fileset, {
          baseOptions: { modelAssetPath: VISION_MODEL_PATH, delegate: 'CPU' },
          runningMode: 'IMAGE', scoreThreshold: 0.35, maxResults: 30,
        });
      })().catch((error) => { detectorPromise = null; throw error; });
    }
    return detectorPromise;
  };
  const analyze = async (dataUrl: string, prompt?: string, signal?: AbortSignal): Promise<OrionVisualAnalysisResult> => {
    abortIfNeeded(signal);
    const detector = await getDetector();
    const response = await fetch(dataUrl);
    if (!response.ok) throw new Error('VISUAL_IMAGE_READ_FAILED');
    const bitmap = await createImageBitmap(await response.blob());
    try {
      abortIfNeeded(signal);
      const result = detector.detect(bitmap);
      const objects = result.detections.slice(0, 30).map((detection) => ({
        label: detection.categories?.[0]?.categoryName ?? 'objet non classé',
        score: detection.categories?.[0]?.score ?? 0,
        boundingBox: detection.boundingBox ? {
          originX: detection.boundingBox.originX, originY: detection.boundingBox.originY,
          width: detection.boundingBox.width, height: detection.boundingBox.height,
        } : null,
      }));
      return {
        summary: prompt?.trim() ? 'Détection locale d’objets terminée. Consigne reçue : ' + prompt.slice(0, 160) : 'Détection locale d’objets terminée.',
        relevantElements: objects.map((item) => item.label),
        extractedText: objects.map((item) => item.label + ' (' + Math.round(item.score * 100) + '%)').join('\\n'),
        uncertainties: ['EfficientDet Lite0 détecte des catégories pré-entraînées, pas une compréhension générale de scène', 'Les scores sont des estimations du modèle'],
        provenance: 'user-provided-image',
      };
    } finally { bitmap.close(); }
  };
  const captureFrame = async (signal?: AbortSignal): Promise<string> => {
    abortIfNeeded(signal);
    if (!navigator.mediaDevices?.getUserMedia) throw new Error('CAMERA_API_UNAVAILABLE');
    const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
    try {
      const video = document.createElement('video');
      video.playsInline = true; video.muted = true; video.srcObject = stream;
      await video.play(); abortIfNeeded(signal);
      if (!video.videoWidth || !video.videoHeight) throw new Error('CAMERA_FRAME_UNAVAILABLE');
      const canvas = document.createElement('canvas');
      canvas.width = Math.min(video.videoWidth, 1600);
      canvas.height = Math.round(canvas.width * video.videoHeight / video.videoWidth);
      const context = canvas.getContext('2d');
      if (!context) throw new Error('CAMERA_CANVAS_UNAVAILABLE');
      context.drawImage(video, 0, 0, canvas.width, canvas.height);
      const frame = canvas.toDataURL('image/jpeg', 0.82);
      video.pause(); video.srcObject = null;
      return frame;
    } finally { stream.getTracks().forEach((track) => track.stop()); }
  };
  return {
    analyzeImage: ({ imageDataUrl, prompt, signal }) => analyze(imageDataUrl, prompt, signal),
    readDocument: async () => { throw new Error('DOCUMENT_OCR_AVAILABLE_VIA_DOMAIN_15_IMPORT'); },
    detectRelevantElements: ({ imageDataUrl, criteria, signal }) => analyze(imageDataUrl, criteria, signal),
    captureFrame: ({ signal }) => captureFrame(signal),
    cameraAuthorized: () => typeof navigator !== 'undefined' && Boolean(navigator.mediaDevices?.getUserMedia),
    onCameraState: (active) => onCameraState?.(active),
  };
}

export function createOrionBrowserSystemAdapter(snapshot: RuntimeSnapshot): OrionSystemRuntimeAdapter {
  return {
    async diagnose({ scope, signal }) {
      abortIfNeeded(signal);
      const profile = snapshot.profile();
      const bridge = snapshot.bridge();
      return {
        scope,
        environment: typeof navigator === 'undefined' ? 'unavailable' : 'browser-runtime',
        online: typeof navigator !== 'undefined' ? navigator.onLine : false,
        userAgent: profile?.userAgent ?? null,
        cpuCores: profile?.cpuCores ?? null,
        reportedRamBytes: profile?.totalRamBytes ?? null,
        estimatedStorageFreeBytes: profile?.availableStorageBytes ?? null,
        batteryPercent: profile?.batteryPercent ?? null,
        termuxBridge: bridge ? {
          status: bridge.status, runtimeId: bridge.runtimeId, modelReady: bridge.modelReady,
          sequentialLock: bridge.sequentialLock, sequentialBusy: bridge.sequentialBusy,
          availableMemoryMb: bridge.memory.availableMb, freeStorageMb: bridge.storage.freeMb,
        } : { status: 'NOT_CONNECTED' },
        diagnosticScope: 'READ_ONLY_BROWSER_AND_CONFIGURED_TERMUX_BRIDGE',
        noSystemCommandsExecuted: true,
      };
    },
    async inspectConfiguration({ keys, signal }) {
      abortIfNeeded(signal);
      const profile = snapshot.profile();
      const bridge = snapshot.bridge();
      const allowed: Record<string, unknown> = {
        'runtime.platform': typeof navigator !== 'undefined' ? navigator.platform : null,
        'runtime.userAgent': profile?.userAgent ?? null,
        'runtime.cpuCores': profile?.cpuCores ?? null,
        'runtime.networkAvailable': profile?.networkAvailable ?? null,
        'runtime.supportedAbis': profile?.supportedAbis ?? [],
        'bridge.connected': Boolean(bridge),
        'bridge.runtimeId': bridge?.runtimeId ?? null,
        'bridge.modelReady': bridge?.modelReady ?? false,
        'bridge.sequentialLock': bridge?.sequentialLock ?? false,
      };
      const unknown = keys.filter((key) => !safeKey(key) || !(key in allowed));
      return { values: Object.fromEntries(keys.filter((key) => key in allowed).map((key) => [key, allowed[key]])), unavailableKeys: unknown, readOnly: true };
    },
    async prepareMaintenance({ operation, target, signal }) {
      abortIfNeeded(signal);
      return {
        operation: operation.slice(0, 160),
        target: target.slice(0, 240),
        mode: 'PLAN_ONLY',
        proposedSteps: ['Vérifier la cible et les dépendances', 'Évaluer les risques et les ressources', 'Présenter les changements à CORE pour validation', 'Attendre une approbation explicite avant toute intervention'],
        commandsExecuted: false,
        filesChanged: false,
      };
    },
  };
}

export function createOrionBrowserNetworkAdapter(externalSearchEnabled: () => boolean): OrionNetworkRuntimeAdapter {
  const inspect = async (target: string, signal?: AbortSignal) => {
    if (!externalSearchEnabled()) throw new Error('EXTERNAL_NETWORK_ACCESS_DISABLED');
    const url = allowedUrl(target);
    if (!url) throw new Error('NETWORK_TARGET_NOT_AUTHORIZED');
    const started = Date.now();
    try {
      const response = await boundedFetch(url, signal, 4_000, 'HEAD');
      return { target: url.origin, reachable: response.ok, httpStatus: response.status, elapsedMs: Date.now() - started };
    } catch (error) {
      abortIfNeeded(signal);
      return { target: url.origin, reachable: false, httpStatus: null, elapsedMs: Date.now() - started, error: error instanceof Error ? error.name : 'NETWORK_ERROR' };
    }
  };
  return {
    isDestinationAllowed: (target) => allowedUrl(target) !== null,
    async diagnoseConnectivity({ targets, signal }) {
      const results = [];
      for (const target of targets.slice(0, 20)) {
        abortIfNeeded(signal);
        results.push(await inspect(target, signal));
      }
      const nav = typeof navigator !== 'undefined' ? navigator as Navigator & { connection?: { effectiveType?: string; downlink?: number; rtt?: number; type?: string } } : null;
      return {
        browserOnline: typeof navigator !== 'undefined' ? navigator.onLine : false,
        connection: nav?.connection ? { effectiveType: nav.connection.effectiveType ?? null, downlinkMbps: nav.connection.downlink ?? null, rttMs: nav.connection.rtt ?? null, type: nav.connection.type ?? null } : null,
        probes: results,
        scope: 'ALLOWLISTED_HTTPS_ENDPOINTS_ONLY',
      };
    },
    async listConnections({ signal }) {
      abortIfNeeded(signal);
      const nav = typeof navigator !== 'undefined' ? navigator as Navigator & { connection?: { effectiveType?: string; downlink?: number; rtt?: number; type?: string; saveData?: boolean } } : null;
      return {
        online: typeof navigator !== 'undefined' ? navigator.onLine : false,
        connection: nav?.connection ? {
          effectiveType: nav.connection.effectiveType ?? null,
          downlinkMbps: nav.connection.downlink ?? null,
          rttMs: nav.connection.rtt ?? null,
          type: nav.connection.type ?? null,
          dataSaver: nav.connection.saveData ?? null,
        } : null,
        limitation: 'Le navigateur ne donne pas accès à la liste des sockets ni aux interfaces réseau natives.',
        readOnly: true,
      };
    },
    checkAvailability: ({ target, signal }) => inspect(target, signal),
  };
}

export function createOrionBrowserHardwareAdapter(snapshot: RuntimeSnapshot, sensorState: () => { readonly camera: boolean; readonly microphone: boolean }, homeAdapter?: OrionHomeRuntimeAdapter): OrionHardwareRuntimeAdapter {
  return {
    async inventory({ signal }) {
      abortIfNeeded(signal);
      const profile = snapshot.profile();
      const nav = typeof navigator !== 'undefined' ? navigator as Navigator & { deviceMemory?: number } : null;
      return {
        platform: nav?.platform ?? null,
        userAgent: profile?.userAgent ?? null,
        logicalCpuCores: profile?.cpuCores ?? null,
        approximateDeviceMemoryGb: nav?.deviceMemory ?? null,
        supportedAbis: profile?.supportedAbis ?? [],
        batteryPercent: profile?.batteryPercent ?? null,
        storageEstimateBytes: profile?.availableStorageBytes ?? null,
        inventoryScope: 'BROWSER_VISIBLE_DEVICE_METADATA_ONLY',
        serialNumbersRead: false,
        privilegedHardwareEnumeration: false,
      };
    },
    async listAuthorizedIoTDevices({ signal }) {
      abortIfNeeded(signal);
      if (!homeAdapter) return { devices: [], integration: 'NOT_CONFIGURED', readOnly: true, noDeviceCommandsIssued: true };
      const home = await homeAdapter.inspectHome({ signal });
      const entities = home && typeof home === 'object' && Array.isArray((home as { entities?: unknown }).entities)
        ? (home as { entities: Array<{ entityId?: string | null; state?: string | null; attributes?: Record<string, unknown> }> }).entities : [];
      const supportedDomains = new Set(['sensor', 'binary_sensor', 'light', 'switch', 'climate', 'cover', 'fan', 'lock', 'media_player']);
      const devices = entities.filter((entity) => typeof entity.entityId === 'string' &&
        supportedDomains.has(entity.entityId.split('.')[0])).map((entity) => ({
          id: entity.entityId, state: entity.state ?? null,
          name: typeof entity.attributes?.friendly_name === 'string' ? entity.attributes.friendly_name : entity.entityId,
          domain: entity.entityId?.split('.')[0] ?? null,
        }));
      return { devices: devices.slice(0, 200), integration: 'HOME_ASSISTANT_READ_ONLY', readOnly: true, noDeviceCommandsIssued: true };
    },
    async inspectSensors({ signal }) {
      abortIfNeeded(signal);
      return {
        coreSensorAuthorizationState: sensorState(),
        browserSensorApis: {
          geolocation: typeof navigator !== 'undefined' && 'geolocation' in navigator,
          mediaDevices: typeof navigator !== 'undefined' && Boolean(navigator.mediaDevices?.getUserMedia),
          deviceMotion: typeof DeviceMotionEvent !== 'undefined',
          deviceOrientation: typeof DeviceOrientationEvent !== 'undefined',
        },
        permissionsRequested: false,
        sensorsActivated: false,
      };
    },
  };
}

export function createOrionOpenStreetMapMobilityAdapter(externalSearchEnabled: () => boolean): OrionMobilityRuntimeAdapter {
  return {
    async planRoute({ origin, destination, preferences, signal }) {
      if (!externalSearchEnabled()) throw new Error('EXTERNAL_SEARCH_DISABLED');
      if (!origin.trim() || !destination.trim() || origin.length > 300 || destination.length > 300) throw new Error('ROUTE_LOCATIONS_INVALID');
      const geocode = async (place: string) => {
        const url = new URL('https://photon.komoot.io/api/');
        url.searchParams.set('q', place);
        url.searchParams.set('limit', '1');
        const response = await boundedFetch(url, signal, 8_000);
        if (!response.ok) throw new Error('GEOCODING_UNAVAILABLE');
        const body = await response.json() as { features?: Array<{ geometry?: { coordinates?: [number, number] }; properties?: { name?: string; city?: string; country?: string } }> };
        const feature = body.features?.[0];
        const coordinates = feature?.geometry?.coordinates;
        if (!coordinates || !Number.isFinite(coordinates[0]) || !Number.isFinite(coordinates[1])) throw new Error('LOCATION_NOT_FOUND');
        return { longitude: coordinates[0], latitude: coordinates[1], label: [feature.properties?.name, feature.properties?.city, feature.properties?.country].filter(Boolean).join(', ') };
      };
      const [from, to] = await Promise.all([geocode(origin), geocode(destination)]);
      abortIfNeeded(signal);
      const requestedMode = (preferences ?? '').toLowerCase();
      const mode = requestedMode.includes('marche') || requestedMode.includes('walk') ? 'pedestrian'
        : requestedMode.includes('vélo') || requestedMode.includes('velo') || requestedMode.includes('bicycle') ? 'bicycle'
        : requestedMode.includes('transport') || requestedMode.includes('transit') ? 'transit' : 'driving';
      if (mode === 'transit') throw new Error('TRANSIT_PROVIDER_NOT_CONFIGURED: données GTFS ou fournisseur de transport requis');
      if (mode !== 'driving') {
        const routeUrl = new URL('https://valhalla1.openstreetmap.de/route');
        routeUrl.searchParams.set('json', JSON.stringify({
          locations: [{ lat: from.latitude, lon: from.longitude }, { lat: to.latitude, lon: to.longitude }],
          costing: mode, units: 'kilometers',
          directions_options: { units: 'kilometers', language: 'fr-FR' },
        }));
        const response = await boundedFetch(routeUrl, signal, 12_000);
        if (!response.ok) throw new Error('ROUTE_PROVIDER_UNAVAILABLE');
        const body = await response.json() as { trip?: { summary?: { length?: number; time?: number }; legs?: Array<{ maneuvers?: Array<{ instruction?: string; length?: number; time?: number }> }> } };
        if (!body.trip?.summary) throw new Error('ROUTE_NOT_FOUND');
        const steps = (body.trip.legs ?? []).flatMap((leg) => leg.maneuvers ?? []).slice(0, 100).map((step) => ({
          road: null, distanceMeters: typeof step.length === 'number' ? step.length * 1000 : null,
          durationSeconds: step.time ?? null, maneuver: step.instruction ?? null,
        }));
        return {
          provider: 'OpenStreetMap Photon + Valhalla',
          origin: from.label || origin, destination: to.label || destination,
          distanceMeters: (body.trip.summary.length ?? 0) * 1000,
          durationSeconds: body.trip.summary.time ?? null,
          mode, preferences: preferences ?? null, steps,
          locationDataSentToExternalProvider: true, persistence: 'NONE', estimateOnly: true,
        };
      }
      const routeUrl = new URL('https://router.project-osrm.org/route/v1/driving/' + from.longitude + ',' + from.latitude + ';' + to.longitude + ',' + to.latitude);
      routeUrl.searchParams.set('overview', 'false');
      routeUrl.searchParams.set('steps', 'true');
      const response = await boundedFetch(routeUrl, signal, 10_000);
      if (!response.ok) throw new Error('ROUTE_PROVIDER_UNAVAILABLE');
      const body = await response.json() as { code?: string; routes?: Array<{ distance?: number; duration?: number; legs?: Array<{ steps?: Array<{ name?: string; distance?: number; duration?: number; maneuver?: { instruction?: string; type?: string; modifier?: string } }> }> }> };
      const route = body.routes?.[0];
      if (body.code !== 'Ok' || !route) throw new Error('ROUTE_NOT_FOUND');
      const steps = (route.legs ?? []).flatMap((leg) => leg.steps ?? []).slice(0, 100).map((step) => ({
        road: step.name ?? null, distanceMeters: step.distance ?? null, durationSeconds: step.duration ?? null,
        maneuver: [step.maneuver?.type, step.maneuver?.modifier].filter(Boolean).join(' ') || null,
      }));
      return {
        provider: 'OpenStreetMap Photon + OSRM',
        origin: from.label || origin,
        destination: to.label || destination,
        distanceMeters: route.distance ?? null,
        durationSeconds: route.duration ?? null,
        mode: 'driving',
        preferences: preferences ?? null,
        steps,
        locationDataSentToExternalProvider: true,
        persistence: 'NONE',
        estimateOnly: true,
      };
    },
  };
}


export interface OrionHomeAssistantSessionConfig {
  baseUrl: string;
  accessToken: string;
}
function validHomeAssistantUrl(raw: string): URL | null {
  try {
    const url = new URL(raw);
    const localHost = url.hostname === 'localhost' || url.hostname.endsWith('.local') ||
      /^10\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(url.hostname) ||
      /^192\.168\.\d{1,3}\.\d{1,3}$/.test(url.hostname) ||
      /^172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}$/.test(url.hostname);
    if (url.username || url.password || url.search || url.hash ||
        !(url.protocol === 'https:' || (url.protocol === 'http:' && localHost))) return null;
    return new URL(url.origin);
  } catch { return null; }
}
export function createOrionHomeAssistantAdapter(
  configProvider: () => OrionHomeAssistantSessionConfig | null,
): OrionHomeRuntimeAdapter | undefined {
  const request = async (path: string, signal?: AbortSignal): Promise<unknown> => {
    const config = configProvider();
    const base = config ? validHomeAssistantUrl(config.baseUrl) : null;
    if (!base || !config?.accessToken.trim()) throw new Error('HOME_ASSISTANT_NOT_CONFIGURED');
    const url = new URL(path, base);
    const controller = new AbortController();
    const timer = globalThis.setTimeout(() => controller.abort(), 8_000);
    const relay = () => controller.abort();
    signal?.addEventListener('abort', relay, { once: true });
    try {
      const response = await fetch(url, {
        method: 'GET', redirect: 'error', credentials: 'omit', cache: 'no-store',
        headers: { Authorization: 'Bearer ' + config.accessToken, Accept: 'application/json' },
        signal: controller.signal,
      });
      if (!response.ok) throw new Error('HOME_ASSISTANT_HTTP_' + response.status);
      return await response.json();
    } finally {
      globalThis.clearTimeout(timer);
      signal?.removeEventListener('abort', relay);
    }
  };
  return {
    async inspectHome({ signal }) {
      const raw = await request('/api/states', signal);
      if (!Array.isArray(raw)) throw new Error('HOME_ASSISTANT_INVALID_STATES');
      const allowedAttributes = ['friendly_name', 'device_class', 'unit_of_measurement', 'supported_features',
        'current_temperature', 'temperature', 'hvac_mode', 'battery_level', 'brightness', 'volume_level'];
      return {
        provider: 'Home Assistant',
        entities: raw.slice(0, 200).filter((item) => item && typeof item === 'object').map((item) => {
          const entity = item as Record<string, unknown>;
          const attributes = entity.attributes && typeof entity.attributes === 'object'
            ? entity.attributes as Record<string, unknown> : {};
          return {
            entityId: typeof entity.entity_id === 'string' ? entity.entity_id : null,
            state: typeof entity.state === 'string' ? entity.state : null,
            attributes: Object.fromEntries(allowedAttributes.filter((key) => key in attributes).map((key) => [key, attributes[key]])),
            lastChanged: typeof entity.last_changed === 'string' ? entity.last_changed : null,
          };
        }),
        readOnly: true, commandsIssued: false,
      };
    },
    async proposeScenario({ scenario }) {
      return {
        provider: 'Home Assistant',
        proposal: scenario.slice(0, 8_000),
        executionPerformed: false,
        note: 'Proposition uniquement : aucune automatisation ni commande n’a été créée.',
      };
    },
    async diagnoseAvailability({ deviceId, signal }) {
      if (!/^[a-z0-9_]+\.[a-z0-9_]+$/i.test(deviceId)) throw new Error('HOME_ASSISTANT_ENTITY_ID_INVALID');
      const raw = await request('/api/states/' + encodeURIComponent(deviceId), signal);
      if (!raw || typeof raw !== 'object') throw new Error('HOME_ASSISTANT_INVALID_ENTITY');
      const entity = raw as Record<string, unknown>;
      return {
        entityId: deviceId, state: entity.state ?? null,
        lastChanged: entity.last_changed ?? null,
        available: entity.state !== 'unavailable' && entity.state !== 'unknown',
        readOnly: true, commandsIssued: false,
      };
    },
  };
}

export function createOrionBrowserResilienceAdapter(input: {
  hasExportedBackup: () => boolean;
  getStorageEstimate: () => Promise<StorageEstimate | null>;
  getCounts: () => { memories: number; knowledge: number; tasks: number };
}): OrionResilienceRuntimeAdapter {
  return {
    async inspectBackupState({ signal }) {
      abortIfNeeded(signal);
      const estimate = await input.getStorageEstimate();
      return {
        encryptedBackupPreviouslyExportedInThisSession: input.hasExportedBackup(),
        browserStorage: estimate ? { quotaBytes: estimate.quota ?? null, usageBytes: estimate.usage ?? null, freeQuotaBytes: estimate.quota != null && estimate.usage != null ? Math.max(0, estimate.quota - estimate.usage) : null } : null,
        localDataCounts: input.getCounts(),
        encryptedBackupCreation: 'EXPLICIT_USER_FLOW_ONLY',
        automaticBackup: false,
      };
    },
    async prepareBackupPlan({ scope, signal }) {
      abortIfNeeded(signal);
      const estimate = await input.getStorageEstimate();
      return {
        scope: scope.slice(0, 200),
        includedCategories: ['personal-memory', 'knowledge', 'conversation-history', 'personal-tasks', 'experiential-memory', 'private-vault-encrypted-export', 'preferences'],
        encryption: 'AES-256-GCM / PBKDF2-SHA-256',
        passphraseRequired: true,
        storageQuotaBytes: estimate?.quota ?? null,
        executionPerformed: false,
        privateVaultPlaintextExport: false,
      };
    },
    async assessRestoreReadiness({ signal }) {
      abortIfNeeded(signal);
      return {
        webCryptoAvailable: Boolean(globalThis.crypto?.subtle),
        fileInputAvailable: typeof File !== 'undefined',
        blobAvailable: typeof Blob !== 'undefined',
        localStorageAvailable: typeof localStorage !== 'undefined',
        restorationPerformed: false,
        passphraseRequired: true,
        conflictPolicyRequired: true,
      };
    },
  };
}
