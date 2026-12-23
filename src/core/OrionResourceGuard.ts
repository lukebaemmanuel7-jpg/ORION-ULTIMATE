/**
 * Garde-fou global de ressources et d'adaptation pour ORION (Infinix X6725 / Android 15 / Termux).
 *
 * Règles impératives :
 * - Les groupes transversaux de classe A (1..4) sont permanents et JAMAIS suspendus.
 * - La file séquentielle CORE reste plafonnée à 1 tâche lourde active + 1 en attente.
 * - En cas de pression mémoire, batterie, thermique ou stockage, recommande automatiquement
 *   l'allègement du modèle Qwen (`1.5B` -> `0.5B` -> `NONE_CORE_AUTONOMOUS`).
 * - Aucune donnée factice n'est affichée comme mesure physique : les valeurs inconnues
 *   restent explicitement signalées.
 */

export type OrionOperatingMode = 'NORMAL' | 'ECO_LOCAL' | 'DEGRADED_SAFE';

export type OrionThermalStatus = 'nominal' | 'warm' | 'hot' | 'critical';

export type RecommendedQwenModel =
  | 'qwen2.5-1.5b-instruct-q4_k_m'
  | 'qwen2.5-0.5b-instruct-q4_k_m'
  | 'NONE_CORE_AUTONOMOUS';

export interface ResourceSnapshot {
  availableRamMb: number;
  totalRamMb: number;
  availableStorageMb: number;
  cpuCores: number;
  batteryPercent: number | null;
  thermalStatus: OrionThermalStatus;
  networkAvailable: boolean;
  activeHeavyTasks: number;
  waitingHeavyTasks: number;
}

export interface ResourceEvaluation {
  mode: OrionOperatingMode;
  recommendedQwenModel: RecommendedQwenModel;
  suspendGroupIds: number[];
  allowHeavyTask: boolean;
  ramPressureRatio: number;
  alerts: string[];
  actions: string[];
  coreProtected: true;
  evaluatedAt: string;
}

/** Groupes de classe C (suspendus par défaut en contrainte). */
const CLASS_C_GROUP_IDS: readonly number[] = [7, 8, 11];
/** Groupes de classe B non vitaux pouvant être mis en veille en mode dégradé. */
const CLASS_B_DEFERRABLE_GROUP_IDS: readonly number[] = [5, 6, 9, 10, 12];
/** Groupes de classe A strictement protégés (jamais dans suspendGroupIds). */
export const PROTECTED_CLASS_A_GROUP_IDS: readonly number[] = [1, 2, 3, 4];

const MAX_ACTIVE_HEAVY = 1;
const MAX_WAITING_HEAVY = 1;

export function buildBrowserEstimatedSnapshot(overrides?: Partial<ResourceSnapshot>): ResourceSnapshot {
  const nav = typeof navigator !== 'undefined'
    ? (navigator as Navigator & { deviceMemory?: number })
    : undefined;
  const deviceMemoryGb = nav?.deviceMemory && Number.isFinite(nav.deviceMemory)
    ? nav.deviceMemory
    : 4;
  const totalRamMb = Math.round(deviceMemoryGb * 1024);
  const cpuCores = nav?.hardwareConcurrency && Number.isFinite(nav.hardwareConcurrency)
    ? nav.hardwareConcurrency
    : 4;
  const networkAvailable = typeof navigator !== 'undefined' ? navigator.onLine : true;

  return {
    // Estimation conservative (non issue d'une sonde matérielle Termux / Android).
    availableRamMb: Math.round(totalRamMb * 0.45),
    totalRamMb,
    availableStorageMb: 2048,
    cpuCores,
    batteryPercent: null,
    thermalStatus: 'nominal',
    networkAvailable,
    activeHeavyTasks: 0,
    waitingHeavyTasks: 0,
    ...overrides,
  };
}

export const RESOURCE_THRESHOLDS = {
  criticalRamMb: 700,
  lowRamMb: 1400,
  criticalRamPressureRatio: 0.88,
  lowRamPressureRatio: 0.72,
  criticalStorageMb: 500,
  lowStorageMb: 1500,
  criticalBatteryPct: 12,
  lowBatteryPct: 25,
} as const;

export function evaluateResourceSnapshot(snapshot: ResourceSnapshot): ResourceEvaluation {
  const totalRam = Math.max(512, Number.isFinite(snapshot.totalRamMb) ? snapshot.totalRamMb : 4096);
  const availRam = Math.max(0, Math.min(totalRam, Number.isFinite(snapshot.availableRamMb) ? snapshot.availableRamMb : 0));
  const availStorage = Math.max(0, Number.isFinite(snapshot.availableStorageMb) ? snapshot.availableStorageMb : 0);
  const ramPressureRatio = Math.round((1 - availRam / totalRam) * 100) / 100;
  const battery = snapshot.batteryPercent !== null && Number.isFinite(snapshot.batteryPercent)
    ? Math.max(0, Math.min(100, snapshot.batteryPercent))
    : null;

  const alerts: string[] = [];
  const actions: string[] = [];

  const criticalRam = availRam < RESOURCE_THRESHOLDS.criticalRamMb || ramPressureRatio >= RESOURCE_THRESHOLDS.criticalRamPressureRatio;
  const lowRam = availRam < RESOURCE_THRESHOLDS.lowRamMb || ramPressureRatio >= RESOURCE_THRESHOLDS.lowRamPressureRatio;
  const criticalStorage = availStorage < RESOURCE_THRESHOLDS.criticalStorageMb;
  const lowStorage = availStorage < RESOURCE_THRESHOLDS.lowStorageMb;
  const criticalBattery = battery !== null && battery <= RESOURCE_THRESHOLDS.criticalBatteryPct;
  const lowBattery = battery !== null && battery <= RESOURCE_THRESHOLDS.lowBatteryPct;
  const criticalThermal = snapshot.thermalStatus === 'critical';
  const warmThermal = snapshot.thermalStatus === 'hot' || snapshot.thermalStatus === 'warm';

  let mode: OrionOperatingMode = 'NORMAL';

  if (criticalRam || criticalStorage || criticalBattery || criticalThermal) {
    mode = 'DEGRADED_SAFE';
  } else if (lowRam || lowStorage || lowBattery || warmThermal || !snapshot.networkAvailable) {
    mode = 'ECO_LOCAL';
  }

  if (criticalRam) alerts.push(`RAM critique (${Math.round(availRam)} Mo libres).`);
  else if (lowRam) alerts.push(`RAM sous tension (${Math.round(availRam)} Mo libres).`);

  if (criticalStorage) alerts.push(`Stockage critique (${Math.round(availStorage)} Mo libres < 500 Mo de réserve).`);
  else if (lowStorage) alerts.push(`Stockage limité (${Math.round(availStorage)} Mo libres).`);

  if (criticalBattery) alerts.push(`Batterie critique (${battery}%).`);
  else if (lowBattery) alerts.push(`Batterie basse (${battery}%).`);

  if (criticalThermal) alerts.push('Surchauffe critique détectée.');
  else if (snapshot.thermalStatus === 'hot') alerts.push('Température élevée détectée.');
  else if (snapshot.thermalStatus === 'warm') alerts.push('Appareil tiède — vigilance thermique.');

  if (!snapshot.networkAvailable) {
    alerts.push('Réseau indisponible : fonctionnement 100 % local.');
  }

  let recommendedQwenModel: RecommendedQwenModel;
  let suspendGroupIds: number[] = [];

  if (mode === 'DEGRADED_SAFE') {
    recommendedQwenModel = 'NONE_CORE_AUTONOMOUS';
    suspendGroupIds = [...CLASS_C_GROUP_IDS, ...CLASS_B_DEFERRABLE_GROUP_IDS];
    actions.push('Basculer CORE en mode déterministe autonome (sans LLM lourd).');
    actions.push('Suspendre immédiatement les groupes B et C ; préserver strictement la classe A (1..4).');
  } else if (mode === 'ECO_LOCAL') {
    recommendedQwenModel = availRam >= 1200 && snapshot.thermalStatus !== 'hot'
      ? 'qwen2.5-0.5b-instruct-q4_k_m'
      : 'NONE_CORE_AUTONOMOUS';
    suspendGroupIds = [...CLASS_C_GROUP_IDS];
    actions.push(
      recommendedQwenModel === 'NONE_CORE_AUTONOMOUS'
        ? 'Désactiver temporairement le LLM pour éviter la pression mémoire/thermique.'
        : 'Alléger vers Qwen2.5-0.5B Q4_K_M pour préserver l’autonomie.',
    );
    actions.push('Maintenir en veille les groupes de classe C (7, 8, 11).');
  } else {
    recommendedQwenModel = availRam >= 2200 && snapshot.cpuCores >= 4
      ? 'qwen2.5-1.5b-instruct-q4_k_m'
      : 'qwen2.5-0.5b-instruct-q4_k_m';
    suspendGroupIds = [];
    actions.push('Exécution nominale autorisée avec filet séquentiel CORE (1 actif + 1 en attente).');
  }

  // Garantie structurelle : la classe A ne figure jamais dans les suspensions.
  suspendGroupIds = suspendGroupIds
    .filter((id) => !PROTECTED_CLASS_A_GROUP_IDS.includes(id))
    .sort((a, b) => a - b);

  const queueFull = snapshot.activeHeavyTasks >= MAX_ACTIVE_HEAVY && snapshot.waitingHeavyTasks >= MAX_WAITING_HEAVY;
  const allowHeavyTask = mode !== 'DEGRADED_SAFE' && !queueFull;

  if (queueFull) {
    alerts.push('File lourde CORE saturée (1 active + 1 en attente).');
    actions.push('Différer toute nouvelle inférence jusqu’à libération du slot.');
  }

  return {
    mode,
    recommendedQwenModel,
    suspendGroupIds,
    allowHeavyTask,
    ramPressureRatio,
    alerts,
    actions,
    coreProtected: true,
    evaluatedAt: new Date().toISOString(),
  };
}

export class OrionResourceGuard {
  private lastEvaluation: ResourceEvaluation | null = null;

  evaluate(snapshot: ResourceSnapshot): ResourceEvaluation {
    const result = evaluateResourceSnapshot(snapshot);
    this.lastEvaluation = result;
    return result;
  }

  evaluateCurrentEnvironment(overrides?: Partial<ResourceSnapshot>): ResourceEvaluation {
    return this.evaluate(buildBrowserEstimatedSnapshot(overrides));
  }

  getLastEvaluation(): ResourceEvaluation | null {
    return this.lastEvaluation ? { ...this.lastEvaluation } : null;
  }
}
