import {
  OrionMemoryFact,
  OrionMemoryHit,
  OrionMemoryRelation,
  OrionMemoryWriteResult,
} from './types';

function normalizeText(value: string): string {
  return value
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{Mn}+/gu, '')
    .replace(/[^\p{L}\p{N} ]/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokenize(value: string): Set<string> {
  return new Set(
    normalizeText(value)
      .split(' ')
      .filter((token) => token.length > 1)
  );
}

const NEGATIONS = ['not ', 'no ', 'never ', 'false ', 'non ', 'pas ', 'jamais ', 'aucun '];

const OPPOSITES: Array<[string, string]> = [
  ['enabled', 'disabled'],
  ['active', 'inactive'],
  ['connected', 'disconnected'],
  ['online', 'offline'],
  ['granted', 'denied'],
  ['open', 'closed'],
  ['true', 'false'],
  ['on', 'off'],
  ['actif', 'inactif'],
  ['oui', 'non'],
  ['vrai', 'faux'],
];

function isOpposite(a: string, b: string): boolean {
  if (NEGATIONS.some((neg) => a === neg + b || b === neg + a)) return true;
  if (a.startsWith('not ') && a.slice(4) === b) return true;
  if (b.startsWith('not ') && b.slice(4) === a) return true;
  return OPPOSITES.some(([x, y]) => (a === x && b === y) || (a === y && b === x));
}

function generateId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `fact-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

/**
 * Port of OrionIntelligentMemory.kt:
 * Accent-normalized lexical retrieval, duplicate detection, and contradiction tracking.
 */
export class OrionIntelligentMemory {
  private facts: Map<string, OrionMemoryFact> = new Map();

  constructor(initialFacts: OrionMemoryFact[] = []) {
    this.restore(initialFacts);
  }

  remember(params: {
    subject: string;
    predicate: string;
    value: string;
    content: string;
    source: string;
    confidence?: number;
    tags?: string[];
  }): OrionMemoryWriteResult {
    const subject = params.subject.trim();
    const predicate = params.predicate.trim();
    const value = params.value.trim();
    const content = params.content.trim();
    const source = params.source.trim();
    const confidence = Math.max(0, Math.min(1, params.confidence ?? 0.5));
    const tags = Array.from(
      new Set((params.tags ?? []).map((t) => t.trim()).filter(Boolean))
    );

    if (!subject || !predicate || !value || !content || !source) {
      throw new Error('Tous les champs de la mémoire structurée sont requis.');
    }

    const normSubject = normalizeText(subject);
    const normPredicate = normalizeText(predicate);
    const normValue = normalizeText(value);

    for (const existing of this.facts.values()) {
      if (
        normalizeText(existing.subject) === normSubject &&
        normalizeText(existing.predicate) === normPredicate &&
        normalizeText(existing.value) === normValue
      ) {
        return {
          relation: OrionMemoryRelation.DUPLICATE,
          storedFact: existing,
          conflictingFactIds: [],
        };
      }
    }

    const opposites: OrionMemoryFact[] = [];
    for (const existing of this.facts.values()) {
      if (
        normalizeText(existing.subject) === normSubject &&
        normalizeText(existing.predicate) === normPredicate &&
        isOpposite(normalizeText(existing.value), normValue)
      ) {
        opposites.push(existing);
      }
    }

    const fact: OrionMemoryFact = {
      id: generateId(),
      subject,
      predicate,
      value,
      content,
      source,
      createdAtMillis: Date.now(),
      confidence,
      tags,
    };

    this.facts.set(fact.id, fact);

    return {
      relation:
        opposites.length === 0
          ? OrionMemoryRelation.NEW
          : OrionMemoryRelation.CONTRADICTION,
      storedFact: fact,
      conflictingFactIds: opposites.map((f) => f.id),
    };
  }

  search(query: string, limit = 10): OrionMemoryHit[] {
    if (limit <= 0 || !query.trim()) return [];
    const hits: OrionMemoryHit[] = [];
    const qTokens = tokenize(query);
    if (qTokens.size === 0) return [];

    for (const fact of this.facts.values()) {
      const titleTokens = tokenize(`${fact.subject} ${fact.predicate}`);
      const bodyTokens = tokenize(`${fact.value} ${fact.content} ${fact.tags.join(' ')}`);
      let matched = 0;
      let titleMatches = 0;
      for (const token of qTokens) {
        const inTitle = titleTokens.has(token);
        const inBody = bodyTokens.has(token);
        if (inTitle || inBody) matched++;
        if (inTitle) titleMatches++;
      }
      const score = (matched / qTokens.size) * 0.7 + (titleMatches / qTokens.size) * 0.3;
      if (score > 0) {
        hits.push({ fact, score, semantic: false });
      }
    }

    return hits
      .sort((a, b) => {
        if (b.score !== a.score) return b.score - a.score;
        return b.fact.createdAtMillis - a.fact.createdAtMillis;
      })
      .slice(0, limit);
  }

  conflicts(): Array<[OrionMemoryFact, OrionMemoryFact]> {
    const all = Array.from(this.facts.values());
    const result: Array<[OrionMemoryFact, OrionMemoryFact]> = [];
    for (let i = 0; i < all.length; i++) {
      for (let j = i + 1; j < all.length; j++) {
        const a = all[i];
        const b = all[j];
        if (
          normalizeText(a.subject) === normalizeText(b.subject) &&
          normalizeText(a.predicate) === normalizeText(b.predicate) &&
          isOpposite(normalizeText(a.value), normalizeText(b.value))
        ) {
          result.push([a, b]);
        }
      }
    }
    return result;
  }

  remove(id: string): boolean {
    return this.facts.delete(id);
  }

  clear(): void {
    this.facts.clear();
  }

  snapshot(): OrionMemoryFact[] {
    return Array.from(this.facts.values());
  }

  restore(items: OrionMemoryFact[]): void {
    this.facts.clear();
    for (const item of items) {
      if (item && item.id && item.subject && item.predicate && item.content) {
        this.facts.set(item.id, item);
      }
    }
  }
}
