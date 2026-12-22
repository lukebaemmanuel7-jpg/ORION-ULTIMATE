import { describe, expect, it } from 'vitest';
import {
  CAPABILITY_SOURCE,
  getOrionCapabilityTraceabilitySummary,
  ORION_PHASE1_CAPABILITIES,
  ORION_PHASE2_SUBCAPABILITIES,
  validateCapabilityTraceability,
} from '../core/OrionCapabilityTraceability';

describe('ORION capability traceability — recovered master requirements', () => {
  it('preserves the exact 50 Phase-1 requirement labels', () => {
    expect(ORION_PHASE1_CAPABILITIES).toHaveLength(50);
    expect(ORION_PHASE1_CAPABILITIES.map((item) => item.id)).toEqual(
      Array.from({ length: 50 }, (_, index) => index + 1)
    );
    expect(ORION_PHASE1_CAPABILITIES.every((item) => item.required)).toBe(true);
  });

  it('preserves the exact 14 Phase-2 comparison labels and both ownership flags', () => {
    expect(ORION_PHASE2_SUBCAPABILITIES).toHaveLength(14);
    expect(ORION_PHASE2_SUBCAPABILITIES.map((item) => item.id)).toEqual(
      Array.from({ length: 14 }, (_, index) => index + 1)
    );
    expect(ORION_PHASE2_SUBCAPABILITIES.filter((item) => item.orionSpecific).map((item) => item.id))
      .toEqual([11, 13, 14]);
  });

  it('keeps historical communicated states separate from technical validation', () => {
    expect(ORION_PHASE2_SUBCAPABILITIES.filter((item) => item.communicatedStatus === 'PARTIAL').map((item) => item.id))
      .toEqual([1, 2, 4, 11, 14]);
    expect([...ORION_PHASE1_CAPABILITIES, ...ORION_PHASE2_SUBCAPABILITIES]
      .every((item) => item.validationStatus === 'PENDING')).toBe(true);
    expect(getOrionCapabilityTraceabilitySummary()).toEqual({
      phase1: 50, phase2: 14, total: 64, validationPending: 64,
    });
  });

  it('retains source provenance and a valid, contiguous catalogue', () => {
    expect(CAPABILITY_SOURCE.phase1HistoricalCommit).toBe('9472e0290f623f1db65f1f254e759fb4fdd4829d');
    expect(CAPABILITY_SOURCE.phase2HistoricalCommit).toBe('6101639c772de0c449caf8291dc6ab39b989e44e');
    expect(validateCapabilityTraceability()).toEqual([]);
  });
});
