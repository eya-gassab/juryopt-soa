import { useMutation } from '@tanstack/react-query';
import { AlertTriangle, ArrowRightLeft, CheckCircle2, X } from 'lucide-react';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { ApiError } from '../../api/client';
import { assignDefense } from '../../api/defenses';
import { formatConflictMessage, useApiError } from '../../hooks/useApiError';
import type { Conflict, Defense, Slot } from '../../types';
import { parseSlotCode } from './PlanningGrid';

interface MovePanelProps {
  selectedDefense: Defense | null;
  slots: Slot[];
  defenses: Defense[];
  requestedTargetSlot?: { slotCode: string; roomCode: string } | null;
  onTargetSlotChange?: (slot: { slotCode: string; roomCode: string } | null) => void;
  onMoved: () => void;
  onClearSelection: () => void;
}

export function MovePanel({
  selectedDefense,
  slots,
  defenses,
  requestedTargetSlot,
  onTargetSlotChange,
  onMoved,
  onClearSelection,
}: MovePanelProps) {
  const { formatError } = useApiError();
  const [targetKey, setTargetKey] = useState('');
  const [conflicts, setConflicts] = useState<Conflict[]>([]);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [successMessage, setSuccessMessage] = useState<string | null>(null);

  const freeSlots = useMemo(() => {
    const occupiedKeys = new Set<string>();
    for (const defense of defenses) {
      if (
        (defense.status === 'SCHEDULED' || defense.status === 'PUBLISHED') &&
        defense.assignedSlotCode &&
        defense.assignedRoomCode
      ) {
        occupiedKeys.add(
          `${defense.assignedSlotCode}::${defense.assignedRoomCode}`,
        );
      }
    }

    return [...slots]
      .filter((slot) => {
        const key = `${slot.slotCode}::${slot.roomCode}`;
        const isCurrent =
          selectedDefense &&
          selectedDefense.assignedSlotCode === slot.slotCode &&
          selectedDefense.assignedRoomCode === slot.roomCode;
        return slot.available && !occupiedKeys.has(key) && !isCurrent;
      })
      .sort((a, b) => {
        const bySlot = a.slotCode.localeCompare(b.slotCode);
        return bySlot !== 0 ? bySlot : a.roomCode.localeCompare(b.roomCode);
      });
  }, [slots, defenses, selectedDefense]);

  useEffect(() => {
    setConflicts([]);
    setErrorMessage(null);
    setSuccessMessage(null);
  }, [selectedDefense?.id]);

  useEffect(() => {
    if (requestedTargetSlot) {
      const requestedKey = `${requestedTargetSlot.slotCode}::${requestedTargetSlot.roomCode}`;
      const isValidFreeSlot = freeSlots.some(
        (s) => `${s.slotCode}::${s.roomCode}` === requestedKey,
      );
      if (isValidFreeSlot) {
        setTargetKey(requestedKey);
        return;
      }
    }

    const stillExists = freeSlots.some(
      (s) => `${s.slotCode}::${s.roomCode}` === targetKey,
    );
    if (!stillExists) {
      setTargetKey(
        freeSlots.length > 0
          ? `${freeSlots[0].slotCode}::${freeSlots[0].roomCode}`
          : '',
      );
    }
  }, [requestedTargetSlot, freeSlots, targetKey]);

  const moveMutation = useMutation({
    mutationFn: ({
      defenseId,
      slotCode,
      roomCode,
    }: {
      defenseId: number;
      slotCode: string;
      roomCode: string;
    }) => assignDefense(defenseId, { slotCode, roomCode }),
    onSuccess: (result) => {
      setConflicts([]);
      setErrorMessage(null);
      setSuccessMessage(
        `Soutenance ${result.defense.studentMatricule} déplacée vers ${result.defense.assignedSlotCode} (${result.defense.assignedRoomCode}).`,
      );
      onMoved();
    },
    onError: (error) => {
      setSuccessMessage(null);
      if (error instanceof ApiError) {
        setConflicts(error.conflicts ?? []);
        setErrorMessage(formatError(error));
        return;
      }
      setConflicts([]);
      setErrorMessage(formatError(error));
    },
  });

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selectedDefense || !targetKey) return;
    const [slotCode, roomCode] = targetKey.split('::');
    if (!slotCode || !roomCode) return;

    setConflicts([]);
    setErrorMessage(null);
    setSuccessMessage(null);
    moveMutation.mutate({
      defenseId: selectedDefense.id,
      slotCode,
      roomCode,
    });
  }

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
      <div className="mb-4 flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <ArrowRightLeft className="h-5 w-5 text-indigo-600" />
          <h3 className="text-base font-semibold text-slate-900">
            Déplacer vers
          </h3>
        </div>
        {selectedDefense && (
          <button
            type="button"
            onClick={onClearSelection}
            aria-label="Fermer la sélection"
            className="rounded-md p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600"
          >
            <X className="h-4 w-4" />
          </button>
        )}
      </div>

      {!selectedDefense ? (
        <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-4 py-6 text-center text-sm text-slate-500">
          Sélectionnez une carte de soutenance dans la grille pour la déplacer
          vers une case libre.
        </p>
      ) : (
        <div className="space-y-4">
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-3.5 text-xs">
            <div className="flex items-center justify-between gap-2">
              <span className="font-mono font-semibold text-slate-900">
                {selectedDefense.studentMatricule}
              </span>
              <span className="rounded-full bg-white px-2 py-0.5 font-medium text-slate-700 ring-1 ring-inset ring-slate-200">
                {selectedDefense.status}
              </span>
            </div>
            {selectedDefense.studentName && (
              <p className="mt-1 font-medium text-slate-700">
                {selectedDefense.studentName}
              </p>
            )}
            <p className="mt-1 text-slate-500">
              Position actuelle :{' '}
              <span className="font-mono text-slate-800">
                {selectedDefense.assignedSlotCode} ·{' '}
                {selectedDefense.assignedRoomCode}
              </span>
            </p>
            <p className="mt-1 font-mono text-slate-500">
              Jury : {selectedDefense.supervisorCode} /{' '}
              {selectedDefense.presidentCode || '—'} /{' '}
              {selectedDefense.rapporteurCode || '—'}
            </p>
          </div>

          <form onSubmit={handleSubmit} className="space-y-3">
            <div>
              <label
                htmlFor="move-target-slot"
                className="block text-xs font-medium text-slate-700"
              >
                Cases libres ({freeSlots.length})
              </label>
              <select
                id="move-target-slot"
                value={targetKey}
                onChange={(e) => {
                  const nextKey = e.target.value;
                  setTargetKey(nextKey);
                  const [slotCode, roomCode] = nextKey.split('::');
                  onTargetSlotChange?.(
                    slotCode && roomCode ? { slotCode, roomCode } : null,
                  );
                }}
                disabled={freeSlots.length === 0 || moveMutation.isPending}
                className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500 disabled:bg-slate-100 disabled:text-slate-500"
              >
                {freeSlots.length === 0 ? (
                  <option value="">Aucune case libre disponible</option>
                ) : (
                  freeSlots.map((slot) => {
                    const { date, time } = parseSlotCode(slot.slotCode);
                    const key = `${slot.slotCode}::${slot.roomCode}`;
                    return (
                      <option key={key} value={key}>
                        {date} {time} — {slot.roomCode}
                      </option>
                    );
                  })
                )}
              </select>
            </div>

            <button
              type="submit"
              disabled={!targetKey || moveMutation.isPending}
              className="w-full rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {moveMutation.isPending
                ? 'Vérification et déplacement…'
                : 'Confirmer le déplacement'}
            </button>
          </form>

          {successMessage && (
            <div className="flex items-start gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3.5 py-2.5 text-xs text-emerald-800">
              <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
              <span>{successMessage}</span>
            </div>
          )}

          {(conflicts.length > 0 || errorMessage) && (
            <div className="space-y-2 rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-3 text-xs text-rose-800">
              <div className="flex items-start gap-2 font-semibold">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-rose-600" />
                <span>Déplacement refusé</span>
              </div>
              {conflicts.length > 0 ? (
                <ul className="list-disc space-y-1 pl-5">
                  {conflicts.map((conflict, idx) => (
                    <li key={`${conflict.type}-${conflict.resourceCode}-${idx}`}>
                      {formatConflictMessage(conflict)}
                    </li>
                  ))}
                </ul>
              ) : (
                <p>{errorMessage}</p>
              )}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
