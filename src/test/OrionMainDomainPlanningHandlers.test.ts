import { describe, expect, it } from 'vitest';
import { createOrionMainDomain10Handlers } from '../core/OrionMainDomainPlanningHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 10 — planning and calendar slots', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[9];
  const handlers = createOrionMainDomain10Handlers();
  const context = { taskId: 'planning-test', requestedBy: 'core' as const };

  it('registers all catalog capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('plans tasks in priority order within supplied availability only', () => {
    const output = handlers['main-domain-10:Planification']({
      tasks: [
        { id: 'low', title: 'Low', durationMinutes: 30, priority: 'low' },
        { id: 'high', title: 'High', durationMinutes: 30, priority: 'high' },
      ],
      availability: [{ startMillis: 1_000, endMillis: 3_700_000 }],
    }, context, domain) as { scheduled: Array<{ id: string }>; calendarMutation: boolean };
    expect(output.scheduled.map((item) => item.id)).toEqual(['high', 'low']);
    expect(output.calendarMutation).toBe(false);
  });

  it('suggests slots without changing an external calendar', () => {
    const output = handlers['main-domain-10:Gestion des créneaux']({
      availability: [{ startMillis: 0, endMillis: 7_200_000 }],
      durationMinutes: 60,
    }, context, domain) as { suggestions: unknown[]; calendarMutation: boolean };
    expect(output.suggestions).toHaveLength(1);
    expect(output.calendarMutation).toBe(false);
  });

  it('detects overlapping events and rejects malformed windows', () => {
    const output = handlers['main-domain-10:Détection de conflits']({
      events: [
        { id: 'a', startMillis: 0, endMillis: 10 },
        { id: 'b', startMillis: 5, endMillis: 15 },
        { id: 'c', startMillis: 20, endMillis: 30 },
      ],
    }, context, domain) as { conflicts: unknown[] };
    expect(output.conflicts).toHaveLength(1);
    expect(() => handlers['main-domain-10:Gestion des créneaux'](
      { availability: [{ startMillis: 5, endMillis: 5 }] }, context, domain,
    )).toThrow('INVALID_TIME_WINDOW');
  });
});
