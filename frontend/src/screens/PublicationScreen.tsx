import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Download,
  FileCheck2,
  Printer,
  RefreshCw,
  Search,
  Send,
  X,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { ApiError } from '../api/client';
import { listDefenses } from '../api/defenses';
import { listSchedules, publishSchedule } from '../api/schedules';
import { listTeachers } from '../api/teachers';
import { parseSlotCode } from '../components/planning/PlanningGrid';
import { useApiError } from '../hooks/useApiError';
import type { Defense, PublicationResult, ScheduleStatus, Teacher } from '../types';

const SCHEDULE_STATUS_LABELS: Record<
  ScheduleStatus,
  { label: string; badgeClass: string }
> = {
  DRAFT: {
    label: 'DRAFT (prêt pour publication)',
    badgeClass: 'bg-indigo-50 text-indigo-700 ring-indigo-200',
  },
  UNOPTIMIZED_FALLBACK: {
    label: 'UNOPTIMIZED_FALLBACK (non publiable)',
    badgeClass: 'bg-amber-50 text-amber-800 ring-amber-200',
  },
  PUBLISHED: {
    label: 'PUBLISHED (publié)',
    badgeClass: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
  },
};

function escapeCsvCell(value: string): string {
  if (/[",\r\n]/.test(value)) {
    return `"${value.replace(/"/g, '""')}"`;
  }
  return value;
}

function formatDateSlot(slotCode?: string | null): { date: string; time: string } {
  if (!slotCode) return { date: '—', time: '' };
  return parseSlotCode(slotCode);
}

function formatJurySummary(
  defense: Defense,
  teacherByCode: Map<string, Teacher>,
): string {
  const formatMember = (role: string, code?: string | null) => {
    if (!code) return `${role}: —`;
    const teacher = teacherByCode.get(code);
    return teacher ? `${role}: ${code} (${teacher.fullName})` : `${role}: ${code}`;
  };
  return [
    formatMember('Encadrant', defense.supervisorCode),
    formatMember('Président', defense.presidentCode),
    formatMember('Rapporteur', defense.rapporteurCode),
  ].join(' | ');
}

function buildPublishedCsv(
  defenses: Defense[],
  teacherByCode: Map<string, Teacher>,
): string {
  const header = ['matricule', 'nom', 'date', 'salle', 'jury', 'code_reg'];
  const rows = defenses.map((defense) => {
    const { date, time } = formatDateSlot(defense.assignedSlotCode);
    const dateTime = time ? `${date} ${time}` : date;
    return [
      defense.studentMatricule,
      defense.studentName ?? '',
      dateTime,
      defense.assignedRoomCode ?? '',
      formatJurySummary(defense, teacherByCode),
      defense.registryCode ?? '',
    ]
      .map(escapeCsvCell)
      .join(',');
  });
  return [header.join(','), ...rows].join('\r\n');
}

export function PublicationScreen() {
  const queryClient = useQueryClient();
  const { formatError } = useApiError();

  const [publicationResult, setPublicationResult] =
    useState<PublicationResult | null>(null);
  const [isUnavailable503, setIsUnavailable503] = useState(false);
  const [publishError, setPublishError] = useState<string | null>(null);
  const [convocationFilter, setConvocationFilter] = useState('');
  const [isConvocationsExpanded, setIsConvocationsExpanded] = useState(false);

  const schedulesQuery = useQuery({
    queryKey: ['schedules'],
    queryFn: listSchedules,
  });

  const defensesQuery = useQuery({
    queryKey: ['defenses', ''],
    queryFn: () => listDefenses(),
  });

  const teachersQuery = useQuery({
    queryKey: ['teachers'],
    queryFn: listTeachers,
  });

  const teacherByCode = useMemo(() => {
    const map = new Map<string, Teacher>();
    for (const teacher of teachersQuery.data ?? []) {
      map.set(teacher.code, teacher);
    }
    return map;
  }, [teachersQuery.data]);

  const currentSchedule = schedulesQuery.data?.[0] ?? null;
  const allDefenses = defensesQuery.data ?? [];

  const readyDefenses = useMemo(
    () => allDefenses.filter((d) => d.status === 'SCHEDULED'),
    [allDefenses],
  );

  const publishedDefenses = useMemo(
    () => allDefenses.filter((d) => d.status === 'PUBLISHED'),
    [allDefenses],
  );

  const normalizedConvocationFilter = convocationFilter.trim().toLowerCase();

  const matchingConvocationIds = useMemo(() => {
    const matched = publishedDefenses.filter((d) => {
      if (!normalizedConvocationFilter) return true;
      return (
        d.studentMatricule.toLowerCase().includes(normalizedConvocationFilter) ||
        (d.studentName ?? '').toLowerCase().includes(normalizedConvocationFilter) ||
        (d.assignedRoomCode ?? '')
          .toLowerCase()
          .includes(normalizedConvocationFilter) ||
        (d.registryCode ?? '').toLowerCase().includes(normalizedConvocationFilter)
      );
    });

    const visibleSlice =
      isConvocationsExpanded || normalizedConvocationFilter
        ? matched
        : matched.slice(0, 6);

    return {
      totalMatched: matched.length,
      visibleIds: new Set(visibleSlice.map((d) => d.id)),
    };
  }, [publishedDefenses, normalizedConvocationFilter, isConvocationsExpanded]);

  function invalidateAfterPublishAttempt() {
    void queryClient.invalidateQueries({ queryKey: ['schedules'] });
    void queryClient.invalidateQueries({ queryKey: ['defenses'] });
    void queryClient.invalidateQueries({ queryKey: ['slots'] });
  }

  const publishMutation = useMutation({
    mutationFn: publishSchedule,
    onSuccess: (result) => {
      setIsUnavailable503(false);
      setPublishError(null);
      setPublicationResult(result);
      invalidateAfterPublishAttempt();
    },
    onError: (error) => {
      invalidateAfterPublishAttempt();
      if (error instanceof ApiError && error.status === 503) {
        setIsUnavailable503(true);
        setPublishError(null);
        return;
      }
      setIsUnavailable503(false);
      setPublishError(formatError(error));
    },
  });

  function handlePublish() {
    if (!currentSchedule) return;
    setIsUnavailable503(false);
    setPublishError(null);
    publishMutation.mutate(currentSchedule.id);
  }

  function handleExportCsv() {
    if (publishedDefenses.length === 0) return;
    const csv = buildPublishedCsv(publishedDefenses, teacherByCode);
    const blob = new Blob([`\uFEFF${csv}`], {
      type: 'text/csv;charset=utf-8;',
    });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `juryopt-convocations-planning-${
      currentSchedule?.id ?? 'officiel'
    }.csv`;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  }

  const scheduleMeta = currentSchedule
    ? SCHEDULE_STATUS_LABELS[currentSchedule.status]
    : null;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4 print:hidden">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-slate-900">
            5. Publication officielle &amp; Convocations
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Enregistrez le planning auprès de la scolarité (SOAP), imprimez les
            convocations et exportez le registre CSV.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            disabled={publishedDefenses.length === 0}
            onClick={handleExportCsv}
            className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-sm transition-colors hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Download className="h-4 w-4" />
            Exporter CSV ({publishedDefenses.length})
          </button>

          <button
            type="button"
            disabled={publishedDefenses.length === 0}
            onClick={() => window.print()}
            className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-sm transition-colors hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Printer className="h-4 w-4" />
            Imprimer
          </button>

          <button
            type="button"
            disabled={!currentSchedule || publishMutation.isPending}
            onClick={handlePublish}
            className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-5 py-2 text-sm font-semibold text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            {publishMutation.isPending ? (
              <RefreshCw className="h-4 w-4 animate-spin" />
            ) : (
              <Send className="h-4 w-4" />
            )}
            {publishMutation.isPending
              ? 'Publication SOAP…'
              : 'Publier officiellement'}
          </button>
        </div>
      </div>

      {/* Récapitulatif */}
      <section className="grid grid-cols-1 gap-4 sm:grid-cols-3 print:hidden">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Statut du planning
          </p>
          <div className="mt-2">
            {scheduleMeta && currentSchedule ? (
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-mono text-sm font-semibold text-slate-900">
                  #{currentSchedule.id}
                </span>
                <span
                  className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold ring-1 ring-inset ${scheduleMeta.badgeClass}`}
                >
                  {scheduleMeta.label}
                </span>
              </div>
            ) : (
              <span className="text-sm font-medium text-slate-500">
                Aucun planning généré
              </span>
            )}
          </div>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Soutenances prêtes (SCHEDULED)
          </p>
          <p className="mt-2 font-mono text-2xl font-semibold text-indigo-600">
            {readyDefenses.length}
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Soutenances publiées (PUBLISHED)
          </p>
          <p className="mt-2 font-mono text-2xl font-semibold text-emerald-600">
            {publishedDefenses.length}
          </p>
        </div>
      </section>

      {/* Gestion 503 avec bouton Réessayer */}
      {isUnavailable503 && (
        <div className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-amber-300 bg-amber-50 px-5 py-4 text-sm text-amber-950 print:hidden">
          <div className="flex items-center gap-3">
            <AlertTriangle className="h-5 w-5 shrink-0 text-amber-600" />
            <span className="font-medium">
              Scolarité indisponible — la publication est reprenable sans doublon
            </span>
          </div>
          <button
            type="button"
            disabled={!currentSchedule || publishMutation.isPending}
            onClick={handlePublish}
            className="inline-flex items-center gap-2 rounded-lg bg-amber-600 px-4 py-2 text-xs font-semibold text-white shadow-sm hover:bg-amber-700 disabled:opacity-50"
          >
            <RefreshCw
              className={`h-3.5 w-3.5 ${
                publishMutation.isPending ? 'animate-spin' : ''
              }`}
            />
            Réessayer
          </button>
        </div>
      )}

      {publishError && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-5 py-3.5 text-sm text-rose-700 print:hidden">
          {publishError}
        </div>
      )}

      {/* Tableau des résultats de publication */}
      {publicationResult && (
        <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm print:hidden">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <CheckCircle2 className="h-5 w-5 text-emerald-600" />
              <div>
                <h3 className="text-base font-semibold text-slate-900">
                  Registre officiel — Planning #{publicationResult.scheduleId}
                </h3>
                <p className="text-xs text-slate-500">
                  {publicationResult.publishedCount} soutenance(s) enregistrée(s)
                  auprès de la scolarité.
                </p>
              </div>
            </div>
            <span className="rounded-full bg-emerald-50 px-3 py-1 font-mono text-xs font-semibold text-emerald-700 ring-1 ring-inset ring-emerald-200">
              {publicationResult.scheduleStatus}
            </span>
          </div>

          <div className="overflow-x-auto rounded-lg border border-slate-200">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-4 py-2.5">Matricule</th>
                  <th className="px-4 py-2.5">Code officiel</th>
                  <th className="px-4 py-2.5">Statut</th>
                  <th className="px-4 py-2.5">Idempotence</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 bg-white">
                {publicationResult.defenses.map((item) => (
                  <tr key={item.defenseId} className="hover:bg-slate-50/60">
                    <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-slate-900">
                      {item.studentMatricule}
                    </td>
                    <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold text-indigo-700">
                      {item.registryCode}
                    </td>
                    <td className="whitespace-nowrap px-4 py-3">
                      <span className="inline-flex rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-medium text-emerald-700 ring-1 ring-inset ring-emerald-200">
                        {item.status}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-4 py-3">
                      {item.alreadyRegistered ? (
                        <span className="inline-flex rounded-full bg-amber-50 px-2.5 py-0.5 text-xs font-medium text-amber-800 ring-1 ring-inset ring-amber-200">
                          déjà enregistré
                        </span>
                      ) : (
                        <span className="text-xs text-slate-500">
                          Nouvel enregistrement
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {/* Convocations imprimables (une page par étudiant PUBLISHED) */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-white px-5 py-4 shadow-sm print:hidden">
          <div className="flex items-center gap-2">
            <FileCheck2 className="h-5 w-5 text-indigo-600" />
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Convocations officielles ({publishedDefenses.length})
              </h3>
              <p className="text-xs text-slate-500">
                Aperçu filtrable à l&apos;écran — toutes les convocations restent
                incluses lors de l&apos;impression (1 par page).
              </p>
            </div>
          </div>

          {publishedDefenses.length > 0 && (
            <div className="flex flex-wrap items-center gap-2.5">
              <div className="relative w-64">
                <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                <input
                  type="text"
                  value={convocationFilter}
                  onChange={(e) => setConvocationFilter(e.target.value)}
                  placeholder="Filtrer (matricule, nom, salle, REG…)"
                  className="w-full rounded-lg border border-slate-300 py-1.5 pl-9 pr-8 text-xs text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
                />
                {convocationFilter && (
                  <button
                    type="button"
                    aria-label="Effacer le filtre des convocations"
                    onClick={() => setConvocationFilter('')}
                    className="absolute right-2 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>

              {publishedDefenses.length > 6 && !normalizedConvocationFilter && (
                <button
                  type="button"
                  onClick={() => setIsConvocationsExpanded((prev) => !prev)}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                >
                  {isConvocationsExpanded ? (
                    <>
                      <ChevronUp className="h-3.5 w-3.5" />
                      Réduire (6/{publishedDefenses.length})
                    </>
                  ) : (
                    <>
                      <ChevronDown className="h-3.5 w-3.5" />
                      Tout afficher ({publishedDefenses.length})
                    </>
                  )}
                </button>
              )}
            </div>
          )}
        </div>

        {publishedDefenses.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-200 bg-white px-6 py-10 text-center text-sm text-slate-500 print:hidden">
            Aucune soutenance publiée pour le moment. Publiez un planning{' '}
            <code>DRAFT</code> sans conflit pour générer les convocations et les
            codes <code>REG-...</code>.
          </div>
        ) : (
          <>
            {matchingConvocationIds.totalMatched === 0 && (
              <div className="rounded-xl border border-dashed border-slate-200 bg-white px-6 py-8 text-center text-sm text-slate-500 print:hidden">
                Aucune convocation ne correspond à « {convocationFilter} » à
                l&apos;écran (toutes les {publishedDefenses.length} convocations
                restent imprimables).
              </div>
            )}

            <div className="grid grid-cols-1 gap-6 lg:grid-cols-2 print:block print:space-y-0">
              {publishedDefenses.map((defense) => {
                const { date, time } = formatDateSlot(defense.assignedSlotCode);
                const supervisor = teacherByCode.get(defense.supervisorCode);
                const president = defense.presidentCode
                  ? teacherByCode.get(defense.presidentCode)
                  : undefined;
                const rapporteur = defense.rapporteurCode
                  ? teacherByCode.get(defense.rapporteurCode)
                  : undefined;
                const isVisibleOnScreen =
                  matchingConvocationIds.visibleIds.has(defense.id);

                return (
                  <article
                    key={defense.id}
                    className={`convocation-page rounded-xl border border-slate-200 bg-white p-6 shadow-sm print:rounded-none print:border print:p-8 ${
                      isVisibleOnScreen ? 'block' : 'hidden print:block'
                    }`}
                  >
                  <div className="flex items-start justify-between gap-4 border-b border-slate-200 pb-4">
                    <div>
                      <p className="text-[11px] font-semibold uppercase tracking-wider text-indigo-600">
                        JuryOpt · Convocation officielle de soutenance PFE
                      </p>
                      <h4 className="mt-1 text-lg font-bold text-slate-900">
                        {defense.studentName || defense.studentMatricule}
                      </h4>
                      <p className="font-mono text-xs text-slate-500">
                        Matricule : {defense.studentMatricule}
                      </p>
                    </div>
                    <div className="text-right">
                      <span className="block text-[10px] font-semibold uppercase tracking-wide text-slate-400">
                        Code registre
                      </span>
                      <span className="mt-1 inline-block rounded-md bg-indigo-50 px-2.5 py-1 font-mono text-xs font-bold text-indigo-700 ring-1 ring-inset ring-indigo-200">
                        {defense.registryCode || '—'}
                      </span>
                    </div>
                  </div>

                  <div className="mt-4 space-y-4 text-sm">
                    <div>
                      <span className="text-xs font-semibold uppercase tracking-wide text-slate-400">
                        Sujet du Projet de Fin d&apos;Études
                      </span>
                      <p className="mt-1 font-medium text-slate-800">
                        {defense.projectTitle}
                      </p>
                    </div>

                    <div className="grid grid-cols-2 gap-4 rounded-lg bg-slate-50 p-4">
                      <div>
                        <span className="text-xs font-semibold uppercase tracking-wide text-slate-400">
                          Date &amp; Horaire
                        </span>
                        <p className="mt-1 font-mono text-sm font-semibold text-slate-900">
                          {date}
                          {time ? ` · ${time}` : ''}
                        </p>
                      </div>
                      <div>
                        <span className="text-xs font-semibold uppercase tracking-wide text-slate-400">
                          Salle
                        </span>
                        <p className="mt-1 font-mono text-sm font-semibold text-slate-900">
                          {defense.assignedRoomCode || '—'}
                        </p>
                      </div>
                    </div>

                    <div>
                      <span className="text-xs font-semibold uppercase tracking-wide text-slate-400">
                        Composition du jury
                      </span>
                      <dl className="mt-2 grid grid-cols-1 gap-2 rounded-lg border border-slate-200 p-3.5 text-xs sm:grid-cols-3">
                        <div>
                          <dt className="font-medium text-slate-500">
                            Encadrant
                          </dt>
                          <dd className="mt-0.5 font-semibold text-slate-900">
                            {defense.supervisorCode}
                            {supervisor ? ` · ${supervisor.fullName}` : ''}
                          </dd>
                        </div>
                        <div>
                          <dt className="font-medium text-slate-500">
                            Président
                          </dt>
                          <dd className="mt-0.5 font-semibold text-slate-900">
                            {defense.presidentCode || '—'}
                            {president ? ` · ${president.fullName}` : ''}
                          </dd>
                        </div>
                        <div>
                          <dt className="font-medium text-slate-500">
                            Rapporteur
                          </dt>
                          <dd className="mt-0.5 font-semibold text-slate-900">
                            {defense.rapporteurCode || '—'}
                            {rapporteur ? ` · ${rapporteur.fullName}` : ''}
                          </dd>
                        </div>
                      </dl>
                    </div>
                  </div>
                </article>
                );
              })}
            </div>
          </>
        )}
      </section>
    </div>
  );
}
