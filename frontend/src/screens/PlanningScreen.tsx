import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowRight,
  Play,
  RefreshCw,
  UserX,
} from 'lucide-react';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { listDefenses } from '../api/defenses';
import { listSchedules, runOptimization } from '../api/schedules';
import { listSlots } from '../api/slots';
import { addTeacherUnavailability, listTeachers } from '../api/teachers';
import { MovePanel } from '../components/planning/MovePanel';
import { PlanningGrid } from '../components/planning/PlanningGrid';
import { TimelineChart } from '../components/planning/TimelineChart';
import { useApiError } from '../hooks/useApiError';
import type { OptimizationRun, ScheduleStatus } from '../types';

const SCHEDULE_BANNER_STYLES: Record<
  ScheduleStatus,
  { badge: string; wrapper: string; label: string }
> = {
  DRAFT: {
    label: 'DRAFT',
    badge: 'bg-indigo-100 text-indigo-800 ring-indigo-300',
    wrapper: 'border-indigo-200 bg-indigo-50/60 text-indigo-950',
  },
  UNOPTIMIZED_FALLBACK: {
    label: 'UNOPTIMIZED_FALLBACK',
    badge: 'bg-amber-100 text-amber-800 ring-amber-300',
    wrapper: 'border-amber-200 bg-amber-50/70 text-amber-950',
  },
  PUBLISHED: {
    label: 'PUBLISHED',
    badge: 'bg-emerald-100 text-emerald-800 ring-emerald-300',
    wrapper: 'border-emerald-200 bg-emerald-50/70 text-emerald-950',
  },
};

function formatMovedLabel(count: number): string {
  if (count <= 1) {
    return `${count} soutenance déplacée`;
  }
  return `${count} soutenances déplacées`;
}

interface CachedOptimizationState {
  run: OptimizationRun;
  showMoves: boolean;
}

const LATEST_RUN_QUERY_KEY = ['latest-optimization-run'] as const;

export function PlanningScreen() {
  const queryClient = useQueryClient();
  const { formatError } = useApiError();

  const latestRunQuery = useQuery<CachedOptimizationState | null>({
    queryKey: LATEST_RUN_QUERY_KEY,
    queryFn: () =>
      queryClient.getQueryData<CachedOptimizationState | null>(
        LATEST_RUN_QUERY_KEY,
      ) ?? null,
    enabled: false,
    staleTime: Infinity,
    gcTime: Infinity,
  });

  const latestRun = latestRunQuery.data?.run ?? null;
  const showMovesCard = latestRunQuery.data?.showMoves ?? false;

  const [selectedDefenseId, setSelectedDefenseId] = useState<number | null>(
    null,
  );
  const [selectedTargetSlot, setSelectedTargetSlot] = useState<{
    slotCode: string;
    roomCode: string;
  } | null>(null);
  const [optimizeError, setOptimizeError] = useState<string | null>(null);

  const [withdrawalTeacher, setWithdrawalTeacher] = useState('');
  const [withdrawalSlot, setWithdrawalSlot] = useState('');
  const [withdrawalError, setWithdrawalError] = useState<string | null>(null);

  const schedulesQuery = useQuery({
    queryKey: ['schedules'],
    queryFn: listSchedules,
  });

  const slotsQuery = useQuery({
    queryKey: ['slots'],
    queryFn: listSlots,
  });

  const defensesQuery = useQuery({
    queryKey: ['defenses', ''],
    queryFn: () => listDefenses(),
  });

  const teachersQuery = useQuery({
    queryKey: ['teachers'],
    queryFn: listTeachers,
  });

  const teachers = teachersQuery.data ?? [];
  const slots = slotsQuery.data ?? [];
  const defenses = defensesQuery.data ?? [];
  const currentSchedule = schedulesQuery.data?.[0] ?? null;

  const distinctSlotCodes = useMemo(() => {
    return Array.from(new Set(slots.map((s) => s.slotCode))).sort((a, b) =>
      a.localeCompare(b),
    );
  }, [slots]);

  useEffect(() => {
    if (!withdrawalTeacher && teachers.length > 0) {
      setWithdrawalTeacher(teachers[0].code);
    }
  }, [teachers, withdrawalTeacher]);

  useEffect(() => {
    if (distinctSlotCodes.length === 0) {
      setWithdrawalSlot('');
    } else if (!distinctSlotCodes.includes(withdrawalSlot)) {
      setWithdrawalSlot(distinctSlotCodes[0]);
    }
  }, [distinctSlotCodes, withdrawalSlot]);

  function invalidatePlanningQueries() {
    void queryClient.invalidateQueries({ queryKey: ['schedules'] });
    void queryClient.invalidateQueries({ queryKey: ['defenses'] });
    void queryClient.invalidateQueries({ queryKey: ['slots'] });
    void queryClient.invalidateQueries({ queryKey: ['teacher-unavailabilities'] });
  }

  const optimizeMutation = useMutation({
    mutationFn: runOptimization,
    onSuccess: (run) => {
      setOptimizeError(null);
      queryClient.setQueryData<CachedOptimizationState>(LATEST_RUN_QUERY_KEY, {
        run,
        showMoves: run.movedCount > 0,
      });
      invalidatePlanningQueries();
    },
    onError: (error) => {
      setOptimizeError(formatError(error));
    },
  });

  const withdrawalMutation = useMutation({
    mutationFn: async ({
      teacherCode,
      slotCode,
    }: {
      teacherCode: string;
      slotCode: string;
    }) => {
      await addTeacherUnavailability(teacherCode, slotCode);
      return runOptimization();
    },
    onSuccess: (run) => {
      setWithdrawalError(null);
      setOptimizeError(null);
      queryClient.setQueryData<CachedOptimizationState>(LATEST_RUN_QUERY_KEY, {
        run,
        showMoves: true,
      });
      invalidatePlanningQueries();
    },
    onError: (error) => {
      setWithdrawalError(formatError(error));
    },
  });

  function handleWithdrawalSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!withdrawalTeacher || !withdrawalSlot) return;
    setWithdrawalError(null);
    withdrawalMutation.mutate({
      teacherCode: withdrawalTeacher,
      slotCode: withdrawalSlot,
    });
  }

  const isOptimizing =
    optimizeMutation.isPending || withdrawalMutation.isPending;

  const selectedDefense = useMemo(
    () => defenses.find((d) => d.id === selectedDefenseId) ?? null,
    [defenses, selectedDefenseId],
  );

  const bannerStyle = currentSchedule
    ? SCHEDULE_BANNER_STYLES[currentSchedule.status]
    : null;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-slate-900">
            4. Planning &amp; Optimisation
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Lancez l&apos;optimiseur gRPC, visualisez la grille, ajustez une
            affectation ou simulez un désistement enseignant.
          </p>
        </div>

        <button
          type="button"
          disabled={isOptimizing}
          onClick={() => {
            setOptimizeError(null);
            setWithdrawalError(null);
            optimizeMutation.mutate();
          }}
          className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
        >
          {isOptimizing ? (
            <RefreshCw className="h-4 w-4 animate-spin" />
          ) : (
            <Play className="h-4 w-4" />
          )}
          {isOptimizing ? 'Optimisation en cours…' : 'Optimiser'}
        </button>
      </div>

      {/* Bandeau d'état du planning courant */}
      {currentSchedule && bannerStyle ? (
        <div
          className={`flex flex-wrap items-center justify-between gap-3 rounded-xl border px-5 py-3.5 text-sm ${bannerStyle.wrapper}`}
        >
          <div className="flex flex-wrap items-center gap-3">
            <span className="font-medium">Planning courant (#{currentSchedule.id}) :</span>
            <span
              className={`rounded-full px-2.5 py-0.5 font-mono text-xs font-semibold ring-1 ring-inset ${bannerStyle.badge}`}
            >
              {bannerStyle.label}
            </span>
          </div>
          <div className="flex flex-wrap items-center gap-4 font-mono text-xs">
            <span>{currentSchedule.totalAssigned} affectée(s)</span>
            <span>{currentSchedule.conflictCount} conflit(s)</span>
            <span>Déséquilibre : {currentSchedule.balanceScore.toFixed(2)}</span>
          </div>
        </div>
      ) : (
        <div className="rounded-xl border border-slate-200 bg-white px-5 py-3.5 text-sm text-slate-600 shadow-sm">
          Aucun planning enregistré pour le moment — cliquez sur{' '}
          <strong>Optimiser</strong> pour générer un premier planning.
        </div>
      )}

      {/* Bandeau fallback si fallbackUsed = true */}
      {latestRun?.fallbackUsed && (
        <div className="flex items-center gap-3 rounded-xl border border-amber-300 bg-amber-50 px-5 py-3.5 text-sm font-medium text-amber-900">
          <AlertTriangle className="h-5 w-5 shrink-0 text-amber-600" />
          Optimiseur indisponible — affectation séquentielle de secours
        </div>
      )}

      {optimizeError && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-5 py-3.5 text-sm text-rose-700">
          {optimizeError}
        </div>
      )}

      {/* Timeline & Courbes SVG */}
      <TimelineChart steps={latestRun?.steps ?? []} isRunning={isOptimizing} />

      {/* Grille Planning + Déplacement manuel */}
      <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
        <div className="xl:col-span-8">
          <PlanningGrid
            slots={slots}
            defenses={defenses}
            selectedDefenseId={selectedDefenseId}
            selectedTargetSlot={selectedTargetSlot}
            onSelectDefense={(defense) => {
              setSelectedDefenseId(defense.id);
              setSelectedTargetSlot(null);
            }}
            onSelectFreeSlot={(slotCode, roomCode) =>
              setSelectedTargetSlot({ slotCode, roomCode })
            }
          />
        </div>

        <div className="space-y-6 xl:col-span-4">
          <MovePanel
            selectedDefense={selectedDefense}
            slots={slots}
            defenses={defenses}
            requestedTargetSlot={selectedTargetSlot}
            onTargetSlotChange={setSelectedTargetSlot}
            onMoved={() => {
              setSelectedTargetSlot(null);
              invalidatePlanningQueries();
            }}
            onClearSelection={() => {
              setSelectedDefenseId(null);
              setSelectedTargetSlot(null);
            }}
          />

          {/* Formulaire Désistement */}
          <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
            <div className="mb-4 flex items-center gap-2">
              <UserX className="h-5 w-5 text-indigo-600" />
              <div>
                <h3 className="text-base font-semibold text-slate-900">
                  Désistement enseignant
                </h3>
                <p className="text-xs text-slate-500">
                  Déclare une indisponibilité puis relance l&apos;optimisation.
                </p>
              </div>
            </div>

            <form onSubmit={handleWithdrawalSubmit} className="space-y-3">
              <div>
                <label
                  htmlFor="withdrawal-teacher"
                  className="block text-xs font-medium text-slate-700"
                >
                  Enseignant
                </label>
                <select
                  id="withdrawal-teacher"
                  value={withdrawalTeacher}
                  onChange={(e) => setWithdrawalTeacher(e.target.value)}
                  disabled={teachers.length === 0 || isOptimizing}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500 disabled:bg-slate-100"
                >
                  {teachers.length === 0 ? (
                    <option value="">Aucun enseignant</option>
                  ) : (
                    teachers.map((t) => (
                      <option key={t.code} value={t.code}>
                        {t.code} — {t.fullName}
                      </option>
                    ))
                  )}
                </select>
              </div>

              <div>
                <label
                  htmlFor="withdrawal-slot"
                  className="block text-xs font-medium text-slate-700"
                >
                  Créneau d&apos;indisponibilité
                </label>
                <select
                  id="withdrawal-slot"
                  value={withdrawalSlot}
                  onChange={(e) => setWithdrawalSlot(e.target.value)}
                  disabled={distinctSlotCodes.length === 0 || isOptimizing}
                  className="mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500 disabled:bg-slate-100"
                >
                  {distinctSlotCodes.length === 0 ? (
                    <option value="">Aucun créneau</option>
                  ) : (
                    distinctSlotCodes.map((slotCode) => (
                      <option key={slotCode} value={slotCode}>
                        {slotCode}
                      </option>
                    ))
                  )}
                </select>
              </div>

              <button
                type="submit"
                disabled={
                  !withdrawalTeacher || !withdrawalSlot || isOptimizing
                }
                className="w-full rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-slate-800 disabled:cursor-not-allowed disabled:opacity-50"
              >
                {withdrawalMutation.isPending
                  ? 'Ré-optimisation en cours…'
                  : 'Déclarer indisponible & ré-optimiser'}
              </button>
            </form>

            {withdrawalError && (
              <div className="mt-3 rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700">
                {withdrawalError}
              </div>
            )}
          </section>
        </div>
      </div>

      {/* Tableau des déplacements après ré-optimisation / désistement */}
      {latestRun && showMovesCard && (
        <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Impact de la ré-optimisation
              </h3>
              <p className="text-xs text-slate-500">
                Soutenances déplacées ou réaffectées par rapport au planning
                précédent.
              </p>
            </div>
            <span className="rounded-full bg-indigo-50 px-3 py-1 text-xs font-semibold text-indigo-700 ring-1 ring-inset ring-indigo-200">
              {formatMovedLabel(latestRun.movedCount)}
            </span>
          </div>

          {latestRun.moves.length === 0 ? (
            <p className="rounded-lg border border-dashed border-slate-200 bg-slate-50 px-4 py-5 text-center text-sm text-slate-500">
              Aucune soutenance n&apos;a eu besoin d&apos;être déplacée.
            </p>
          ) : (
            <div className="overflow-x-auto rounded-lg border border-slate-200">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                  <tr>
                    <th className="px-4 py-2.5">Étudiant</th>
                    <th className="px-4 py-2.5">Avant</th>
                    <th className="px-4 py-2.5" aria-hidden="true" />
                    <th className="px-4 py-2.5">Après</th>
                    <th className="px-4 py-2.5">Ajustement jury</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200 bg-white">
                  {latestRun.moves.map((move) => {
                    const juryChanges: string[] = [];
                    if (
                      move.oldPresidentCode &&
                      move.newPresidentCode &&
                      move.oldPresidentCode !== move.newPresidentCode
                    ) {
                      juryChanges.push(
                        `Prés. ${move.oldPresidentCode} → ${move.newPresidentCode}`,
                      );
                    }
                    if (
                      move.oldRapporteurCode &&
                      move.newRapporteurCode &&
                      move.oldRapporteurCode !== move.newRapporteurCode
                    ) {
                      juryChanges.push(
                        `Rapp. ${move.oldRapporteurCode} → ${move.newRapporteurCode}`,
                      );
                    }

                    return (
                      <tr key={move.requestId} className="hover:bg-slate-50/60">
                        <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-slate-900">
                          {move.studentMatricule}
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 font-mono text-xs text-slate-600">
                          {move.oldSlotCode} · {move.oldRoomCode}
                        </td>
                        <td className="px-2 py-3 text-slate-400">
                          <ArrowRight className="h-4 w-4" />
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-indigo-700">
                          {move.newSlotCode} · {move.newRoomCode}
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs text-slate-600">
                          {juryChanges.length > 0
                            ? juryChanges.join(' · ')
                            : 'Inchangé'}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </div>
  );
}
