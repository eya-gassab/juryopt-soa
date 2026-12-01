import type { OptimizationRun, PublicationResult, ScheduleSummary } from '../types';
import { apiFetch } from './client';

export function listSchedules(): Promise<ScheduleSummary[]> {
  return apiFetch<ScheduleSummary[]>('/v1/schedules');
}

export function runOptimization(): Promise<OptimizationRun> {
  return apiFetch<OptimizationRun>('/v1/schedules/optimization-runs', {
    method: 'POST',
  });
}

export function publishSchedule(id: number): Promise<PublicationResult> {
  return apiFetch<PublicationResult>(`/v1/schedules/${id}/publications`, {
    method: 'POST',
  });
}
