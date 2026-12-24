import { describe, expect, it, vi } from 'vitest';
import { OrionCore } from '../core/OrionCore';
import { OrionMasterAgent } from '../core/OrionMasterAgent';
import type { OrionModelGateway, OrionSearchProvider } from '../core/types';
import {
  ORION_OSCE_ENGINES,
  ORION_OSCE_FAMILIES,
  OrionOsceOrchestrator,
  getOrionOsceCatalogSummary,
  parseAndSanitizeOsceBridgeResponse,
  type OrionOsceBridgeTransport,
} from '../core/OrionScienceEngine';

describe('ORION OSCE v3.6.1-R2 catalog and governance', () => {
  it('registers 10 scientific families and 10 core engines under CORE authority', () => {
    expect(ORION_OSCE_FAMILIES).toHaveLength(10);
    const summary = getOrionOsceCatalogSummary();
    expect(summary.version).toBe('3.6.1-R2');
    expect(summary.coreEngineCount).toBe(10);
    expect(summary.governingAuthority).toBe('CORE');
    for (const lib of ['NumPy', 'SymPy', 'SciPy', 'pandas', 'Polars', 'statsmodels', 'scikit-learn', 'OR-Tools', 'Matplotlib', 'Plotly']) {
      expect(ORION_OSCE_ENGINES.some((e) => e.libraryName === lib)).toBe(true);
    }
  });

  it('keeps OR-Tools and optional compiled engines honestly flagged', () => {
    const ortools = ORION_OSCE_ENGINES.find((e) => e.libraryName === 'OR-Tools');
    const quantlib = ORION_OSCE_ENGINES.find((e) => e.libraryName === 'QuantLib');
    expect(ortools?.termuxSupported).toBe(false);
    expect(quantlib?.taskType).toBeNull();
  });
});

describe('OrionOsceOrchestrator local deterministic fallback', () => {
  it('executes all 6 task types locally with explicit fallback mode and coreValidated=false', () => {
    const orch = new OrionOsceOrchestrator();

    const matrix = orch.execute({ taskType: 'matrix_operation', inputs: { matrix: [[1, 2], [3, 4]] } });
    expect(matrix.ok).toBe(true);
    expect(matrix.executionMode).toBe('LOCAL_DETERMINISTIC_FALLBACK');
    expect(matrix.provenance.coreValidated).toBe(false);
    expect(matrix.output).toMatchObject({ shape: [2, 2], sum: 10, mean: 2.5, trace: 5 });

    const sym = orch.execute({ taskType: 'symbolic_simplify', inputs: { expression: 'x + x' } });
    expect(sym.ok).toBe(true);
    expect(sym.output).toMatchObject({ simplified: '2*x' });

    const integ = orch.execute({ taskType: 'numerical_integration', inputs: { function: 'x**2', lowerBound: 0, upperBound: 1 } });
    expect(integ.ok).toBe(true);
    expect((integ.output as { integral: number }).integral).toBeCloseTo(1 / 3, 4);

    const agg = orch.execute({
      taskType: 'data_aggregation',
      inputs: {
        records: [{ dept: 'A', val: 10 }, { dept: 'A', val: 20 }],
        groupBy: 'dept',
        aggregateColumn: 'val',
      },
    });
    expect(agg.ok).toBe(true);
    expect(agg.output).toMatchObject({ rowCount: 2 });

    const reg = orch.execute({ taskType: 'statistical_regression', inputs: { y: [2, 4, 6], x: [1, 2, 3] } });
    expect(reg.ok).toBe(true);
    expect((reg.output as { rvalue_sq: number }).rvalue_sq).toBeCloseTo(1, 5);

    const opt = orch.execute({ taskType: 'optimization_linear', inputs: { objective: 3 } });
    expect(opt.ok).toBe(true);
    expect((opt.output as { objective_value: number }).objective_value).toBeCloseTo(32.4, 4);

    const polars = orch.execute({
      taskType: 'polars_aggregation',
      inputs: {
        records: [{ dept: 'A', val: 15 }, { dept: 'A', val: 25 }],
        groupBy: 'dept',
        aggregateColumn: 'val',
      },
    });
    expect(polars.ok).toBe(true);
    expect(polars.provenance.libraryName).toBe('Polars');

    const mlCluster = orch.execute({
      taskType: 'ml_classification_regression',
      inputs: { mode: 'cluster', k: 2, x: [[0, 0], [0.2, 0.1], [10, 10], [10.1, 9.9]] },
    });
    expect(mlCluster.ok).toBe(true);
    expect(mlCluster.output).toMatchObject({ mode: 'cluster', k: 2 });

    const mpl = orch.execute({
      taskType: 'visualization_matplotlib',
      inputs: { values: [1, 4, 2, 8], title: 'Signal <test>', kind: 'bar' },
    });
    expect(mpl.ok).toBe(true);
    const svgOut = (mpl.output as { svg: string }).svg;
    expect(svgOut).toContain('<svg');
    expect(svgOut).toContain('&lt;test&gt;');

    const plotly = orch.execute({
      taskType: 'visualization_plotly',
      inputs: { y: [2, 4, 6], title: 'Courbe' },
    });
    expect(plotly.ok).toBe(true);
    expect((plotly.output as { format: string }).format).toBe('plotly-json');

    const sig = orch.execute({
      taskType: 'signal_processing',
      inputs: { samples: [0, 1, 0, -1, 0, 1, 0, -1], sampleRateHz: 1000, rOhm: 1000, cFarad: 1e-6 },
    });
    expect(sig.ok).toBe(true);
    expect((sig.output as { dominantFrequencyHz: number }).dominantFrequencyHz).toBeCloseTo(250, 2);
    expect((sig.output as { electronics: { rcCutoffHz: number } }).electronics.rcCutoffHz).toBeCloseTo(159.15, 1);

    const fin = orch.execute({
      taskType: 'quantitative_finance',
      inputs: { cashFlows: [-1000, 400, 500, 600], discountRate: 0.1, returns: [0.02, 0.04, 0.01, 0.03] },
    });
    expect(fin.ok).toBe(true);
    expect((fin.output as { npv: number; irr: number }).npv).toBeCloseTo(227.648, 2);
    expect((fin.output as { irr: number }).irr).toBeGreaterThan(0.2);
  });

  it('rejects oversized inputs, unsafe expressions, disallowed identifiers and non-finite values', () => {
    const orch = new OrionOsceOrchestrator();
    const big = orch.execute({
      taskType: 'matrix_operation',
      inputs: { matrix: Array.from({ length: 1001 }, () => [1]) },
    });
    expect(big.ok).toBe(false);
    expect(big.error).toContain('MATRIX_ROWS_EXCEED_LIMIT');

    const unsafe = orch.execute({
      taskType: 'symbolic_simplify',
      inputs: { expression: "__import__('os').system('ls')" },
    });
    expect(unsafe.ok).toBe(false);
    expect(unsafe.error).toContain('UNSAFE_CHARACTERS_IN_EXPRESSION');

    const disallowed = orch.execute({
      taskType: 'symbolic_simplify',
      inputs: { expression: 'eval(x)' },
    });
    expect(disallowed.ok).toBe(false);
    expect(disallowed.error).toContain('DISALLOWED_IDENTIFIER_IN_EXPRESSION');

    const nan = orch.execute({
      taskType: 'matrix_operation',
      inputs: { matrix: [[Number.NaN]] },
    });
    expect(nan.ok).toBe(false);
    expect(nan.error).toContain('NON_FINITE_NUMERICAL_VALUE');

    const ragged = orch.execute({
      taskType: 'matrix_operation',
      inputs: { matrix: [[1, 2], [3]] },
    });
    expect(ragged.ok).toBe(false);
    expect(ragged.error).toContain('MATRIX_RAGGED_ROWS');
  });
});

describe('CORE validation gate and bridge response sanitization', () => {
  it('allows only validateAndCertifyResult() to stamp coreValidated=true', () => {
    const orch = new OrionOsceOrchestrator();
    const raw = orch.execute({ taskType: 'matrix_operation', inputs: { matrix: [[2, 0], [0, 3]] } });
    expect(raw.provenance.coreValidated).toBe(false);

    const certified = orch.validateAndCertifyResult(raw);
    expect(certified.ok).toBe(true);
    expect(certified.provenance.coreValidated).toBe(true);

    const badNan = orch.validateAndCertifyResult({ ...raw, output: { sum: Number.NaN } });
    expect(badNan.ok).toBe(false);
    expect(badNan.provenance.coreValidated).toBe(false);

    const badInf = orch.validateAndCertifyResult({ ...raw, output: { sum: Number.POSITIVE_INFINITY } });
    expect(badInf.ok).toBe(false);
    expect(badInf.provenance.coreValidated).toBe(false);

    const badNull = orch.validateAndCertifyResult({ ...raw, output: null });
    expect(badNull.ok).toBe(false);
    expect(badNull.provenance.coreValidated).toBe(false);
  });

  it('rejects malformed stdout, multiline stdout, nonzero exits and spoofed coreValidated=true from Python', () => {
    const malformed = parseAndSanitizeOsceBridgeResponse('not-json', 0, 'matrix_operation');
    expect(malformed.ok).toBe(false);
    expect(malformed.error).toContain('BRIDGE_MALFORMED_JSON');

    const multiline = parseAndSanitizeOsceBridgeResponse('{"ok":true}\n{"ok":true}', 0, 'matrix_operation');
    expect(multiline.ok).toBe(false);
    expect(multiline.error).toBe('BRIDGE_UNEXPECTED_MULTILINE_STDOUT');

    const crashed = parseAndSanitizeOsceBridgeResponse('', 1, 'matrix_operation');
    expect(crashed.ok).toBe(false);
    expect(crashed.error).toContain('exitCode=1');

    const spoofed = parseAndSanitizeOsceBridgeResponse(
      JSON.stringify({
        ok: true,
        engineUsed: 'numpy',
        executionMode: 'PYTHON_EXTERNAL_ENGINE',
        output: { sum: 10 },
        provenance: { coreValidated: true, requiresCoreValidation: true },
      }),
      0,
      'matrix_operation',
    );
    expect(spoofed.ok).toBe(false);
    expect(spoofed.error).toBe('BRIDGE_SELF_CERTIFICATION_REJECTED');
    expect(spoofed.provenance.coreValidated).toBe(false);
    expect(spoofed.provenance.selfCertificationBlocked).toBe(true);
  });

  it('sanitizes valid transport responses and handles timeouts without throwing into CORE', async () => {
    const validTransport: OrionOsceBridgeTransport = {
      id: 'stub-valid-bridge',
      async send() {
        return {
          exitCode: 0,
          stdout: JSON.stringify({
            ok: true,
            engineUsed: 'numpy',
            executionMode: 'PYTHON_FALLBACK_PURE',
            output: { shape: [2, 2], sum: 10, mean: 2.5, trace: 5 },
            provenance: {
              engineId: 'engine-numpy',
              libraryName: 'NumPy',
              pythonPackage: 'numpy',
              familyName: 'Calcul numérique et matriciel',
              coreValidated: false,
              requiresCoreValidation: true,
            },
          }),
        };
      },
    };
    const orch = new OrionOsceOrchestrator(validTransport);
    const raw = await orch.executeViaBridge({ taskType: 'matrix_operation', inputs: { matrix: [[1, 2], [3, 4]] } });
    expect(raw.ok).toBe(true);
    expect(raw.executionMode).toBe('PYTHON_FALLBACK_PURE');
    expect(raw.provenance.coreValidated).toBe(false);

    const certified = orch.validateAndCertifyResult(raw);
    expect(certified.ok).toBe(true);
    expect(certified.provenance.coreValidated).toBe(true);

    orch.setBridgeTransport({
      id: 'timeout-transport',
      async send() {
        throw new Error('BRIDGE_TIMEOUT_EXCEEDED');
      },
    });
    const timedOut = await orch.executeViaBridge({ taskType: 'matrix_operation', inputs: { matrix: [[1, 2]] } });
    expect(timedOut.ok).toBe(false);
    expect(timedOut.executionMode).toBe('PYTHON_BRIDGE_ERROR');
    expect(timedOut.error).toBe('BRIDGE_TIMEOUT_EXCEEDED');
    expect(timedOut.provenance.coreValidated).toBe(false);
  });
});


describe('OSCE v3.6.1-R1.1 security hardening', () => {
  it('rejects null exitCode, invalid executionMode, mode mismatch, negative durationMs and incomplete native provenance', () => {
    const nullExit = parseAndSanitizeOsceBridgeResponse('{"ok":true}', null, 'matrix_operation');
    expect(nullExit.ok).toBe(false);
    expect(nullExit.error).toBe('BRIDGE_PROCESS_TERMINATED_OR_UNKNOWN_EXIT');

    const badMode = parseAndSanitizeOsceBridgeResponse(
      JSON.stringify({ ok: true, executionMode: 'TRUST_ME_NATIVE', output: { sum: 1 } }),
      0,
      'matrix_operation',
    );
    expect(badMode.ok).toBe(false);
    expect(badMode.error).toContain('BRIDGE_INVALID_EXECUTION_MODE');

    const mismatch = parseAndSanitizeOsceBridgeResponse(
      JSON.stringify({
        ok: true,
        executionMode: 'PYTHON_FALLBACK_PURE',
        output: { sum: 1 },
        provenance: { executionMode: 'PYTHON_EXTERNAL_ENGINE', coreValidated: false, requiresCoreValidation: true },
      }),
      0,
      'matrix_operation',
    );
    expect(mismatch.ok).toBe(false);
    expect(mismatch.error).toBe('BRIDGE_PROVENANCE_MODE_MISMATCH');

    const negDuration = parseAndSanitizeOsceBridgeResponse(
      JSON.stringify({
        ok: true,
        executionMode: 'PYTHON_FALLBACK_PURE',
        output: { sum: 1 },
        durationMs: -5,
        provenance: { coreValidated: false, requiresCoreValidation: true },
      }),
      0,
      'matrix_operation',
    );
    expect(negDuration.ok).toBe(false);
    expect(negDuration.error).toBe('BRIDGE_INVALID_DURATION_MS');

    const fakeNative = parseAndSanitizeOsceBridgeResponse(
      JSON.stringify({
        ok: true,
        executionMode: 'PYTHON_EXTERNAL_ENGINE',
        output: { sum: 1 },
        provenance: { modulePath: 'pure-python-fallback', libraryVersion: 'stdlib', coreValidated: false, requiresCoreValidation: true },
      }),
      0,
      'matrix_operation',
    );
    expect(fakeNative.ok).toBe(false);
    expect(fakeNative.error).toBe('BRIDGE_INCONSISTENT_NATIVE_PROVENANCE');
  });

  it('hardens validateAndCertifyResult() against pre-certified inputs, error modes and provenance mismatch', () => {
    const orch = new OrionOsceOrchestrator();
    const raw = orch.execute({ taskType: 'matrix_operation', inputs: { matrix: [[1, 2], [3, 4]] } });

    const preCertified = orch.validateAndCertifyResult({
      ...raw,
      provenance: { ...raw.provenance, coreValidated: true },
    });
    expect(preCertified.ok).toBe(false);
    expect(preCertified.error).toContain('Pre-certified input rejected');

    const errorMode = orch.validateAndCertifyResult({
      ...raw,
      executionMode: 'PYTHON_BRIDGE_ERROR',
      provenance: { ...raw.provenance, executionMode: 'PYTHON_BRIDGE_ERROR' },
    });
    expect(errorMode.ok).toBe(false);
    expect(errorMode.error).toContain('Non-certifiable executionMode');

    const modeMismatch = orch.validateAndCertifyResult({
      ...raw,
      provenance: { ...raw.provenance, executionMode: 'PYTHON_FALLBACK_PURE' },
    });
    expect(modeMismatch.ok).toBe(false);
    expect(modeMismatch.error).toContain('Execution mode provenance mismatch');
  });

  it('enforces strict TS input checks matching the Python bridge', () => {
    const orch = new OrionOsceOrchestrator();
    expect(orch.execute({ taskType: 'matrix_operation', inputs: { matrix: [1, 2, 3] } }).error).toBe('MATRIX_MUST_BE_2D');
    expect(orch.execute({ taskType: 'matrix_operation', inputs: { matrix: [[1], 2] } }).error).toBe('MATRIX_MUST_BE_2D');
    expect(orch.execute({ taskType: 'symbolic_simplify', inputs: { expression: 'x.y' } }).ok).toBe(false);
    expect(orch.execute({ taskType: 'symbolic_simplify', inputs: { expression: '1..2' } }).error).toBe('INVALID_EXPRESSION_SYNTAX');
    expect(orch.execute({ taskType: 'symbolic_simplify', inputs: { expression: 'sin(x,y)' } }).error).toBe('UNSAFE_CHARACTERS_IN_EXPRESSION');
    expect(orch.execute({ taskType: 'symbolic_simplify', inputs: { expression: 'x**999999999' } }).error).toContain('EXPRESSION_EXPONENT_TOO_LARGE');
    expect(orch.execute({ taskType: 'numerical_integration', inputs: { function: 'x', lowerBound: true, upperBound: 2 } }).error).toContain('NON_NUMERIC_VALUE');
    expect(orch.execute({ taskType: 'numerical_integration', inputs: { function: 'x', lowerBound: null, upperBound: 2 } }).error).toContain('NON_NUMERIC_VALUE');
    expect(orch.execute({ taskType: 'numerical_integration', inputs: { function: 'x', lowerBound: '', upperBound: 2 } }).error).toContain('NON_NUMERIC_VALUE');
    expect(orch.execute({ taskType: 'optimization_linear', inputs: { objective: false } }).error).toContain('NON_NUMERIC_VALUE');
    expect(orch.execute({ taskType: 'statistical_regression', inputs: { x: [[1, 2], [3]], y: [1, 2] } }).error).toBe('REGRESSION_RAGGED_ROWS');
    expect(orch.execute({ taskType: 'statistical_regression', inputs: { x: [[1, 2], [3, 4]], y: [1, 2] } }).error).toBe('MULTIVARIATE_REGRESSION_REQUIRES_STATSMODELS');
    expect(orch.execute({ taskType: 'data_aggregation', inputs: { records: [{ g: 'a', v: 10 }, { g: 'a' }], groupBy: 'g', aggregateColumn: 'v' } }).error).toContain('MISSING_AGGREGATE_COLUMN_VALUE');
    expect(orch.execute({ taskType: 'data_aggregation', inputs: { records: [{ g: 'a', nested: { k: 1 } }], groupBy: 'g' } }).error).toBe('RECORD_VALUE_UNSUPPORTED_TYPE');

    const hugeUtf8 = 'é'.repeat(1_100_000);
    expect(orch.execute({ taskType: 'data_aggregation', inputs: { records: [{ g: hugeUtf8 }] } }).error).toContain('REQUEST_TOO_LARGE');
  });

  it('enforces an autonomous timeout in executeViaBridge even when transport hangs', async () => {
    const hanging: OrionOsceBridgeTransport = {
      id: 'hanging-transport',
      async send() {
        return new Promise(() => {
          // Intentionally never resolves
        });
      },
    };
    const orch = new OrionOsceOrchestrator(hanging);
    const res = await orch.executeViaBridge(
      { taskType: 'matrix_operation', inputs: { matrix: [[1, 2], [3, 4]] } },
      { timeoutMs: 40 },
    );
    expect(res.ok).toBe(false);
    expect(res.executionMode).toBe('PYTHON_BRIDGE_ERROR');
    expect(res.error).toBe('BRIDGE_TIMEOUT_EXCEEDED');
    expect(res.provenance.coreValidated).toBe(false);
  });
});

describe('OrionCore OSCE integration (R1.1)', () => {
  function makeTestCore(osceBridgeTransport?: OrionOsceBridgeTransport) {
    const gateway: OrionModelGateway = {
      generate: vi.fn(async () => ({ answer: 'unused-qwen', provider: 'qwen-test', model: 'qwen-test' })),
    };
    const searchProvider: OrionSearchProvider = {
      id: 'test-search',
      label: 'Test Search',
      search: vi.fn(async () => []),
    };
    const core = new OrionCore({
      modelGateway: gateway,
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider,
      masterAgent: new OrionMasterAgent({}),
      osceBridgeTransport,
    });
    return { core, gateway };
  }

  it('registers engine-osce, executes fallback without calling Qwen, certifies in CORE, and keeps Thoth intact', async () => {
    const { core, gateway } = makeTestCore();
    expect(core.getLifecycleManager().get('engine-osce')?.state).toBe('PRET');
    expect(core.getOsceStatus().bridgeConfigured).toBe(false);

    const thothReply = await core.respond('2 + 2', []);
    expect(thothReply.provider).toBe('orion-thoth-deterministic');
    expect(thothReply.text).toContain('4');

    const res = await core.executeOsceTask({
      taskType: 'matrix_operation',
      inputs: { matrix: [[1, 2], [3, 4]] },
    });
    expect(res.ok).toBe(true);
    expect(res.executionMode).toBe('LOCAL_DETERMINISTIC_FALLBACK');
    expect(res.provenance.coreValidated).toBe(true);
    expect(core.getLifecycleManager().get('engine-osce')?.state).toBe('PRET');
    expect(gateway.generate).not.toHaveBeenCalled();
  });

  it('routes bridge results through CORE certification and blocks spoofed Python self-certification', async () => {
    const spoofedTransport: OrionOsceBridgeTransport = {
      id: 'spoofed-bridge',
      async send() {
        return {
          exitCode: 0,
          stdout: JSON.stringify({
            ok: true,
            engineUsed: 'numpy',
            executionMode: 'PYTHON_EXTERNAL_ENGINE',
            output: { sum: 10 },
            provenance: {
              engineId: 'engine-numpy',
              libraryName: 'NumPy',
              pythonPackage: 'numpy',
              familyName: 'Calcul numérique et matriciel',
              modulePath: '/usr/lib/python3/numpy/__init__.py',
              libraryVersion: '2.0.0',
              coreValidated: true,
              requiresCoreValidation: true,
            },
          }),
        };
      },
    };
    const { core, gateway } = makeTestCore(spoofedTransport);
    const blocked = await core.executeOsceTask({
      taskType: 'matrix_operation',
      inputs: { matrix: [[1, 2], [3, 4]] },
    });
    expect(blocked.ok).toBe(false);
    expect(blocked.provenance.selfCertificationBlocked).toBe(true);
    expect(blocked.provenance.coreValidated).toBe(false);
    expect(gateway.generate).not.toHaveBeenCalled();
  });
});
