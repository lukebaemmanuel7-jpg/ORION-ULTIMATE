import { describe, expect, it } from 'vitest';
import {
  ORION_CONNECTION_INTEGRATION_EXPECTATIONS,
  ORION_GROUPING_RUNTIME_CONTRACTS,
  ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS,
  ORION_MEMORY_RUNTIME_CONTRACTS,
  ORION_QWEN_LLAMA_RUNTIME_CONTRACT,
  buildOrionSpecializedDomainRuntimeContracts,
  validateOrionRuntimeArchitecture,
} from '../core/OrionArchitectureRuntime';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';
import { OrionSpecializedDomainEngine } from '../core/OrionSpecializedDomains';

describe('ORION runtime architecture consolidation', () => {
  it('exposes 32 main-domain contracts without claiming executable handlers', () => {
    expect(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS).toHaveLength(32);
    expect(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.every((domain) =>
      domain.executionStatus === 'ROUTE_PREPARED' &&
      domain.executorId === 'orion-main-domain:' + domain.id &&
      domain.catalogImplementationStatus === 'SPECIFICATION_ONLY'
    )).toBe(true);
    expect(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.every((domain) =>
      domain.responsibilities.length > 0 &&
      domain.capabilities.length > 0 &&
      domain.inputContract.length > 0 &&
      domain.outputContract.length > 0 &&
      domain.acceptanceCriteria.length > 0
    )).toBe(true);
  });

  it('maps all 32 main domains into the 11 derived groupings', () => {
    expect(ORION_GROUPING_RUNTIME_CONTRACTS).toHaveLength(11);
    expect(ORION_GROUPING_RUNTIME_CONTRACTS.every((group) =>
      group.purpose.length > 0 && group.responsibilities.length > 0 && group.inputs.length > 0 && group.outputs.length > 0
    )).toBe(true);
    const validation = validateOrionRuntimeArchitecture();
    expect(validation.valid).toBe(true);
    expect(validation.uncoveredMainDomainIds).toEqual([]);
  });

  it('keeps all ten specialized domains on-demand and returns them to idle', () => {
    const engine = new OrionSpecializedDomainEngine();
    const contracts = buildOrionSpecializedDomainRuntimeContracts(engine.listDomains());
    expect(contracts).toHaveLength(10);
    expect(contracts.every((domain) =>
      domain.activationPolicy === 'ON_DEMAND' &&
      domain.initialLifecycleState === 'PRET' &&
      domain.initialExecutionState === 'IDLE' &&
      domain.postExecutionState === 'IDLE' &&
      domain.physicalUnloadVerified === false
    )).toBe(true);
  });

  it('reports partial memory backend coverage while the private vault has no durable encrypted backend', () => {
    const manager = new OrionMemorySpacesManager();
    const emptyBackend = { search: () => [] };
    manager.bindBackend('personal', 'test-personal', emptyBackend);
    manager.bindBackend('operational', 'test-operational', emptyBackend);
    manager.bindBackend('knowledge', 'test-knowledge', emptyBackend);
    manager.bindBackend('system', 'test-system', emptyBackend);
    expect(manager.hasCompleteBackendCoverage()).toBe(false);
    expect(manager.getBackendCoverage().find((entry) => entry.space === 'private_vault')).toEqual({
      space: 'private_vault',
      connected: false,
      owner: 'ENCRYPTED_DURABLE_BACKEND_NOT_BOUND',
    });
    expect(manager.searchSpace('private_vault', '', 'llm')).toEqual([]);
    expect(manager.searchSpace('personal', '', 'core', { personalMemoryEnabled: false })).toEqual([]);
    expect(manager.searchSpace('system', '', 'external_search')).toEqual([]);
  });

  it('distinguishes the Termux bridge from the external llama.cpp server', () => {
    expect(ORION_QWEN_LLAMA_RUNTIME_CONTRACT.bridgeEndpoint).toBe('http://127.0.0.1:8080');
    expect(ORION_QWEN_LLAMA_RUNTIME_CONTRACT.llamaServerEndpoint).toBe('http://127.0.0.1:8081');
    expect(ORION_QWEN_LLAMA_RUNTIME_CONTRACT.serverProcessManagedByBridge).toBe(false);
  });

  it('declares exactly twelve connection expectations with honest partial statuses', () => {
    expect(ORION_CONNECTION_INTEGRATION_EXPECTATIONS).toHaveLength(12);
    expect(ORION_CONNECTION_INTEGRATION_EXPECTATIONS.find((connection) =>
      connection.id === 'core-to-domains'
    )?.currentStatus).toBe('DEGRADED');
    expect(ORION_CONNECTION_INTEGRATION_EXPECTATIONS.find((connection) =>
      connection.id === 'memory-to-core'
    )?.currentStatus).toBe('PARTIAL');
  });

  it('exposes six memory-space runtime contracts', () => {
    expect(ORION_MEMORY_RUNTIME_CONTRACTS).toHaveLength(6);
    expect(ORION_MEMORY_RUNTIME_CONTRACTS.find((space) =>
      space.id === 'private_vault'
    )?.llmAccess).toBe('NEVER_AUTO_INJECT');
  });
});
