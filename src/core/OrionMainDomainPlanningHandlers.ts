import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

interface TimeWindow { startMillis: number; endMillis: number; }
interface PlanningTask { id?: string; title: string; durationMinutes: number; priority?: 'low' | 'medium' | 'high'; deadlineMillis?: number; }
function windows(value: unknown): TimeWindow[] {
  if (!Array.isArray(value) || value.length > 100) throw new Error('AVAILABILITY_WINDOWS_REQUIRED');
  const sorted = value.map((item) => {
    if (!item || typeof item !== 'object') throw new Error('INVALID_TIME_WINDOW');
    const row = item as Record<string, unknown>;
    if (typeof row.startMillis !== 'number' || typeof row.endMillis !== 'number' ||
        !Number.isFinite(row.startMillis) || !Number.isFinite(row.endMillis) || row.endMillis <= row.startMillis) {
      throw new Error('INVALID_TIME_WINDOW');
    }
    return { startMillis: row.startMillis, endMillis: row.endMillis };
  }).sort((a, b) => a.startMillis - b.startMillis);
  const merged: TimeWindow[] = [];
  for (const slot of sorted) {
    const previous = merged[merged.length - 1];
    if (previous && slot.startMillis <= previous.endMillis) {
      previous.endMillis = Math.max(previous.endMillis, slot.endMillis);
    } else {
      merged.push({ ...slot });
    }
  }
  return merged;
}
function detectOverlaps(items: Array<{ id?: string; startMillis: number; endMillis: number }>) {
  const sorted = [...items].sort((a, b) => a.startMillis - b.startMillis);
  const conflicts: Array<{ first: string; second: string; overlapStartMillis: number; overlapEndMillis: number }> = [];
  for (let i = 0; i < sorted.length; i++) {
    for (let j = i + 1; j < sorted.length && sorted[j].startMillis < sorted[i].endMillis; j++) {
      conflicts.push({
        first: sorted[i].id ?? String(i),
        second: sorted[j].id ?? String(j),
        overlapStartMillis: sorted[j].startMillis,
        overlapEndMillis: Math.min(sorted[i].endMillis, sorted[j].endMillis),
      });
    }
  }
  return conflicts;
}

export function createOrionMainDomain10Handlers(): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-10:Planification': (input) => {
      if (!Array.isArray(input.tasks) || input.tasks.length > 100) throw new Error('PLANNING_TASKS_REQUIRED');
      const available = windows(input.availability);
      const tasks = (input.tasks as unknown[]).map((raw) => {
        if (!raw || typeof raw !== 'object') throw new Error('INVALID_PLANNING_TASK');
        const task = raw as Record<string, unknown>;
        if (typeof task.title !== 'string' || !task.title.trim() ||
            typeof task.durationMinutes !== 'number' || !Number.isFinite(task.durationMinutes) ||
            task.durationMinutes <= 0 || task.durationMinutes > 1_440) throw new Error('INVALID_PLANNING_TASK');
        return {
          id: typeof task.id === 'string' ? task.id : undefined,
          title: task.title.trim().slice(0, 240),
          durationMinutes: task.durationMinutes,
          priority: task.priority === 'high' || task.priority === 'low' ? task.priority : 'medium',
          deadlineMillis: typeof task.deadlineMillis === 'number' ? task.deadlineMillis : Number.MAX_SAFE_INTEGER,
        };
      }).sort((a, b) => {
        const rank = { high: 0, medium: 1, low: 2 } as const;
        return rank[a.priority] - rank[b.priority] || a.deadlineMillis - b.deadlineMillis;
      });
      const scheduled: Array<{ id?: string; title: string; startMillis: number; endMillis: number; durationMinutes: number }> = [];
      const unscheduled: string[] = [];
      let windowIndex = 0;
      let cursor = available[0]?.startMillis ?? 0;
      for (const task of tasks) {
        const durationMillis = task.durationMinutes * 60_000;
        let placed = false;
        while (windowIndex < available.length) {
          const slot = available[windowIndex];
          cursor = Math.max(cursor, slot.startMillis);
          if (slot.endMillis - cursor >= durationMillis) {
            scheduled.push({
              id: task.id, title: task.title, startMillis: cursor,
              endMillis: cursor + durationMillis, durationMinutes: task.durationMinutes,
            });
            cursor += durationMillis;
            placed = true;
            if (cursor >= slot.endMillis) {
              windowIndex++;
              cursor = available[windowIndex]?.startMillis ?? 0;
            }
            break;
          }
          windowIndex++;
          cursor = available[windowIndex]?.startMillis ?? 0;
        }
        if (!placed) unscheduled.push(task.title);
      }
      return {
        scheduled,
        unscheduled,
        method: 'priority-first-earliest-available',
        calendarMutation: false,
        requiresConfirmationForCalendarWrite: true,
        requiresCoreValidation: true,
      };
    },
    'main-domain-10:Gestion des créneaux': (input) => {
      const available = windows(input.availability);
      const duration = typeof input.durationMinutes === 'number' ? input.durationMinutes : 30;
      if (!Number.isFinite(duration) || duration <= 0 || duration > 1_440) throw new Error('SLOT_DURATION_INVALID');
      const length = duration * 60_000;
      const suggestions = available.filter((slot) => slot.endMillis - slot.startMillis >= length)
        .map((slot) => ({ startMillis: slot.startMillis, endMillis: slot.startMillis + length }));
      return { suggestions, calendarMutation: false, requiresConfirmationForCalendarWrite: true, requiresCoreValidation: true };
    },
    'main-domain-10:Détection de conflits': (input) => {
      if (!Array.isArray(input.events) || input.events.length > 500) throw new Error('CALENDAR_EVENTS_REQUIRED');
      const events = (input.events as unknown[]).map((raw) => {
        if (!raw || typeof raw !== 'object') throw new Error('INVALID_CALENDAR_EVENT');
        const item = raw as Record<string, unknown>;
        if (typeof item.startMillis !== 'number' || typeof item.endMillis !== 'number' ||
            !Number.isFinite(item.startMillis) || !Number.isFinite(item.endMillis) || item.endMillis <= item.startMillis) {
          throw new Error('INVALID_CALENDAR_EVENT');
        }
        return { id: typeof item.id === 'string' ? item.id : undefined, startMillis: item.startMillis, endMillis: item.endMillis };
      });
      return { conflicts: detectOverlaps(events), checkedEvents: events.length, calendarMutation: false, requiresCoreValidation: true };
    },
  };
}
