import { OrionPersonalTask, OrionTaskPriority, OrionTaskStatus } from './types';

function generateTaskId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `task-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

const VALID_PRIORITIES = new Set<OrionTaskPriority>(['low', 'medium', 'high']);
const VALID_STATUSES = new Set<OrionTaskStatus>(['pending', 'in_progress', 'completed', 'cancelled']);

export interface OrionTaskStats {
  total: number;
  pending: number;
  inProgress: number;
  completed: number;
  cancelled: number;
  overdue: number;
}

/**
 * Local deterministic manager for personal user tasks (distinct from technical MasterAgent missions).
 */
export class OrionTaskManager {
  private readonly tasks = new Map<string, OrionPersonalTask>();

  constructor(initialTasks: OrionPersonalTask[] = []) {
    this.restore(initialTasks);
  }

  add(params: {
    title: string;
    notes?: string;
    priority?: OrionTaskPriority;
    dueAtMillis?: number | null;
    reminderLabel?: string | null;
  }): OrionPersonalTask {
    const title = params.title.trim();
    if (!title) {
      throw new Error('Le titre de la tâche ne peut pas être vide.');
    }
    const now = Date.now();
    const task: OrionPersonalTask = {
      id: generateTaskId(),
      title: title.slice(0, 200),
      notes: (params.notes ?? '').trim().slice(0, 2000),
      priority: params.priority && VALID_PRIORITIES.has(params.priority) ? params.priority : 'medium',
      status: 'pending',
      dueAtMillis:
        typeof params.dueAtMillis === 'number' && Number.isFinite(params.dueAtMillis)
          ? params.dueAtMillis
          : null,
      reminderLabel: params.reminderLabel?.trim() || null,
      createdAtMillis: now,
      updatedAtMillis: now,
    };
    this.tasks.set(task.id, task);
    return task;
  }

  setStatus(id: string, status: OrionTaskStatus): OrionPersonalTask | null {
    const existing = this.tasks.get(id);
    if (!existing || !VALID_STATUSES.has(status)) return null;
    const updated: OrionPersonalTask = {
      ...existing,
      status,
      updatedAtMillis: Date.now(),
    };
    this.tasks.set(id, updated);
    return updated;
  }

  remove(id: string): boolean {
    return this.tasks.delete(id);
  }

  clear(): void {
    this.tasks.clear();
  }

  snapshot(): OrionPersonalTask[] {
    const weight: Record<OrionTaskPriority, number> = { high: 0, medium: 1, low: 2 };
    return Array.from(this.tasks.values()).sort((a, b) => {
      const doneA = a.status === 'completed' || a.status === 'cancelled' ? 1 : 0;
      const doneB = b.status === 'completed' || b.status === 'cancelled' ? 1 : 0;
      if (doneA !== doneB) return doneA - doneB;
      if (weight[a.priority] !== weight[b.priority]) return weight[a.priority] - weight[b.priority];
      if (a.dueAtMillis !== null && b.dueAtMillis !== null) return a.dueAtMillis - b.dueAtMillis;
      if (a.dueAtMillis !== null) return -1;
      if (b.dueAtMillis !== null) return 1;
      return b.createdAtMillis - a.createdAtMillis;
    });
  }

  stats(nowMillis = Date.now()): OrionTaskStats {
    let pending = 0;
    let inProgress = 0;
    let completed = 0;
    let cancelled = 0;
    let overdue = 0;
    for (const task of this.tasks.values()) {
      if (task.status === 'pending') pending++;
      else if (task.status === 'in_progress') inProgress++;
      else if (task.status === 'completed') completed++;
      else if (task.status === 'cancelled') cancelled++;

      if (
        (task.status === 'pending' || task.status === 'in_progress') &&
        task.dueAtMillis !== null &&
        task.dueAtMillis < nowMillis
      ) {
        overdue++;
      }
    }
    return {
      total: this.tasks.size,
      pending,
      inProgress,
      completed,
      cancelled,
      overdue,
    };
  }

  restore(items: OrionPersonalTask[]): void {
    this.tasks.clear();
    for (const item of items) {
      if (item && typeof item.id === 'string' && typeof item.title === 'string' && item.title.trim()) {
        this.tasks.set(item.id, {
          ...item,
          priority: VALID_PRIORITIES.has(item.priority) ? item.priority : 'medium',
          status: VALID_STATUSES.has(item.status) ? item.status : 'pending',
          notes: typeof item.notes === 'string' ? item.notes : '',
          dueAtMillis: typeof item.dueAtMillis === 'number' ? item.dueAtMillis : null,
          reminderLabel: typeof item.reminderLabel === 'string' ? item.reminderLabel : null,
        });
      }
    }
  }
}
