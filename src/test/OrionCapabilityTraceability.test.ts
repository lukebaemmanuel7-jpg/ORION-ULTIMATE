import { describe, expect, it } from 'vitest';
import {
  getOrionCapabilityTraceabilitySummary,
  ORION_CAPABILITY_TRACEABILITY,
  ORION_CAPABILITY_TRACEABILITY_SOURCES,
  validateOrionCapabilityTraceability,
} from '../core/OrionCapabilityTraceability';
import {
  ORION_COMPARATIVE_14_SUB_CAPABILITIES,
  ORION_OFFICIAL_50_CAPABILITIES,
} from '../core/OrionMasterArchitecture';

describe('ORION — registre historique de traçabilité des 64 capacités', () => {
  it('reconciles 50 phase-1 capabilities and 14 phase-2 complementary capabilities', () => {
    expect(ORION_CAPABILITY_TRACEABILITY).toHaveLength(64);
    expect(ORION_CAPABILITY_TRACEABILITY.filter((item) => item.phase === 1)).toHaveLength(50);
    expect(ORION_CAPABILITY_TRACEABILITY.filter((item) => item.phase === 2)).toHaveLength(14);
    expect(ORION_CAPABILITY_TRACEABILITY.map((item) => item.id)).toEqual(
      Array.from({ length: 64 }, (_, index) => index + 1)
    );
    expect(validateOrionCapabilityTraceability()).toEqual([]);
  });

  it('keeps the restored master labels and the historical 64-register wording side by side', () => {
    expect(ORION_CAPABILITY_TRACEABILITY.filter((item) => item.phase === 1).map((item) => item.label))
      .toEqual(ORION_OFFICIAL_50_CAPABILITIES);
    expect(ORION_CAPABILITY_TRACEABILITY.some((item) => item.label !== item.historicalLabel)).toBe(true);
  });

  it('links every phase-2 requirement to the exact 14-row comparative matrix', () => {
    expect(ORION_CAPABILITY_TRACEABILITY.filter((item) => item.phase === 2).map((item) => item.comparativeLabel))
      .toEqual(ORION_COMPARATIVE_14_SUB_CAPABILITIES.map((item) => item.label));
    expect(ORION_CAPABILITY_TRACEABILITY.filter((item) => item.phase === 2).map((item) => item.id))
      .toEqual(Array.from({ length: 14 }, (_, index) => index + 51));
  });

  it('does not promote unverified source statuses or fabricate tests/evidence', () => {
    expect(ORION_CAPABILITY_TRACEABILITY.every((item) => item.status === 'audit_pending')).toBe(true);
    expect(ORION_CAPABILITY_TRACEABILITY.every((item) => item.tests.length === 0 && item.evidence.length === 0)).toBe(true);
    expect(getOrionCapabilityTraceabilitySummary()).toEqual({
      total: 64,
      phase1: 50,
      phase2: 14,
      byStatus: {
        audit_pending: 64,
        not_started: 0,
        in_development: 0,
        implemented: 0,
        core_connected: 0,
        tested: 0,
        validated: 0,
        validated_on_device: 0,
        blocked: 0,
      },
      linkedTests: 0,
      evidenceItems: 0,
    });
  });

  it('preserves verifiable provenance for both historical sources', () => {
    expect(ORION_CAPABILITY_TRACEABILITY_SOURCES.phase1Master.commitSha)
      .toBe('9472e0290f623f1db65f1f254e759fb4fdd4829d');
    expect(ORION_CAPABILITY_TRACEABILITY_SOURCES.phase2Comparative.commitSha)
      .toBe('6101639c772de0c449caf8291dc6ab39b989e44e');
    expect(ORION_CAPABILITY_TRACEABILITY_SOURCES.historical64Register.blobSha)
      .toBe('12ca86a5f771a0e55d57d7231d59deea96d784dc');
  });
});
