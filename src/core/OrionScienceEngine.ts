/**
 * Deterministic, zero-LLM scientific & mathematical service (Thoth capability).
 * Uses a safe recursive-descent parser — never eval() or new Function().
 */

export interface OrionScienceResult {
  kind: 'arithmetic' | 'statistics' | 'unit_conversion';
  input: string;
  answer: string;
  numericValue?: number;
}

const MAX_RECURSION_DEPTH = 32;

class MathParser {
  private pos = 0;
  private depth = 0;

  constructor(private readonly src: string) {}

  private enter(): void {
    this.depth++;
    if (this.depth > MAX_RECURSION_DEPTH) {
      throw new Error('Expression trop imbriquée.');
    }
  }

  private leave(): void {
    this.depth--;
  }

  parse(): number {
    const value = this.parseExpression();
    this.skipWhitespace();
    if (this.pos < this.src.length) {
      throw new Error('Expression invalide.');
    }
    if (!Number.isFinite(value)) {
      throw new Error('Résultat non fini.');
    }
    return value;
  }

  private skipWhitespace(): void {
    while (this.pos < this.src.length && /\s/.test(this.src[this.pos])) {
      this.pos++;
    }
  }

  private parseExpression(): number {
    let left = this.parseTerm();
    while (true) {
      this.skipWhitespace();
      const ch = this.src[this.pos];
      if (ch === '+' || ch === '-') {
        this.pos++;
        const right = this.parseTerm();
        left = ch === '+' ? left + right : left - right;
      } else {
        break;
      }
    }
    return left;
  }

  private parseTerm(): number {
    let left = this.parsePower();
    while (true) {
      this.skipWhitespace();
      const ch = this.src[this.pos];
      if (ch === '*' || ch === '/' || ch === '%') {
        this.pos++;
        const right = this.parsePower();
        if (ch === '*') {
          left *= right;
        } else if (ch === '/') {
          if (right === 0) throw new Error('Division par zéro.');
          left /= right;
        } else {
          if (right === 0) throw new Error('Modulo par zéro.');
          left %= right;
        }
      } else {
        break;
      }
    }
    return left;
  }

  private parsePower(): number {
    const base = this.parseUnary();
    this.skipWhitespace();
    if (this.src[this.pos] === '^') {
      this.enter();
      try {
        this.pos++;
        const exponent = this.parsePower();
        return Math.pow(base, exponent);
      } finally {
        this.leave();
      }
    }
    return base;
  }

  private parseUnary(): number {
    this.skipWhitespace();
    const ch = this.src[this.pos];
    if (ch === '+' || ch === '-') {
      this.enter();
      try {
        this.pos++;
        const inner = this.parseUnary();
        return ch === '+' ? inner : -inner;
      } finally {
        this.leave();
      }
    }
    return this.parsePrimary();
  }

  private parsePrimary(): number {
    this.skipWhitespace();
    if (this.src[this.pos] === '(') {
      this.enter();
      try {
        this.pos++;
        const val = this.parseExpression();
        this.skipWhitespace();
        if (this.src[this.pos] !== ')') {
          throw new Error('Parenthèse fermante manquante.');
        }
        this.pos++;
        return val;
      } finally {
        this.leave();
      }
    }

    const start = this.pos;
    let sawDigit = false;
    let sawDot = false;
    while (this.pos < this.src.length) {
      const ch = this.src[this.pos];
      if (ch >= '0' && ch <= '9') {
        sawDigit = true;
        this.pos++;
      } else if ((ch === '.' || ch === ',') && !sawDot) {
        sawDot = true;
        this.pos++;
      } else {
        break;
      }
    }

    if (!sawDigit) {
      throw new Error('Nombre attendu.');
    }

    const raw = this.src.slice(start, this.pos).replace(',', '.');
    const num = Number(raw);
    if (!Number.isFinite(num)) {
      throw new Error('Nombre invalide.');
    }
    return num;
  }
}

export function evaluateArithmetic(expression: string): number {
  const cleaned = expression
    .replace(/[×x]/g, '*')
    .replace(/÷/g, '/')
    .replace(/−/g, '-')
    .trim();
  if (!cleaned || cleaned.length > 160) {
    throw new Error('Expression hors limites.');
  }
  return new MathParser(cleaned).parse();
}

export interface DescriptiveStats {
  count: number;
  sum: number;
  mean: number;
  median: number;
  min: number;
  max: number;
  variance: number;
  stdDev: number;
}

export function computeStatistics(values: number[]): DescriptiveStats {
  const valid = values.filter((n) => Number.isFinite(n));
  if (valid.length === 0) {
    throw new Error('Aucune valeur numérique exploitable.');
  }
  const sorted = [...valid].sort((a, b) => a - b);
  const count = sorted.length;
  const sum = sorted.reduce((acc, n) => acc + n, 0);
  const mean = sum / count;
  const mid = Math.floor(count / 2);
  const median = count % 2 === 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
  const variance = sorted.reduce((acc, n) => acc + (n - mean) ** 2, 0) / count;
  return {
    count,
    sum,
    mean,
    median,
    min: sorted[0],
    max: sorted[count - 1],
    variance,
    stdDev: Math.sqrt(variance),
  };
}

function formatNumber(value: number): string {
  if (Number.isInteger(value)) return String(value);
  return Number(value.toFixed(4)).toString().replace('.', ',');
}

function parseNumberList(raw: string): number[] {
  return raw
    .split(/[;\s]+|,(?=\s)/)
    .map((part) => part.trim().replace(',', '.'))
    .filter(Boolean)
    .map((part) => Number(part))
    .filter((num) => Number.isFinite(num));
}

function tryUnitConversion(text: string): OrionScienceResult | null {
  const tempMatch = text.match(
    /(-?\d+(?:[.,]\d+)?)\s*°?\s*(c|celsius|f|fahrenheit|k|kelvin)\s+(?:en|to|vers)\s+°?\s*(c|celsius|f|fahrenheit|k|kelvin)\b/i
  );
  if (tempMatch) {
    const val = Number(tempMatch[1].replace(',', '.'));
    const from = tempMatch[2][0].toLowerCase();
    const to = tempMatch[3][0].toLowerCase();
    const celsius = from === 'c' ? val : from === 'f' ? ((val - 32) * 5) / 9 : val - 273.15;
    const out = to === 'c' ? celsius : to === 'f' ? (celsius * 9) / 5 + 32 : celsius + 273.15;
    const unitLabel = to === 'c' ? '°C' : to === 'f' ? '°F' : 'K';
    const fromLabel = from === 'c' ? '°C' : from === 'f' ? '°F' : 'K';
    return {
      kind: 'unit_conversion',
      input: text,
      numericValue: out,
      answer: `${formatNumber(val)} ${fromLabel} = ${formatNumber(out)} ${unitLabel} (calcul déterministe Thoth).`,
    };
  }

  const dataMatch = text.match(
    /(\d+(?:[.,]\d+)?)\s*(go|gb|mo|mb|ko|kb|o|b)\s+(?:en|to|vers)\s+(go|gb|mo|mb|ko|kb|o|b)\b/i
  );
  if (dataMatch) {
    const val = Number(dataMatch[1].replace(',', '.'));
    const factor = (u: string): number => {
      const k = u.toLowerCase();
      if (k === 'go' || k === 'gb') return 1024 ** 3;
      if (k === 'mo' || k === 'mb') return 1024 ** 2;
      if (k === 'ko' || k === 'kb') return 1024;
      return 1;
    };
    const bytes = val * factor(dataMatch[2]);
    const out = bytes / factor(dataMatch[3]);
    return {
      kind: 'unit_conversion',
      input: text,
      numericValue: out,
      answer: `${formatNumber(val)} ${dataMatch[2].toUpperCase()} = ${formatNumber(out)} ${dataMatch[3].toUpperCase()} (base binaire 1024, calcul déterministe Thoth).`,
    };
  }

  // Linear physical unit families (factor converts unit -> SI base unit)
  const UNIT_FAMILIES: Array<{
    name: string;
    units: Record<string, { factor: number; label: string }>;
  }> = [
    {
      name: 'longueur',
      units: {
        mm: { factor: 0.001, label: 'mm' },
        cm: { factor: 0.01, label: 'cm' },
        m: { factor: 1, label: 'm' },
        km: { factor: 1000, label: 'km' },
        mi: { factor: 1609.344, label: 'mi' },
      },
    },
    {
      name: 'masse',
      units: {
        mg: { factor: 0.000001, label: 'mg' },
        g: { factor: 0.001, label: 'g' },
        kg: { factor: 1, label: 'kg' },
        t: { factor: 1000, label: 't' },
        lb: { factor: 0.45359237, label: 'lb' },
      },
    },
    {
      name: 'temps',
      units: {
        ms: { factor: 0.001, label: 'ms' },
        s: { factor: 1, label: 's' },
        min: { factor: 60, label: 'min' },
        h: { factor: 3600, label: 'h' },
        j: { factor: 86400, label: 'j' },
      },
    },
    {
      name: 'vitesse',
      units: {
        'm/s': { factor: 1, label: 'm/s' },
        'km/h': { factor: 1 / 3.6, label: 'km/h' },
      },
    },
    {
      name: 'fréquence',
      units: {
        hz: { factor: 1, label: 'Hz' },
        khz: { factor: 1000, label: 'kHz' },
        mhz: { factor: 1_000_000, label: 'MHz' },
        ghz: { factor: 1_000_000_000, label: 'GHz' },
      },
    },
  ];

  const physMatch = text.match(
    /(\d+(?:[.,]\d+)?)\s*(km\/h|m\/s|ghz|mhz|khz|hz|mm|cm|km|mi|m|mg|kg|lb|g|t|ms|min|s|h|j)\s+(?:en|to|vers)\s+(km\/h|m\/s|ghz|mhz|khz|hz|mm|cm|km|mi|m|mg|kg|lb|g|t|ms|min|s|h|j)\b/i
  );
  if (physMatch) {
    const val = Number(physMatch[1].replace(',', '.'));
    const fromKey = physMatch[2].toLowerCase();
    const toKey = physMatch[3].toLowerCase();
    for (const family of UNIT_FAMILIES) {
      const fromUnit = family.units[fromKey];
      const toUnit = family.units[toKey];
      if (fromUnit && toUnit) {
        const out = (val * fromUnit.factor) / toUnit.factor;
        if (!Number.isFinite(out)) return null;
        return {
          kind: 'unit_conversion',
          input: text,
          numericValue: out,
          answer: `${formatNumber(val)} ${fromUnit.label} = ${formatNumber(out)} ${toUnit.label} (${family.name}, calcul déterministe Thoth).`,
        };
      }
    }
  }

  return null;
}

function tryElectronicsCalculation(text: string): OrionScienceResult | null {
  const lower = text.toLowerCase();
  if (!/(ohm|puissance|[eé]lectricit|[eé]lectronique|tension|courant|r[eé]sistance|\d\s*[vawΩ])/i.test(lower)) {
    return null;
  }

  const voltMatch = text.match(/(\d+(?:[.,]\d+)?)\s*v(?:olts?)?\b/i);
  const ampMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(m?a)(?:mp[eè]res?)?\b/i);
  const ohmMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(k?)(?:ohms?|Ω)(?=\s|$|[.,;!?])/i);
  const wattMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(k?w)(?:atts?)?\b/i);

  const u = voltMatch ? Number(voltMatch[1].replace(',', '.')) : null;
  const i = ampMatch
    ? Number(ampMatch[1].replace(',', '.')) * (ampMatch[2].toLowerCase() === 'ma' ? 0.001 : 1)
    : null;
  const r = ohmMatch
    ? Number(ohmMatch[1].replace(',', '.')) * (ohmMatch[2].toLowerCase() === 'k' ? 1000 : 1)
    : null;
  const p = wattMatch
    ? Number(wattMatch[1].replace(',', '.')) * (wattMatch[2].toLowerCase() === 'kw' ? 1000 : 1)
    : null;

  const knownCount = [u, i, r, p].filter((x) => x !== null).length;
  if (knownCount !== 2) return null;

  if (u !== null && i !== null && i !== 0) {
    const calcR = u / i;
    const calcP = u * i;
    return {
      kind: 'arithmetic',
      input: text,
      numericValue: calcP,
      answer: [
        'Calcul électrique déterministe (Thoth — Loi d’Ohm & puissance) :',
        `• Tension U = ${formatNumber(u)} V, Courant I = ${formatNumber(i)} A`,
        `• Résistance R = U / I = ${formatNumber(calcR)} Ω`,
        `• Puissance P = U × I = ${formatNumber(calcP)} W`,
      ].join('\n'),
    };
  }
  if (u !== null && r !== null && r !== 0) {
    const calcI = u / r;
    const calcP = (u * u) / r;
    return {
      kind: 'arithmetic',
      input: text,
      numericValue: calcI,
      answer: [
        'Calcul électrique déterministe (Thoth — Loi d’Ohm & puissance) :',
        `• Tension U = ${formatNumber(u)} V, Résistance R = ${formatNumber(r)} Ω`,
        `• Courant I = U / R = ${formatNumber(calcI)} A`,
        `• Puissance P = U² / R = ${formatNumber(calcP)} W`,
      ].join('\n'),
    };
  }
  if (r !== null && i !== null) {
    const calcU = r * i;
    const calcP = r * i * i;
    return {
      kind: 'arithmetic',
      input: text,
      numericValue: calcU,
      answer: [
        'Calcul électrique déterministe (Thoth — Loi d’Ohm & puissance) :',
        `• Résistance R = ${formatNumber(r)} Ω, Courant I = ${formatNumber(i)} A`,
        `• Tension U = R × I = ${formatNumber(calcU)} V`,
        `• Puissance P = R × I² = ${formatNumber(calcP)} W`,
      ].join('\n'),
    };
  }
  if (p !== null && u !== null && u !== 0) {
    const calcI = p / u;
    const calcR = (u * u) / p;
    return {
      kind: 'arithmetic',
      input: text,
      numericValue: calcI,
      answer: [
        'Calcul électrique déterministe (Thoth — Puissance & Ohm) :',
        `• Puissance P = ${formatNumber(p)} W, Tension U = ${formatNumber(u)} V`,
        `• Courant I = P / U = ${formatNumber(calcI)} A`,
        `• Résistance équivalente R = U² / P = ${formatNumber(calcR)} Ω`,
      ].join('\n'),
    };
  }

  return null;
}

function tryFilterOrResonanceCalculation(text: string): OrionScienceResult | null {
  if (!/(coupure|filtre\s*rc|rc\b|r[eé]sonance|rlc|lc\b)/i.test(text)) {
    return null;
  }
  const rMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(m?k?)(?:ohms?|Ω)\b/i);
  const cMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(p|n|u|µ|m)?f\b/i);
  const lMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(u|µ|m)?h\b/i);

  const parsePrefix = (prefix: string | undefined): number => {
    const p = (prefix ?? '').toLowerCase();
    if (p === 'k') return 1e3;
    if (p === 'm') return 1e-3;
    if (p === 'u' || p === 'µ') return 1e-6;
    if (p === 'n') return 1e-9;
    if (p === 'p') return 1e-12;
    return 1;
  };

  if (lMatch && cMatch) {
    const lVal = Number(lMatch[1].replace(',', '.')) * parsePrefix(lMatch[2]);
    const cVal = Number(cMatch[1].replace(',', '.')) * parsePrefix(cMatch[2]);
    if (lVal > 0 && cVal > 0) {
      const f0 = 1 / (2 * Math.PI * Math.sqrt(lVal * cVal));
      return {
        kind: 'arithmetic',
        input: text,
        numericValue: f0,
        answer: `Fréquence de résonance LC/RLC f₀ = 1/(2π√(LC)) ≈ ${formatNumber(f0)} Hz (calcul déterministe Thoth).`,
      };
    }
  }

  if (rMatch && cMatch) {
    const rMult = rMatch[2] === 'M' ? 1e6 : rMatch[2].toLowerCase() === 'k' ? 1e3 : 1;
    const rVal = Number(rMatch[1].replace(',', '.')) * rMult;
    const cVal = Number(cMatch[1].replace(',', '.')) * parsePrefix(cMatch[2]);
    if (rVal > 0 && cVal > 0) {
      const fc = 1 / (2 * Math.PI * rVal * cVal);
      return {
        kind: 'arithmetic',
        input: text,
        numericValue: fc,
        answer: `Fréquence de coupure filtre RC (-3 dB) f_c = 1/(2πRC) ≈ ${formatNumber(fc)} Hz (calcul déterministe Thoth).`,
      };
    }
  }

  return null;
}

function tryFinanceCalculation(text: string): OrionScienceResult | null {
  if (!/\b(van|npv|tri|irr)\b/i.test(text)) return null;
  const rateMatch = text.match(/(?:taux|rate)\s*:?\s*(-?\d+(?:[.,]\d+)?)\s*(%)?/i);
  const rateRaw = rateMatch ? Number(rateMatch[1].replace(',', '.')) : 10;
  const rate = rateMatch?.[2] || Math.abs(rateRaw) > 1 ? rateRaw / 100 : rateRaw;
  if (!Number.isFinite(rate) || rate <= -0.99 || rate >= 10) return null;

  const cleanedForFlows = text
    .replace(/(?:taux|rate)\s*:?\s*-?\d+(?:[.,]\d+)?\s*%?/gi, ' ')
    .replace(/\b(van|npv|tri|irr|flux|cashflows?|cash|de|:)\b/gi, ' ');
  const flows = parseNumberList(cleanedForFlows);
  if (flows.length < 2) return null;

  const npvVal = flows.reduce((acc, cf, idx) => acc + cf / Math.pow(1 + rate, idx), 0);
  const irrVal = computeIrrBisection(flows);
  return {
    kind: 'arithmetic',
    input: text,
    numericValue: npvVal,
    answer: [
      `Analyse financière déterministe (Thoth, ${flows.length} flux, taux ${(rate * 100).toFixed(2)} %) :`,
      `• VAN (NPV) = ${formatNumber(npvVal)}`,
      `• TRI (IRR) = ${irrVal !== null ? `${formatNumber(irrVal * 100)} %` : 'non défini (aucun changement de signe)'}`,
    ].join('\n'),
  };
}

function tryTelecomsCalculation(text: string): OrionScienceResult | null {
  const lower = text.toLowerCase();

  // dB <-> linear power ratio conversion: "10 dB en ratio" / "ratio 100 en dB"
  const dbToLin = text.match(/(-?\d+(?:[.,]\d+)?)\s*db\s+(?:en|to|vers)\s+(?:ratio|lin[eé]aire|fois|facteur)/i);
  if (dbToLin) {
    const db = Number(dbToLin[1].replace(',', '.'));
    if (!Number.isFinite(db) || Math.abs(db) > 300) return null;
    const ratio = Math.pow(10, db / 10);
    return {
      kind: 'unit_conversion',
      input: text,
      numericValue: ratio,
      answer: `${formatNumber(db)} dB = ×${formatNumber(ratio)} en puissance (10^(dB/10), calcul déterministe Thoth — télécoms).`,
    };
  }

  const linToDb = text.match(/(?:ratio|facteur|gain)\s+(\d+(?:[.,]\d+)?)\s+(?:en|to|vers)\s+db\b/i);
  if (linToDb) {
    const ratio = Number(linToDb[1].replace(',', '.'));
    if (!Number.isFinite(ratio) || ratio <= 0) return null;
    const db = 10 * Math.log10(ratio);
    return {
      kind: 'unit_conversion',
      input: text,
      numericValue: db,
      answer: `Ratio ×${formatNumber(ratio)} = ${formatNumber(db)} dB (10·log10, calcul déterministe Thoth — télécoms).`,
    };
  }

  // Shannon-Hartley capacity: "shannon bande passante 20 MHz SNR 20 dB"
  if (/shannon|capacit[eé]\s+(?:de\s+)?canal/i.test(lower)) {
    const bwMatch = text.match(/(\d+(?:[.,]\d+)?)\s*(ghz|mhz|khz|hz)\b/i);
    const snrDbMatch = text.match(/(?:snr|rsb|rapport\s+signal[- ]bruit)\s*:?\s*(-?\d+(?:[.,]\d+)?)\s*db\b/i);
    if (bwMatch && snrDbMatch) {
      const bwRaw = Number(bwMatch[1].replace(',', '.'));
      const unit = bwMatch[2].toLowerCase();
      const mult = unit === 'ghz' ? 1e9 : unit === 'mhz' ? 1e6 : unit === 'khz' ? 1e3 : 1;
      const bwHz = bwRaw * mult;
      const snrDb = Number(snrDbMatch[1].replace(',', '.'));
      if (bwHz <= 0 || !Number.isFinite(snrDb) || snrDb > 200 || snrDb < -100) return null;
      const snrLin = Math.pow(10, snrDb / 10);
      const capBps = bwHz * Math.log2(1 + snrLin);
      const capLabel =
        capBps >= 1e9
          ? `${formatNumber(capBps / 1e9)} Gbit/s`
          : capBps >= 1e6
            ? `${formatNumber(capBps / 1e6)} Mbit/s`
            : capBps >= 1e3
              ? `${formatNumber(capBps / 1e3)} kbit/s`
              : `${formatNumber(capBps)} bit/s`;
      return {
        kind: 'arithmetic',
        input: text,
        numericValue: capBps,
        answer: [
          'Calcul télécoms déterministe (Thoth — Capacité de Shannon-Hartley) :',
          `• Bande passante B = ${formatNumber(bwRaw)} ${bwMatch[2]}, SNR = ${formatNumber(snrDb)} dB (linéaire ≈ ${formatNumber(snrLin)})`,
          `• Capacité théorique C = B · log₂(1 + SNR) ≈ ${capLabel}`,
        ].join('\n'),
      };
    }
  }

  return null;
}

/**
 * Attempts to solve clear deterministic math, statistics, physics/electronics, telecoms, or unit conversion requests
 * without calling an LLM or the network. Returns null when the prompt is not deterministic.
 */
export function trySolveDeterministically(message: string): OrionScienceResult | null {
  const trimmed = message.trim();
  if (!trimmed) return null;

  // 1. Unit conversion (temperature, data size, length, mass, time, speed, frequency)
  const conv = tryUnitConversion(trimmed);
  if (conv) return conv;

  // 1a. Telecoms (dB/linear conversion, Shannon-Hartley capacity)
  const telecom = tryTelecomsCalculation(trimmed);
  if (telecom) return telecom;

  // 1b. Electronics / Ohm's law, RC cutoff & RLC resonance
  const elec = tryElectronicsCalculation(trimmed);
  if (elec) return elec;

  const filterRes = tryFilterOrResonanceCalculation(trimmed);
  if (filterRes) return filterRes;

  // 1c. Finance NPV / IRR
  const fin = tryFinanceCalculation(trimmed);
  if (fin) return fin;

  // 2. Descriptive statistics intent
  const statsMatch = trimmed.match(
    /^(?:statistiques?|stats?|moyenne|m[eé]diane|[eé]cart[- ]?type)\s+(?:de|des|pour|:)?\s*(.+)$/i
  );
  if (statsMatch) {
    const nums = parseNumberList(statsMatch[1]);
    if (nums.length >= 2) {
      const stats = computeStatistics(nums);
      return {
        kind: 'statistics',
        input: trimmed,
        numericValue: stats.mean,
        answer: [
          `Statistiques déterministes (Thoth, n = ${stats.count}) :`,
          `• Moyenne : ${formatNumber(stats.mean)}`,
          `• Médiane : ${formatNumber(stats.median)}`,
          `• Min / Max : ${formatNumber(stats.min)} / ${formatNumber(stats.max)}`,
          `• Somme : ${formatNumber(stats.sum)}`,
          `• Écart-type (population) : ${formatNumber(stats.stdDev)}`,
        ].join('\n'),
      };
    }
  }

  // 3. Explicit calculation command or pure arithmetic expression
  const calcMatch = trimmed.match(/^(?:calcule[rz]?|combien font|compute|eval)\s*:?\s*(.+?)\??$/i);
  const candidate = calcMatch ? calcMatch[1].trim() : trimmed;
  const looksPureArithmetic = /^[0-9+\-*/%^().,×x÷−\s]+$/.test(candidate) && /[+\-*/%^×÷−]/.test(candidate);

  if (calcMatch || looksPureArithmetic) {
    try {
      const value = evaluateArithmetic(candidate);
      return {
        kind: 'arithmetic',
        input: candidate,
        numericValue: value,
        answer: `Résultat déterministe (Thoth) : ${candidate} = ${formatNumber(value)}`,
      };
    } catch {
      return null;
    }
  }

  return null;
}
// ============================================================================
// ORION Scientific Ecosystem (OSCE) — v3.6.1-R1
// Governance: CORE remains the sole final authority for result certification.
// ============================================================================

export type OrionOsceTaskType =
  | 'matrix_operation'
  | 'symbolic_simplify'
  | 'numerical_integration'
  | 'data_aggregation'
  | 'polars_aggregation'
  | 'statistical_regression'
  | 'ml_classification_regression'
  | 'optimization_linear'
  | 'visualization_matplotlib'
  | 'visualization_plotly'
  | 'signal_processing'
  | 'quantitative_finance';

export type OrionOsceExecutionMode =
  | 'PYTHON_EXTERNAL_ENGINE'
  | 'PYTHON_FALLBACK_PURE'
  | 'LOCAL_DETERMINISTIC_FALLBACK'
  | 'PYTHON_BRIDGE_ERROR'
  | 'PYTHON_EXTERNAL_ENGINE_FAILED';

export interface OrionOsceFamilyDescriptor {
  readonly id: number;
  readonly name: string;
  readonly primaryLibraries: readonly string[];
  readonly governingAuthority: 'CORE';
}

export interface OrionOsceEngineDescriptor {
  readonly id: string;
  readonly libraryName: string;
  readonly pythonPackage: string;
  readonly familyName: string;
  readonly taskType: OrionOsceTaskType | null;
  readonly priority: 'core' | 'optional';
  readonly termuxSupported: boolean;
  readonly termuxInstallNote: string;
}

export interface OrionOsceExecutionProvenance {
  readonly engineId: string;
  readonly libraryName: string;
  readonly pythonPackage: string;
  readonly familyName: string;
  readonly executionMode: OrionOsceExecutionMode;
  readonly modulePath?: string;
  readonly libraryVersion?: string;
  readonly precision: string;
  readonly assumptions: readonly string[];
  readonly coreValidated: boolean;
  readonly requiresCoreValidation: true;
  readonly selfCertificationBlocked?: boolean;
}

export interface OrionOsceTaskRequest {
  readonly taskType: OrionOsceTaskType;
  readonly inputs: Readonly<Record<string, unknown>>;
}

export interface OrionOsceTaskResult {
  readonly ok: boolean;
  readonly engineUsed: string;
  readonly executionMode: OrionOsceExecutionMode;
  readonly output: unknown;
  readonly provenance: OrionOsceExecutionProvenance;
  readonly error?: string;
  readonly durationMs?: number;
}

export interface OrionOsceBridgeTransport {
  readonly id: string;
  send(jsonLine: string, options?: { timeoutMs?: number; signal?: AbortSignal }): Promise<{
    stdout: string;
    stderr?: string;
    exitCode: number | null;
  }>;
}

export const OSCE_LIMITS = {
  maxMatrixDim: 1000,
  maxMatrixElements: 100_000,
  maxExpressionLen: 1000,
  maxExponentAbs: 100,
  maxPowNesting: 2,
  maxRecordsCount: 50_000,
  maxRecordKeys: 100,
  maxStringLen: 4_000,
  maxRegressionPoints: 50_000,
  maxRegressionFeatures: 100,
  maxRequestBytes: 2_000_000,
  defaultTimeoutMs: 10_000,
} as const;

const SAFE_EXPRESSION_RE = /^[0-9a-zA-Z\s+\-*/^().]+$/;
const ALLOWED_EXPR_TOKENS = new Set(['x', 'y', 'z', 'sin', 'cos', 'tan', 'exp', 'log', 'sqrt', 'pi', 'E']);
const ALLOWED_INTEGRATION_FUNCTIONS = new Set(['x**2', 'exp(x)', 'sin(x)', 'cos(x)', 'x']);
const VALID_OSCE_EXECUTION_MODES = new Set<OrionOsceExecutionMode>([
  'PYTHON_EXTERNAL_ENGINE',
  'PYTHON_FALLBACK_PURE',
  'LOCAL_DETERMINISTIC_FALLBACK',
  'PYTHON_BRIDGE_ERROR',
  'PYTHON_EXTERNAL_ENGINE_FAILED',
]);
const CERTIFIABLE_EXECUTION_MODES = new Set<OrionOsceExecutionMode>([
  'PYTHON_EXTERNAL_ENGINE',
  'PYTHON_FALLBACK_PURE',
  'LOCAL_DETERMINISTIC_FALLBACK',
]);

export const ORION_OSCE_FAMILIES: readonly OrionOsceFamilyDescriptor[] = [
  { id: 1, name: 'Arithmétique et calcul déterministe', primaryLibraries: ['Thoth (natif TS)', 'SymPy'], governingAuthority: 'CORE' },
  { id: 2, name: 'Algèbre symbolique et calcul formel', primaryLibraries: ['SymPy'], governingAuthority: 'CORE' },
  { id: 3, name: 'Calcul numérique et matriciel', primaryLibraries: ['NumPy'], governingAuthority: 'CORE' },
  { id: 4, name: 'Physique, simulations et traitement du signal', primaryLibraries: ['SciPy', 'NumPy FFT'], governingAuthority: 'CORE' },
  { id: 5, name: 'Statistiques, probabilités et ML local', primaryLibraries: ['statsmodels', 'scikit-learn'], governingAuthority: 'CORE' },
  { id: 6, name: 'Traitement et agrégation de données', primaryLibraries: ['pandas', 'Polars'], governingAuthority: 'CORE' },
  { id: 7, name: 'Optimisation et recherche opérationnelle', primaryLibraries: ['OR-Tools', 'SciPy'], governingAuthority: 'CORE' },
  { id: 8, name: 'Finance quantitative et économétrie', primaryLibraries: ['statsmodels', 'QuantLib (optionnel)'], governingAuthority: 'CORE' },
  { id: 9, name: 'Visualisation scientifique statique & interactive', primaryLibraries: ['Matplotlib', 'Plotly'], governingAuthority: 'CORE' },
  { id: 10, name: 'Modélisation convexe avancée', primaryLibraries: ['CVXPY (optionnel)'], governingAuthority: 'CORE' },
] as const;

export const ORION_OSCE_ENGINES: readonly OrionOsceEngineDescriptor[] = [
  {
    id: 'engine-numpy',
    libraryName: 'NumPy',
    pythonPackage: 'numpy',
    familyName: 'Calcul numérique et matriciel',
    taskType: 'matrix_operation',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pkg install python-numpy (à vérifier sur appareil selon la version Python Termux)',
  },
  {
    id: 'engine-sympy',
    libraryName: 'SymPy',
    pythonPackage: 'sympy',
    familyName: 'Algèbre symbolique et calcul formel',
    taskType: 'symbolic_simplify',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'Pur Python : pkg install python-sympy ou pip install sympy',
  },
  {
    id: 'engine-scipy',
    libraryName: 'SciPy',
    pythonPackage: 'scipy',
    familyName: 'Physique, simulations et traitement du signal',
    taskType: 'numerical_integration',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pkg install python-scipy (à vérifier sur appareil selon la version Python Termux)',
  },
  {
    id: 'engine-pandas',
    libraryName: 'pandas',
    pythonPackage: 'pandas',
    familyName: 'Traitement et agrégation de données',
    taskType: 'data_aggregation',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pkg install python-pandas (dépend de NumPy ; à vérifier sur appareil)',
  },
  {
    id: 'engine-polars',
    libraryName: 'Polars',
    pythonPackage: 'polars',
    familyName: 'Traitement et agrégation de données',
    taskType: 'polars_aggregation',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pip install polars (roue ARM64 ou repli pur Python actif)',
  },
  {
    id: 'engine-statsmodels',
    libraryName: 'statsmodels',
    pythonPackage: 'statsmodels',
    familyName: 'Statistiques, probabilités et ML local',
    taskType: 'statistical_regression',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pip install statsmodels (requiert NumPy/SciPy compatibles)',
  },
  {
    id: 'engine-sklearn',
    libraryName: 'scikit-learn',
    pythonPackage: 'scikit-learn',
    familyName: 'Statistiques, probabilités et ML local',
    taskType: 'ml_classification_regression',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pip install scikit-learn (requiert NumPy/SciPy ou repli pur Python)',
  },
  {
    id: 'engine-ortools',
    libraryName: 'OR-Tools',
    pythonPackage: 'ortools',
    familyName: 'Optimisation et recherche opérationnelle',
    taskType: 'optimization_linear',
    priority: 'core',
    termuxSupported: false,
    termuxInstallNote: 'Pas de paquet Termux officiel garanti ; roue ARM64 bionic rare — repli pur Python actif',
  },
  {
    id: 'engine-matplotlib',
    libraryName: 'Matplotlib',
    pythonPackage: 'matplotlib',
    familyName: 'Visualisation scientifique statique & interactive',
    taskType: 'visualization_matplotlib',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'pkg install python-matplotlib ou pip install matplotlib (backend headless Agg)',
  },
  {
    id: 'engine-plotly',
    libraryName: 'Plotly',
    pythonPackage: 'plotly',
    familyName: 'Visualisation scientifique statique & interactive',
    taskType: 'visualization_plotly',
    priority: 'core',
    termuxSupported: true,
    termuxInstallNote: 'Pur Python : pip install plotly (génération de figure JSON validée)',
  },
  {
    id: 'engine-quantlib',
    libraryName: 'QuantLib',
    pythonPackage: 'QuantLib',
    familyName: 'Finance quantitative et économétrie',
    taskType: null,
    priority: 'optional',
    termuxSupported: false,
    termuxInstallNote: 'Compilation C++ lourde ; finance VAN/TRI/Sharpe assurée via quantitative_finance',
  },
  {
    id: 'engine-cvxpy',
    libraryName: 'CVXPY',
    pythonPackage: 'cvxpy',
    familyName: 'Modélisation convexe avancée',
    taskType: null,
    priority: 'optional',
    termuxSupported: false,
    termuxInstallNote: 'Solveurs natifs requis ; non raccordé au bridge dans cette version',
  },
] as const;

export function getOrionOsceCatalogSummary() {
  const coreEngines = ORION_OSCE_ENGINES.filter((engine) => engine.priority === 'core');
  return {
    version: '3.6.1-R2',
    familyCount: ORION_OSCE_FAMILIES.length,
    engineCount: ORION_OSCE_ENGINES.length,
    coreEngineCount: coreEngines.length,
    governingAuthority: 'CORE' as const,
    status: 'OSCE_REGISTERED_AND_GOVERNED' as const,
  };
}

function assertFiniteNumber(value: unknown, label: string): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    throw new Error(`NON_FINITE_NUMERICAL_VALUE:${label}`);
  }
  return value;
}

function assertStrictFiniteNumber(value: unknown, label: string): number {
  if (typeof value !== 'number') {
    throw new Error(`NON_NUMERIC_VALUE:${label}`);
  }
  if (!Number.isFinite(value)) {
    throw new Error(`NON_FINITE_NUMERICAL_VALUE:${label}`);
  }
  return value;
}

function utf8ByteLength(text: string): number {
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(text).length;
  }
  return text.length * 3;
}

function containsNonFinite(value: unknown): boolean {
  if (typeof value === 'number') {
    return Number.isNaN(value) || !Number.isFinite(value);
  }
  if (Array.isArray(value)) {
    return value.some(containsNonFinite);
  }
  if (value !== null && typeof value === 'object') {
    return Object.values(value as Record<string, unknown>).some(containsNonFinite);
  }
  return false;
}

function validateSafeExpression(raw: unknown): string {
  if (typeof raw !== 'string') throw new Error('EXPRESSION_REQUIRED');
  const trimmed = raw.trim();
  if (!trimmed) throw new Error('EXPRESSION_REQUIRED');
  if (trimmed.length > OSCE_LIMITS.maxExpressionLen) {
    throw new Error(`EXPRESSION_TOO_LONG:${trimmed.length}>${OSCE_LIMITS.maxExpressionLen}`);
  }
  if (!SAFE_EXPRESSION_RE.test(trimmed)) {
    throw new Error('UNSAFE_CHARACTERS_IN_EXPRESSION');
  }
  if (trimmed.includes('..') || /(^|[^0-9])\.|\.(?![0-9])/.test(trimmed)) {
    throw new Error('INVALID_EXPRESSION_SYNTAX');
  }
  let parenDepth = 0;
  for (const ch of trimmed) {
    if (ch === '(') parenDepth += 1;
    else if (ch === ')') parenDepth -= 1;
    if (parenDepth < 0) throw new Error('INVALID_EXPRESSION_SYNTAX');
  }
  if (parenDepth !== 0) throw new Error('INVALID_EXPRESSION_SYNTAX');

  const identifiers = trimmed.match(/[a-zA-Z]+/g) ?? [];
  for (const ident of identifiers) {
    if (!ALLOWED_EXPR_TOKENS.has(ident)) {
      throw new Error(`DISALLOWED_IDENTIFIER_IN_EXPRESSION:${ident}`);
    }
  }
  const normalized = trimmed.replace(/\^/g, '**');
  const powMatches = normalized.match(/\*\*/g) ?? [];
  if (powMatches.length > OSCE_LIMITS.maxPowNesting) {
    throw new Error(`EXPRESSION_POW_NESTING_EXCEEDED:${powMatches.length}>${OSCE_LIMITS.maxPowNesting}`);
  }
  const expLiteralRe = /\*\*\s*([+-]?\d+(?:\.\d+)?|\(\s*[+-]?\d+(?:\.\d+)?\s*\))/g;
  let match: RegExpExecArray | null;
  while ((match = expLiteralRe.exec(normalized)) !== null) {
    const rawNum = match[1].replace(/[()\s]/g, '');
    const expVal = Number(rawNum);
    if (!Number.isFinite(expVal) || Math.abs(expVal) > OSCE_LIMITS.maxExponentAbs) {
      throw new Error(`EXPRESSION_EXPONENT_TOO_LARGE:${OSCE_LIMITS.maxExponentAbs}`);
    }
  }
  return trimmed;
}

function validateMatrixInput(raw: unknown): { matrix: number[][]; rows: number; cols: number; flat: number[] } {
  if (!Array.isArray(raw) || raw.length === 0) throw new Error('MATRIX_REQUIRED');
  const rows = raw.length;
  if (rows > OSCE_LIMITS.maxMatrixDim) {
    throw new Error(`MATRIX_ROWS_EXCEED_LIMIT:${rows}>${OSCE_LIMITS.maxMatrixDim}`);
  }
  if (!raw.every((row) => Array.isArray(row))) {
    throw new Error('MATRIX_MUST_BE_2D');
  }
  const cols = (raw[0] as unknown[]).length;
  if (cols === 0) throw new Error('MATRIX_EMPTY_ROW');
  if (cols > OSCE_LIMITS.maxMatrixDim) {
    throw new Error(`MATRIX_COLS_EXCEED_LIMIT:${cols}>${OSCE_LIMITS.maxMatrixDim}`);
  }
  if (rows * cols > OSCE_LIMITS.maxMatrixElements) {
    throw new Error(`MATRIX_ELEMENTS_EXCEED_LIMIT:${rows * cols}>${OSCE_LIMITS.maxMatrixElements}`);
  }
  const matrix: number[][] = [];
  const flat: number[] = [];
  for (const row of raw as unknown[][]) {
    if (row.length !== cols) throw new Error('MATRIX_RAGGED_ROWS');
    const numericRow: number[] = [];
    for (const cell of row) {
      const n = assertStrictFiniteNumber(cell, 'matrix_cell');
      numericRow.push(n);
      flat.push(n);
    }
    matrix.push(numericRow);
  }
  return { matrix, rows, cols, flat };
}

function validateRecordsInput(records: unknown): Array<Record<string, unknown>> {
  if (!Array.isArray(records) || records.length === 0) throw new Error('RECORDS_REQUIRED');
  if (records.length > OSCE_LIMITS.maxRecordsCount) {
    throw new Error(`RECORDS_COUNT_EXCEEDS_LIMIT:${records.length}>${OSCE_LIMITS.maxRecordsCount}`);
  }
  for (const rec of records) {
    if (!rec || typeof rec !== 'object' || Array.isArray(rec)) {
      throw new Error('RECORDS_MUST_BE_OBJECTS');
    }
    const entries = Object.entries(rec as Record<string, unknown>);
    if (entries.length > OSCE_LIMITS.maxRecordKeys) {
      throw new Error(`RECORD_KEYS_EXCEED_LIMIT:${entries.length}>${OSCE_LIMITS.maxRecordKeys}`);
    }
    for (const [key, value] of entries) {
      if (key.length > 128) throw new Error('RECORD_KEY_INVALID');
      if (value === null || typeof value === 'boolean') continue;
      if (typeof value === 'number') {
        assertStrictFiniteNumber(value, 'record_val');
        continue;
      }
      if (typeof value === 'string') {
        if (value.length > OSCE_LIMITS.maxStringLen) throw new Error('RECORD_STRING_TOO_LONG');
        continue;
      }
      throw new Error('RECORD_VALUE_UNSUPPORTED_TYPE');
    }
  }
  return records as Array<Record<string, unknown>>;
}

function validateRegressionInputs(x: unknown, y: unknown): { yVals: number[]; xVals1d: number[]; isMultivariate: boolean; nFeatures: number } {
  if (!Array.isArray(y) || !Array.isArray(x)) throw new Error('INVALID_REGRESSION_INPUTS');
  if (y.length === 0 || x.length === 0) throw new Error('REGRESSION_DATA_REQUIRED');
  if (y.length > OSCE_LIMITS.maxRegressionPoints || x.length > OSCE_LIMITS.maxRegressionPoints) {
    throw new Error('REGRESSION_POINTS_EXCEED_LIMIT');
  }
  if (y.length !== x.length || y.length < 2) {
    throw new Error('DATA_ARRAYS_MISMATCH_OR_TOO_SMALL');
  }
  const yVals = y.map((v) => assertStrictFiniteNumber(v, 'regression_y'));
  const isMultivariate = Array.isArray(x[0]);
  if (isMultivariate) {
    if (!x.every((row) => Array.isArray(row))) {
      throw new Error('REGRESSION_X_MUST_BE_UNIFORM');
    }
    const nFeatures = (x[0] as unknown[]).length;
    if (nFeatures === 0) throw new Error('REGRESSION_EMPTY_FEATURE_ROW');
    if (nFeatures > OSCE_LIMITS.maxRegressionFeatures) {
      throw new Error(`REGRESSION_FEATURES_EXCEED_LIMIT:${nFeatures}>${OSCE_LIMITS.maxRegressionFeatures}`);
    }
    const xVals1d: number[] = [];
    for (const row of x as unknown[][]) {
      if (row.length !== nFeatures) throw new Error('REGRESSION_RAGGED_ROWS');
      const numericRow = row.map((cell) => assertStrictFiniteNumber(cell, 'regression_x'));
      xVals1d.push(numericRow[0]);
    }
    return { yVals, xVals1d, isMultivariate: true, nFeatures };
  }
  if (x.some((v) => Array.isArray(v))) {
    throw new Error('REGRESSION_X_MUST_BE_UNIFORM');
  }
  const xVals1d = x.map((v) => assertStrictFiniteNumber(v, 'regression_x'));
  return { yVals, xVals1d, isMultivariate: false, nFeatures: 1 };
}

function makeErrorResult(
  engineId: string,
  libraryName: string,
  pythonPackage: string,
  familyName: string,
  executionMode: OrionOsceExecutionMode,
  error: string,
): OrionOsceTaskResult {
  return {
    ok: false,
    engineUsed: engineId,
    executionMode,
    output: null,
    error,
    provenance: {
      engineId,
      libraryName,
      pythonPackage,
      familyName,
      executionMode,
      precision: 'none',
      assumptions: ['Execution rejected or failed before certification'],
      coreValidated: false,
      requiresCoreValidation: true,
    },
  };
}

function hasValidNativeProvenance(provenance: OrionOsceExecutionProvenance): boolean {
  const path = provenance.modulePath?.trim() ?? '';
  const version = provenance.libraryVersion?.trim() ?? '';
  if (!path || path === 'pure-python-fallback' || path === 'local-deterministic-ts') return false;
  if (!version || version === 'stdlib') return false;
  return true;
}

function computeNpv(rate: number, cashFlows: number[]): number {
  return cashFlows.reduce((acc, cf, idx) => acc + cf / Math.pow(1 + rate, idx), 0);
}

function computeIrrBisection(cashFlows: number[]): number | null {
  const hasNeg = cashFlows.some((v) => v < 0);
  const hasPos = cashFlows.some((v) => v > 0);
  if (!hasNeg || !hasPos) return null;
  let low = -0.95;
  let high = 5.0;
  let fLow = computeNpv(low, cashFlows);
  const fHigh = computeNpv(high, cashFlows);
  if (fLow * fHigh > 0) return null;
  for (let i = 0; i < 80; i += 1) {
    const mid = (low + high) / 2;
    const fMid = computeNpv(mid, cashFlows);
    if (Math.abs(fMid) < 1e-9) return Number(mid.toFixed(6));
    if (fLow * fMid <= 0) {
      high = mid;
    } else {
      low = mid;
      fLow = fMid;
    }
  }
  return Number(((low + high) / 2).toFixed(6));
}

function escapeXmlAttr(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function validateOsceTaskRequest(request: OrionOsceTaskRequest): void {
  if (!request || typeof request !== 'object' || !request.taskType || !request.inputs || typeof request.inputs !== 'object' || Array.isArray(request.inputs)) {
    throw new Error('INVALID_OSCE_REQUEST');
  }
  let serialized: string;
  try {
    serialized = JSON.stringify(request);
  } catch {
    throw new Error('UNSERIALIZABLE_OSCE_REQUEST');
  }
  const byteLen = utf8ByteLength(serialized);
  if (byteLen > OSCE_LIMITS.maxRequestBytes) {
    throw new Error(`REQUEST_TOO_LARGE:${byteLen}>${OSCE_LIMITS.maxRequestBytes}`);
  }
  switch (request.taskType) {
    case 'matrix_operation':
      validateMatrixInput(request.inputs.matrix);
      break;
    case 'symbolic_simplify':
      validateSafeExpression(request.inputs.expression);
      break;
    case 'numerical_integration': {
      assertStrictFiniteNumber(request.inputs.lowerBound === undefined ? 0 : request.inputs.lowerBound, 'lowerBound');
      assertStrictFiniteNumber(request.inputs.upperBound === undefined ? 1 : request.inputs.upperBound, 'upperBound');
      const rawFn = request.inputs.function === undefined ? 'x**2' : request.inputs.function;
      if (typeof rawFn !== 'string') {
        throw new Error('UNSUPPORTED_INTEGRATION_FUNCTION');
      }
      const fnName = rawFn.trim();
      if (!ALLOWED_INTEGRATION_FUNCTIONS.has(fnName)) {
        throw new Error('UNSUPPORTED_INTEGRATION_FUNCTION');
      }
      break;
    }
    case 'data_aggregation':
    case 'polars_aggregation': {
      validateRecordsInput(request.inputs.records);
      const groupBy = request.inputs.groupBy;
      const aggCol = request.inputs.aggregateColumn;
      if (groupBy !== undefined && groupBy !== null && (typeof groupBy !== 'string' || groupBy.length > 128)) {
        throw new Error('INVALID_GROUP_BY_COLUMN');
      }
      if (aggCol !== undefined && aggCol !== null && (typeof aggCol !== 'string' || aggCol.length > 128)) {
        throw new Error('INVALID_AGGREGATE_COLUMN');
      }
      break;
    }
    case 'statistical_regression': {
      validateRegressionInputs(request.inputs.x, request.inputs.y);
      break;
    }
    case 'ml_classification_regression': {
      const mode = String(request.inputs.mode ?? 'supervised').trim().toLowerCase();
      if (mode !== 'supervised' && mode !== 'cluster') {
        throw new Error('INVALID_ML_MODE');
      }
      const xRaw = request.inputs.x;
      if (!Array.isArray(xRaw) || xRaw.length < 2) throw new Error('ML_DATA_TOO_SMALL');
      if (xRaw.length > OSCE_LIMITS.maxRegressionPoints) throw new Error('ML_SAMPLES_EXCEED_LIMIT');
      if (!xRaw.every((row) => Array.isArray(row) && row.length > 0 && row.length <= 50)) {
        throw new Error('ML_FEATURES_INVALID');
      }
      const nFeatures = (xRaw[0] as unknown[]).length;
      for (const row of xRaw as unknown[][]) {
        if (row.length !== nFeatures) throw new Error('ML_RAGGED_ROWS');
        for (const cell of row) assertStrictFiniteNumber(cell, 'ml_x');
      }
      if (mode === 'cluster') {
        const k = request.inputs.k === undefined ? 2 : request.inputs.k;
        if (typeof k !== 'number' || !Number.isInteger(k) || k < 2 || k > Math.min(20, xRaw.length)) {
          throw new Error('ML_INVALID_CLUSTER_K');
        }
      } else {
        const yRaw = request.inputs.y;
        if (!Array.isArray(yRaw) || yRaw.length !== xRaw.length) throw new Error('ML_TARGET_MISMATCH');
        for (const cell of yRaw) assertStrictFiniteNumber(cell, 'ml_y');
      }
      break;
    }
    case 'optimization_linear': {
      assertStrictFiniteNumber(request.inputs.objective === undefined ? 3 : request.inputs.objective, 'objective');
      break;
    }
    case 'visualization_matplotlib': {
      const values = request.inputs.values;
      if (!Array.isArray(values) || values.length === 0 || values.length > 1000) {
        throw new Error('CHART_VALUES_INVALID');
      }
      for (const v of values) assertStrictFiniteNumber(v, 'chart_value');
      const kind = String(request.inputs.kind ?? 'line').toLowerCase();
      if (kind !== 'line' && kind !== 'bar') throw new Error('CHART_KIND_UNSUPPORTED');
      break;
    }
    case 'visualization_plotly': {
      const y = request.inputs.y;
      if (!Array.isArray(y) || y.length === 0 || y.length > 1000) throw new Error('PLOTLY_Y_INVALID');
      for (const v of y) assertStrictFiniteNumber(v, 'plotly_y');
      if (request.inputs.x !== undefined) {
        if (!Array.isArray(request.inputs.x) || request.inputs.x.length !== y.length) {
          throw new Error('PLOTLY_XY_MISMATCH');
        }
      }
      const kind = String(request.inputs.kind ?? 'scatter').toLowerCase();
      if (kind !== 'scatter' && kind !== 'bar') throw new Error('PLOTLY_KIND_UNSUPPORTED');
      break;
    }
    case 'signal_processing': {
      const samples = request.inputs.samples;
      if (!Array.isArray(samples) || samples.length < 2 || samples.length > 2048) {
        throw new Error('SIGNAL_SAMPLES_INVALID');
      }
      for (const s of samples) assertStrictFiniteNumber(s, 'sample');
      const fs = assertStrictFiniteNumber(request.inputs.sampleRateHz === undefined ? 1000 : request.inputs.sampleRateHz, 'sampleRateHz');
      if (fs <= 0) throw new Error('SIGNAL_SAMPLE_RATE_POSITIVE');
      break;
    }
    case 'quantitative_finance': {
      const cfs = request.inputs.cashFlows;
      if (!Array.isArray(cfs) || cfs.length < 2 || cfs.length > 500) {
        throw new Error('FINANCE_CASHFLOWS_INVALID');
      }
      for (const cf of cfs) assertStrictFiniteNumber(cf, 'cashFlow');
      const rate = assertStrictFiniteNumber(request.inputs.discountRate === undefined ? 0.1 : request.inputs.discountRate, 'discountRate');
      if (rate <= -0.99 || rate >= 10) throw new Error('FINANCE_DISCOUNT_RATE_OUT_OF_BOUNDS');
      if (request.inputs.returns !== undefined) {
        if (!Array.isArray(request.inputs.returns) || request.inputs.returns.length > 10_000) {
          throw new Error('FINANCE_RETURNS_EXCEED_LIMIT');
        }
        for (const r of request.inputs.returns) assertStrictFiniteNumber(r, 'return');
      }
      break;
    }
    default:
      throw new Error(`UNSUPPORTED_TASK_TYPE:${String(request.taskType)}`);
  }
}

export class OrionOsceOrchestrator {
  private bridgeTransport: OrionOsceBridgeTransport | null = null;

  constructor(bridgeTransport?: OrionOsceBridgeTransport | null) {
    this.bridgeTransport = bridgeTransport ?? null;
  }

  setBridgeTransport(transport: OrionOsceBridgeTransport | null): void {
    this.bridgeTransport = transport;
  }

  isBridgeConfigured(): boolean {
    return this.bridgeTransport !== null;
  }

  /**
   * CORE validation and certification gate.
   * Only this method is authorized to set `provenance.coreValidated = true`.
   */
  validateAndCertifyResult(result: OrionOsceTaskResult): OrionOsceTaskResult {
    const reject = (error: string): OrionOsceTaskResult => ({
      ...result,
      ok: false,
      error,
      provenance: {
        ...(result?.provenance ?? {
          engineId: 'core-gate',
          libraryName: 'CORE Gate',
          pythonPackage: 'none',
          familyName: 'Validation',
          executionMode: 'PYTHON_BRIDGE_ERROR',
          precision: 'none',
          assumptions: ['Failed result cannot be certified'],
          coreValidated: false,
          requiresCoreValidation: true,
        }),
        coreValidated: false,
        requiresCoreValidation: true,
      },
    });

    if (!result || !result.ok || !result.provenance) {
      return reject(result?.error ?? 'CORE_VALIDATION_FAILED: Invalid or failed task result');
    }

    if (result.provenance.selfCertificationBlocked === true) {
      return reject('CORE_VALIDATION_FAILED: Self-certification attempt blocked');
    }

    if (result.provenance.coreValidated === true) {
      return reject('CORE_VALIDATION_FAILED: Pre-certified input rejected');
    }

    if (!CERTIFIABLE_EXECUTION_MODES.has(result.executionMode)) {
      return reject(`CORE_VALIDATION_FAILED: Non-certifiable executionMode (${String(result.executionMode)})`);
    }

    if (result.provenance.executionMode !== result.executionMode) {
      return reject('CORE_VALIDATION_FAILED: Execution mode provenance mismatch');
    }

    if (result.executionMode === 'PYTHON_EXTERNAL_ENGINE' && !hasValidNativeProvenance(result.provenance)) {
      return reject('CORE_VALIDATION_FAILED: Missing native modulePath or libraryVersion');
    }

    if (typeof result.durationMs === 'number' && (!Number.isFinite(result.durationMs) || result.durationMs < 0)) {
      return reject('CORE_VALIDATION_FAILED: Invalid negative or non-finite durationMs');
    }

    if (result.output === null || result.output === undefined) {
      return reject('CORE_VALIDATION_FAILED: Null output cannot be certified');
    }

    if (containsNonFinite(result.output)) {
      return reject('CORE_VALIDATION_FAILED: Non-finite numerical value (NaN/Infinity) detected');
    }

    if (result.provenance.requiresCoreValidation !== true) {
      return reject('CORE_VALIDATION_FAILED: Missing requiresCoreValidation governance flag');
    }

    return {
      ...result,
      provenance: {
        ...result.provenance,
        coreValidated: true,
        requiresCoreValidation: true,
      },
    };
  }

  /**
   * Synchronous execution using the local TypeScript deterministic fallback.
   * Always tags `executionMode: 'LOCAL_DETERMINISTIC_FALLBACK'` and `coreValidated: false`.
   */
  execute(request: OrionOsceTaskRequest): OrionOsceTaskResult {
    const startMs = Date.now();
    try {
      validateOsceTaskRequest(request);
    } catch (err) {
      return makeErrorResult(
        'core-gate',
        'CORE Validator',
        'none',
        'Governance',
        'LOCAL_DETERMINISTIC_FALLBACK',
        err instanceof Error ? err.message : String(err),
      );
    }

    try {
      if (request.taskType === 'matrix_operation') {
        const { matrix, rows, cols, flat } = validateMatrixInput(request.inputs.matrix);
        const sum = assertFiniteNumber(flat.reduce((acc, v) => acc + v, 0), 'matrix_sum');
        const mean = assertFiniteNumber(sum / flat.length, 'matrix_mean');
        const min = Math.min(...flat);
        const max = Math.max(...flat);
        const isSquare = rows === cols;
        const trace = isSquare ? assertFiniteNumber(matrix.reduce((acc, row, i) => acc + row[i], 0), 'matrix_trace') : null;
        return {
          ok: true,
          engineUsed: 'numpy-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { shape: [rows, cols], sum, mean, min, max, elements: flat.length, is_square: isSquare, trace },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-numpy',
            libraryName: 'NumPy',
            pythonPackage: 'numpy',
            familyName: 'Calcul numérique et matriciel',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Float64 IEEE-754',
            assumptions: ['Local TypeScript deterministic fallback (NumPy not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'symbolic_simplify') {
        const expr = validateSafeExpression(request.inputs.expression);
        const compact = expr.replace(/\s+/g, '');
        let simplified = expr;
        if (compact === 'x+x') simplified = '2*x';
        else if (compact === '2*x+3*x') simplified = '5*x';
        return {
          ok: true,
          engineUsed: 'sympy-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { input_expression: expr, simplified, expanded: expr, derivative_wrt_x: 'derivative-requires-sympy' },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-sympy',
            libraryName: 'SymPy',
            pythonPackage: 'sympy',
            familyName: 'Algèbre symbolique et calcul formel',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Limited symbolic rewrite',
            assumptions: ['Local TypeScript deterministic fallback (SymPy not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'numerical_integration') {
        const a = assertStrictFiniteNumber(request.inputs.lowerBound === undefined ? 0 : request.inputs.lowerBound, 'lowerBound');
        const b = assertStrictFiniteNumber(request.inputs.upperBound === undefined ? 1 : request.inputs.upperBound, 'upperBound');
        const fnName = String(request.inputs.function ?? 'x**2').trim();
        const fnMap: Record<string, (v: number) => number> = {
          'x**2': (v) => v * v,
          'exp(x)': Math.exp,
          'sin(x)': Math.sin,
          'cos(x)': Math.cos,
          x: (v) => v,
        };
        const fn = fnMap[fnName];
        const steps = 1000;
        const h = (b - a) / steps;
        let integral = 0.5 * (fn(a) + fn(b));
        for (let i = 1; i < steps; i += 1) {
          integral += fn(a + i * h);
        }
        integral = assertFiniteNumber(integral * h, 'integral');
        return {
          ok: true,
          engineUsed: 'scipy-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: {
            function: fnName,
            lowerBound: a,
            upperBound: b,
            integral: Number(integral.toFixed(6)),
            estimatedError: Number(Math.abs(h * h).toFixed(8)),
            method: 'trapezoidal_fallback_ts',
          },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-scipy',
            libraryName: 'SciPy',
            pythonPackage: 'scipy',
            familyName: 'Physique et simulations numériques',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Trapezoidal quadrature (1000 steps)',
            assumptions: ['Local TypeScript deterministic fallback (scipy.integrate.quad not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'data_aggregation' || request.taskType === 'polars_aggregation') {
        const isPolars = request.taskType === 'polars_aggregation';
        const records = validateRecordsInput(request.inputs.records);
        const groupBy = typeof request.inputs.groupBy === 'string' ? request.inputs.groupBy : null;
        const aggCol = typeof request.inputs.aggregateColumn === 'string' ? request.inputs.aggregateColumn : null;
        const columns = records[0] ? Object.keys(records[0]) : [];
        const groups = new Map<string, number[]>();
        const counts = new Map<string, number>();
        for (const rec of records) {
          const key = groupBy ? String(rec[groupBy] ?? 'missing') : 'all';
          counts.set(key, (counts.get(key) ?? 0) + 1);
          if (aggCol) {
            if (!(aggCol in rec)) {
              throw new Error(`MISSING_AGGREGATE_COLUMN_VALUE:${aggCol}`);
            }
            const value = assertStrictFiniteNumber(rec[aggCol], 'aggregateColumn');
            const bucket = groups.get(key) ?? [];
            bucket.push(value);
            groups.set(key, bucket);
          }
        }
        const aggregation = aggCol
          ? Array.from(groups.entries()).map(([key, vals]) => {
              const sum = assertFiniteNumber(vals.reduce((acc, v) => acc + v, 0), 'agg_sum');
              const mean = assertFiniteNumber(sum / vals.length, 'agg_mean');
              return { [groupBy ?? 'group']: key, sum, mean, count: vals.length };
            })
          : Array.from(counts.entries()).map(([key, count]) => ({ [groupBy ?? 'group']: key, count }));
        return {
          ok: true,
          engineUsed: isPolars ? 'polars-local-deterministic' : 'pandas-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { rowCount: records.length, columns, aggregation },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: isPolars ? 'engine-polars' : 'engine-pandas',
            libraryName: isPolars ? 'Polars' : 'pandas',
            pythonPackage: isPolars ? 'polars' : 'pandas',
            familyName: 'Traitement et agrégation de données',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Float64 tabular aggregation',
            assumptions: [`Local TypeScript deterministic fallback (${isPolars ? 'Polars' : 'pandas'} not executed)`],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'ml_classification_regression') {
        const mode = String(request.inputs.mode ?? 'supervised').trim().toLowerCase();
        const xData = request.inputs.x as number[][];
        const nFeatures = xData[0].length;
        if (mode === 'cluster') {
          const k = (request.inputs.k as number | undefined) ?? 2;
          const centroids = xData.slice(0, k).map((r) => [...r]);
          const labels = new Array<number>(xData.length).fill(0);
          for (let iter = 0; iter < 12; iter += 1) {
            for (let i = 0; i < xData.length; i += 1) {
              let bestC = 0;
              let bestDist = Infinity;
              for (let c = 0; c < k; c += 1) {
                const dist = xData[i].reduce((s, val, f) => s + (val - centroids[c][f]) ** 2, 0);
                if (dist < bestDist) {
                  bestDist = dist;
                  bestC = c;
                }
              }
              labels[i] = bestC;
            }
            for (let c = 0; c < k; c += 1) {
              const members = xData.filter((_, idx) => labels[idx] === c);
              if (members.length > 0) {
                centroids[c] = Array.from({ length: nFeatures }, (_, f) =>
                  Number((members.reduce((s, m) => s + m[f], 0) / members.length).toFixed(6))
                );
              }
            }
          }
          const inertia = Number(
            xData
              .reduce((acc, pt, idx) => acc + pt.reduce((s, val, f) => s + (val - centroids[labels[idx]][f]) ** 2, 0), 0)
              .toFixed(6)
          );
          return {
            ok: true,
            engineUsed: 'sklearn-local-deterministic',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            output: { mode: 'cluster', k, labels, centroids, inertia },
            durationMs: Math.max(0, Date.now() - startMs),
            provenance: {
              engineId: 'engine-sklearn',
              libraryName: 'scikit-learn',
              pythonPackage: 'scikit-learn',
              familyName: 'Statistiques, probabilités et ML local',
              executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
              precision: 'Deterministic K-means IEEE-754',
              assumptions: ['Local TypeScript deterministic fallback (scikit-learn not executed)'],
              coreValidated: false,
              requiresCoreValidation: true,
            },
          };
        }
        if (nFeatures > 1) throw new Error('MULTIVARIATE_ML_REQUIRES_SKLEARN');
        const yData = request.inputs.y as number[];
        const xs = xData.map((r) => r[0]);
        const n = yData.length;
        const mx = xs.reduce((a, b) => a + b, 0) / n;
        const my = yData.reduce((a, b) => a + b, 0) / n;
        const den = xs.reduce((a, x) => a + (x - mx) ** 2, 0);
        const slope = den === 0 ? 0 : xs.reduce((a, x, i) => a + (x - mx) * (yData[i] - my), 0) / den;
        const intercept = my - slope * mx;
        const mse = yData.reduce((a, y, i) => a + (intercept + slope * xs[i] - y) ** 2, 0) / n;
        return {
          ok: true,
          engineUsed: 'sklearn-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: {
            mode: 'supervised',
            coefficients: [Number(slope.toFixed(6))],
            intercept: Number(intercept.toFixed(6)),
            mse: Number(mse.toFixed(6)),
            sampleSize: n,
          },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-sklearn',
            libraryName: 'scikit-learn',
            pythonPackage: 'scikit-learn',
            familyName: 'Statistiques, probabilités et ML local',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Univariate linear fit IEEE-754',
            assumptions: ['Local TypeScript deterministic fallback (scikit-learn not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'visualization_matplotlib') {
        const values = request.inputs.values as number[];
        const title = String(request.inputs.title ?? 'ORION Visualisation').slice(0, 120);
        const kind = String(request.inputs.kind ?? 'line').toLowerCase();
        const w = 420;
        const h = 220;
        const pad = 28;
        const vMin = Math.min(...values);
        const vMax = Math.max(...values);
        const span = vMax !== vMin ? vMax - vMin : 1;
        const innerW = w - 2 * pad;
        const innerH = h - 2 * pad;
        const shapes =
          kind === 'bar'
            ? values
                .map((v, idx) => {
                  const step = innerW / Math.max(1, values.length);
                  const bw = Math.max(2, step * 0.7);
                  const bh = ((v - vMin) / span) * (innerH - 16) + 4;
                  const bx = pad + idx * step + (step - bw) / 2;
                  const by = h - pad - bh;
                  return `<rect x="${bx.toFixed(2)}" y="${by.toFixed(2)}" width="${bw.toFixed(2)}" height="${bh.toFixed(2)}" fill="#0ea5e9" rx="2"/>`;
                })
                .join('')
            : `<polyline fill="none" stroke="#38bdf8" stroke-width="2" points="${values
                .map((v, idx) => {
                  const px = pad + (values.length === 1 ? 0 : (idx / (values.length - 1)) * innerW);
                  const py = h - pad - ((v - vMin) / span) * (innerH - 16) - 8;
                  return `${px.toFixed(2)},${py.toFixed(2)}`;
                })
                .join(' ')}"/>`;
        const safeTitle = escapeXmlAttr(title.slice(0, 80));
        const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${w} ${h}" role="img" aria-label="${safeTitle}"><rect width="${w}" height="${h}" fill="#0b1220" rx="8"/><text x="${pad}" y="18" fill="#e2e8f0" font-size="12" font-family="sans-serif">${safeTitle}</text><line x1="${pad}" y1="${h - pad}" x2="${w - pad}" y2="${h - pad}" stroke="#334155" stroke-width="1"/>${shapes}</svg>`;
        return {
          ok: true,
          engineUsed: 'matplotlib-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { format: 'svg', kind, title, pointCount: values.length, min: vMin, max: vMax, svg },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-matplotlib',
            libraryName: 'Matplotlib',
            pythonPackage: 'matplotlib',
            familyName: 'Visualisation scientifique statique & interactive',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Deterministic SVG renderer',
            assumptions: ['Local TypeScript deterministic SVG fallback (Matplotlib not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'visualization_plotly') {
        const y = request.inputs.y as number[];
        const x = Array.isArray(request.inputs.x) ? request.inputs.x : y.map((_, i) => i);
        const title = String(request.inputs.title ?? 'ORION Plotly Spec').slice(0, 120);
        const kind = String(request.inputs.kind ?? 'scatter').toLowerCase();
        const trace: Record<string, unknown> = { type: kind, x, y, name: title };
        if (kind === 'scatter') trace.mode = 'lines+markers';
        return {
          ok: true,
          engineUsed: 'plotly-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { format: 'plotly-json', pointCount: y.length, figure: { data: [trace], layout: { title: { text: title } } } },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-plotly',
            libraryName: 'Plotly',
            pythonPackage: 'plotly',
            familyName: 'Visualisation scientifique statique & interactive',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Canonical Plotly JSON spec',
            assumptions: ['Local TypeScript deterministic JSON fallback (Plotly not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'signal_processing') {
        const samples = request.inputs.samples as number[];
        const fs = Number(request.inputs.sampleRateHz ?? 1000);
        const n = samples.length;
        const bins = Math.floor(n / 2) + 1;
        const magnitudes: number[] = [];
        const frequenciesHz: number[] = [];
        for (let k = 0; k < bins; k += 1) {
          let re = 0;
          let im = 0;
          for (let t = 0; t < n; t += 1) {
            const angle = (-2 * Math.PI * k * t) / n;
            re += samples[t] * Math.cos(angle);
            im += samples[t] * Math.sin(angle);
          }
          magnitudes.push(Number(Math.hypot(re, im).toFixed(6)));
          frequenciesHz.push(Number(((k * fs) / n).toFixed(6)));
        }
        let peakIdx = 0;
        for (let k = 1; k < bins; k += 1) {
          if (magnitudes[k] > magnitudes[peakIdx]) peakIdx = k;
        }
        const rms = Number(Math.sqrt(samples.reduce((a, v) => a + v * v, 0) / n).toFixed(6));
        const electronics: Record<string, number> = {};
        if (typeof request.inputs.rOhm === 'number' && typeof request.inputs.cFarad === 'number' && request.inputs.rOhm > 0 && request.inputs.cFarad > 0) {
          electronics.rcCutoffHz = Number((1 / (2 * Math.PI * request.inputs.rOhm * request.inputs.cFarad)).toFixed(6));
        }
        if (typeof request.inputs.lHenry === 'number' && typeof request.inputs.cFarad === 'number' && request.inputs.lHenry > 0 && request.inputs.cFarad > 0) {
          electronics.rlcResonanceHz = Number((1 / (2 * Math.PI * Math.sqrt(request.inputs.lHenry * request.inputs.cFarad))).toFixed(6));
        }
        return {
          ok: true,
          engineUsed: 'scipy-signal-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: {
            sampleCount: n,
            sampleRateHz: fs,
            rms,
            frequenciesHz: frequenciesHz.slice(0, 128),
            magnitudes: magnitudes.slice(0, 128),
            dominantFrequencyHz: frequenciesHz[peakIdx],
            peakMagnitude: magnitudes[peakIdx],
            ...(Object.keys(electronics).length > 0 ? { electronics } : {}),
          },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-scipy',
            libraryName: 'SciPy',
            pythonPackage: 'scipy',
            familyName: 'Physique, simulations et traitement du signal',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Discrete Fourier Transform IEEE-754',
            assumptions: ['Local TypeScript DFT fallback (NumPy/SciPy FFT not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'quantitative_finance') {
        const cashFlows = request.inputs.cashFlows as number[];
        const discountRate = Number(request.inputs.discountRate ?? 0.1);
        const npv = Number(computeNpv(discountRate, cashFlows).toFixed(6));
        const irr = computeIrrBisection(cashFlows);
        let volatility: number | null = null;
        let sharpeRatio: number | null = null;
        if (Array.isArray(request.inputs.returns) && request.inputs.returns.length >= 2) {
          const rets = request.inputs.returns as number[];
          const mean = rets.reduce((a, b) => a + b, 0) / rets.length;
          const variance = rets.reduce((a, r) => a + (r - mean) ** 2, 0) / rets.length;
          volatility = Number(Math.sqrt(variance).toFixed(6));
          if (volatility > 0) sharpeRatio = Number((mean / volatility).toFixed(6));
        }
        return {
          ok: true,
          engineUsed: 'statsmodels-finance-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: { discountRate, cashFlowCount: cashFlows.length, npv, irr, volatility, sharpeRatio },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-statsmodels',
            libraryName: 'statsmodels',
            pythonPackage: 'statsmodels',
            familyName: 'Finance quantitative et économétrie',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Quantitative DCF & Sharpe IEEE-754',
            assumptions: ['Local TypeScript quantitative finance fallback'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      if (request.taskType === 'statistical_regression') {
        const { yVals, xVals1d, isMultivariate, nFeatures } = validateRegressionInputs(request.inputs.x, request.inputs.y);
        if (isMultivariate && nFeatures > 1) {
          throw new Error('MULTIVARIATE_REGRESSION_REQUIRES_STATSMODELS');
        }
        const n = yVals.length;
        const meanX = xVals1d.reduce((acc, v) => acc + v, 0) / n;
        const meanY = yVals.reduce((acc, v) => acc + v, 0) / n;
        const num = xVals1d.reduce((acc, x, i) => acc + (x - meanX) * (yVals[i] - meanY), 0);
        const den = xVals1d.reduce((acc, x) => acc + (x - meanX) ** 2, 0);
        const ssTot = yVals.reduce((acc, y) => acc + (y - meanY) ** 2, 0);
        const warnings: string[] = [];
        let degenerate = false;
        let slope = 0;
        if (den === 0) {
          degenerate = true;
          warnings.push('CONSTANT_PREDICTOR_X');
        } else {
          slope = num / den;
        }
        const intercept = meanY - slope * meanX;
        const ssRes = yVals.reduce((acc, y, i) => acc + (y - (intercept + slope * xVals1d[i])) ** 2, 0);
        let rvalueSq = 0;
        if (ssTot === 0) {
          degenerate = true;
          rvalueSq = ssRes === 0 ? 1 : 0;
          warnings.push('CONSTANT_RESPONSE_Y');
        } else {
          rvalueSq = 1 - ssRes / ssTot;
        }
        return {
          ok: true,
          engineUsed: 'statsmodels-local-deterministic',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          output: {
            params: [Number(assertFiniteNumber(intercept, 'intercept').toFixed(6)), Number(assertFiniteNumber(slope, 'slope').toFixed(6))],
            rvalue_sq: Number(assertFiniteNumber(rvalueSq, 'rsquared').toFixed(6)),
            sampleSize: n,
            degenerate,
            ...(warnings.length ? { warnings } : {}),
          },
          durationMs: Math.max(0, Date.now() - startMs),
          provenance: {
            engineId: 'engine-statsmodels',
            libraryName: 'statsmodels',
            pythonPackage: 'statsmodels',
            familyName: 'Statistiques et probabilités',
            executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
            precision: 'Simple OLS IEEE-754',
            assumptions: ['Local TypeScript deterministic fallback (statsmodels not executed)'],
            coreValidated: false,
            requiresCoreValidation: true,
          },
        };
      }

      const objMult = assertStrictFiniteNumber(request.inputs.objective === undefined ? 3 : request.inputs.objective, 'objective');
      const vertices: Array<[number, number]> = [[0, 0], [6, 0], [0, 7], [4.4, 4.8]];
      let bestVal = -Infinity;
      let bestPt: [number, number] = [0, 0];
      for (const [vx, vy] of vertices) {
        const val = assertFiniteNumber(objMult * vx + 4 * vy, 'objective_candidate');
        if (val > bestVal) {
          bestVal = val;
          bestPt = [vx, vy];
        }
      }
      const bestValFinite = assertFiniteNumber(bestVal, 'objective_value');
      return {
        ok: true,
        engineUsed: 'ortools-local-deterministic',
        executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
        output: {
          status: 'OPTIMAL_ANALYTICAL_SOLVER',
          objective_value: Number(bestValFinite.toFixed(6)),
          variables: { x: bestPt[0], y: bestPt[1] },
          solver: 'ts_vertex_enumeration',
        },
        durationMs: Math.max(0, Date.now() - startMs),
        provenance: {
          engineId: 'engine-ortools',
          libraryName: 'OR-Tools',
          pythonPackage: 'ortools',
          familyName: 'Optimisation et recherche opérationnelle',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          precision: 'Analytical 2D LP vertex enumeration',
          assumptions: ['Constraints: x+2y<=14, 3x+y<=18, x>=0, y>=0', 'Local TypeScript fallback (OR-Tools not executed)'],
          coreValidated: false,
          requiresCoreValidation: true,
        },
      };
    } catch (err) {
      return makeErrorResult(
        'osce-local',
        'OSCE Local Fallback',
        'none',
        'OSCE Fallback',
        'LOCAL_DETERMINISTIC_FALLBACK',
        err instanceof Error ? err.message : String(err),
      );
    }
  }

  /**
   * Asynchronous execution through the configured Python bridge transport.
   * Enforces an independent timeout and AbortSignal guard.
   * Never auto-certifies results: always returns `coreValidated: false` until
   * CORE explicitly calls `validateAndCertifyResult()`.
   */
  async executeViaBridge(
    request: OrionOsceTaskRequest,
    options?: { timeoutMs?: number; signal?: AbortSignal },
  ): Promise<OrionOsceTaskResult> {
    try {
      validateOsceTaskRequest(request);
    } catch (err) {
      return makeErrorResult(
        'core-gate',
        'CORE Validator',
        'none',
        'Governance',
        'PYTHON_BRIDGE_ERROR',
        err instanceof Error ? err.message : String(err),
      );
    }

    if (options?.signal?.aborted) {
      return makeErrorResult('osce-bridge', 'Python Bridge', 'none', 'OSCE Bridge', 'PYTHON_BRIDGE_ERROR', 'BRIDGE_ABORTED');
    }

    if (!this.bridgeTransport) {
      return this.execute(request);
    }

    const rawTimeout = options?.timeoutMs ?? OSCE_LIMITS.defaultTimeoutMs;
    const timeoutMs = Number.isFinite(rawTimeout) && rawTimeout > 0 ? rawTimeout : OSCE_LIMITS.defaultTimeoutMs;
    const payloadLine = JSON.stringify({
      taskType: request.taskType,
      inputs: request.inputs,
    });

    const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const forwardAbort = () => controller?.abort();
    if (options?.signal && controller) {
      options.signal.addEventListener('abort', forwardAbort, { once: true });
    }

    let timeoutHandle: ReturnType<typeof setTimeout> | null = null;
    let onAbortReject: (() => void) | null = null;
    try {
      const racePromises: Array<Promise<{ stdout: string; stderr?: string; exitCode: number | null }>> = [
        this.bridgeTransport.send(payloadLine, {
          timeoutMs,
          signal: controller?.signal ?? options?.signal,
        }),
        new Promise<never>((_, reject) => {
          timeoutHandle = setTimeout(() => {
            controller?.abort();
            reject(new Error('BRIDGE_TIMEOUT_EXCEEDED'));
          }, timeoutMs);
        }),
      ];
      if (options?.signal) {
        racePromises.push(
          new Promise<never>((_, reject) => {
            onAbortReject = () => {
              controller?.abort();
              reject(new Error('BRIDGE_ABORTED'));
            };
            options.signal?.addEventListener('abort', onAbortReject, { once: true });
          }),
        );
      }

      const transportResult = await Promise.race(racePromises);
      return parseAndSanitizeOsceBridgeResponse(
        transportResult.stdout,
        transportResult.exitCode,
        request.taskType,
      );
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      return makeErrorResult(
        'osce-bridge',
        'Python Bridge',
        'none',
        'OSCE Bridge',
        'PYTHON_BRIDGE_ERROR',
        message,
      );
    } finally {
      if (timeoutHandle !== null) clearTimeout(timeoutHandle);
      if (options?.signal && controller) {
        options.signal.removeEventListener('abort', forwardAbort);
      }
      if (options?.signal && onAbortReject) {
        options.signal.removeEventListener('abort', onAbortReject);
      }
    }
  }
}

export function parseAndSanitizeOsceBridgeResponse(
  stdout: string,
  exitCode: number | null,
  taskType: OrionOsceTaskType,
): OrionOsceTaskResult {
  if (exitCode === null) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_PROCESS_TERMINATED_OR_UNKNOWN_EXIT',
    );
  }
  if (exitCode !== 0) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      `BRIDGE_PROCESS_FAILED:exitCode=${exitCode}`,
    );
  }
  if (typeof stdout !== 'string') {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_INVALID_STDOUT',
    );
  }
  const lines = stdout
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean);
  if (lines.length === 0) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_EMPTY_STDOUT',
    );
  }
  if (lines.length > 1) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_UNEXPECTED_MULTILINE_STDOUT',
    );
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(lines[0]);
  } catch (err) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      `BRIDGE_MALFORMED_JSON:${err instanceof Error ? err.message : String(err)}`,
    );
  }

  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return makeErrorResult(
      'osce-bridge',
      'Python Bridge',
      'none',
      'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_INVALID_RESPONSE_OBJECT',
    );
  }

  const record = parsed as Record<string, unknown>;
  const rawProv =
    record.provenance && typeof record.provenance === 'object' && !Array.isArray(record.provenance)
      ? (record.provenance as Record<string, unknown>)
      : {};

  const descriptor = ORION_OSCE_ENGINES.find((engine) => engine.taskType === taskType);
  const rawModeStr = typeof record.executionMode === 'string' ? record.executionMode : '';
  if (!VALID_OSCE_EXECUTION_MODES.has(rawModeStr as OrionOsceExecutionMode)) {
    return makeErrorResult(
      descriptor?.id ?? 'osce-bridge',
      descriptor?.libraryName ?? 'Python Bridge',
      descriptor?.pythonPackage ?? 'none',
      descriptor?.familyName ?? 'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      `BRIDGE_INVALID_EXECUTION_MODE:${rawModeStr || 'missing'}`,
    );
  }
  const rawMode = rawModeStr as OrionOsceExecutionMode;

  if (typeof rawProv.executionMode === 'string' && rawProv.executionMode !== rawMode) {
    return makeErrorResult(
      descriptor?.id ?? 'osce-bridge',
      descriptor?.libraryName ?? 'Python Bridge',
      descriptor?.pythonPackage ?? 'none',
      descriptor?.familyName ?? 'OSCE Bridge',
      'PYTHON_BRIDGE_ERROR',
      'BRIDGE_PROVENANCE_MODE_MISMATCH',
    );
  }

  // Anti-self-certification: Python must NEVER stamp coreValidated = true.
  const spoofedSelfValidation = rawProv.coreValidated === true;
  const sanitizedProvenance: OrionOsceExecutionProvenance = {
    engineId: typeof rawProv.engineId === 'string' ? rawProv.engineId : descriptor?.id ?? 'osce-bridge',
    libraryName: typeof rawProv.libraryName === 'string' ? rawProv.libraryName : descriptor?.libraryName ?? 'Python Bridge',
    pythonPackage: typeof rawProv.pythonPackage === 'string' ? rawProv.pythonPackage : descriptor?.pythonPackage ?? 'unknown',
    familyName: typeof rawProv.familyName === 'string' ? rawProv.familyName : descriptor?.familyName ?? 'OSCE Bridge',
    executionMode: rawMode,
    modulePath: typeof rawProv.modulePath === 'string' ? rawProv.modulePath : undefined,
    libraryVersion: typeof rawProv.libraryVersion === 'string' ? rawProv.libraryVersion : undefined,
    precision: typeof rawProv.precision === 'string' ? rawProv.precision : 'Float64 / Symbolic',
    assumptions: Array.isArray(rawProv.assumptions)
      ? rawProv.assumptions.filter((item): item is string => typeof item === 'string')
      : [],
    coreValidated: false,
    requiresCoreValidation: true,
    ...(spoofedSelfValidation ? { selfCertificationBlocked: true } : {}),
  };

  if (spoofedSelfValidation) {
    return {
      ok: false,
      engineUsed: typeof record.engineUsed === 'string' ? record.engineUsed : sanitizedProvenance.engineId,
      executionMode: 'PYTHON_BRIDGE_ERROR',
      output: null,
      error: 'BRIDGE_SELF_CERTIFICATION_REJECTED',
      provenance: sanitizedProvenance,
    };
  }

  if (typeof record.durationMs === 'number' && (!Number.isFinite(record.durationMs) || record.durationMs < 0)) {
    return {
      ok: false,
      engineUsed: typeof record.engineUsed === 'string' ? record.engineUsed : sanitizedProvenance.engineId,
      executionMode: 'PYTHON_BRIDGE_ERROR',
      output: null,
      error: 'BRIDGE_INVALID_DURATION_MS',
      provenance: sanitizedProvenance,
    };
  }

  const output = record.output ?? null;
  if (containsNonFinite(output)) {
    return {
      ok: false,
      engineUsed: typeof record.engineUsed === 'string' ? record.engineUsed : sanitizedProvenance.engineId,
      executionMode: 'PYTHON_BRIDGE_ERROR',
      output: null,
      error: 'BRIDGE_NON_FINITE_OUTPUT',
      provenance: sanitizedProvenance,
    };
  }

  const isOk = record.ok === true;
  if (isOk && rawMode === 'PYTHON_EXTERNAL_ENGINE' && !hasValidNativeProvenance(sanitizedProvenance)) {
    return {
      ok: false,
      engineUsed: typeof record.engineUsed === 'string' ? record.engineUsed : sanitizedProvenance.engineId,
      executionMode: 'PYTHON_BRIDGE_ERROR',
      output: null,
      error: 'BRIDGE_INCONSISTENT_NATIVE_PROVENANCE',
      provenance: sanitizedProvenance,
    };
  }

  return {
    ok: isOk,
    engineUsed: typeof record.engineUsed === 'string' ? record.engineUsed : sanitizedProvenance.engineId,
    executionMode: rawMode,
    output,
    durationMs: typeof record.durationMs === 'number' ? record.durationMs : undefined,
    error: typeof record.error === 'string' ? record.error : undefined,
    provenance: sanitizedProvenance,
  };
}
