import { describe, expect, it } from 'vitest';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';

describe('OrionMemorySpacesManager experiential export and restore', () => {
  it('requires explicit approval for export and restore', () => {
    const manager = new OrionMemorySpacesManager();
    manager.record('experiential', {
      title: 'Méthode validée',
      content: 'Procédure de vérification.',
      source: 'test:review',
      epistemicStatus: 'verified_fact',
      userApproved: true,
    });

    expect(manager.snapshotExperiential()).toEqual([]);
    expect(manager.snapshotExperiential(true)).toHaveLength(1);
    expect(manager.restoreExperiential([], false)).toBe(false);
    expect(manager.snapshotExperiential(true)).toHaveLength(1);
  });

  it('downgrades imported verification and approval claims', () => {
    const manager = new OrionMemorySpacesManager();
    const restored = manager.restoreExperiential([{
      id: 'imported-record',
      space: 'experiential',
      title: 'Fait importé',
      content: 'Contenu fourni dans un fichier externe.',
      source: 'external:import',
      epistemicStatus: 'verified_fact',
      userApproved: true,
      createdAtMillis: 100,
    }], true);

    expect(restored).toBe(true);
    expect(manager.snapshotExperiential(true)[0]).toMatchObject({
      epistemicStatus: 'hypothesis',
      userApproved: false,
      source: 'external:import',
    });
  });

  it('rejects malformed restore atomically without erasing existing records', () => {
    const manager = new OrionMemorySpacesManager();
    manager.record('experiential', {
      title: 'À préserver',
      content: 'Donnée existante.',
      source: 'test:existing',
    });
    const result = manager.restoreExperiential([{
      id: 'invalid-record',
      space: 'experiential',
      title: 'Import invalide',
      content: 'Sans provenance',
      source: '',
      createdAtMillis: 100,
    }], true);

    expect(result).toBe(false);
    expect(manager.snapshotExperiential(true)).toHaveLength(1);
    expect(manager.snapshotExperiential(true)[0].title).toBe('À préserver');
  });
});
