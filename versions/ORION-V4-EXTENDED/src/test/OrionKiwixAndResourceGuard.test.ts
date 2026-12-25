import { describe, expect, it } from 'vitest';
import {
  DEFAULT_STORAGE_RESERVE_MB,
  OrionKiwixLibrary,
  computeSha256Hex,
  evaluateStorageBudget,
  isAllowedKiwixSourceUrl,
  verifyArchiveSha256,
} from '../core/OrionKiwixLibrary';
import {
  OrionResourceGuard,
  PROTECTED_CLASS_A_GROUP_IDS,
  evaluateResourceSnapshot,
} from '../core/OrionResourceGuard';

describe('OrionKiwixLibrary', () => {
  it('démarre honnêtement avec toutes les archives en RESSOURCE_ABSENTE et sans SHA-256 factice', () => {
    const library = new OrionKiwixLibrary();
    const summary = library.getSummary();
    expect(summary.totalEntries).toBeGreaterThanOrEqual(5);
    expect(summary.installedCount).toBe(0);
    expect(summary.verifiedCount).toBe(0);
    expect(summary.absentCount).toBe(summary.totalEntries);
    for (const entry of library.getCatalog()) {
      expect(entry.status).toBe('RESSOURCE_ABSENTE');
      expect(entry.expectedSha256).toBeNull();
      expect(entry.installed).toBe(false);
    }
  });

  it('filtre correctement le catalogue par mot-clé, langue et catégorie', () => {
    const library = new OrionKiwixLibrary();
    expect(library.searchCatalog('wikimed', 'fr', 'medecine').length).toBe(1);
    expect(library.searchCatalog('wikimed', 'en').length).toBe(0);
  });

  it('applique une liste blanche HTTPS stricte pour les sources Kiwix', () => {
    expect(isAllowedKiwixSourceUrl('https://download.kiwix.org/zim/wikipedia/')).toBe(true);
    expect(isAllowedKiwixSourceUrl('https://library.kiwix.org/catalog/')).toBe(true);
    expect(isAllowedKiwixSourceUrl('http://download.kiwix.org/zim/wikipedia/')).toBe(false);
    expect(isAllowedKiwixSourceUrl('https://evil.example.com/fake.zim')).toBe(false);
    expect(isAllowedKiwixSourceUrl('not-a-url')).toBe(false);
  });

  it('refuse le téléchargement si le budget de stockage entame la réserve de sécurité', () => {
    const res = evaluateStorageBudget({ sizeMb: 450, downloadedBytes: 0 }, 800, DEFAULT_STORAGE_RESERVE_MB);
    expect(res.allowed).toBe(false);
    expect(res.remainingAfterMb).toBe(350);

    const ok = evaluateStorageBudget({ sizeMb: 450, downloadedBytes: 0 }, 1200, DEFAULT_STORAGE_RESERVE_MB);
    expect(ok.allowed).toBe(true);
    expect(ok.remainingAfterMb).toBe(750);
  });

  it('exige un consentement explicite pour les archives > 200 Mo et bloque les sources non autorisées', () => {
    const library = new OrionKiwixLibrary();

    const deniedConsent = library.planDownload('wikimed_fr_all', {
      freeMb: 3000,
      userAuthorizedLargeDownload: false,
    });
    expect(deniedConsent.allowed).toBe(false);
    expect(deniedConsent.requiresExplicitConsent).toBe(true);

    const allowedWithConsent = library.planDownload('wikimed_fr_all', {
      freeMb: 3000,
      userAuthorizedLargeDownload: true,
    });
    expect(allowedWithConsent.allowed).toBe(true);
    expect(allowedWithConsent.commandHint).toContain('curl -fL -C -');

    const smallAllowed = library.planDownload('zimgit_medicine_fr_pocket', {
      freeMb: 1200,
      userAuthorizedLargeDownload: false,
    });
    expect(smallAllowed.allowed).toBe(true);
    expect(smallAllowed.requiresExplicitConsent).toBe(false);

    const customLib = new OrionKiwixLibrary([
      {
        ...library.getEntry('zimgit_medicine_fr_pocket')!,
        sourceUrl: 'https://untrusted.example.org/',
      },
    ]);
    const blockedSource = customLib.planDownload('zimgit_medicine_fr_pocket', {
      freeMb: 3000,
      userAuthorizedLargeDownload: true,
    });
    expect(blockedSource.allowed).toBe(false);
    expect(blockedSource.sourceAllowed).toBe(false);
  });

  it('suit la reprise partielle et exige une confirmation explicite pour la suppression', () => {
    const library = new OrionKiwixLibrary();
    const partialBytes = 10 * 1024 * 1024;
    const partial = library.recordPartialProgress('zimgit_medicine_fr_pocket', partialBytes);
    expect(partial.status).toBe('TELECHARGEMENT_EN_COURS');
    expect(partial.downloadedBytes).toBe(partialBytes);

    const resumePlan = library.planDownload('zimgit_medicine_fr_pocket', {
      freeMb: 1000,
      userAuthorizedLargeDownload: false,
    });
    expect(resumePlan.allowed).toBe(true);
    expect(resumePlan.resumeFromBytes).toBe(partialBytes);

    expect(() => library.removeEntry('zimgit_medicine_fr_pocket', false)).toThrow();
    const reset = library.removeEntry('zimgit_medicine_fr_pocket', true);
    expect(reset.status).toBe('RESSOURCE_ABSENTE');
    expect(reset.downloadedBytes).toBe(0);
  });

  it('calcule et valide réellement les empreintes SHA-256 via Web Crypto', async () => {
    const payload = new TextEncoder().encode('ORION-KIWIX-VERIFY-TEST');
    const realDigest = await computeSha256Hex(payload);
    // Valeur SHA-256 réelle de "ORION-KIWIX-VERIFY-TEST" vérifiée par Web Crypto.
    expect(realDigest).toHaveLength(64);

    const ok = await verifyArchiveSha256(payload, realDigest);
    expect(ok.verified).toBe(true);
    expect(ok.status).toBe('VERIFIE');

    const bad = await verifyArchiveSha256(payload, '0'.repeat(64));
    expect(bad.verified).toBe(false);
    expect(bad.status).toBe('ERREUR_INTEGRITE');

    const unverified = await verifyArchiveSha256(payload, null);
    expect(unverified.verified).toBe(false);
    expect(unverified.status).toBe('INSTALLE_NON_VERIFIE');

    const library = new OrionKiwixLibrary();
    const verifiedRun = await library.verifyEntryBytes('zimgit_medicine_fr_pocket', payload, realDigest);
    expect(verifiedRun.entry.status).toBe('VERIFIE');
    expect(verifiedRun.entry.indexedForCore).toBe(true);

    const tamperedRun = await library.verifyEntryBytes('zimgit_medicine_fr_pocket', payload, 'f'.repeat(64));
    expect(tamperedRun.entry.status).toBe('ERREUR_INTEGRITE');
    expect(tamperedRun.entry.installed).toBe(false);
    expect(tamperedRun.entry.indexedForCore).toBe(false);

    const manifest = library.exportCatalogManifest();
    expect(manifest.schema).toBe('orion.kiwix.manifest/v1');
    expect(manifest.entries.length).toBeGreaterThanOrEqual(5);
  });
});

describe('OrionResourceGuard', () => {
  it('sélectionne Qwen 1.5B en mode NORMAL sans suspension', () => {
    const evalRes = evaluateResourceSnapshot({
      availableRamMb: 3200,
      totalRamMb: 6144,
      availableStorageMb: 8000,
      cpuCores: 8,
      batteryPercent: 85,
      thermalStatus: 'nominal',
      networkAvailable: true,
      activeHeavyTasks: 0,
      waitingHeavyTasks: 0,
    });
    expect(evalRes.mode).toBe('NORMAL');
    expect(evalRes.recommendedQwenModel).toBe('qwen2.5-1.5b-instruct-q4_k_m');
    expect(evalRes.suspendGroupIds).toEqual([]);
    expect(evalRes.allowHeavyTask).toBe(true);
  });

  it('passe en ECO_LOCAL avec Qwen 0.5B et suspend uniquement la classe C', () => {
    const evalRes = evaluateResourceSnapshot({
      availableRamMb: 1300,
      totalRamMb: 4096,
      availableStorageMb: 2500,
      cpuCores: 8,
      batteryPercent: 40,
      thermalStatus: 'warm',
      networkAvailable: false,
      activeHeavyTasks: 0,
      waitingHeavyTasks: 0,
    });
    expect(evalRes.mode).toBe('ECO_LOCAL');
    expect(evalRes.recommendedQwenModel).toBe('qwen2.5-0.5b-instruct-q4_k_m');
    expect(evalRes.suspendGroupIds).toEqual([7, 8, 11]);
    for (const protectedId of PROTECTED_CLASS_A_GROUP_IDS) {
      expect(evalRes.suspendGroupIds).not.toContain(protectedId);
    }
  });

  it('bascule en DEGRADED_SAFE autonome et ne suspend jamais la classe A (1..4)', () => {
    const scenarios = [
      { availableRamMb: 400, availableStorageMb: 4000, batteryPercent: 80, thermalStatus: 'nominal' as const },
      { availableRamMb: 2800, availableStorageMb: 200, batteryPercent: 80, thermalStatus: 'nominal' as const },
      { availableRamMb: 2800, availableStorageMb: 4000, batteryPercent: 8, thermalStatus: 'nominal' as const },
      { availableRamMb: 2800, availableStorageMb: 4000, batteryPercent: 70, thermalStatus: 'critical' as const },
    ];

    for (const s of scenarios) {
      const res = evaluateResourceSnapshot({
        totalRamMb: 4096,
        cpuCores: 8,
        networkAvailable: true,
        activeHeavyTasks: 0,
        waitingHeavyTasks: 0,
        ...s,
      });
      expect(res.mode).toBe('DEGRADED_SAFE');
      expect(res.recommendedQwenModel).toBe('NONE_CORE_AUTONOMOUS');
      expect(res.allowHeavyTask).toBe(false);
      expect(res.coreProtected).toBe(true);
      for (const protectedId of PROTECTED_CLASS_A_GROUP_IDS) {
        expect(res.suspendGroupIds).not.toContain(protectedId);
      }
      expect(res.suspendGroupIds).toEqual([5, 6, 7, 8, 9, 10, 11, 12]);
    }
  });

  it('bloque une nouvelle tâche lourde lorsque la file séquentielle 1+1 est pleine', () => {
    const guard = new OrionResourceGuard();
    const res = guard.evaluate({
      availableRamMb: 3500,
      totalRamMb: 6144,
      availableStorageMb: 5000,
      cpuCores: 8,
      batteryPercent: 90,
      thermalStatus: 'nominal',
      networkAvailable: true,
      activeHeavyTasks: 1,
      waitingHeavyTasks: 1,
    });
    expect(res.allowHeavyTask).toBe(false);
    expect(guard.getLastEvaluation()?.evaluatedAt).toBe(res.evaluatedAt);
  });
});
