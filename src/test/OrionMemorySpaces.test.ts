import { describe, expect, it } from 'vitest';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';

describe('OrionMemorySpacesManager privacy boundaries', () => {
  it('denies personal-memory access unless the user explicitly enabled it', () => {
    const manager = new OrionMemorySpacesManager();

    expect(manager.canAccess('personal', {
      operation: 'read',
      caller: 'core',
    }).allowed).toBe(false);

    expect(manager.canAccess('personal', {
      operation: 'read',
      caller: 'core',
      personalMemoryEnabled: false,
    }).allowed).toBe(false);

    expect(manager.canAccess('personal', {
      operation: 'read',
      caller: 'core',
      personalMemoryEnabled: true,
    }).allowed).toBe(true);
  });

  it('does not expose personal memory to external search after opt-in', () => {
    const manager = new OrionMemorySpacesManager();

    expect(manager.canAccess('personal', {
      operation: 'read',
      caller: 'external_search',
      personalMemoryEnabled: true,
    }).allowed).toBe(false);
  });

  it('fails closed while no durable encrypted vault backend is connected', () => {
    const manager = new OrionMemorySpacesManager();

    expect(manager.setVaultUnlocked(true, true).allowed).toBe(false);
    expect(manager.isVaultUnlocked()).toBe(false);
    expect(manager.canAccess('private_vault', {
      operation: 'read',
      caller: 'llm',
    }).allowed).toBe(false);
    expect(manager.canAccess('private_vault', {
      operation: 'read',
      caller: 'user',
    }).allowed).toBe(false);
    expect(manager.getBackendCoverage().find((item) => item.space === 'private_vault'))
      .toMatchObject({ connected: false, owner: 'ENCRYPTED_DURABLE_BACKEND_NOT_BOUND' });
    expect(manager.hasCompleteBackendCoverage()).toBe(false);
  });
});
