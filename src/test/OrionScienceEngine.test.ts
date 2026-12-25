import { describe, expect, it } from 'vitest';
import { computeStatistics } from '../core/OrionScienceEngine';

describe('OrionScienceEngine numerical bounds', () => {
  it('preserves population statistics for ordinary finite values', () => {
    expect(computeStatistics([1, 2, 3, 4])).toMatchObject({
      count: 4,
      sum: 10,
      mean: 2.5,
      median: 2.5,
      min: 1,
      max: 4,
      variance: 1.25,
    });
  });

  it('rejects a sum that overflows the supported numeric range', () => {
    expect(() => computeStatistics([1e308, 1e308]))
      .toThrow('Somme hors limites numériques.');
  });

  it('rejects variance accumulation outside the supported numeric range', () => {
    expect(() => computeStatistics([-1e308, 1e308]))
      .toThrow('Variance hors limites numériques.');
  });
});
