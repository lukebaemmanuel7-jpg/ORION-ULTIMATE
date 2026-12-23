import { OrionKnowledgeItem } from './types';
import { RESOURCE_THRESHOLDS, evaluateResourceSnapshot } from './OrionResourceGuard';

export type OrionSpecializedDomainId =
  | 'legal_intelligence'
  | 'agriculture_food'
  | 'business_entrepreneurship'
  | 'sport_performance'
  | 'risk_continuity'
  | 'collective_knowledge'
  | 'software_dev'
  | 'economic_decision'
  | 'equipment_hardware'
  | 'energy';

/**
 * Canonical mapping from each specialized domain to its owning transversal group (1..12).
 * Class A groups (1..4) remain permanently active and cannot be suspended by domain invocation.
 */
export const DOMAIN_TO_TRANSVERSAL_GROUP: Record<OrionSpecializedDomainId, number> = {
  legal_intelligence: 12,
  agriculture_food: 9,
  business_entrepreneurship: 9,
  sport_performance: 9,
  risk_continuity: 4, // Class A: security & continuity protection (permanent)
  collective_knowledge: 9,
  software_dev: 6,
  economic_decision: 9,
  equipment_hardware: 5,
  energy: 9,
};

export type OrionDomainLifecycleState = 'IDLE' | 'ACTIVE' | 'ERROR';

export interface OrionSpecializedDomainDescriptor {
  id: OrionSpecializedDomainId;
  order: number;
  name: string;
  description: string;
  state: OrionDomainLifecycleState;
  lastRunAtMillis: number | null;
  lastError: string | null;
  invocationCount: number;
  requiresQwenForDeepAnalysis: boolean;
  permissions: string[];
  disclaimer?: string;
}

export interface OrionDomainContext {
  hasBackup?: boolean;
  availableRamMb?: number | null;
  availableStorageMb?: number | null;
  cpuCores?: number;
  batteryPercent?: number | null;
  thermalStatus?: 'nominal' | 'warm' | 'hot' | 'critical';
  knowledgeItems?: OrionKnowledgeItem[];
  personalMemoryEnabled?: boolean;
  externalSearchEnabled?: boolean;
  permissionGranted?: (permission: string) => boolean;
  forceFail?: boolean; // Used exclusively in controlled resilience tests when injected
}

export interface OrionDomainResult<T = Record<string, unknown>> {
  domainId: OrionSpecializedDomainId;
  domainName: string;
  ok: boolean;
  summary: string;
  data?: T;
  warnings: string[];
  errorCode?: string | null;
  requiresQwen: boolean;
  deterministic: boolean;
  returnedToIdle: boolean;
}

function fmt(n: number, decimals = 2): string {
  if (!Number.isFinite(n)) return '0';
  if (Number.isInteger(n)) return String(n);
  return Number(n.toFixed(decimals)).toString().replace('.', ',');
}

function finiteOrThrow(value: unknown, label: string): number {
  const num = typeof value === 'number' ? value : Number(value);
  if (!Number.isFinite(num)) {
    throw new Error(`Valeur numérique invalide pour : ${label}.`);
  }
  return num;
}

// 1. Intelligence juridique (structurel, non-conseil juridique)
function runLegalIntelligence(input: Record<string, unknown>): OrionDomainResult {
  const rawText = typeof input.text === 'string' ? input.text.trim() : '';
  if (!rawText) {
    return {
      domainId: 'legal_intelligence',
      domainName: 'Intelligence juridique',
      ok: false,
      summary: 'Aucun texte contractuel ou clause à analyser n’a été fourni.',
      warnings: ['Analyse indicative uniquement — ne constitue pas un avis juridique professionnel.'],
      errorCode: 'INVALID_INPUT',
      requiresQwen: true,
      deterministic: true,
      returnedToIdle: true,
    };
  }

  const lower = rawText.toLowerCase();
  const checks: Array<{ key: string; label: string; found: boolean; risk: 'high' | 'medium' | 'low'; note: string }> = [
    {
      key: 'auto_renewal',
      label: 'Renouvellement tacite',
      found: /tacite reconduction|renouvellement automatique|auto[- ]?renew/i.test(lower),
      risk: 'medium',
      note: 'Vérifier la durée de préavis de résiliation.',
    },
    {
      key: 'exclusivity',
      label: 'Clause d’exclusivité',
      found: /exclusiv/i.test(lower),
      risk: 'high',
      note: 'Vérifier le périmètre géographique et la durée.',
    },
    {
      key: 'liability_limit',
      label: 'Limitation de responsabilité',
      found: /responsabilit[eé]|indemni/i.test(lower),
      risk: 'high',
      note: 'Contrôler les plafonds d’indemnisation et exclusions.',
    },
    {
      key: 'personal_data',
      label: 'Données personnelles / confidentialité',
      found: /donn[eé]es personnelles|confidentialit|rgpd|gdpr|vie priv[eé]e/i.test(lower),
      risk: 'high',
      note: 'Vérifier finalité, durée de conservation et droit d’effacement.',
    },
    {
      key: 'termination',
      label: 'Conditions de résiliation',
      found: /r[eé]sili|pr[eé]avis|rupture/i.test(lower),
      risk: 'medium',
      note: 'Confirmer les délais et pénalités éventuelles.',
    },
    {
      key: 'jurisdiction',
      label: 'Droit applicable / juridiction',
      found: /droit applicable|tribunal|juridiction|arbitrage/i.test(lower),
      risk: 'medium',
      note: 'Confirmer le tribunal compétent et la loi applicable.',
    },
  ];

  const flagged = checks.filter((c) => c.found);
  const missingCore = checks.filter(
    (c) => !c.found && (c.key === 'termination' || c.key === 'jurisdiction' || c.key === 'personal_data')
  );

  const lines = [
    'Analyse structurelle de clauses (Intelligence juridique — indicatif, non-avis juridique) :',
    `• Clauses sensibles détectées : ${flagged.length}`,
    ...flagged.map((c) => `  - [${c.risk.toUpperCase()}] ${c.label} : ${c.note}`),
  ];
  if (missingCore.length > 0) {
    lines.push(`• Mentions recommandées absentes : ${missingCore.map((m) => m.label).join(', ')}`);
  }

  return {
    domainId: 'legal_intelligence',
    domainName: 'Intelligence juridique',
    ok: true,
    summary: lines.join('\n'),
    data: {
      flaggedCount: flagged.length,
      flagged: flagged.map((c) => c.key),
      missingRecommended: missingCore.map((c) => c.key),
      wordCount: rawText.split(/\s+/).filter(Boolean).length,
    },
    warnings: ['Ce repérage automatique ne remplace jamais un juriste ou un avocat qualifié.'],
    errorCode: null,
    requiresQwen: true,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 2. Agriculture et alimentation
function runAgricultureFood(input: Record<string, unknown>): OrionDomainResult {
  const areaM2 = finiteOrThrow(input.areaM2 ?? 100, 'surface (m²)');
  if (areaM2 <= 0) throw new Error('La surface doit être strictement positive.');
  const crop = String(input.crop ?? 'tomate').toLowerCase().trim();
  const rowSpacingM = finiteOrThrow(input.rowSpacingM ?? 0.8, 'espacement entre rangs (m)');
  const plantSpacingM = finiteOrThrow(input.plantSpacingM ?? 0.5, 'espacement entre plants (m)');
  if (rowSpacingM <= 0 || plantSpacingM <= 0) {
    throw new Error('Les espacements doivent être strictement positifs.');
  }

  const waterProfiles: Record<string, { mmPerDay: number; rotationNext: string[] }> = {
    tomate: { mmPerDay: 5, rotationNext: ['légumineuses (haricot)', 'racines (carotte)'] },
    mais: { mmPerDay: 6, rotationNext: ['légumineuses (soja/arachide)', 'manioc'] },
    maïs: { mmPerDay: 6, rotationNext: ['légumineuses (soja/arachide)', 'manioc'] },
    riz: { mmPerDay: 8, rotationNext: ['légumineuses (niébé)', 'maraîchage'] },
    manioc: { mmPerDay: 3.5, rotationNext: ['maïs', 'légumineuses'] },
    haricot: { mmPerDay: 4, rotationNext: ['céréales (maïs)', 'solanacées (tomate)'] },
    oignon: { mmPerDay: 4.5, rotationNext: ['légumineuses', 'feuilles (chou)'] },
  };
  const profile = waterProfiles[crop] ?? {
    mmPerDay: finiteOrThrow(input.waterMmPerDay ?? 4.5, 'besoin en eau (mm/j)'),
    rotationNext: ['légumineuses fixatrices d’azote', 'culture racine'],
  };

  const plantsCount = Math.max(1, Math.floor(areaM2 / (rowSpacingM * plantSpacingM)));
  const dailyWaterLiters = areaM2 * profile.mmPerDay; // 1 mm/m² = 1 L/m²
  const weeklyWaterLiters = dailyWaterLiters * 7;

  return {
    domainId: 'agriculture_food',
    domainName: 'Agriculture et alimentation',
    ok: true,
    summary: [
      `Plan agronomique déterministe — culture : ${crop} (${fmt(areaM2)} m²)`,
      `• Densité estimée : ${plantsCount} plants (${fmt(rowSpacingM)} m × ${fmt(plantSpacingM)} m)`,
      `• Besoin indicatif en eau : ${fmt(dailyWaterLiters, 0)} L/jour (${fmt(weeklyWaterLiters, 0)} L/semaine)`,
      `• Rotation conseillée après récolte : ${profile.rotationNext.join(' puis ')}`,
    ].join('\n'),
    data: {
      crop,
      areaM2,
      plantsCount,
      mmPerDay: profile.mmPerDay,
      dailyWaterLiters,
      weeklyWaterLiters,
      rotationNext: profile.rotationNext,
    },
    warnings: ['Ajuster selon la pluviométrie réelle, la texture du sol et le stade végétatif.'],
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 3. Commerce et entrepreneuriat
function runBusinessEntrepreneurship(input: Record<string, unknown>): OrionDomainResult {
  const fixedCosts = finiteOrThrow(input.fixedCosts ?? 0, 'coûts fixes');
  const unitPrice = finiteOrThrow(input.unitPrice ?? 0, 'prix de vente unitaire');
  const unitVariableCost = finiteOrThrow(input.unitVariableCost ?? 0, 'coût variable unitaire');
  const cashOnHand = input.cashOnHand !== undefined ? finiteOrThrow(input.cashOnHand, 'trésorerie') : null;
  const initialInvestment =
    input.initialInvestment !== undefined ? finiteOrThrow(input.initialInvestment, 'investissement initial') : null;
  const projectedUnits =
    input.projectedUnits !== undefined ? finiteOrThrow(input.projectedUnits, 'volume projeté') : null;

  if (fixedCosts < 0 || unitPrice <= 0 || unitVariableCost < 0) {
    throw new Error('Paramètres économiques invalides (prix > 0 et coûts >= 0 requis).');
  }

  const unitContribution = unitPrice - unitVariableCost;
  const grossMarginPct = (unitContribution / unitPrice) * 100;
  if (unitContribution <= 0) {
    return {
      domainId: 'business_entrepreneurship',
      domainName: 'Commerce et entrepreneuriat',
      ok: true,
      summary: [
        'Analyse économique déterministe — alerte de rentabilité :',
        `• Marge sur coût variable négative ou nulle (${fmt(unitContribution)} par unité).`,
        '• Aucun seuil de rentabilité atteignable sans hausse du prix ou baisse du coût unitaire.',
      ].join('\n'),
      data: { unitContribution, grossMarginPct, breakEvenUnits: null, netProfit: null },
      warnings: ['Chaque vente génère une perte unitaire.'],
      errorCode: null,
      requiresQwen: false,
      deterministic: true,
      returnedToIdle: true,
    };
  }

  const breakEvenUnits = Math.ceil(fixedCosts / unitContribution);
  const breakEvenRevenue = breakEvenUnits * unitPrice;
  const netProfit = projectedUnits !== null ? projectedUnits * unitContribution - fixedCosts : null;
  const roiPct =
    netProfit !== null && initialInvestment !== null && initialInvestment > 0
      ? (netProfit / initialInvestment) * 100
      : null;
  const runwayMonths = cashOnHand !== null && fixedCosts > 0 ? cashOnHand / fixedCosts : null;

  const lines = [
    'Analyse financière déterministe (Commerce & entrepreneuriat) :',
    `• Marge brute unitaire : ${fmt(unitContribution)} (${fmt(grossMarginPct)} %)`,
    `• Seuil de rentabilité : ${breakEvenUnits} unités (CA : ${fmt(breakEvenRevenue)})`,
  ];
  if (netProfit !== null) lines.push(`• Résultat net projeté (${projectedUnits} u.) : ${fmt(netProfit)}`);
  if (roiPct !== null) lines.push(`• ROI projeté : ${fmt(roiPct)} %`);
  if (runwayMonths !== null) lines.push(`• Piste de trésorerie (coûts fixes seuls) : ${fmt(runwayMonths, 1)} mois`);

  return {
    domainId: 'business_entrepreneurship',
    domainName: 'Commerce et entrepreneuriat',
    ok: true,
    summary: lines.join('\n'),
    data: { unitContribution, grossMarginPct, breakEvenUnits, breakEvenRevenue, netProfit, roiPct, runwayMonths },
    warnings: [],
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 4. Sciences du sport et performance (aucun diagnostic médical !)
function runSportPerformance(input: Record<string, unknown>): OrionDomainResult {
  const warnings = [
    'Aucun diagnostic médical : ce suivi est strictement informatif et dédié à l’organisation sportive et au bien-être.',
  ];
  const lines = ['Suivi Sport, Performance & Récupération (sans diagnostic médical) :'];
  const data: Record<string, unknown> = {};

  if (input.age !== undefined) {
    const age = finiteOrThrow(input.age, 'âge');
    if (age < 10 || age > 100) throw new Error('Âge hors plage réaliste (10–100 ans).');
    const maxHr = Math.round(220 - age);
    const restingHr =
      input.restingHr !== undefined ? finiteOrThrow(input.restingHr, 'fréquence cardiaque au repos') : null;
    const zone = (low: number, high: number) =>
      restingHr !== null
        ? `${Math.round(restingHr + (maxHr - restingHr) * low)}–${Math.round(restingHr + (maxHr - restingHr) * high)} bpm`
        : `${Math.round(maxHr * low)}–${Math.round(maxHr * high)} bpm`;
    const zones = {
      maxHr,
      z1Recovery: zone(0.5, 0.6),
      z2Endurance: zone(0.6, 0.7),
      z3Tempo: zone(0.7, 0.8),
      z4Threshold: zone(0.8, 0.9),
    };
    data.heartRateZones = zones;
    lines.push(
      `• FCmax estimée : ${maxHr} bpm${restingHr !== null ? ` (Karvonen, repos ${restingHr} bpm)` : ''}`,
      `• Z2 endurance : ${zones.z2Endurance} | Z3 tempo : ${zones.z3Tempo} | Z4 seuil : ${zones.z4Threshold}`
    );
  }

  if (input.distanceKm !== undefined && input.durationMinutes !== undefined) {
    const distanceKm = finiteOrThrow(input.distanceKm, 'distance (km)');
    const durationMinutes = finiteOrThrow(input.durationMinutes, 'durée (min)');
    if (distanceKm <= 0 || durationMinutes <= 0) {
      throw new Error('La distance et la durée doivent être strictement positives.');
    }
    const paceMinPerKm = durationMinutes / distanceKm;
    const speedKmh = distanceKm / (durationMinutes / 60);
    const wholeMin = Math.floor(paceMinPerKm);
    const sec = Math.round((paceMinPerKm - wholeMin) * 60);
    const paceFormatted = `${wholeMin}:${String(sec).padStart(2, '0')} /km`;
    data.paceFormatted = paceFormatted;
    data.speedKmh = speedKmh;
    lines.push(`• Allure : ${paceFormatted} (vitesse moyenne : ${fmt(speedKmh)} km/h)`);
  }

  if (Array.isArray(input.sleepHours) && input.sleepHours.length > 0) {
    const vals = input.sleepHours.map((v) => finiteOrThrow(v, 'heure de sommeil'));
    if (vals.some((v) => v < 0 || v > 24)) {
      throw new Error('Les durées de sommeil doivent être comprises entre 0 et 24 h.');
    }
    const mean = vals.reduce((a, b) => a + b, 0) / vals.length;
    const variance = vals.reduce((a, b) => a + (b - mean) ** 2, 0) / vals.length;
    const stdDev = Math.sqrt(variance);
    const min = Math.min(...vals);
    const max = Math.max(...vals);
    const recommendation =
      mean < 6.5
        ? 'Durée moyenne courte — privilégier une récupération légère et une heure de coucher régulière.'
        : stdDev > 1.25
          ? 'Régularité variable — stabiliser les horaires de coucher et de réveil.'
          : 'Rythme de sommeil régulier sur la période suivie.';
    data.sleep = { count: vals.length, meanHours: mean, stdDevHours: stdDev, minHours: min, maxHours: max };
    lines.push(
      `• Sommeil (${vals.length} nuit(s)) : moyenne ${fmt(mean)} h (min ${fmt(min)} h / max ${fmt(max)} h, écart-type ${fmt(stdDev)} h)`,
      `• Repère d’organisation : ${recommendation}`
    );
  }

  if (Object.keys(data).length === 0) {
    return {
      domainId: 'sport_performance',
      domainName: 'Sciences du sport et performance',
      ok: false,
      summary: 'Fournissez au moins une donnée : âge, distance/durée ou durées de sommeil.',
      warnings,
      errorCode: 'INVALID_INPUT',
      requiresQwen: false,
      deterministic: true,
      returnedToIdle: true,
    };
  }

  lines.push('• Rappel : aucune valeur ici ne constitue un diagnostic médical.');

  return {
    domainId: 'sport_performance',
    domainName: 'Sciences du sport et performance',
    ok: true,
    summary: lines.join('\n'),
    data,
    warnings,
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 5. Gestion des risques et continuité
function runRiskContinuity(input: Record<string, unknown>, ctx: OrionDomainContext): OrionDomainResult {
  const likelihood = Math.max(1, Math.min(5, Math.round(finiteOrThrow(input.likelihood ?? 3, 'probabilité (1-5)'))));
  const impact = Math.max(1, Math.min(5, Math.round(finiteOrThrow(input.impact ?? 3, 'impact (1-5)'))));
  const riskName = typeof input.name === 'string' && input.name.trim() ? input.name.trim() : 'Incident opérationnel';
  const score = likelihood * impact;
  const level = score >= 17 ? 'CRITIQUE' : score >= 10 ? 'ÉLEVÉ' : score >= 5 ? 'MODÉRÉ' : 'FAIBLE';
  const hasBackup = ctx.hasBackup ?? false;
  const warnings: string[] = [];
  if (!hasBackup) {
    warnings.push('Aucune sauvegarde chiffrée ORIONBK1 confirmée pour cette session.');
  }

  const actions = [
    level === 'CRITIQUE' || level === 'ÉLEVÉ'
      ? 'Isoler immédiatement le composant concerné et activer le mode dégradé CORE.'
      : 'Surveiller le composant via le diagnostic et planifier une revue.',
    hasBackup
      ? 'Continuité : archive chiffrée ORIONBK1 disponible pour restauration.'
      : 'Action prioritaire : exporter une sauvegarde chiffrée ORIONBK1.',
    'Documenter la cause racine avant remise en service.',
  ];

  return {
    domainId: 'risk_continuity',
    domainName: 'Gestion des risques et continuité',
    ok: true,
    summary: [
      `Évaluation du risque : ${riskName}`,
      `• Probabilité ${likelihood}/5 × Impact ${impact}/5 = Score ${score}/25 → Niveau ${level}`,
      ...actions.map((a) => `• ${a}`),
    ].join('\n'),
    data: { riskName, likelihood, impact, score, level, hasBackup },
    warnings,
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 6. Gestion des connaissances collectives
function runCollectiveKnowledge(input: Record<string, unknown>, ctx: OrionDomainContext): OrionDomainResult {
  const items: OrionKnowledgeItem[] = Array.isArray(input.items)
    ? (input.items as OrionKnowledgeItem[])
    : ctx.knowledgeItems ?? [];
  const now = Date.now();
  const staleThresholdMs = 90 * 24 * 60 * 60 * 1000;
  const seenKeys = new Map<string, number>();
  let duplicates = 0;
  let withoutSource = 0;
  let staleCount = 0;

  for (const item of items) {
    const key = `${(item.title ?? '').trim().toLowerCase()}|${(item.source ?? '').trim().toLowerCase()}`;
    seenKeys.set(key, (seenKeys.get(key) ?? 0) + 1);
    if ((seenKeys.get(key) ?? 0) > 1) duplicates++;
    if (!item.source || !item.source.trim()) withoutSource++;
    if (typeof item.createdAtMillis === 'number' && now - item.createdAtMillis > staleThresholdMs) {
      staleCount++;
    }
  }

  return {
    domainId: 'collective_knowledge',
    domainName: 'Gestion des connaissances collectives',
    ok: true,
    summary: [
      `Audit de qualité des connaissances (${items.length} élément(s)) :`,
      `• Doublons potentiels : ${duplicates}`,
      `• Éléments sans provenance/source : ${withoutSource}`,
      `• Éléments > 90 jours à réévaluer : ${staleCount}`,
    ].join('\n'),
    data: { total: items.length, duplicates, withoutSource, staleCount },
    warnings: withoutSource > 0 ? ['Certaines fiches manquent de source vérifiable.'] : [],
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 7. Développement logiciel avancé (JSON validator, safe metrics, static risk flags)
function runSoftwareDev(input: Record<string, unknown>): OrionDomainResult {
  const mode = typeof input.mode === 'string' ? input.mode : 'auto';
  const source = typeof input.code === 'string' ? input.code : typeof input.json === 'string' ? input.json : '';
  if (!source.trim()) {
    return {
      domainId: 'software_dev',
      domainName: 'Développement logiciel avancé',
      ok: false,
      summary: 'Aucun code ou JSON fourni pour analyse.',
      warnings: [],
      errorCode: 'INVALID_INPUT',
      requiresQwen: false,
      deterministic: true,
      returnedToIdle: true,
    };
  }

  if (mode === 'json' || (mode === 'auto' && /^[\s]*[{[]/.test(source))) {
    try {
      const parsed: unknown = JSON.parse(source);
      const formatted = JSON.stringify(parsed, null, 2);
      const topKeys =
        parsed && typeof parsed === 'object' && !Array.isArray(parsed)
          ? Object.keys(parsed as Record<string, unknown>).length
          : Array.isArray(parsed)
            ? parsed.length
            : 1;
      return {
        domainId: 'software_dev',
        domainName: 'Développement logiciel avancé',
        ok: true,
        summary: `JSON valide (${Array.isArray(parsed) ? 'tableau' : typeof parsed}, ${topKeys} entrée(s) racine).`,
        data: { validJson: true, formatted, topKeys },
        warnings: [],
        errorCode: null,
        requiresQwen: false,
        deterministic: true,
        returnedToIdle: true,
      };
    } catch (err) {
      return {
        domainId: 'software_dev',
        domainName: 'Développement logiciel avancé',
        ok: false,
        summary: `JSON invalide : ${err instanceof Error ? err.message : 'erreur de syntaxe'}.`,
        data: { validJson: false },
        warnings: [],
        errorCode: 'JSON_SYNTAX_ERROR',
        requiresQwen: false,
        deterministic: true,
        returnedToIdle: true,
      };
    }
  }

  const lines = source.split(/\r?\n/);
  const nonEmpty = lines.filter((l) => l.trim().length > 0).length;
  const riskFlags: string[] = [];
  if (/\beval\s*\(/.test(source)) riskFlags.push('Usage de eval() détecté');
  if (/new\s+Function\s*\(/.test(source)) riskFlags.push('Usage de new Function() détecté');
  if (/innerHTML\s*=/.test(source)) riskFlags.push('Assignation innerHTML détectée (risque XSS)');
  if (/(api[_-]?key|secret|password|token)\s*[:=]\s*['"][^'"]{8,}['"]/i.test(source)) {
    riskFlags.push('Secret potentiel codé en dur détecté');
  }

  let maxDepth = 0;
  let currentDepth = 0;
  for (const ch of source) {
    if (ch === '{') {
      currentDepth++;
      if (currentDepth > maxDepth) maxDepth = currentDepth;
    } else if (ch === '}') {
      currentDepth = Math.max(0, currentDepth - 1);
    }
  }

  return {
    domainId: 'software_dev',
    domainName: 'Développement logiciel avancé',
    ok: true,
    summary: [
      `Analyse statique légère (${lines.length} lignes, ${nonEmpty} non vides, imbrication max ${maxDepth}) :`,
      riskFlags.length === 0
        ? '• Aucun indicateur de risque critique détecté.'
        : riskFlags.map((f) => `• [ALERTE] ${f}`).join('\n'),
    ].join('\n'),
    data: { totalLines: lines.length, nonEmptyLines: nonEmpty, maxBraceDepth: maxDepth, riskFlags },
    warnings: riskFlags,
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 8. Intelligence économique et analyse décisionnelle (MCDA pondéré)
interface DecisionOptionInput {
  name: string;
  scores: Record<string, number>;
}
function runEconomicDecision(input: Record<string, unknown>): OrionDomainResult {
  const weights = input.weights as Record<string, number> | undefined;
  const options = input.options as DecisionOptionInput[] | undefined;
  if (!weights || typeof weights !== 'object' || !Array.isArray(options) || options.length === 0) {
    throw new Error('Fournissez weights (critère → poids) et options (tableau de { name, scores }).');
  }

  const criteria = Object.keys(weights);
  if (criteria.length === 0) throw new Error('Au moins un critère pondéré est requis.');
  const totalWeight = criteria.reduce((sum, key) => sum + Math.max(0, finiteOrThrow(weights[key], key)), 0);
  if (totalWeight <= 0) throw new Error('La somme des poids doit être strictement positive.');

  const ranked = options
    .map((opt) => {
      let weightedSum = 0;
      for (const c of criteria) {
        const w = Math.max(0, finiteOrThrow(weights[c], c));
        const s = finiteOrThrow(opt.scores?.[c] ?? 0, `${opt.name}.${c}`);
        weightedSum += w * s;
      }
      return { name: String(opt.name), score: weightedSum / totalWeight };
    })
    .sort((a, b) => b.score - a.score);

  return {
    domainId: 'economic_decision',
    domainName: 'Intelligence économique et analyse décisionnelle',
    ok: true,
    summary: [
      `Classement multicritères pondéré (${criteria.length} critère(s), ${options.length} option(s)) :`,
      ...ranked.map((r, i) => `• #${i + 1} ${r.name} — score : ${fmt(r.score)}`),
    ].join('\n'),
    data: { ranked, bestOption: ranked[0]?.name ?? null, totalWeight },
    warnings: [],
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 9. Gestion des équipements et du matériel (Infinix X6725 / Android / Termux)
function runEquipmentHardware(_input: Record<string, unknown>, ctx: OrionDomainContext): OrionDomainResult {
  const ramMb = ctx.availableRamMb ?? null;
  const storageMb = ctx.availableStorageMb ?? null;
  const battery = ctx.batteryPercent ?? null;
  const thermal = ctx.thermalStatus ?? 'nominal';
  const cpu = ctx.cpuCores ?? 1;

  // Source unique de vérité partagée avec OrionResourceGuard (aucun seuil dupliqué).
  const guardEval = evaluateResourceSnapshot({
    availableRamMb: ramMb ?? RESOURCE_THRESHOLDS.lowRamMb + 400,
    totalRamMb: Math.max(ramMb ?? 4096, 4096),
    availableStorageMb: storageMb ?? RESOURCE_THRESHOLDS.lowStorageMb + 500,
    cpuCores: cpu,
    batteryPercent: battery,
    thermalStatus: thermal,
    networkAvailable: true,
    activeHeavyTasks: 0,
    waitingHeavyTasks: 0,
  });

  const alerts: string[] = [];
  if (ramMb !== null && ramMb < RESOURCE_THRESHOLDS.criticalRamMb) {
    alerts.push(`RAM critique (${ramMb} Mio < ${RESOURCE_THRESHOLDS.criticalRamMb} Mio) : ne pas lancer Qwen lourd, rester en CORE déterministe.`);
  } else if (ramMb !== null && ramMb < RESOURCE_THRESHOLDS.lowRamMb) {
    alerts.push(`RAM limitée (${ramMb} Mio < ${RESOURCE_THRESHOLDS.lowRamMb} Mio) : privilégier un modèle quantifié léger (Qwen 0.5B Q4_K_M).`);
  }

  if (storageMb !== null && storageMb < RESOURCE_THRESHOLDS.criticalStorageMb) {
    alerts.push(`Stockage critique (${storageMb} Mio < ${RESOURCE_THRESHOLDS.criticalStorageMb} Mio) : suspendre l’import de gros fichiers et purger les caches.`);
  } else if (storageMb !== null && storageMb < RESOURCE_THRESHOLDS.lowStorageMb) {
    alerts.push(`Stockage bas (${storageMb} Mio < ${RESOURCE_THRESHOLDS.lowStorageMb} Mio) : libérer de l’espace avant d’ajouter un modèle GGUF ou .zim.`);
  }

  if (battery !== null && battery <= RESOURCE_THRESHOLDS.criticalBatteryPct) {
    alerts.push(`Batterie très faible (${battery} % ≤ ${RESOURCE_THRESHOLDS.criticalBatteryPct} %) : limiter l’inférence lourde et brancher l’appareil.`);
  } else if (battery !== null && battery <= RESOURCE_THRESHOLDS.lowBatteryPct) {
    alerts.push(`Batterie modérée/basse (${battery} % ≤ ${RESOURCE_THRESHOLDS.lowBatteryPct} %) : mode économie recommandé.`);
  }

  if (thermal === 'critical' || thermal === 'hot') {
    alerts.push(`Température élevée (${thermal}) : suspendre les tâches lourdes pour protéger l’appareil.`);
  }

  const mode = guardEval.mode;
  const lines = [
    `Diagnostic matériel Infinix / Termux — Mode recommandé : ${mode}`,
    `• CPU : ${cpu} cœur(s) | RAM libre : ${ramMb ?? 'non mesurée'} Mio | Stockage libre : ${storageMb ?? 'non mesuré'} Mio`,
    `• Batterie : ${battery !== null ? `${battery} %` : 'non mesurée'} | Thermique : ${thermal}`,
    `• Modèle Qwen recommandé : ${guardEval.recommendedQwenModel}`,
    ...(alerts.length > 0 ? alerts.map((a) => `• [ALERTE] ${a}`) : ['• Ressources compatibles avec le fonctionnement séquentiel nominal.']),
  ];

  return {
    domainId: 'equipment_hardware',
    domainName: 'Gestion des équipements et du matériel',
    ok: true,
    summary: lines.join('\n'),
    data: {
      mode,
      recommendedQwenModel: guardEval.recommendedQwenModel,
      ramMb,
      storageMb,
      batteryPercent: battery,
      thermalStatus: thermal,
      cpuCores: cpu,
      alerts,
    },
    warnings: alerts,
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

// 10. Gestion énergétique (dimensionnement solaire / batterie)
function runEnergySizing(input: Record<string, unknown>): OrionDomainResult {
  const dailyWh = finiteOrThrow(input.dailyWh ?? 0, 'consommation journalière (Wh)');
  const autonomyDays = finiteOrThrow(input.autonomyDays ?? 2, 'jours d’autonomie');
  const systemVoltage = finiteOrThrow(input.systemVoltage ?? 12, 'tension système (V)');
  const dod = finiteOrThrow(input.dod ?? 0.5, 'profondeur de décharge (0.1–0.9)');
  const peakSunHours = finiteOrThrow(input.peakSunHours ?? 5, 'heures d’ensoleillement équivalent');
  const efficiency = finiteOrThrow(input.efficiency ?? 0.8, 'rendement global (0.5–0.98)');

  if (dailyWh <= 0 || autonomyDays <= 0 || systemVoltage <= 0 || peakSunHours <= 0) {
    throw new Error('La consommation, l’autonomie, la tension et l’ensoleillement doivent être > 0.');
  }
  if (dod <= 0 || dod > 1 || efficiency <= 0 || efficiency > 1) {
    throw new Error('DOD et rendement doivent être compris entre 0 et 1.');
  }

  const batteryWh = (dailyWh * autonomyDays) / (dod * efficiency);
  const batteryAh = batteryWh / systemVoltage;
  const panelWp = dailyWh / (peakSunHours * efficiency);
  const peakLoadWatts =
    input.peakLoadWatts !== undefined ? finiteOrThrow(input.peakLoadWatts, 'puissance crête (W)') : dailyWh / 6;
  const recommendedInverterW = Math.ceil(peakLoadWatts * 1.25);

  return {
    domainId: 'energy',
    domainName: 'Gestion énergétique',
    ok: true,
    summary: [
      'Dimensionnement solaire autonome (déterministe) :',
      `• Consommation cible : ${fmt(dailyWh, 0)} Wh/jour | Autonomie : ${fmt(autonomyDays)} j (${fmt(systemVoltage, 0)} V)`,
      `• Capacité batterie requise : ${fmt(batteryWh, 0)} Wh (~${fmt(batteryAh, 1)} Ah en ${fmt(systemVoltage, 0)} V, DOD ${fmt(dod * 100, 0)} %)`,
      `• Puissance panneaux solaires : ~${Math.ceil(panelWp)} Wc (${fmt(peakSunHours)} h/j soleil équivalent, rendement ${fmt(efficiency * 100, 0)} %)`,
      `• Marge onduleur recommandée : ${recommendedInverterW} W (+25 %)`,
    ].join('\n'),
    data: {
      dailyWh,
      autonomyDays,
      systemVoltage,
      batteryWh: Math.round(batteryWh),
      batteryAh: Number(batteryAh.toFixed(1)),
      panelWp: Math.ceil(panelWp),
      recommendedInverterW,
    },
    warnings: ['Prévoir une marge supplémentaire pour la saison des pluies, l’ombrage et les câbles.'],
    errorCode: null,
    requiresQwen: false,
    deterministic: true,
    returnedToIdle: true,
  };
}

const DOMAIN_DEFINITIONS: Array<{
  id: OrionSpecializedDomainId;
  order: number;
  name: string;
  description: string;
  requiresQwenForDeepAnalysis: boolean;
  permissions: string[];
  disclaimer?: string;
}> = [
  {
    id: 'legal_intelligence',
    order: 1,
    name: 'Intelligence juridique',
    description: 'Repérage structurel de clauses à risque et vérifications de conformité contractuelle.',
    requiresQwenForDeepAnalysis: true,
    permissions: ['READ_FILES'],
    disclaimer: 'Ne constitue pas un avis juridique.',
  },
  {
    id: 'agriculture_food',
    order: 2,
    name: 'Agriculture et alimentation',
    description: 'Calcul de densité de plantation, besoins d’irrigation et rotation culturelle.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'business_entrepreneurship',
    order: 3,
    name: 'Commerce et entrepreneuriat',
    description: 'Calculs de seuil de rentabilité, marge brute/nette, ROI et piste de trésorerie.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'sport_performance',
    order: 4,
    name: 'Sciences du sport et performance',
    description: 'Allure, zones cardiaques et régularité du sommeil (strictement sans diagnostic médical).',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
    disclaimer: 'Aucun diagnostic médical.',
  },
  {
    id: 'risk_continuity',
    order: 5,
    name: 'Gestion des risques et continuité',
    description: 'Matrice probabilité × impact, criticité et vérification de continuité ORIONBK1.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'collective_knowledge',
    order: 6,
    name: 'Gestion des connaissances collectives',
    description: 'Contrôle des doublons, de la provenance et de la fraîcheur des connaissances.',
    requiresQwenForDeepAnalysis: false,
    permissions: ['READ_FILES'],
  },
  {
    id: 'software_dev',
    order: 7,
    name: 'Développement logiciel avancé',
    description: 'Validation/formatage JSON, métriques structurelles et détection de risques basiques.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'economic_decision',
    order: 8,
    name: 'Intelligence économique et analyse décisionnelle',
    description: 'Matrice de décision multicritères pondérée (MCDA) transparente et reproductible.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'equipment_hardware',
    order: 9,
    name: 'Gestion des équipements et du matériel',
    description: 'Diagnostic matériel Infinix/Android/Termux (RAM, stockage, batterie, thermique).',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
  {
    id: 'energy',
    order: 10,
    name: 'Gestion énergétique',
    description: 'Dimensionnement solaire autonome, capacité batterie, puissance crête et marge onduleur.',
    requiresQwenForDeepAnalysis: false,
    permissions: [],
  },
];

export class OrionSpecializedDomainEngine {
  private readonly states = new Map<OrionSpecializedDomainId, OrionSpecializedDomainDescriptor>();

  constructor() {
    for (const def of DOMAIN_DEFINITIONS) {
      this.states.set(def.id, {
        ...def,
        state: 'IDLE',
        lastRunAtMillis: null,
        lastError: null,
        invocationCount: 0,
      });
    }
  }

  listDomains(): OrionSpecializedDomainDescriptor[] {
    return Array.from(this.states.values())
      .map((d) => ({ ...d }))
      .sort((a, b) => a.order - b.order);
  }

  getDomain(id: OrionSpecializedDomainId): OrionSpecializedDomainDescriptor | null {
    const found = this.states.get(id);
    return found ? { ...found } : null;
  }

  invoke(
    id: OrionSpecializedDomainId,
    input: Record<string, unknown>,
    ctx: OrionDomainContext = {}
  ): OrionDomainResult {
    const desc = this.states.get(id);
    if (!desc) {
      throw new Error(`Domaine spécialisé inconnu : ${id}`);
    }

    // Enforce permissions before activating the domain
    if (ctx.permissionGranted) {
      for (const perm of desc.permissions) {
        if (!ctx.permissionGranted(perm)) {
          return {
            domainId: id,
            domainName: desc.name,
            ok: false,
            summary: `Permission refusée pour le domaine « ${desc.name} » (${perm}).`,
            warnings: [],
            errorCode: 'PERMISSION_DENIED',
            requiresQwen: desc.requiresQwenForDeepAnalysis,
            deterministic: true,
            returnedToIdle: true,
          };
        }
      }
    }

    desc.state = 'ACTIVE';
    desc.invocationCount += 1;
    desc.lastRunAtMillis = Date.now();

    try {
      if (ctx.forceFail) {
        throw new Error('Panne isolée simulée dans le domaine spécialisé.');
      }

      let result: OrionDomainResult;
      switch (id) {
        case 'legal_intelligence':
          result = runLegalIntelligence(input);
          break;
        case 'agriculture_food':
          result = runAgricultureFood(input);
          break;
        case 'business_entrepreneurship':
          result = runBusinessEntrepreneurship(input);
          break;
        case 'sport_performance':
          result = runSportPerformance(input);
          break;
        case 'risk_continuity':
          result = runRiskContinuity(input, ctx);
          break;
        case 'collective_knowledge':
          result = runCollectiveKnowledge(input, ctx);
          break;
        case 'software_dev':
          result = runSoftwareDev(input);
          break;
        case 'economic_decision':
          result = runEconomicDecision(input);
          break;
        case 'equipment_hardware':
          result = runEquipmentHardware(input, ctx);
          break;
        case 'energy':
          result = runEnergySizing(input);
          break;
      }

      desc.lastError = result.ok ? null : result.errorCode ?? 'DOMAIN_ERROR';
      return { ...result, returnedToIdle: true };
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Erreur interne du domaine.';
      desc.lastError = message;
      return {
        domainId: id,
        domainName: desc.name,
        ok: false,
        summary: `Erreur isolée dans « ${desc.name} » : ${message}`,
        warnings: [],
        errorCode: 'DOMAIN_EXCEPTION',
        requiresQwen: desc.requiresQwenForDeepAnalysis,
        deterministic: true,
        returnedToIdle: true,
      };
    } finally {
      // Canonical ORION lifecycle: specialized domains return to IDLE immediately after execution.
      desc.state = 'IDLE';
    }
  }

  /**
   * Lightweight natural-language routing for deterministic specialized domain queries inside CORE.
   */
  tryHandleNaturalPrompt(message: string, ctx: OrionDomainContext = {}): OrionDomainResult | null {
    const lower = message.toLowerCase();

    // Solar / energy sizing: e.g. "dimensionnement solaire 600 Wh 2 jours 12V"
    if (/solaire|panneau|batterie|autonomie/.test(lower) && /\d+\s*wh/i.test(message)) {
      const whMatch = message.match(/(\d+(?:[.,]\d+)?)\s*wh/i);
      const daysMatch = message.match(/(\d+(?:[.,]\d+)?)\s*j(?:ours?)?\b/i);
      const voltMatch = message.match(/(\d+(?:[.,]\d+)?)\s*v\b/i);
      const sunMatch = message.match(/(\d+(?:[.,]\d+)?)\s*h(?:eures?)?\s*(?:de\s*)?soleil/i);
      if (whMatch) {
        return this.invoke(
          'energy',
          {
            dailyWh: Number(whMatch[1].replace(',', '.')),
            autonomyDays: daysMatch ? Number(daysMatch[1].replace(',', '.')) : 2,
            systemVoltage: voltMatch ? Number(voltMatch[1].replace(',', '.')) : 12,
            peakSunHours: sunMatch ? Number(sunMatch[1].replace(',', '.')) : 5,
          },
          ctx
        );
      }
    }

    // Hardware diagnostic prompt
    if (/(diagnostic|etat|état)\s+(mat[eé]riel|android|infinix|termux|appareil)/i.test(lower)) {
      return this.invoke('equipment_hardware', {}, ctx);
    }

    // Break-even prompt: "seuil rentabilité fixes 1000 prix 25 coût 10"
    if (/seuil\s+(?:de\s+)?rentabilit[eé]/i.test(lower)) {
      const fixedMatch = message.match(/fix(?:es?|e)\s*:?\s*(\d+(?:[.,]\d+)?)/i);
      const priceMatch = message.match(/prix\s*:?\s*(\d+(?:[.,]\d+)?)/i);
      const costMatch = message.match(/co[uû]t(?:\s+variable)?\s*:?\s*(\d+(?:[.,]\d+)?)/i);
      if (fixedMatch && priceMatch && costMatch) {
        return this.invoke(
          'business_entrepreneurship',
          {
            fixedCosts: Number(fixedMatch[1].replace(',', '.')),
            unitPrice: Number(priceMatch[1].replace(',', '.')),
            unitVariableCost: Number(costMatch[1].replace(',', '.')),
          },
          ctx
        );
      }
    }

    // JSON validation prompt
    const jsonMatch = message.match(/(?:valide|v[eé]rifie)\s+(?:ce\s+)?json\s*:?\s*(\{[\s\S]*\}|\[[\s\S]*\])/i);
    if (jsonMatch) {
      return this.invoke('software_dev', { mode: 'json', json: jsonMatch[1] }, ctx);
    }

    // Sleep tracking prompt: "sommeil 6, 7, 6.5, 8 heures"
    if (/sommeil/i.test(lower) && /\d/.test(lower)) {
      const nums = message.match(/\d+(?:[.,]\d+)?/g)?.map((s) => Number(s.replace(',', '.'))) ?? [];
      if (nums.length >= 2 && nums.every((n) => n >= 0 && n <= 24)) {
        return this.invoke('sport_performance', { sleepHours: nums }, ctx);
      }
    }

    // Agriculture prompt: "culture tomate 100 m2" / "irrigation maïs 50 m²"
    if (/(culture|irrigation|plantation|arrosage)/i.test(lower) && /\d+(?:[.,]\d+)?\s*m(?:2|²)/i.test(message)) {
      const areaMatch = message.match(/(\d+(?:[.,]\d+)?)\s*m(?:2|²)/i);
      const cropMatch = lower.match(/\b(tomate|ma[iï]s|riz|manioc|haricot|oignon)\b/);
      if (areaMatch) {
        return this.invoke(
          'agriculture_food',
          {
            crop: cropMatch ? cropMatch[1] : 'tomate',
            areaM2: Number(areaMatch[1].replace(',', '.')),
          },
          ctx
        );
      }
    }

    // Risk & continuity prompt: "risque probabilité 4 impact 5"
    if (/risque/i.test(lower) && /probabilit[eé]/i.test(lower) && /impact/i.test(lower)) {
      const pMatch = message.match(/probabilit[eé]\s*:?\s*(\d+)/i);
      const iMatch = message.match(/impact\s*:?\s*(\d+)/i);
      if (pMatch && iMatch) {
        return this.invoke(
          'risk_continuity',
          {
            name: message.slice(0, 80),
            likelihood: Number(pMatch[1]),
            impact: Number(iMatch[1]),
          },
          ctx
        );
      }
    }

    // Collective knowledge audit prompt
    if (/(audit|v[eé]rifie|doublons?)\s+(?:des\s+|de\s+la\s+|les\s+)?connaissances?/i.test(lower)) {
      return this.invoke('collective_knowledge', {}, ctx);
    }

    // Legal clause check prompt: "analyse clause : ..."
    const legalMatch = message.match(/(?:analyse|v[eé]rifie)\s+(?:cette\s+|la\s+)?clause\s*:?\s*(.+)/i);
    if (legalMatch && legalMatch[1].trim().length >= 8) {
      return this.invoke('legal_intelligence', { text: legalMatch[1].trim() }, ctx);
    }

    // Static code analysis prompt: "analyse code : ..."
    const codeMatch = message.match(/(?:analyse|audite|v[eé]rifie)\s+(?:ce\s+|le\s+)?code\s*:?\s*([\s\S]+)/i);
    if (codeMatch && codeMatch[1].trim().length >= 4) {
      return this.invoke('software_dev', { mode: 'static', code: codeMatch[1].trim() }, ctx);
    }

    // Weighted MCDA decision prompt: "compare options : Option A (8, 6); Option B (5, 9) poids 2, 1"
    if (/(?:compare|mcda|d[eé]cision\s+multicrit[eè]res?)/i.test(lower)) {
      const weightsMatch = message.match(/poids\s*:?\s*([0-9.,;\s]+)/i);
      const weights = weightsMatch
        ? weightsMatch[1]
            .split(/[;\s,]+/)
            .map((v) => Number(v.replace(',', '.')))
            .filter((n) => Number.isFinite(n) && n > 0)
        : [];
      const optionMatches = Array.from(message.matchAll(/([A-Za-zÀ-ÿ0-9_-]+(?:\s+[A-Za-zÀ-ÿ0-9_-]+)?)\s*\(([0-9.,;\s]+)\)/g));
      if (optionMatches.length >= 2) {
        const parsedOptions = optionMatches.map((m) => ({
          name: m[1].trim(),
          scores: m[2]
            .split(/[;\s]+|,(?=\s)/)
            .map((s) => Number(s.trim().replace(',', '.')))
            .filter((n) => Number.isFinite(n)),
        }));
        const scoreLen = parsedOptions[0].scores.length;
        if (scoreLen > 0 && parsedOptions.every((o) => o.scores.length === scoreLen)) {
          const criteria = Array.from({ length: scoreLen }, (_, idx) => ({
            name: `Critère ${idx + 1}`,
            weight: weights[idx] ?? 1,
          }));
          return this.invoke('economic_decision', { criteria, options: parsedOptions }, ctx);
        }
      }
    }

    return null;
  }
}
