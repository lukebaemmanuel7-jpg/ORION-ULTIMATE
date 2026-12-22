/**
 * Traceability map for the 10 official scenarios and 12 exceptional cases.
 * A mapped test is not a passing test: validation remains PENDING until executed.
 */
export type ScenarioValidationStatus = 'PENDING' | 'TESTED' | 'VALIDATED';
export interface OrionScenarioCoverageEntry { id: number; title: string; testFile: string; testTitle: string; validationStatus: ScenarioValidationStatus; }
export interface OrionExceptionCoverageEntry { ids: readonly number[]; title: string; testFile: string; testTitle: string; validationStatus: ScenarioValidationStatus; }
export const ORION_SCENARIO_COVERAGE: readonly OrionScenarioCoverageEntry[] = [
  {
    "id": 1,
    "title": "Scénario 1 : question simple hors ligne retourne l’identité ORION",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 1 : question simple hors ligne retourne l’identité ORION",
    "validationStatus": "PENDING"
  },
  {
    "id": 2,
    "title": "Scénario 2 : recherche/calcul scientifique déterministe (Ohm & unités)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 2 : recherche/calcul scientifique déterministe (Ohm & unités)",
    "validationStatus": "PENDING"
  },
  {
    "id": 3,
    "title": "Scénario 3 : organisation personnelle (tâches locales avec priorités)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 3 : organisation personnelle (tâches locales avec priorités)",
    "validationStatus": "PENDING"
  },
  {
    "id": 4,
    "title": "Scénario 4 : diagnostic matériel Android / Infinix / Termux",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 4 : diagnostic matériel Android / Infinix / Termux",
    "validationStatus": "PENDING"
  },
  {
    "id": 5,
    "title": "Scénario 5 : dimensionnement solaire et batterie (domaine 10)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 5 : dimensionnement solaire et batterie (domaine 10)",
    "validationStatus": "PENDING"
  },
  {
    "id": 6,
    "title": "Scénario 6 : suivi sommeil/sport sans diagnostic médical (domaine 4)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 6 : suivi sommeil/sport sans diagnostic médical (domaine 4)",
    "validationStatus": "PENDING"
  },
  {
    "id": 7,
    "title": "Scénario 7 : incident de sécurité / neutralisation d’injection de prompt",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 7 : incident de sécurité / neutralisation d’injection de prompt",
    "validationStatus": "PENDING"
  },
  {
    "id": 8,
    "title": "Scénario 8 : simulation et assistance développement logiciel (domaine 7)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 8 : simulation et assistance développement logiciel (domaine 7)",
    "validationStatus": "PENDING"
  },
  {
    "id": 9,
    "title": "Scénario 9 : évolution et contradiction des connaissances (domaine 6 + mémoire)",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 9 : évolution et contradiction des connaissances (domaine 6 + mémoire)",
    "validationStatus": "PENDING"
  },
  {
    "id": 10,
    "title": "Scénario 10 : projet commercial — seuil de rentabilité, agriculture et décision MCDA",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Scénario 10 : projet commercial — seuil de rentabilité, agriculture et décision MCDA",
    "validationStatus": "PENDING"
  }
] as const;
export const ORION_EXCEPTION_COVERAGE: readonly OrionExceptionCoverageEntry[] = [
  {
    "ids": [
      1,
      5
    ],
    "title": "Cas 1 & 5 : hors ligne et Qwen indisponible conservent le fonctionnement CORE",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 1 & 5 : hors ligne et Qwen indisponible conservent le fonctionnement CORE",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      2
    ],
    "title": "Cas 2 : mémoire centrale en erreur n’empêche pas la réponse CORE",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 2 : mémoire centrale en erreur n’empêche pas la réponse CORE",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      3,
      8,
      9
    ],
    "title": "Cas 3, 8 & 9 : RAM critique, stockage critique, batterie faible et surchauffe → DEGRADED_SAFE",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 3, 8 & 9 : RAM critique, stockage critique, batterie faible et surchauffe → DEGRADED_SAFE",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      4
    ],
    "title": "Cas 4 : panne d’un domaine spécialisé isolée avec retour automatique à IDLE",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 4 : panne d’un domaine spécialisé isolée avec retour automatique à IDLE",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      6
    ],
    "title": "Cas 6 : détection de contradiction isolée par portée mémoire",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 6 : détection de contradiction isolée par portée mémoire",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      7
    ],
    "title": "Cas 7 : refus de permission bloque l’exécution du domaine",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 7 : refus de permission bloque l’exécution du domaine",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      10
    ],
    "title": "Cas 10 : mission impossible (demande vide ou plan cyclique) rejetée proprement",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 10 : mission impossible (demande vide ou plan cyclique) rejetée proprement",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      11
    ],
    "title": "Cas 11 : interruption brutale (AbortSignal) annule proprement la mission",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 11 : interruption brutale (AbortSignal) annule proprement la mission",
    "validationStatus": "PENDING"
  },
  {
    "ids": [
      12
    ],
    "title": "Cas 12 : incidents simultanés — 1 actif + 1 en attente, le 3e est rejeté sans fuite de données privées",
    "testFile": "src/test/OrionScenariosAndExceptions.test.ts",
    "testTitle": "Cas 12 : incidents simultanés — 1 actif + 1 en attente, le 3e est rejeté sans fuite de données privées",
    "validationStatus": "PENDING"
  }
] as const;
export function validateOrionScenarioCoverage(): string[] {
 const errors:string[]=[];
 if(ORION_SCENARIO_COVERAGE.length!==10) errors.push('SCENARIO_COUNT_MISMATCH');
 if(ORION_SCENARIO_COVERAGE.some((item,index)=>item.id!==index+1)) errors.push('SCENARIO_IDS_NOT_CONTIGUOUS');
 const ids=ORION_EXCEPTION_COVERAGE.flatMap(item=>item.ids);
 if(ids.length!==12) errors.push('EXCEPTION_COVERAGE_COUNT_MISMATCH');
 if(new Set(ids).size!==12) errors.push('EXCEPTION_ID_DUPLICATE');
 if(Array.from({length:12},(_,index)=>index+1).some(id=>!ids.includes(id))) errors.push('EXCEPTION_ID_MISSING');
 if([...ORION_SCENARIO_COVERAGE,...ORION_EXCEPTION_COVERAGE].some(item=>!item.testFile.trim()||!item.testTitle.trim()||item.validationStatus!=='PENDING')) errors.push('INVALID_OR_PREVALIDATED_COVERAGE_ENTRY');
 return errors;
}
export function getOrionScenarioCoverageSummary() {
 return {
  scenarios:ORION_SCENARIO_COVERAGE.length,
  exceptionIds:ORION_EXCEPTION_COVERAGE.flatMap(item=>item.ids).length,
  scenarioTestCases:ORION_SCENARIO_COVERAGE.length,
  exceptionTestCases:ORION_EXCEPTION_COVERAGE.length,
  totalMappedTestCases:ORION_SCENARIO_COVERAGE.length+ORION_EXCEPTION_COVERAGE.length,
  validationPending:[...ORION_SCENARIO_COVERAGE,...ORION_EXCEPTION_COVERAGE].filter(item=>item.validationStatus==='PENDING').length,
 };
}
