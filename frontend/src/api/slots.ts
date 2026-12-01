import type { Slot } from '../types';
import { apiFetch } from './client';

export interface SlotBatchInput {
  dates: string[];
  times: string[];
  rooms: string[];
}

export interface SlotBatchResult {
  requested: number;
  created: number;
  skipped: number;
  slots: Slot[];
}

export function listSlots(): Promise<Slot[]> {
  return apiFetch<Slot[]>('/v1/slots');
}

export function createSlotBatch(
  payload: SlotBatchInput,
): Promise<SlotBatchResult> {
  return apiFetch<SlotBatchResult>('/v1/slots/batches', {
    method: 'POST',
    body: payload,
  });
}

export function deleteSlot(id: number): Promise<void> {
  return apiFetch<void>(`/v1/slots/${id}`, {
    method: 'DELETE',
  });
}
