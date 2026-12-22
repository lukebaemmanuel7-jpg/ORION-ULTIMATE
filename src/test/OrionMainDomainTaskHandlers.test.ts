import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain09Handlers } from '../core/OrionMainDomainTaskHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';
import type { OrionPersonalTask, OrionTaskPriority, OrionTaskStatus } from '../core/types';

const task = (id: string, priority: OrionPersonalTask['priority']): OrionPersonalTask => ({
  id, title: 'Task ' + id, notes: '', priority, status: 'pending',
  dueAtMillis: null, reminderLabel: null, createdAtMillis: Number(id), updatedAtMillis: Number(id),
});

describe('main domain 09 — personal task management', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[8];
  const tasks = [task('3', 'low'), task('2', 'high'), task('1', 'medium')];
  const port = {
    list: vi.fn(() => tasks),
    stats: vi.fn(() => ({ total: 3, pending: 3, inProgress: 0, completed: 0, cancelled: 0, overdue: 0 })),
    add: vi.fn((input: { title: string; priority?: OrionTaskPriority }) => ({ ...task('4', input.priority ?? 'medium'), title: input.title })),
    setStatus: vi.fn((id: string, status: OrionTaskStatus) => ({ ...task(id, 'medium'), status })),
  };
  const handlers = createOrionMainDomain09Handlers(port);

  it('registers all catalog capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('requires explicit consent before creating a task', () => {
    expect(() => handlers['main-domain-09:Liste de tâches'](
      { action: 'create', title: 'Réviser' }, { taskId: 'task-1', requestedBy: 'core' }, domain,
    )).toThrow('TASK_CREATION_REQUIRES_EXPLICIT_REQUEST');
    expect(port.add).not.toHaveBeenCalled();
  });

  it('creates a task through the CORE-owned task manager port', () => {
    const output = handlers['main-domain-09:Liste de tâches'](
      { action: 'create', title: 'Réviser', priority: 'high', explicitUserConsent: true },
      { taskId: 'task-2', requestedBy: 'core' }, domain,
    ) as { action: string; task: OrionPersonalTask };
    expect(port.add).toHaveBeenCalledOnce();
    expect(output).toMatchObject({ action: 'created', task: { title: 'Réviser', priority: 'high' } });
  });

  it('sorts tasks without mutating the task store', () => {
    const output = handlers['main-domain-09:Priorisation'](
      {}, { taskId: 'task-3', requestedBy: 'core' }, domain,
    ) as { orderedTasks: OrionPersonalTask[]; noTaskMutation: boolean };
    expect(output.orderedTasks.map((item) => item.priority)).toEqual(['high', 'medium', 'low']);
    expect(output.noTaskMutation).toBe(true);
  });

  it('requires explicit consent for status changes', () => {
    expect(() => handlers['main-domain-09:Suivi d’avancement'](
      { taskId: '1', status: 'completed' }, { taskId: 'task-4', requestedBy: 'core' }, domain,
    )).toThrow('TASK_STATUS_CHANGE_REQUIRES_EXPLICIT_REQUEST');
  });
});
