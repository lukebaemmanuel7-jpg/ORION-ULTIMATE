import { describe, expect, it } from 'vitest';
import { OrionIntelligentMemory } from '../core/OrionIntelligentMemory';
import { OrionMemoryRelation } from '../core/types';

describe('OrionIntelligentMemory', () => {
  it('stores a new fact and finds it with accent-insensitive lexical search', () => {
    const memory = new OrionIntelligentMemory();
    const res = memory.remember({
      subject: 'Utilisateur',
      predicate: 'préférence café',
      value: 'café noir',
      content: "L'utilisateur préfère le café noir sans sucre le matin.",
      source: 'conversation:user-explicit',
      confidence: 0.95,
      tags: ['préférences', 'boisson'],
    });

    expect(res.relation).toBe(OrionMemoryRelation.NEW);
    expect(res.conflictingFactIds).toEqual([]);

    const hits = memory.search('preference cafe', 5);
    expect(hits.length).toBe(1);
    expect(hits[0].fact.id).toBe(res.storedFact.id);
    expect(hits[0].score).toBeGreaterThan(0.5);
  });

  it('detects duplicate facts regardless of casing or accents', () => {
    const memory = new OrionIntelligentMemory();
    const first = memory.remember({
      subject: 'Utilisateur',
      predicate: 'ville préférée',
      value: 'Montréal',
      content: 'Montréal',
      source: 'manual:user',
    });
    const second = memory.remember({
      subject: 'utilisateur',
      predicate: 'ville preferee',
      value: 'montreal',
      content: 'Ville préférée : Montreal',
      source: 'manual:user',
    });

    expect(second.relation).toBe(OrionMemoryRelation.DUPLICATE);
    expect(second.storedFact.id).toBe(first.storedFact.id);
    expect(memory.snapshot().length).toBe(1);
  });

  it('detects contradictions for French/English negation and antonym pairs', () => {
    const memory = new OrionIntelligentMemory();
    const a = memory.remember({
      subject: 'Termux',
      predicate: 'status',
      value: 'enabled',
      content: 'Termux bridge enabled',
      source: 'runtime',
    });
    const b = memory.remember({
      subject: 'Termux',
      predicate: 'status',
      value: 'disabled',
      content: 'Termux bridge disabled',
      source: 'runtime',
    });

    expect(b.relation).toBe(OrionMemoryRelation.CONTRADICTION);
    expect(b.conflictingFactIds).toContain(a.storedFact.id);
    expect(memory.conflicts().length).toBe(1);

    memory.remember({
      subject: 'Mode vocal',
      predicate: 'etat',
      value: 'actif',
      content: 'Mode vocal actif',
      source: 'user',
    });
    const negated = memory.remember({
      subject: 'Mode vocal',
      predicate: 'etat',
      value: 'non actif',
      content: 'Mode vocal non actif',
      source: 'user',
    });
    expect(negated.relation).toBe(OrionMemoryRelation.CONTRADICTION);
    expect(memory.conflicts().length).toBe(2);
  });

  it('rejects blank required fields and clamps confidence to [0, 1]', () => {
    const memory = new OrionIntelligentMemory();
    expect(() =>
      memory.remember({
        subject: ' ',
        predicate: 'p',
        value: 'v',
        content: 'c',
        source: 's',
      })
    ).toThrow();

    const clampedHigh = memory.remember({
      subject: 'S',
      predicate: 'P',
      value: 'V',
      content: 'C',
      source: 'src',
      confidence: 5,
    });
    expect(clampedHigh.storedFact.confidence).toBe(1);
  });

  it('supports remove, clear, snapshot, and restore safely', () => {
    const memory = new OrionIntelligentMemory();
    const added = memory.remember({
      subject: 'Projet',
      predicate: 'nom',
      value: 'ORION',
      content: 'ORION-ULTIMATE',
      source: 'test',
    });
    const snap = memory.snapshot();
    expect(memory.remove(added.storedFact.id)).toBe(true);
    expect(memory.snapshot().length).toBe(0);

    memory.restore(snap);
    expect(memory.snapshot().length).toBe(1);

    memory.clear();
    expect(memory.snapshot().length).toBe(0);
    expect(memory.search('ORION', 5)).toEqual([]);
  });
});
