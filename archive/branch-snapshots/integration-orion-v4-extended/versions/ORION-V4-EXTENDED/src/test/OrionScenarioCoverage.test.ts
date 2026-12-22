import { describe, expect, it } from 'vitest';
import { getOrionScenarioCoverageSummary, ORION_EXCEPTION_COVERAGE, ORION_SCENARIO_COVERAGE, validateOrionScenarioCoverage } from '../core/OrionScenarioCoverage';
describe('ORION — couverture traçable des scénarios et cas exceptionnels', () => {
 it('maps all ten official scenarios to named test cases', () => {
  expect(ORION_SCENARIO_COVERAGE).toHaveLength(10);
  expect(ORION_SCENARIO_COVERAGE.map(item=>item.id)).toEqual(Array.from({length:10},(_,index)=>index+1));
  expect(ORION_SCENARIO_COVERAGE.every(item=>item.testFile.endsWith('OrionScenariosAndExceptions.test.ts'))).toBe(true);
 });
 it('covers each of the twelve exception IDs exactly once, including grouped cases', () => {
  expect(ORION_EXCEPTION_COVERAGE.flatMap(item=>item.ids).sort((a,b)=>a-b)).toEqual(Array.from({length:12},(_,index)=>index+1));
  expect(ORION_EXCEPTION_COVERAGE).toHaveLength(9);
 });
 it('keeps all mapped test outcomes pending until actual execution', () => {
  expect(validateOrionScenarioCoverage()).toEqual([]);
  expect(getOrionScenarioCoverageSummary()).toEqual({scenarios:10,exceptionIds:12,scenarioTestCases:10,exceptionTestCases:9,totalMappedTestCases:19,validationPending:19});
 });
});
