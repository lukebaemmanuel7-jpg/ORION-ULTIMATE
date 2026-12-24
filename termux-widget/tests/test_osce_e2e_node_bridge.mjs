#!/usr/bin/env node
// Real Node -> Python subprocess round-trip verification for orion_osce_bridge.py.
import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const bridgePath = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../server/orion_osce_bridge.py');

function runBridge(payload) {
  return new Promise((resolve, reject) => {
    const child = execFile('python3', [bridgePath], { timeout: 10_000 }, (err, stdout, stderr) => {
      if (err) return reject(err);
      resolve({ stdout, stderr });
    });
    child.stdin.write(JSON.stringify(payload) + '\n');
    child.stdin.end();
  });
}

const requests = [
  { taskType: 'matrix_operation', inputs: { matrix: [[1, 2], [3, 4]] } },
  { taskType: 'symbolic_simplify', inputs: { expression: 'x + x' } },
  { taskType: 'numerical_integration', inputs: { function: 'x**2', lowerBound: 0, upperBound: 1 } },
  { taskType: 'data_aggregation', inputs: { records: [{ k: 'a', v: 10 }, { k: 'a', v: 20 }], groupBy: 'k', aggregateColumn: 'v' } },
  { taskType: 'polars_aggregation', inputs: { records: [{ k: 'a', v: 10 }, { k: 'a', v: 20 }], groupBy: 'k', aggregateColumn: 'v' } },
  { taskType: 'statistical_regression', inputs: { y: [2, 4, 6], x: [1, 2, 3] } },
  { taskType: 'ml_classification_regression', inputs: { mode: 'cluster', k: 2, x: [[0, 0], [0.2, 0.1], [10, 10], [9.9, 10.1]] } },
  { taskType: 'optimization_linear', inputs: { objective: 3 } },
  { taskType: 'visualization_matplotlib', inputs: { values: [1, 3, 2, 4], title: 'E2E', kind: 'line' } },
  { taskType: 'visualization_plotly', inputs: { y: [2, 4, 6], title: 'E2E', kind: 'scatter' } },
  { taskType: 'signal_processing', inputs: { samples: [0, 1, 0, -1, 0, 1, 0, -1], sampleRateHz: 1000, rOhm: 1000, cFarad: 1e-6 } },
  { taskType: 'quantitative_finance', inputs: { cashFlows: [-1000, 400, 500, 600], discountRate: 0.1 } },
];

for (const req of requests) {
  const { stdout } = await runBridge(req);
  const lines = stdout.trim().split(/\r?\n/).filter(Boolean);
  assert.equal(lines.length, 1, `Expected single JSON line for ${req.taskType}`);
  const parsed = JSON.parse(lines[0]);
  assert.equal(parsed.ok, true, `Expected ok=true for ${req.taskType}`);
  assert.equal(parsed.provenance.coreValidated, false, `Bridge must never self-certify for ${req.taskType}`);
  assert.equal(parsed.provenance.requiresCoreValidation, true);
  assert.ok(['PYTHON_EXTERNAL_ENGINE', 'PYTHON_FALLBACK_PURE'].includes(parsed.executionMode));
  console.log(`[E2E OK] ${req.taskType} -> engine=${parsed.engineUsed} mode=${parsed.executionMode} coreValidated=${parsed.provenance.coreValidated}`);
}
