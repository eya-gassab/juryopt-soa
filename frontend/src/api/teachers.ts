import type { Teacher, Unavailability } from '../types';
import { apiFetch } from './client';

export interface CreateTeacherInput {
  code: string;
  fullName: string;
  email?: string;
}

export function listTeachers(): Promise<Teacher[]> {
  return apiFetch<Teacher[]>('/v1/teachers');
}

export function createTeacher(payload: CreateTeacherInput): Promise<Teacher> {
  return apiFetch<Teacher>('/v1/teachers', {
    method: 'POST',
    body: payload,
  });
}

export function listTeacherUnavailabilities(
  code: string,
): Promise<Unavailability[]> {
  return apiFetch<Unavailability[]>(
    `/v1/teachers/${encodeURIComponent(code)}/unavailabilities`,
  );
}

export function addTeacherUnavailability(
  code: string,
  slotCode: string,
): Promise<Unavailability> {
  return apiFetch<Unavailability>(
    `/v1/teachers/${encodeURIComponent(code)}/unavailabilities`,
    {
      method: 'POST',
      body: { slotCode },
    },
  );
}

export function deleteTeacherUnavailability(
  code: string,
  id: number,
): Promise<void> {
  return apiFetch<void>(
    `/v1/teachers/${encodeURIComponent(code)}/unavailabilities/${id}`,
    {
      method: 'DELETE',
    },
  );
}
