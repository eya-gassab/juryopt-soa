import { useCallback } from 'react';
import { ApiError } from '../api/client';
import type { Conflict } from '../types';

export function formatConflictMessage(conflict: Conflict): string {
  if (conflict.type === 'ROOM_DOUBLE_BOOKING') {
    return `Salle déjà réservée sur ce créneau (${conflict.resourceCode} · ${conflict.slotCode})`;
  }
  return `Enseignant ${conflict.resourceCode} déjà en jury à ce créneau (${conflict.slotCode})`;
}

export function formatApiError(error: unknown): string {
  if (!(error instanceof ApiError)) {
    if (error instanceof Error && error.message) {
      return error.message;
    }
    return 'Une erreur inattendue est survenue.';
  }

  switch (error.reason) {
    case 'ADMIN_HOLD':
      return 'Blocage administratif auprès de la scolarité';
    case 'INSUFFICIENT_CREDITS': {
      const earned = error.creditsEarned ?? '?';
      const required = error.requiredCredits ?? '?';
      return `Crédits insuffisants : ${earned}/${required}`;
    }
    case 'STUDENT_NOT_FOUND':
      return error.studentMatricule
        ? `Étudiant introuvable auprès de la scolarité (${error.studentMatricule})`
        : 'Étudiant introuvable auprès de la scolarité';
    default:
      break;
  }

  if (error.conflicts && error.conflicts.length > 0) {
    const details = error.conflicts.map(formatConflictMessage).join(' ; ');
    return error.detail ? `${error.detail} (${details})` : details;
  }

  if (error.errors && Object.keys(error.errors).length > 0) {
    const fieldMessages = Object.entries(error.errors)
      .map(([field, msg]) => `${field} : ${msg}`)
      .join(' · ');
    return error.detail ? `${error.detail} (${fieldMessages})` : fieldMessages;
  }

  if (error.status === 0) {
    return 'Serveur API inaccessible. Vérifiez que la passerelle est démarrée.';
  }

  if (error.status === 503) {
    return (
      error.detail ??
      'Service externe temporairement indisponible. Veuillez réessayer.'
    );
  }

  return error.detail ?? error.title ?? `Erreur (${error.status})`;
}

export function useApiError() {
  const formatError = useCallback((error: unknown): string => {
    return formatApiError(error);
  }, []);

  const getFieldErrors = useCallback(
    (error: unknown): Record<string, string> | undefined => {
      if (error instanceof ApiError) {
        return error.errors;
      }
      return undefined;
    },
    [],
  );

  return { formatError, getFieldErrors };
}
