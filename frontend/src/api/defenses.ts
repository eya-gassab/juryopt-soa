import type { Conflict, Defense } from '../types';
import { apiFetch } from './client';

export interface CreateDefenseInput {
  studentMatricule: string;
  studentName?: string;
  projectTitle: string;
  supervisorCode: string;
  presidentCode?: string;
  rapporteurCode?: string;
}

export interface AssignDefenseInput {
  slotCode: string;
  roomCode: string;
}

export interface AssignDefenseResult {
  defense: Defense;
  remainingConflicts: Conflict[];
}

export function listDefenses(matricule?: string): Promise<Defense[]> {
  const trimmed = matricule?.trim();
  const query = trimmed ? `?matricule=${encodeURIComponent(trimmed)}` : '';
  return apiFetch<Defense[]>(`/v1/defenses${query}`);
}

export function createDefense(payload: CreateDefenseInput): Promise<Defense> {
  return apiFetch<Defense>('/v1/defenses', {
    method: 'POST',
    body: payload,
  });
}

export function recheckDefenseClearance(id: number): Promise<Defense> {
  return apiFetch<Defense>(`/v1/defenses/${id}/clearances`, {
    method: 'POST',
  });
}

export function deleteDefense(id: number): Promise<void> {
  return apiFetch<void>(`/v1/defenses/${id}`, {
    method: 'DELETE',
  });
}

export function assignDefense(
  id: number,
  payload: AssignDefenseInput,
): Promise<AssignDefenseResult> {
  return apiFetch<AssignDefenseResult>(`/v1/defenses/${id}/assignment`, {
    method: 'PUT',
    body: payload,
  });
}
