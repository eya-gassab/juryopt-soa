import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { CalendarClock, Layers, Sparkles, Trash2 } from 'lucide-react';
import { useMemo, useState, type FormEvent } from 'react';
import { ApiError } from '../api/client';
import { listDefenses } from '../api/defenses';
import {
  createSlotBatch,
  deleteSlot,
  listSlots,
  type SlotBatchResult,
} from '../api/slots';
import { useApiError } from '../hooks/useApiError';

function parseLines(raw: string): string[] {
  return raw
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean);
}

export function SlotsScreen() {
  const queryClient = useQueryClient();
  const { formatError } = useApiError();

  const [datesText, setDatesText] = useState('2026-06-15\n2026-06-16');
  const [timesText, setTimesText] = useState('09:00\n10:30');
  const [roomsText, setRoomsText] = useState('SALLE-A1\nSALLE-A2');

  const [batchResult, setBatchResult] = useState<SlotBatchResult | null>(null);
  const [batchError, setBatchError] = useState<string | null>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<number | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const slotsQuery = useQuery({
    queryKey: ['slots'],
    queryFn: listSlots,
  });

  const defensesQuery = useQuery({
    queryKey: ['defenses', ''],
    queryFn: () => listDefenses(),
  });

  const batchMutation = useMutation({
    mutationFn: createSlotBatch,
    onSuccess: (result) => {
      setBatchError(null);
      setBatchResult(result);
      void queryClient.invalidateQueries({ queryKey: ['slots'] });
    },
    onError: (error) => {
      setBatchResult(null);
      setBatchError(formatError(error));
    },
  });

  const deleteMutation = useMutation({
    mutationFn: deleteSlot,
    onSuccess: () => {
      setConfirmDeleteId(null);
      setDeleteError(null);
      void queryClient.invalidateQueries({ queryKey: ['slots'] });
    },
    onError: (error) => {
      setConfirmDeleteId(null);
      if (error instanceof ApiError && error.status === 422) {
        setDeleteError('Créneau déjà affecté à une soutenance');
        return;
      }
      setDeleteError(formatError(error));
    },
  });

  const parsedDates = useMemo(() => parseLines(datesText), [datesText]);
  const parsedTimes = useMemo(() => parseLines(timesText), [timesText]);
  const parsedRooms = useMemo(() => parseLines(roomsText), [roomsText]);
  const estimatedCount =
    parsedDates.length * parsedTimes.length * parsedRooms.length;

  const assignedSlotMap = useMemo(() => {
    const map = new Map<string, string>();
    for (const defense of defensesQuery.data ?? []) {
      if (
        (defense.status === 'SCHEDULED' || defense.status === 'PUBLISHED') &&
        defense.assignedSlotCode &&
        defense.assignedRoomCode
      ) {
        map.set(
          `${defense.assignedSlotCode}::${defense.assignedRoomCode}`,
          defense.studentMatricule,
        );
      }
    }
    return map;
  }, [defensesQuery.data]);

  const sortedSlots = useMemo(() => {
    const list = [...(slotsQuery.data ?? [])];
    list.sort((a, b) => {
      const bySlot = a.slotCode.localeCompare(b.slotCode);
      if (bySlot !== 0) return bySlot;
      return a.roomCode.localeCompare(b.roomCode);
    });
    return list;
  }, [slotsQuery.data]);

  function handleGenerateSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBatchError(null);
    setBatchResult(null);
    batchMutation.mutate({
      dates: parsedDates,
      times: parsedTimes,
      rooms: parsedRooms,
    });
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-slate-900">
          3. Créneaux &amp; Salles
        </h2>
        <p className="mt-1 text-sm text-slate-500">
          Générez un lot de créneaux à partir de dates, horaires et salles, puis
          consultez leur disponibilité.
        </p>
      </div>

      {/* (a) Générateur de créneaux */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Layers className="h-5 w-5 text-indigo-600" />
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Générateur de créneaux par lot
              </h3>
              <p className="text-xs text-slate-500">
                Une valeur par ligne dans chaque champ (produit cartésien).
              </p>
            </div>
          </div>

          <span className="rounded-full bg-indigo-50 px-3 py-1 text-xs font-medium text-indigo-700 ring-1 ring-inset ring-indigo-200">
            {parsedDates.length} date(s) × {parsedTimes.length} horaire(s) ×{' '}
            {parsedRooms.length} salle(s) = {estimatedCount} créneau(x)
          </span>
        </div>

        <form onSubmit={handleGenerateSubmit} className="space-y-4">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <div>
              <label
                htmlFor="batch-dates"
                className="block text-xs font-medium text-slate-700"
              >
                Dates (AAAA-MM-JJ)
              </label>
              <textarea
                id="batch-dates"
                rows={4}
                value={datesText}
                onChange={(e) => setDatesText(e.target.value)}
                placeholder={'2026-06-15\n2026-06-16'}
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
              />
            </div>

            <div>
              <label
                htmlFor="batch-times"
                className="block text-xs font-medium text-slate-700"
              >
                Horaires (HH:MM)
              </label>
              <textarea
                id="batch-times"
                rows={4}
                value={timesText}
                onChange={(e) => setTimesText(e.target.value)}
                placeholder={'09:00\n10:30'}
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
              />
            </div>

            <div>
              <label
                htmlFor="batch-rooms"
                className="block text-xs font-medium text-slate-700"
              >
                Salles (ex. SALLE-A1)
              </label>
              <textarea
                id="batch-rooms"
                rows={4}
                value={roomsText}
                onChange={(e) => setRoomsText(e.target.value)}
                placeholder={'SALLE-A1\nSALLE-A2'}
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
              />
            </div>
          </div>

          <div className="flex justify-end">
            <button
              type="submit"
              disabled={estimatedCount === 0 || batchMutation.isPending}
              className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
            >
              <Sparkles className="h-4 w-4" />
              {batchMutation.isPending
                ? 'Génération en cours…'
                : `Générer ${estimatedCount} créneau(x)`}
            </button>
          </div>
        </form>

        {batchError && (
          <div className="mt-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
            {batchError}
          </div>
        )}

        {batchResult && (
          <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-900">
            <span className="font-medium">
              Compte rendu de génération ({batchResult.requested} demandé(s)) :
            </span>
            <div className="flex flex-wrap items-center gap-2 text-xs font-semibold">
              <span className="rounded-full bg-emerald-100 px-2.5 py-1 text-emerald-800">
                {batchResult.created} créé(s)
              </span>
              <span className="rounded-full bg-slate-100 px-2.5 py-1 text-slate-700">
                {batchResult.skipped} doublon(s) ignoré(s)
              </span>
            </div>
          </div>
        )}
      </section>

      {/* (b) Liste des créneaux + (c) Suppression */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="mb-4 flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <CalendarClock className="h-5 w-5 text-indigo-600" />
            <h3 className="text-base font-semibold text-slate-900">
              Créneaux configurés ({sortedSlots.length})
            </h3>
          </div>
          <span className="text-xs text-slate-500">
            Triés par créneau puis salle
          </span>
        </div>

        {deleteError && (
          <div className="mb-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
            {deleteError}
          </div>
        )}

        <div className="overflow-x-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
              <tr>
                <th className="px-4 py-2.5">Créneau</th>
                <th className="px-4 py-2.5">Salle</th>
                <th className="px-4 py-2.5">Statut</th>
                <th className="px-4 py-2.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 bg-white">
              {slotsQuery.isLoading ? (
                <tr>
                  <td
                    colSpan={4}
                    className="px-4 py-8 text-center text-sm text-slate-500"
                  >
                    Chargement des créneaux…
                  </td>
                </tr>
              ) : slotsQuery.isError ? (
                <tr>
                  <td
                    colSpan={4}
                    className="px-4 py-8 text-center text-sm text-rose-600"
                  >
                    {formatError(slotsQuery.error)}
                  </td>
                </tr>
              ) : sortedSlots.length === 0 ? (
                <tr>
                  <td
                    colSpan={4}
                    className="px-4 py-8 text-center text-sm text-slate-500"
                  >
                    Aucun créneau enregistré. Utilisez le générateur ci-dessus.
                  </td>
                </tr>
              ) : (
                sortedSlots.map((slot) => {
                  const assignedMatricule = assignedSlotMap.get(
                    `${slot.slotCode}::${slot.roomCode}`,
                  );
                  const isAssigned = Boolean(assignedMatricule) || !slot.available;

                  return (
                    <tr key={slot.id} className="hover:bg-slate-50/60">
                      <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-medium text-slate-900">
                        {slot.slotCode}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3 font-mono text-xs text-slate-700">
                        {slot.roomCode}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3">
                        {isAssigned ? (
                          <span className="inline-flex items-center rounded-full bg-indigo-50 px-2.5 py-0.5 text-xs font-medium text-indigo-700 ring-1 ring-inset ring-indigo-200">
                            Affecté
                            {assignedMatricule ? ` (${assignedMatricule})` : ''}
                          </span>
                        ) : (
                          <span className="inline-flex items-center rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-medium text-emerald-700 ring-1 ring-inset ring-emerald-200">
                            Disponible
                          </span>
                        )}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3 text-right">
                        {confirmDeleteId === slot.id ? (
                          <div className="inline-flex items-center gap-1.5">
                            <button
                              type="button"
                              disabled={deleteMutation.isPending}
                              onClick={() => deleteMutation.mutate(slot.id)}
                              className="rounded-md bg-rose-600 px-2.5 py-1 text-xs font-medium text-white hover:bg-rose-700 disabled:opacity-50"
                            >
                              Confirmer
                            </button>
                            <button
                              type="button"
                              onClick={() => setConfirmDeleteId(null)}
                              className="rounded-md border border-slate-300 bg-white px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-50"
                            >
                              Annuler
                            </button>
                          </div>
                        ) : (
                          <button
                            type="button"
                            onClick={() => {
                              setDeleteError(null);
                              setConfirmDeleteId(slot.id);
                            }}
                            className="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-600 hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                            Supprimer
                          </button>
                        )}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
