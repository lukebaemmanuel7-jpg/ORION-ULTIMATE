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
import { verifyConnectionRegistry } from '../core/OrionArchitectureRegistry';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';
import { OrionSpecializedDomainEngine } from '../core/OrionSpecializedDomains';

describe('ORION runtime architecture consolidation', () => {
  it('exposes 32 main-domain contracts without claiming executable handlers', () => {
    expect(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS).toHaveLength(32);
    expect(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.every((domain) =>
      domain.executionStatus === 'SPECIFICATION_ONLY' && domain.executorId === null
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

  it('connects all six memory spaces through the facade without opening the private vault', () => {
    const manager = new OrionMemorySpacesManager();
    const emptyBackend = { search: () => [] };
    const personalBackend = { search: () => [{ id: 'personal-1', title: 'Préférence', content: 'Langue française', source: 'test' }] };
    manager.bindBackend('personal', 'test-personal', personalBackend);
    manager.bindBackend('operational', 'test-operational', emptyBackend);
    manager.bindBackend('knowledge', 'test-knowledge', emptyBackend);
    manager.bindBackend('system', 'test-system', emptyBackend);
    expect(manager.hasCompleteBackendCoverage()).toBe(true);
    expect(manager.searchSpace('private_vault', '', 'llm')).toEqual([]);
    expect(manager.searchSpace('personal', '', 'core')).toEqual([]);
    expect(manager.searchSpace('personal', '', 'core', { personalMemoryEnabled: false })).toEqual([]);
    expect(manager.searchSpace('personal', '', 'core', { personalMemoryEnabled: true })).toHaveLength(1);
    expect(manager.searchSpace('system', '', 'external_search')).toEqual([]);
  });


  it('keeps private-vault backup and restore disabled until authenticated encryption is verified', () => {
    const manager = new OrionMemorySpacesManager();
    const entry = { id: 'vault-1', space: 'private_vault' as const, title: 'Secret', content: 'Private record', source: 'test', createdAtMillis: 1 };
    expect(manager.snapshotVaultForEncryptedBackup()).toEqual([]);
    expect(manager.restoreVaultFromEncryptedBackup([entry])).toBe(false);
    expect(manager.setVaultUnlocked(true, true).allowed).toBe(true);
    expect(manager.restoreVaultFromEncryptedBackup([entry])).toBe(false);
    expect(manager.snapshotVaultForEncryptedBackup()).toEqual([]);
    expect(manager.setVaultUnlocked(false, true).allowed).toBe(true);
  });

  it('returns detached memory records and policies instead of mutable internal references', () => {
    const manager = new OrionMemorySpacesManager();
    expect(manager.setVaultUnlocked(true, true).allowed).toBe(true);
    const saved = manager.record('private_vault', {
      title: 'Secret',
      content: 'Original content',
      source: 'test',
    });
    expect(saved.ok).toBe(true);
    saved.record!.content = 'Tampered returned object';
    const listed = manager.listRecords('private_vault', 'user');
    listed[0].content = 'Tampered listed object';
    const policies = manager.listPolicies();
    policies.find((policy) => policy.id === 'personal')!.label = 'Tampered policy';
    expect(manager.listRecords('private_vault', 'user')[0].content).toBe('Original content');
    expect(manager.snapshotVaultForEncryptedBackup()).toEqual([]);
    expect(manager.listPolicies().find((policy) => policy.id === 'personal')?.label).toBe('Mémoire personnelle');
  });

  it('does not report the memory connection healthy before encryption, migration, and recovery are verified', () => {
    const records = verifyConnectionRegistry({
      bridgeReachable: false,
      modelReachable: false,
      externalSearchEnabled: false,
      personalMemoryEnabled: false,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
      hasUnifiedMemoryFacade: true,
      hasMemoryAccessRouted: true,
    });
    expect(records.find((record) => record.id === 'memory-to-core')?.status).toBe('DEGRADE');
    expect(records.find((record) => record.id === 'memory-to-core')?.detail).toContain('chiffrement au repos');
    const partiallyVerified = verifyConnectionRegistry({
      bridgeReachable: false,
      modelReachable: false,
      externalSearchEnabled: false,
      personalMemoryEnabled: false,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
      hasUnifiedMemoryFacade: true,
      hasMemoryAccessRouted: true,
      hasMemoryMigrationIntegrity: true,
    });
    expect(partiallyVerified.find((record) => record.id === 'memory-to-core')?.detail).not.toContain('intégrité de migration');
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
