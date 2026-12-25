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
  if (!Number.isFinite(sum)) {
    throw new Error('Somme hors limites numériques.');
  }
  const mean = sum / count;
  const mid = Math.floor(count / 2);
  const median = count % 2 === 1
    ? sorted[mid]
    : sorted[mid - 1] / 2 + sorted[mid] / 2;

  // Welford's online accumulation avoids the avoidable cancellation of
  // sum((x - mean)^2), while still rejecting results outside IEEE-754 range.
  let runningMean = 0;
  let squaredDeviationSum = 0;
  for (let index = 0; index < count; index++) {
    const value = sorted[index];
    const delta = value - runningMean;
    runningMean += delta / (index + 1);
    const deltaAfterMean = value - runningMean;
    squaredDeviationSum += delta * deltaAfterMean;
    if (!Number.isFinite(runningMean) || !Number.isFinite(squaredDeviationSum)) {
      throw new Error('Variance hors limites numériques.');
    }
  }
  const variance = squaredDeviationSum / count;
  const stdDev = Math.sqrt(variance);
  if (!Number.isFinite(mean) || !Number.isFinite(median) ||
      !Number.isFinite(variance) || !Number.isFinite(stdDev)) {
    throw new Error('Statistiques hors limites numériques.');
  }
  return {
    count,
    sum,
    mean,
    median,
    min: sorted[0],
    max: sorted[count - 1],
    variance,
    stdDev,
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

/**
 * Attempts to solve clear deterministic math, statistics, physics/electronics, or unit conversion requests
 * without calling an LLM or the network. Returns null when the prompt is not deterministic.
 */
export function trySolveDeterministically(message: string): OrionScienceResult | null {
  const trimmed = message.trim();
  if (!trimmed) return null;

  // 1. Unit conversion (temperature, data size, length, mass, time, speed, frequency)
  const conv = tryUnitConversion(trimmed);
  if (conv) return conv;

  // 1b. Electronics / Ohm's law & power
  const elec = tryElectronicsCalculation(trimmed);
  if (elec) return elec;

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
