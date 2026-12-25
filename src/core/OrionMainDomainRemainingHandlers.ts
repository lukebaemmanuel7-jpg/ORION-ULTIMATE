import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

function normalizeCalculatedNumber(value: number): number {
  return Number(value.toPrecision(15));
}

const PROMPTS: Record<string, string> = {
  'Rédaction': 'Rédige un contenu original à partir du brief. Respecte les contraintes et ne reproduis pas de longs passages protégés.',
  'Édition': 'Révise le contenu fourni en préservant son sens. Explique les changements importants et ne prétends pas avoir publié le texte.',
  'Synthèse créative': 'Propose une synthèse originale, fidèle aux sources fournies et clairement distinguée des faits.',
  'Structuration': 'Organise les idées en plan cohérent, hiérarchisé et exploitable.',
  'Direction artistique': 'Définis le concept, l’intention, le public, l’ambiance et les contraintes visuelles.',
  'Conception graphique': 'Propose une composition, une hiérarchie visuelle, une palette descriptive et des spécifications de production.',
  'Production média': 'Prépare un cahier de production média, les formats, les scènes et les contrôles qualité; ne prétends pas avoir généré le média.',
  'Modélisation': 'Définis les variables, paramètres, hypothèses et équations du modèle.',
  'Simulation': 'Décris une simulation reproductible et des résultats simulés uniquement si les données permettent le calcul. Distingue clairement simulation et observation.',
  'Analyse de sensibilité': 'Identifie les paramètres influents et propose une méthode de variation contrôlée.',
  'Conception de séquences': 'Prépare des séquences abstraites et des interverrouillages. Ne fournis pas de procédure qui neutralise des protections.',
  'Automatisation logicielle': 'Conçois un flux logiciel sans commander d’équipement physique.',
  'Supervision de systèmes robotisés': 'Analyse uniquement les états simulés ou explicitement fournis; aucune commande physique.',
  'Information générale': 'Fournis une information générale prudente. Ne diagnostique pas, ne prescris pas et indique quand un professionnel de santé est nécessaire.',
  'Suivi autorisé': 'Organise uniquement les données volontairement fournies; ne déduis pas de diagnostic.',
  'Préparation de rendez-vous': 'Prépare un résumé et des questions à poser à un professionnel de santé; ne remplace pas son avis.',
  'Information agricole': 'Fournis des informations agricoles générales en distinguant données locales, hypothèses et recommandations.',
  'Analyse environnementale': 'Analyse les mesures fournies en distinguant mesures, estimations et incertitudes.',
  'Planification de ressources': 'Propose un plan indicatif à partir des ressources et contraintes fournies.',
  'Modèle économique': 'Structure une proposition de valeur, segments, coûts, revenus, canaux et hypothèses.',
  'Étude de marché': 'Analyse les données de marché fournies; n’invente ni chiffres ni sources.',
  'Planification entrepreneuriale': 'Prépare des étapes, indicateurs, risques et hypothèses pour le projet.',
};

function readInput(input: Readonly<Record<string, unknown>>): string {
  const keys = ['request', 'data', 'brief', 'question', 'project', 'specification', 'context', 'hypotheses', 'objective', 'source'];
  const sections = keys
    .filter((key) => typeof input[key] === 'string' && (input[key] as string).trim())
    .map((key) => key + ': ' + (input[key] as string).trim());
  const value = sections.join('\\n\\n');
  if (!value.trim()) throw new Error('DOMAIN_INPUT_REQUIRED');
  if (value.length > 18_000) throw new Error('DOMAIN_INPUT_TOO_LONG');
  return value;
}
function modelHandler(model: OrionModelGateway, domainId: string, capability: string): OrionMainDomainCapabilityHandlers[string] {
  return async (input, context) => {
    const source = readInput(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await model.generate({
      userMessage: [
        'Tu es l’exécutant spécialisé ' + domainId + ' d’ORION. CORE garde l’autorité, les autorisations et la validation.',
        'Capacité : ' + capability,
        PROMPTS[capability] ?? 'Analyse les informations fournies et distingue faits, hypothèses et incertitudes.',
        'Travaille uniquement à partir du brief et des données fournis. N’invente pas de faits, de mesures, de sources ou d’actions effectuées.',
        'Aucune action externe, publication, commande physique ou persistance.',
        'Entrée :',
        source,
      ].join('\n\n'),
      conversation: [], memories: [], knowledge: [],
      languageHint: 'fr', maxOutputCharacters: 6_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('DOMAIN_MODEL_UNAVAILABLE');
    return { capability, result: response.answer.trim(), engine: response.provider, model: response.model ?? null, persistence: 'NONE', externalAction: 'NONE', requiresCoreValidation: true };
  };
}

export interface OrionMobilityRuntimeAdapter {
  planRoute(input: { origin: string; destination: string; preferences?: string; signal?: AbortSignal }): Promise<unknown>;
}
export interface OrionHomeRuntimeAdapter {
  inspectHome(input: { signal?: AbortSignal }): Promise<unknown>;
  proposeScenario(input: { scenario: string; signal?: AbortSignal }): Promise<unknown>;
  diagnoseAvailability(input: { deviceId: string; signal?: AbortSignal }): Promise<unknown>;
}
export interface OrionResilienceRuntimeAdapter {
  inspectBackupState(input: { signal?: AbortSignal }): Promise<unknown>;
  prepareBackupPlan(input: { scope: string; signal?: AbortSignal }): Promise<unknown>;
  assessRestoreReadiness(input: { signal?: AbortSignal }): Promise<unknown>;
}

export function createOrionMainDomain21Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return Object.fromEntries(['Rédaction', 'Édition', 'Synthèse créative', 'Structuration'].map((capability) => [
    'main-domain-21:' + capability, modelHandler(model, '21', capability),
  ]));
}
function escapeSvgText(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&apos;');
}
function svgColor(value: unknown, fallback: string): string {
  return typeof value === 'string' && /^#[0-9a-fA-F]{6}$/.test(value) ? value : fallback;
}
function wavDataUrl(samples: Float32Array, sampleRate: number): string {
  const bytesPerSample = 2;
  const buffer = new ArrayBuffer(44 + samples.length * bytesPerSample);
  const view = new DataView(buffer);
  const writeText = (offset: number, value: string) => {
    for (let index = 0; index < value.length; index++) view.setUint8(offset + index, value.charCodeAt(index));
  };
  writeText(0, 'RIFF'); view.setUint32(4, 36 + samples.length * 2, true);
  writeText(8, 'WAVE'); writeText(12, 'fmt '); view.setUint32(16, 16, true);
  view.setUint16(20, 1, true); view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true); view.setUint32(28, sampleRate * 2, true);
  view.setUint16(32, 2, true); view.setUint16(34, 16, true);
  writeText(36, 'data'); view.setUint32(40, samples.length * 2, true);
  for (let index = 0; index < samples.length; index++) {
    const sample = Math.max(-1, Math.min(1, samples[index]));
    view.setInt16(44 + index * 2, sample < 0 ? sample * 0x8000 : sample * 0x7fff, true);
  }
  const binary = Array.from(new Uint8Array(buffer), (byte) => String.fromCharCode(byte)).join('');
  return 'data:audio/wav;base64,' + btoa(binary);
}
async function createToneAudio(input: Readonly<Record<string, unknown>>) {
  const frequency = Number(input.frequency ?? 440);
  const duration = Number(input.durationSeconds ?? 3);
  if (!Number.isFinite(frequency) || frequency < 110 || frequency > 880 ||
      !Number.isFinite(duration) || duration < 1 || duration > 12) {
    throw new Error('AUDIO_PARAMETERS_INVALID');
  }
  const sampleRate = 22050;
  const frameCount = Math.floor(sampleRate * duration);
  const OfflineContext = globalThis.OfflineAudioContext;
  if (!OfflineContext) throw new Error('OFFLINE_AUDIO_NOT_SUPPORTED');
  const context = new OfflineContext(1, frameCount, sampleRate);
  const oscillator = context.createOscillator();
  const gain = context.createGain();
  oscillator.type = 'sine';
  oscillator.frequency.value = frequency;
  gain.gain.setValueAtTime(0, 0);
  gain.gain.linearRampToValueAtTime(0.18, 0.04);
  gain.gain.setValueAtTime(0.18, Math.max(0.04, duration - 0.08));
  gain.gain.linearRampToValueAtTime(0, duration);
  oscillator.connect(gain); gain.connect(context.destination);
  oscillator.start(0); oscillator.stop(duration);
  const rendered = await context.startRendering();
  const samples = rendered.getChannelData(0);
  return {
    capability: 'Production média',
    artifact: { filename: 'orion-audio.wav', mediaType: 'audio/wav', dataUrl: wavDataUrl(samples, sampleRate), durationSeconds: duration, sampleRate, channels: 1 },
    generationMethod: 'local-offline-web-audio-synthesis',
    sourceBrief: 'Signal sonore synthétique; aucun microphone ni enregistrement ambiant utilisé.',
    persistence: 'NONE', externalAction: 'NONE', requiresCoreValidation: true,
  };
}
async function createTitleVideo(input: Readonly<Record<string, unknown>>) {
  const title = typeof input.title === 'string' ? input.title.trim() : '';
  const subtitle = typeof input.subtitle === 'string' ? input.subtitle.trim() : '';
  const duration = Number(input.durationSeconds ?? 4);
  if (!title || title.length > 120 || subtitle.length > 180 || !Number.isFinite(duration) || duration < 2 || duration > 10) {
    throw new Error('VIDEO_PARAMETERS_INVALID');
  }
  if (typeof document === 'undefined' || typeof MediaRecorder === 'undefined') throw new Error('VIDEO_RECORDING_NOT_SUPPORTED');
  const canvas = document.createElement('canvas');
  canvas.width = 960; canvas.height = 540;
  const context = canvas.getContext('2d');
  if (!context || typeof canvas.captureStream !== 'function') throw new Error('CANVAS_CAPTURE_NOT_SUPPORTED');
  const stream = canvas.captureStream(24);
  const mimeType = ['video/webm;codecs=vp9', 'video/webm;codecs=vp8', 'video/webm'].find((type) => MediaRecorder.isTypeSupported(type));
  if (!mimeType) { stream.getTracks().forEach((track) => track.stop()); throw new Error('WEBM_ENCODING_NOT_SUPPORTED'); }
  const recorder = new MediaRecorder(stream, { mimeType, videoBitsPerSecond: 1_500_000 });
  const chunks: BlobPart[] = [];
  recorder.ondataavailable = (event) => { if (event.data.size) chunks.push(event.data); };
  const stopped = new Promise<Blob>((resolve, reject) => {
    recorder.onerror = () => reject(new Error('VIDEO_RECORDING_FAILED'));
    recorder.onstop = () => resolve(new Blob(chunks, { type: mimeType }));
  });
  const startedAt = performance.now();
  const draw = () => {
    const elapsed = (performance.now() - startedAt) / 1000;
    const pulse = 0.5 + 0.5 * Math.sin(elapsed * 2.2);
    const gradient = context.createLinearGradient(0, 0, 960, 540);
    gradient.addColorStop(0, '#0b1220'); gradient.addColorStop(1, '#142b45');
    context.fillStyle = gradient; context.fillRect(0, 0, 960, 540);
    context.fillStyle = 'rgba(57,169,255,' + (0.08 + pulse * 0.1) + ')';
    context.beginPath(); context.arc(790, 120, 100 + pulse * 24, 0, Math.PI * 2); context.fill();
    context.fillStyle = '#39a9ff'; context.fillRect(88, 115, 8, 280);
    context.fillStyle = '#ffffff'; context.font = 'bold 48px Arial'; context.textBaseline = 'middle';
    const words = title.match(/.{1,28}(\s|$)/g) ?? [title];
    words.slice(0, 3).forEach((line, index) => context.fillText(line.trim(), 130, 230 + index * 58, 700));
    context.fillStyle = '#cbd5e1'; context.font = '24px Arial'; context.fillText(subtitle, 132, 425, 700);
  };
  draw();
  recorder.start(250);
  const interval = globalThis.setInterval(draw, 42);
  await new Promise((resolve) => globalThis.setTimeout(resolve, duration * 1000));
  globalThis.clearInterval(interval);
  if (recorder.state !== 'inactive') recorder.stop();
  try {
    const blob = await stopped;
    const bytes = new Uint8Array(await blob.arrayBuffer());
    let binary = '';
    for (let offset = 0; offset < bytes.length; offset += 0x8000) {
      binary += String.fromCharCode(...bytes.subarray(offset, Math.min(offset + 0x8000, bytes.length)));
    }
    return {
      capability: 'Production média',
      artifact: { filename: 'orion-title-video.webm', mediaType: mimeType, dataUrl: 'data:' + mimeType + ';base64,' + btoa(binary), durationSeconds: duration, width: canvas.width, height: canvas.height, frameRate: 24 },
      generationMethod: 'local-canvas-mediarecorder',
      sourceBrief: 'Carton vidéo animé généré localement; aucune caméra ni piste audio capturée.',
      persistence: 'NONE', externalAction: 'NONE', requiresCoreValidation: true,
    };
  } finally {
    stream.getTracks().forEach((track) => track.stop());
  }
}
export function createOrionMainDomain22Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-22:Direction artistique': modelHandler(model, '22', 'Direction artistique'),
    'main-domain-22:Conception graphique': modelHandler(model, '22', 'Conception graphique'),
    'main-domain-22:Production média': async (input) => {
      const mediaType = input.mediaType;
      if (mediaType === 'audio-tone') return createToneAudio(input);
      if (mediaType === 'video-title') return createTitleVideo(input);
      const brief = typeof input.brief === 'string' ? input.brief.trim() : '';
      const title = typeof input.title === 'string' ? input.title.trim() : brief;
      const subtitle = typeof input.subtitle === 'string' ? input.subtitle.trim() : '';
      if (!title || title.length > 180 || subtitle.length > 280 || brief.length > 2_000) throw new Error('MEDIA_TITLE_OR_BRIEF_INVALID');
      const width = Number.isInteger(input.width) && Number(input.width) >= 320 && Number(input.width) <= 2400 ? Number(input.width) : 1200;
      const height = Number.isInteger(input.height) && Number(input.height) >= 320 && Number(input.height) <= 2400 ? Number(input.height) : 675;
      const background = svgColor(input.background, '#101827');
      const accent = svgColor(input.accent, '#39a9ff');
      const safeTitle = escapeSvgText(title);
      const safeSubtitle = escapeSvgText(subtitle);
      const svg = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="' + width + '" height="' + height + '" viewBox="0 0 ' + width + ' ' + height + '">',
        '<rect width="100%" height="100%" fill="' + background + '"/>',
        '<circle cx="' + Math.round(width * 0.82) + '" cy="' + Math.round(height * 0.18) + '" r="' + Math.round(Math.min(width, height) * 0.22) + '" fill="' + accent + '" opacity="0.16"/>',
        '<path d="M0 ' + Math.round(height * 0.82) + ' L' + width + ' ' + Math.round(height * 0.58) + ' L' + width + ' ' + height + ' L0 ' + height + ' Z" fill="' + accent + '" opacity="0.10"/>',
        '<rect x="' + Math.round(width * 0.08) + '" y="' + Math.round(height * 0.17) + '" width="' + Math.round(width * 0.012) + '" height="' + Math.round(height * 0.58) + '" rx="6" fill="' + accent + '"/>',
        '<text x="' + Math.round(width * 0.13) + '" y="' + Math.round(height * 0.43) + '" fill="#ffffff" font-family="Arial,sans-serif" font-size="' + Math.round(height * 0.09) + '" font-weight="700">' + safeTitle + '</text>',
        '<text x="' + Math.round(width * 0.13) + '" y="' + Math.round(height * 0.54) + '" fill="#cbd5e1" font-family="Arial,sans-serif" font-size="' + Math.round(height * 0.035) + '">' + safeSubtitle + '</text>',
        '<text x="' + Math.round(width * 0.13) + '" y="' + Math.round(height * 0.86) + '" fill="' + accent + '" font-family="Arial,sans-serif" font-size="' + Math.round(height * 0.022) + '" letter-spacing="3">ORION • COMPOSITION VECTORIELLE</text>',
        '</svg>',
      ].join('');
      return {
        capability: 'Production média',
        artifact: { filename: 'orion-composition.svg', mediaType: 'image/svg+xml', content: svg, dataUrl: 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg), width, height },
        generationMethod: 'deterministic-safe-svg-template',
        sourceBrief: brief || null,
        persistence: 'NONE', externalAction: 'NONE', requiresCoreValidation: true,
      };
    },
  };
}
export function createOrionMainDomain23Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-23:Modélisation': modelHandler(model, '23', 'Modélisation'),
    'main-domain-23:Simulation': (input) => {
      const initialValue = Number(input.initialValue);
      const ratePerStep = Number(input.ratePerStep);
      const steps = Number(input.steps);
      const modelType = input.modelType === 'compound-growth' ? 'compound-growth' : 'linear-growth';
      if (![initialValue, ratePerStep, steps].every(Number.isFinite) ||
          steps < 1 || steps > 1_000 || !Number.isInteger(steps) || Math.abs(initialValue) > 1e12 || Math.abs(ratePerStep) > 10) throw new Error('SIMULATION_PARAMETERS_INVALID');
      if (modelType === 'compound-growth' && ratePerStep <= -1) throw new Error('COMPOUND_RATE_INVALID');
      const values = [initialValue];
      for (let index = 1; index <= steps; index++) {
        const previous = values[index - 1];
        values.push(modelType === 'compound-growth'
          ? normalizeCalculatedNumber(previous * (1 + ratePerStep))
          : normalizeCalculatedNumber(previous + ratePerStep));
      }
      return {
        modelType, initialValue, ratePerStep, steps, values,
        finalValue: values[values.length - 1],
        resultType: 'SIMULATED_NOT_OBSERVED',
        assumptions: 'Discrete steps; fixed rate; no stochastic effects.',
        requiresCoreValidation: true,
      };
    },
    'main-domain-23:Analyse de sensibilité': (input) => {
      const initialValue = Number(input.initialValue);
      const steps = Number(input.steps);
      if (!Number.isFinite(initialValue) || !Number.isInteger(steps) || steps < 1 || steps > 1_000 ||
          !Array.isArray(input.rateVariations) || input.rateVariations.length > 100) {
        throw new Error('SENSITIVITY_PARAMETERS_INVALID');
      }
      const rateVariations = input.rateVariations.map(Number);
      if (rateVariations.some((rate) => !Number.isFinite(rate) || Math.abs(rate) > 10)) throw new Error('SENSITIVITY_RATES_INVALID');
      const scenarios = rateVariations.map((ratePerStep) => ({
        ratePerStep,
        finalValue: normalizeCalculatedNumber(initialValue + ratePerStep * steps),
      }));
      return {
        modelType: 'linear-growth',
        initialValue, steps, scenarios,
        resultType: 'SIMULATED_NOT_OBSERVED',
        requiresCoreValidation: true,
      };
    },
  };
}
export function createOrionMainDomain24Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return Object.fromEntries(['Conception de séquences', 'Automatisation logicielle', 'Supervision de systèmes robotisés'].map((capability) => [
    'main-domain-24:' + capability, modelHandler(model, '24', capability),
  ]));
}
export function createOrionMainDomain25Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return Object.fromEntries(['Information générale', 'Suivi autorisé', 'Préparation de rendez-vous'].map((capability) => [
    'main-domain-25:' + capability, modelHandler(model, '25', capability),
  ]));
}
export function createOrionMainDomain26Handlers(adapter?: OrionMobilityRuntimeAdapter): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-26:Géolocalisation autorisée': (input) => {
      if (input.explicitUserConsent !== true || typeof input.origin !== 'string' || !input.origin.trim()) throw new Error('LOCATION_SHARING_CONSENT_REQUIRED');
      return { originProvided: true, origin: input.origin, precisionStored: false, requiresCoreValidation: true };
    },
    'main-domain-26:Planification de trajet': async (input, context) => {
      if (!adapter) throw new Error('MOBILITY_ADAPTER_UNAVAILABLE');
      if (input.explicitUserConsent !== true || typeof input.origin !== 'string' || typeof input.destination !== 'string') throw new Error('ROUTE_INPUT_AND_CONSENT_REQUIRED');
      const route = await adapter.planRoute({ origin: input.origin, destination: input.destination, ...(typeof input.preferences === 'string' ? { preferences: input.preferences } : {}), signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { route, locationPersistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-26:Information de mobilité': async (input, context) => {
      if (!adapter) throw new Error('MOBILITY_ADAPTER_UNAVAILABLE');
      if (input.explicitUserConsent !== true) throw new Error('ROUTE_SHARING_CONSENT_REQUIRED');
      if (typeof input.origin !== 'string' || typeof input.destination !== 'string') throw new Error('MOBILITY_DESTINATIONS_REQUIRED');
      const route = await adapter.planRoute({ origin: input.origin, destination: input.destination, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { mobilityInformation: route, locationPersistence: 'NONE', requiresCoreValidation: true };
    },
  };
}
export function createOrionMainDomain27Handlers(adapter?: OrionHomeRuntimeAdapter, model?: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-27:Supervision domotique': async (_input, context) => {
      if (!adapter) throw new Error('HOME_ADAPTER_UNAVAILABLE');
      const state = await adapter.inspectHome({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { state, readOnly: true, deviceCommandsIssued: false, requiresCoreValidation: true };
    },
    'main-domain-27:Scénarios domestiques': async (input, context) => {
      if (typeof input.scenario !== 'string' || !input.scenario.trim() || input.scenario.length > 8_000) throw new Error('HOME_SCENARIO_REQUIRED');
      if (adapter) {
        const proposal = await adapter.proposeScenario({ scenario: input.scenario, signal: context.signal });
        if (context.signal?.aborted) throw new Error('ABORTED');
        return { proposal, source: 'configured-home-adapter', executionPerformed: false, explicitApprovalRequired: true, requiresCoreValidation: true };
      }
      if (!model) throw new Error('HOME_SCENARIO_ENGINE_UNAVAILABLE');
      const response = await model.generate({
        userMessage: [
          'Prépare un scénario domotique théorique pour ORION.',
          'Aucune connexion à un équipement domestique n’est configurée : ne prétends pas lire ni commander des appareils.',
          'Propose uniquement une description, les dépendances, les risques, les autorisations et les validations humaines nécessaires.',
          'N’inclus aucune instruction de neutralisation de sécurité.',
          'Demande :',
          input.scenario,
        ].join('\\n\\n'),
        conversation: [], memories: [], knowledge: [], languageHint: 'fr', maxOutputCharacters: 4_000,
      });
      if (context.signal?.aborted) throw new Error('ABORTED');
      if (!response?.answer.trim()) throw new Error('HOME_SCENARIO_ENGINE_UNAVAILABLE');
      return { proposal: response.answer.trim(), source: response.provider, deviceIntegration: 'NOT_CONFIGURED', executionPerformed: false, explicitApprovalRequired: true, requiresCoreValidation: true };
    },
    'main-domain-27:Diagnostic de disponibilité': async (input, context) => {
      if (!adapter) throw new Error('HOME_ADAPTER_UNAVAILABLE');
      if (typeof input.deviceId !== 'string' || !input.deviceId.trim()) throw new Error('HOME_DEVICE_ID_REQUIRED');
      const status = await adapter.diagnoseAvailability({ deviceId: input.deviceId, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { deviceId: input.deviceId, status, readOnly: true, requiresCoreValidation: true };
    },
  };
}
export function createOrionMainDomain28Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return Object.fromEntries(['Information agricole', 'Analyse environnementale', 'Planification de ressources'].map((capability) => [
    'main-domain-28:' + capability, modelHandler(model, '28', capability),
  ]));
}
export function createOrionMainDomain29Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-29:Analyse budgétaire': (input) => {
      if (!Array.isArray(input.items) || input.items.length > 5_000) throw new Error('BUDGET_ITEMS_REQUIRED');
      const items = (input.items as unknown[]).map((raw) => {
        if (!raw || typeof raw !== 'object') throw new Error('BUDGET_ITEM_INVALID');
        const item = raw as Record<string, unknown>;
        if (typeof item.amount !== 'number' || !Number.isFinite(item.amount) || typeof item.label !== 'string') throw new Error('BUDGET_ITEM_INVALID');
        return { label: item.label.slice(0, 160), amount: item.amount, category: typeof item.category === 'string' ? item.category : 'other' };
      });
      const total = normalizeCalculatedNumber(items.reduce((sum, item) => sum + item.amount, 0));
      const byCategory = Object.fromEntries([...new Set(items.map((item) => item.category))].map((category) => [category, normalizeCalculatedNumber(items.filter((item) => item.category === category).reduce((sum, item) => sum + item.amount, 0))]));
      return { total, byCategory, currency: typeof input.currency === 'string' ? input.currency : null, transactionPerformed: false, requiresCoreValidation: true };
    },
    'main-domain-29:Calcul financier': (input) => {
      const principal = Number(input.principal);
      const rate = Number(input.annualRate);
      const years = Number(input.years);
      if (![principal, rate, years].every(Number.isFinite) || principal < 0 || principal > 1e15 || rate < 0 || rate > 10 || years < 0 || years > 100) throw new Error('FINANCIAL_PARAMETERS_INVALID');
      const simple = normalizeCalculatedNumber(principal * (1 + rate * years));
      const compound = normalizeCalculatedNumber(principal * Math.pow(1 + rate, years));
      return { principal, annualRate: rate, years, simpleInterestTotal: simple, compoundTotal: compound, assumptions: 'Rate entered as decimal; annual compounding; no fees or taxes.', transactionPerformed: false, requiresCoreValidation: true };
    },
    'main-domain-29:Analyse économique': async (input, context) => {
      if (typeof input.data !== 'string' || !input.data.trim()) throw new Error('ECONOMIC_DATA_REQUIRED');
      if (context.signal?.aborted) throw new Error('ABORTED');
      const response = await model.generate({
        userMessage: [
          'Analyse les données économiques fournies. Sépare les faits, hypothèses, calculs, risques et limites.',
          'N’invente pas de statistiques ni de sources. Ne recommande pas de transaction et ne réalise aucune opération financière.',
          input.data.slice(0, 12_000),
        ].join('\\n\\n'),
        conversation: [], memories: [], knowledge: [], languageHint: 'fr', maxOutputCharacters: 5_000,
      });
      if (context.signal?.aborted) throw new Error('ABORTED');
      if (!response?.answer.trim()) throw new Error('ECONOMIC_ANALYSIS_UNAVAILABLE');
      return { analysis: response.answer.trim(), engine: response.provider, transactionPerformed: false, persistence: 'NONE', requiresCoreValidation: true };
    },
  };
}
export function createOrionMainDomain30Handlers(model: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  return Object.fromEntries(['Modèle économique', 'Étude de marché', 'Planification entrepreneuriale'].map((capability) => [
    'main-domain-30:' + capability, modelHandler(model, '30', capability),
  ]));
}
export function createOrionMainDomain31Handlers(): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-31:Gestion des données': (input) => {
      if (!Array.isArray(input.rows) || input.rows.length > 20_000) throw new Error('DATA_ROWS_REQUIRED');
      const rows = input.rows as unknown[];
      const fields = new Set<string>();
      for (const row of rows) if (row && typeof row === 'object' && !Array.isArray(row)) Object.keys(row).forEach((key) => fields.add(key));
      return { rowCount: rows.length, fields: [...fields], schemaConsistency: rows.every((row) => row && typeof row === 'object' && !Array.isArray(row)), dataExposedExternally: false, requiresCoreValidation: true };
    },
    'main-domain-31:Analyse statistique': (input) => {
      if (!Array.isArray(input.values) || input.values.length < 1 || input.values.length > 100_000) throw new Error('NUMERIC_VALUES_REQUIRED');
      const values = input.values.map(Number);
      if (values.some((value) => !Number.isFinite(value) || Math.abs(value) > 1e12)) throw new Error('NUMERIC_VALUES_INVALID');
      const sorted = [...values].sort((a, b) => a - b);
      const mean = values.reduce((sum, value) => sum + value, 0) / values.length;
      const median = sorted.length % 2 ? sorted[(sorted.length - 1) / 2] : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
      const variance = values.reduce((sum, value) => sum + (value - mean) ** 2, 0) / values.length;
      return { count: values.length, min: sorted[0], max: sorted[sorted.length - 1], mean, median, populationStdDev: Math.sqrt(variance), requiresCoreValidation: true };
    },
    'main-domain-31:Qualité et traçabilité': (input) => {
      if (!Array.isArray(input.rows) || input.rows.length > 20_000) throw new Error('DATA_ROWS_REQUIRED');
      const rows = input.rows as unknown[];
      const invalidRows = rows.map((row, index) => ({ row, index })).filter(({ row }) => !row || typeof row !== 'object' || Array.isArray(row)).map(({ index }) => index);
      const seen = new Set<string>();
      let duplicateRowCount = 0;
      for (const row of rows) if (row && typeof row === 'object' && !Array.isArray(row)) {
        const key = JSON.stringify(row);
        if (seen.has(key)) duplicateRowCount++;
        else seen.add(key);
      }
      return { rowCount: rows.length, invalidRows, duplicateRowCount, provenanceProvided: typeof input.source === 'string' && Boolean(input.source), source: typeof input.source === 'string' ? input.source : null, requiresCoreValidation: true };
    },
  };
}
export function createOrionMainDomain32Handlers(adapter?: OrionResilienceRuntimeAdapter): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-32:Sauvegarde': async (_input, context) => {
      if (!adapter) throw new Error('RESILIENCE_ADAPTER_UNAVAILABLE');
      const state = await adapter.inspectBackupState({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { backupState: state, backupCreated: false, requiresExplicitApprovalForBackupWrite: true, requiresCoreValidation: true };
    },
    'main-domain-32:Restauration': async (_input, context) => {
      if (!adapter) throw new Error('RESILIENCE_ADAPTER_UNAVAILABLE');
      const readiness = await adapter.assessRestoreReadiness({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { restoreReadiness: readiness, restorationPerformed: false, requiresExplicitApproval: true, requiresCoreValidation: true };
    },
    'main-domain-32:Analyse de résilience': async (_input, context) => {
      if (!adapter) throw new Error('RESILIENCE_ADAPTER_UNAVAILABLE');
      const state = await adapter.inspectBackupState({ signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { resilienceState: state, readOnly: true, requiresCoreValidation: true };
    },
    'main-domain-32:Plan de continuité': async (input, context) => {
      if (!adapter) throw new Error('RESILIENCE_ADAPTER_UNAVAILABLE');
      const scope = typeof input.scope === 'string' ? input.scope.slice(0, 200) : 'ORION';
      const plan = await adapter.prepareBackupPlan({ scope, signal: context.signal });
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { plan, executionPerformed: false, requiresExplicitApproval: true, requiresCoreValidation: true };
    },
  };
}
