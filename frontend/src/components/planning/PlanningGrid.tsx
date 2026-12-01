import { CalendarRange } from 'lucide-react';
import { useMemo } from 'react';
import type { Defense, Slot } from '../../types';

interface PlanningGridProps {
  slots: Slot[];
  defenses: Defense[];
  selectedDefenseId: number | null;
  selectedTargetSlot?: { slotCode: string; roomCode: string } | null;
  onSelectDefense: (defense: Defense) => void;
  onSelectFreeSlot?: (slotCode: string, roomCode: string) => void;
}

export function parseSlotCode(slotCode: string): { date: string; time: string } {
  const [date, time] = slotCode.split('_');
  return { date: date ?? slotCode, time: time ?? '' };
}

export function PlanningGrid({
  slots,
  defenses,
  selectedDefenseId,
  selectedTargetSlot,
  onSelectDefense,
  onSelectFreeSlot,
}: PlanningGridProps) {
  const { slotCodes, roomCodes, slotLookup, placedLookup } = useMemo(() => {
    const slotCodeSet = new Set<string>();
    const roomCodeSet = new Set<string>();
    const slotMap = new Map<string, Slot>();

    for (const slot of slots) {
      slotCodeSet.add(slot.slotCode);
      roomCodeSet.add(slot.roomCode);
      slotMap.set(`${slot.slotCode}::${slot.roomCode}`, slot);
    }

    const placedMap = new Map<string, Defense[]>();
    for (const defense of defenses) {
      if (
        (defense.status === 'SCHEDULED' || defense.status === 'PUBLISHED') &&
        defense.assignedSlotCode &&
        defense.assignedRoomCode
      ) {
        const key = `${defense.assignedSlotCode}::${defense.assignedRoomCode}`;
        const existing = placedMap.get(key) ?? [];
        existing.push(defense);
        placedMap.set(key, existing);
      }
    }

    return {
      slotCodes: Array.from(slotCodeSet).sort((a, b) => a.localeCompare(b)),
      roomCodes: Array.from(roomCodeSet).sort((a, b) => a.localeCompare(b)),
      slotLookup: slotMap,
      placedLookup: placedMap,
    };
  }, [slots, defenses]);

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <CalendarRange className="h-5 w-5 text-indigo-600" />
          <div>
            <h3 className="text-base font-semibold text-slate-900">
              Grille Planning (Créneaux × Salles)
            </h3>
            <p className="text-xs text-slate-500">
              Cliquez sur une carte de soutenance pour la déplacer manuellement.
            </p>
          </div>
        </div>
        <span className="text-xs text-slate-500">
          {slotCodes.length} créneau(x) · {roomCodes.length} salle(s)
        </span>
      </div>

      {slotCodes.length === 0 || roomCodes.length === 0 ? (
        <div className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-6 py-10 text-center text-sm text-slate-500">
          Aucun créneau configuré. Ajoutez des créneaux dans l&apos;étape 3
          avant de planifier.
        </div>
      ) : (
        <div className="overflow-x-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
              <tr>
                <th className="sticky left-0 z-10 bg-slate-50 px-4 py-3">
                  Date &amp; Heure
                </th>
                {roomCodes.map((room) => (
                  <th key={room} className="min-w-[210px] px-4 py-3 font-mono">
                    {room}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 bg-white">
              {slotCodes.map((slotCode) => {
                const { date, time } = parseSlotCode(slotCode);
                return (
                  <tr key={slotCode} className="align-top">
                    <th className="sticky left-0 z-10 whitespace-nowrap border-r border-slate-100 bg-white px-4 py-3 text-left font-normal">
                      <div className="font-mono text-xs font-semibold text-slate-900">
                        {date}
                      </div>
                      <div className="mt-0.5 font-mono text-xs text-indigo-600">
                        {time || slotCode}
                      </div>
                    </th>

                    {roomCodes.map((roomCode) => {
                      const key = `${slotCode}::${roomCode}`;
                      const slot = slotLookup.get(key);
                      const cellDefenses = placedLookup.get(key) ?? [];

                      if (!slot) {
                        return (
                          <td
                            key={key}
                            className="bg-slate-50/70 px-3 py-3 text-center text-xs text-slate-400"
                          >
                            Non configuré
                          </td>
                        );
                      }

                      if (cellDefenses.length === 0) {
                        const isTargetSelected =
                          selectedTargetSlot?.slotCode === slot.slotCode &&
                          selectedTargetSlot?.roomCode === slot.roomCode;
                        const canSelectTarget =
                          selectedDefenseId !== null &&
                          slot.available &&
                          Boolean(onSelectFreeSlot);

                        if (canSelectTarget) {
                          return (
                            <td key={key} className="px-3 py-3">
                              <button
                                type="button"
                                onClick={() =>
                                  onSelectFreeSlot?.(slot.slotCode, slot.roomCode)
                                }
                                className={`flex min-h-[76px] w-full flex-col items-center justify-center rounded-lg border border-dashed text-xs transition-colors ${
                                  isTargetSelected
                                    ? 'border-indigo-600 bg-indigo-50 font-semibold text-indigo-700 ring-1 ring-indigo-600'
                                    : 'border-slate-300 bg-slate-50/70 text-slate-500 hover:border-indigo-400 hover:bg-indigo-50/40 hover:text-indigo-700'
                                }`}
                              >
                                <span>
                                  {isTargetSelected
                                    ? 'Cible sélectionnée'
                                    : 'Libre'}
                                </span>
                                <span className="mt-0.5 text-[10px] opacity-80">
                                  {isTargetSelected
                                    ? 'Confirmer dans Déplacer vers'
                                    : 'Cliquer pour cibler'}
                                </span>
                              </button>
                            </td>
                          );
                        }

                        return (
                          <td key={key} className="px-3 py-3">
                            <div
                              className={`flex min-h-[76px] items-center justify-center rounded-lg border border-dashed text-xs ${
                                slot.available
                                  ? 'border-slate-200 bg-slate-50/50 text-slate-400'
                                  : 'border-slate-200 bg-slate-100 text-slate-500'
                              }`}
                            >
                              {slot.available ? 'Libre' : 'Indisponible'}
                            </div>
                          </td>
                        );
                      }

                      return (
                        <td key={key} className="space-y-2 px-3 py-3">
                          {cellDefenses.map((defense) => {
                            const isSelected = defense.id === selectedDefenseId;
                            const isPublished = defense.status === 'PUBLISHED';

                            return (
                              <button
                                key={defense.id}
                                type="button"
                                onClick={() => onSelectDefense(defense)}
                                className={`w-full rounded-lg border p-2.5 text-left transition-all ${
                                  isSelected
                                    ? 'border-indigo-600 bg-indigo-50/80 ring-2 ring-indigo-600'
                                    : isPublished
                                      ? 'border-emerald-200 bg-emerald-50/50 hover:border-emerald-300'
                                      : 'border-slate-200 bg-white shadow-sm hover:border-indigo-300 hover:bg-indigo-50/30'
                                }`}
                              >
                                <div className="flex items-center justify-between gap-2">
                                  <span className="font-mono text-xs font-semibold text-slate-900">
                                    {defense.studentMatricule}
                                  </span>
                                  <span
                                    className={`rounded-full px-2 py-0.5 text-[10px] font-semibold ${
                                      isPublished
                                        ? 'bg-emerald-100 text-emerald-800'
                                        : 'bg-indigo-100 text-indigo-700'
                                    }`}
                                  >
                                    {isPublished ? 'Publiée' : 'Planifiée'}
                                  </span>
                                </div>

                                {defense.studentName && (
                                  <p className="mt-1 truncate text-xs font-medium text-slate-700">
                                    {defense.studentName}
                                  </p>
                                )}

                                <div className="mt-2 space-y-0.5 border-t border-slate-100 pt-1.5 font-mono text-[11px] text-slate-600">
                                  <div>Enc : {defense.supervisorCode}</div>
                                  <div>
                                    Prés : {defense.presidentCode || '—'} ·
                                    Rapp : {defense.rapporteurCode || '—'}
                                  </div>
                                </div>
                              </button>
                            );
                          })}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
