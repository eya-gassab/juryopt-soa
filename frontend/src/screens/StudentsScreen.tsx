import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  CheckCircle2,
  FileSpreadsheet,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  Upload,
  X,
  XCircle,
} from 'lucide-react';
import {
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type DragEvent,
  type FormEvent,
} from 'react';
import { ApiError } from '../api/client';
import {
  createDefense,
  deleteDefense,
  listDefenses,
  recheckDefenseClearance,
  type CreateDefenseInput,
} from '../api/defenses';
import { useApiError } from '../hooks/useApiError';
import type { Defense, DefenseStatus } from '../types';

interface CsvParsedRow {
  lineNumber: number;
  payload?: CreateDefenseInput;
  matricule: string;
  projectTitle: string;
  supervisorCode: string;
  parseError?: string;
}

interface CsvVerdictRow {
  lineNumber: number;
  matricule: string;
  projectTitle: string;
  supervisorCode: string;
  outcome: 'ELIGIBLE' | 'PROVISIONAL' | 'ERROR';
  defense?: Defense;
  message: string;
}

interface ImportProgress {
  isRunning: boolean;
  processed: number;
  total: number;
  fileName: string;
}

const DEFENSE_STATUS_META: Record<
  DefenseStatus,
  { label: string; badgeClass: string }
> = {
  ELIGIBLE: {
    label: 'Éligible',
    badgeClass: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
  },
  PROVISIONAL_PENDING_CLEARANCE: {
    label: 'Provisoire (scolarité en attente)',
    badgeClass: 'bg-amber-50 text-amber-800 ring-amber-200',
  },
  SCHEDULED: {
    label: 'Planifiée',
    badgeClass: 'bg-indigo-50 text-indigo-700 ring-indigo-200',
  },
  PUBLISHED: {
    label: 'Publiée',
    badgeClass: 'bg-slate-100 text-slate-700 ring-slate-300',
  },
};

function parseCsvLine(line: string): string[] {
  const fields: string[] = [];
  let current = '';
  let inQuotes = false;

  for (let i = 0; i < line.length; i += 1) {
    const char = line[i];
    if (char === '"') {
      if (inQuotes && line[i + 1] === '"') {
        current += '"';
        i += 1;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (char === ',' && !inQuotes) {
      fields.push(current.trim());
      current = '';
    } else {
      current += char;
    }
  }
  fields.push(current.trim());
  return fields;
}

function isHeaderLine(columns: string[]): boolean {
  const first = (columns[0] ?? '').toLowerCase().replace(/[^a-z]/g, '');
  return first === 'matricule' || first === 'studentmatricule';
}

function parseDefenseCsv(content: string): CsvParsedRow[] {
  const rawLines = content.replace(/^\uFEFF/, '').split(/\r?\n/);
  const rows: CsvParsedRow[] = [];
  let headerChecked = false;

  for (let i = 0; i < rawLines.length; i += 1) {
    const rawLine = rawLines[i].trim();
    if (!rawLine) continue;

    const cols = parseCsvLine(rawLine);
    if (!headerChecked) {
      headerChecked = true;
      if (isHeaderLine(cols)) {
        continue;
      }
    }

    const lineNumber = i + 1;
    const [matricule = '', title = '', supervisor = '', president = '', rapporteur = ''] =
      cols;

    if (cols.length < 3 || !matricule || !title || !supervisor) {
      rows.push({
        lineNumber,
        matricule: matricule || '—',
        projectTitle: title || '—',
        supervisorCode: supervisor || '—',
        parseError:
          'Format invalide : attendu matricule,titre,encadrant[,president,rapporteur]',
      });
      continue;
    }

    rows.push({
      lineNumber,
      matricule,
      projectTitle: title,
      supervisorCode: supervisor,
      payload: {
        studentMatricule: matricule,
        projectTitle: title,
        supervisorCode: supervisor,
        ...(president ? { presidentCode: president } : {}),
        ...(rapporteur ? { rapporteurCode: rapporteur } : {}),
      },
    });
  }

  return rows;
}

function VerdictBadge({ outcome }: { outcome: CsvVerdictRow['outcome'] }) {
  if (outcome === 'ELIGIBLE') {
    return (
      <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-medium text-emerald-700 ring-1 ring-inset ring-emerald-200">
        <CheckCircle2 className="h-3.5 w-3.5" />
        Éligible
      </span>
    );
  }
  if (outcome === 'PROVISIONAL') {
    return (
      <span className="inline-flex items-center gap-1.5 rounded-full bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-800 ring-1 ring-inset ring-amber-200">
        <AlertTriangle className="h-3.5 w-3.5" />
        Provisoire
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1.5 rounded-full bg-rose-50 px-2.5 py-1 text-xs font-medium text-rose-700 ring-1 ring-inset ring-rose-200">
      <XCircle className="h-3.5 w-3.5" />
      Refusé
    </span>
  );
}

export function StudentsScreen() {
  const queryClient = useQueryClient();
  const { formatError } = useApiError();
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const [isDragging, setIsDragging] = useState(false);
  const [csvGlobalError, setCsvGlobalError] = useState<string | null>(null);
  const [verdicts, setVerdicts] = useState<CsvVerdictRow[]>([]);
  const [importProgress, setImportProgress] = useState<ImportProgress>({
    isRunning: false,
    processed: 0,
    total: 0,
    fileName: '',
  });

  const [recheckFeedback, setRecheckFeedback] = useState<{
    type: 'success' | 'error';
    message: string;
  } | null>(null);

  const [matricule, setMatricule] = useState('');
  const [studentName, setStudentName] = useState('');
  const [projectTitle, setProjectTitle] = useState('');
  const [supervisorCode, setSupervisorCode] = useState('');
  const [manualSuccess, setManualSuccess] = useState<string | null>(null);

  const [filterInput, setFilterInput] = useState('');
  const [debouncedFilter, setDebouncedFilter] = useState('');
  const [confirmDeleteId, setConfirmDeleteId] = useState<number | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedFilter(filterInput.trim());
    }, 250);
    return () => window.clearTimeout(timer);
  }, [filterInput]);

  const defensesQuery = useQuery({
    queryKey: ['defenses', debouncedFilter],
    queryFn: () => listDefenses(debouncedFilter),
  });

  const csvCreateMutation = useMutation({
    mutationFn: createDefense,
  });

  const manualCreateMutation = useMutation({
    mutationFn: createDefense,
    onSuccess: (created) => {
      setMatricule('');
      setStudentName('');
      setProjectTitle('');
      setSupervisorCode('');
      setManualSuccess(
        created.status === 'PROVISIONAL_PENDING_CLEARANCE'
          ? `Demande enregistrée en statut provisoire pour ${created.studentMatricule} (scolarité indisponible).`
          : `Demande validée (Éligible) pour ${created.studentMatricule}${
              created.studentName ? ` — ${created.studentName}` : ''
            }.`,
      );
      void queryClient.invalidateQueries({ queryKey: ['defenses'] });
    },
  });

  const recheckMutation = useMutation({
    mutationFn: recheckDefenseClearance,
    onSuccess: (updated) => {
      setRecheckFeedback({
        type: 'success',
        message: `Éligibilité confirmée pour ${updated.studentMatricule}${
          updated.studentName ? ` (${updated.studentName})` : ''
        }.`,
      });
      setVerdicts((prev) =>
        prev.map((row) =>
          row.defense?.id === updated.id
            ? {
                ...row,
                outcome: 'ELIGIBLE',
                defense: updated,
                message: updated.studentName
                  ? `${updated.studentName} (${updated.clearanceToken ?? 'vérifié'})`
                  : 'Éligibilité confirmée',
              }
            : row,
        ),
      );
      void queryClient.invalidateQueries({ queryKey: ['defenses'] });
    },
    onError: (error) => {
      if (error instanceof ApiError && error.status === 503) {
        setRecheckFeedback({
          type: 'error',
          message: 'Scolarité indisponible, réessayez.',
        });
        return;
      }
      setRecheckFeedback({
        type: 'error',
        message: formatError(error),
      });
    },
  });

  const deleteMutation = useMutation({
    mutationFn: deleteDefense,
    onSuccess: () => {
      setConfirmDeleteId(null);
      setDeleteError(null);
      void queryClient.invalidateQueries({ queryKey: ['defenses'] });
    },
    onError: (error) => {
      setDeleteError(formatError(error));
    },
  });

  async function runCsvImport(file: File) {
    if (importProgress.isRunning) return;
    setCsvGlobalError(null);
    setRecheckFeedback(null);

    const content = await file.text();
    const parsedRows = parseDefenseCsv(content);

    if (parsedRows.length === 0) {
      setVerdicts([]);
      setCsvGlobalError('Le fichier CSV ne contient aucune ligne exploitable.');
      return;
    }

    setVerdicts([]);
    setImportProgress({
      isRunning: true,
      processed: 0,
      total: parsedRows.length,
      fileName: file.name,
    });

    try {
      for (let i = 0; i < parsedRows.length; i += 1) {
        const row = parsedRows[i];
        let verdict: CsvVerdictRow;

        if (row.parseError || !row.payload) {
          verdict = {
            lineNumber: row.lineNumber,
            matricule: row.matricule,
            projectTitle: row.projectTitle,
            supervisorCode: row.supervisorCode,
            outcome: 'ERROR',
            message: row.parseError ?? 'Ligne CSV invalide',
          };
        } else {
          try {
            const created = await csvCreateMutation.mutateAsync(row.payload);
            if (created.status === 'PROVISIONAL_PENDING_CLEARANCE') {
              verdict = {
                lineNumber: row.lineNumber,
                matricule: created.studentMatricule,
                projectTitle: created.projectTitle,
                supervisorCode: created.supervisorCode,
                outcome: 'PROVISIONAL',
                defense: created,
                message: 'Scolarité en panne — vérification en attente',
              };
            } else {
              verdict = {
                lineNumber: row.lineNumber,
                matricule: created.studentMatricule,
                projectTitle: created.projectTitle,
                supervisorCode: created.supervisorCode,
                outcome: 'ELIGIBLE',
                defense: created,
                message: created.studentName
                  ? `${created.studentName}${
                      created.clearanceToken ? ` (${created.clearanceToken})` : ''
                    }`
                  : 'Éligibilité confirmée',
              };
            }
          } catch (error) {
            verdict = {
              lineNumber: row.lineNumber,
              matricule: row.matricule,
              projectTitle: row.projectTitle,
              supervisorCode: row.supervisorCode,
              outcome: 'ERROR',
              message: formatError(error),
            };
          }
        }

        setVerdicts((prev) => [...prev, verdict]);
        setImportProgress((prev) => ({
          ...prev,
          processed: i + 1,
        }));
      }
    } finally {
      setImportProgress((prev) => ({ ...prev, isRunning: false }));
      await queryClient.invalidateQueries({ queryKey: ['defenses'] });
    }
  }

  function handleFileSelected(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (file) {
      void runCsvImport(file);
    }
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    setIsDragging(false);
    if (importProgress.isRunning) return;
    const file = event.dataTransfer.files?.[0];
    if (file) {
      void runCsvImport(file);
    }
  }

  function handleManualSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setManualSuccess(null);
    manualCreateMutation.mutate({
      studentMatricule: matricule.trim(),
      ...(studentName.trim() ? { studentName: studentName.trim() } : {}),
      projectTitle: projectTitle.trim(),
      supervisorCode: supervisorCode.trim(),
    });
  }

  const progressPct =
    importProgress.total > 0
      ? Math.round((importProgress.processed / importProgress.total) * 100)
      : 0;

  const verdictCounts = verdicts.reduce(
    (acc, item) => {
      acc[item.outcome] += 1;
      return acc;
    },
    { ELIGIBLE: 0, PROVISIONAL: 0, ERROR: 0 },
  );

  const defenses = defensesQuery.data ?? [];

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-slate-900">
            1. Étudiants &amp; Éligibilité
          </h2>
          <p className="mt-1 text-sm text-slate-500">
            Importez les demandes par CSV ou saisissez un étudiant manuellement,
            puis vérifiez les verdicts de la scolarité.
          </p>
        </div>
      </div>

      {/* 1. Import CSV */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <FileSpreadsheet className="h-5 w-5 text-indigo-600" />
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Import CSV séquentiel
              </h3>
              <p className="text-xs text-slate-500">
                Format attendu :{' '}
                <code className="rounded bg-slate-100 px-1.5 py-0.5 text-slate-700">
                  matricule,titre,encadrant[,president,rapporteur]
                </code>{' '}
                (en-tête optionnel)
              </p>
            </div>
          </div>

          <button
            type="button"
            disabled={importProgress.isRunning}
            onClick={() => fileInputRef.current?.click()}
            className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-3.5 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Upload className="h-4 w-4" />
            Choisir un fichier CSV
          </button>
        </div>

        <input
          ref={fileInputRef}
          type="file"
          accept=".csv"
          onChange={handleFileSelected}
          className="hidden"
        />

        <div
          onDragOver={(e) => {
            e.preventDefault();
            if (!importProgress.isRunning) setIsDragging(true);
          }}
          onDragEnter={(e) => {
            e.preventDefault();
            if (!importProgress.isRunning) setIsDragging(true);
          }}
          onDragLeave={() => setIsDragging(false)}
          onDrop={handleDrop}
          onClick={() => {
            if (!importProgress.isRunning) fileInputRef.current?.click();
          }}
          role="button"
          tabIndex={0}
          onKeyDown={(e) => {
            if ((e.key === 'Enter' || e.key === ' ') && !importProgress.isRunning) {
              e.preventDefault();
              fileInputRef.current?.click();
            }
          }}
          className={`mt-4 flex cursor-pointer flex-col items-center justify-center rounded-lg border-2 border-dashed px-6 py-8 text-center transition-colors ${
            isDragging
              ? 'border-indigo-500 bg-indigo-50/70'
              : 'border-slate-300 bg-slate-50/60 hover:border-indigo-400 hover:bg-slate-50'
          } ${importProgress.isRunning ? 'pointer-events-none opacity-60' : ''}`}
        >
          <Upload className="h-7 w-7 text-slate-400" />
          <p className="mt-2 text-sm font-medium text-slate-700">
            Glissez-déposez votre fichier <code className="text-indigo-600">.csv</code> ici
          </p>
          <p className="mt-1 text-xs text-slate-500">
            ou cliquez pour parcourir — les demandes sont envoyées ligne par ligne
          </p>
        </div>

        {csvGlobalError && (
          <div className="mt-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
            {csvGlobalError}
          </div>
        )}

        {importProgress.total > 0 && (
          <div className="mt-4 space-y-2">
            <div className="flex items-center justify-between text-xs font-medium text-slate-600">
              <span>
                {importProgress.isRunning
                  ? `Import en cours (${importProgress.fileName})…`
                  : `Import terminé (${importProgress.fileName})`}
              </span>
              <span>
                {importProgress.processed} / {importProgress.total} ({progressPct}%)
              </span>
            </div>
            <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
              <div
                className="h-full rounded-full bg-indigo-600 transition-all duration-200"
                style={{ width: `${progressPct}%` }}
              />
            </div>
          </div>
        )}

        {verdicts.length > 0 && (
          <div className="mt-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h4 className="text-sm font-semibold text-slate-800">
                Verdicts d&apos;import ({verdicts.length})
              </h4>
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="rounded-full bg-emerald-50 px-2.5 py-0.5 font-medium text-emerald-700">
                  {verdictCounts.ELIGIBLE} éligible(s)
                </span>
                <span className="rounded-full bg-amber-50 px-2.5 py-0.5 font-medium text-amber-800">
                  {verdictCounts.PROVISIONAL} provisoire(s)
                </span>
                <span className="rounded-full bg-rose-50 px-2.5 py-0.5 font-medium text-rose-700">
                  {verdictCounts.ERROR} refusé(s)
                </span>
              </div>
            </div>

            <div className="overflow-x-auto rounded-lg border border-slate-200">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                  <tr>
                    <th className="px-4 py-2.5">Ligne</th>
                    <th className="px-4 py-2.5">Matricule</th>
                    <th className="px-4 py-2.5">Titre</th>
                    <th className="px-4 py-2.5">Encadrant</th>
                    <th className="px-4 py-2.5">Verdict</th>
                    <th className="px-4 py-2.5">Détail</th>
                    <th className="px-4 py-2.5 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200 bg-white">
                  {verdicts.map((row) => (
                    <tr key={`${row.lineNumber}-${row.matricule}`} className="hover:bg-slate-50/60">
                      <td className="whitespace-nowrap px-4 py-2.5 text-xs text-slate-500">
                        #{row.lineNumber}
                      </td>
                      <td className="whitespace-nowrap px-4 py-2.5 font-mono text-xs font-medium text-slate-900">
                        {row.matricule}
                      </td>
                      <td className="max-w-xs truncate px-4 py-2.5 text-slate-700" title={row.projectTitle}>
                        {row.projectTitle}
                      </td>
                      <td className="whitespace-nowrap px-4 py-2.5 font-mono text-xs text-slate-600">
                        {row.supervisorCode}
                      </td>
                      <td className="whitespace-nowrap px-4 py-2.5">
                        <VerdictBadge outcome={row.outcome} />
                      </td>
                      <td className="px-4 py-2.5 text-xs text-slate-600">
                        {row.message}
                      </td>
                      <td className="whitespace-nowrap px-4 py-2.5 text-right">
                        {row.defense?.status === 'PROVISIONAL_PENDING_CLEARANCE' && (
                          <button
                            type="button"
                            disabled={
                              recheckMutation.isPending &&
                              recheckMutation.variables === row.defense.id
                            }
                            onClick={() => recheckMutation.mutate(row.defense!.id)}
                            className="inline-flex items-center gap-1 rounded-md border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-800 hover:bg-amber-100 disabled:opacity-50"
                          >
                            <RefreshCw
                              className={`h-3.5 w-3.5 ${
                                recheckMutation.isPending &&
                                recheckMutation.variables === row.defense.id
                                  ? 'animate-spin'
                                  : ''
                              }`}
                            />
                            Revérifier
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </section>

      {/* 2. Ajout manuel */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="mb-4 flex items-center gap-2">
          <Plus className="h-5 w-5 text-indigo-600" />
          <h3 className="text-base font-semibold text-slate-900">
            Ajout manuel d&apos;une demande
          </h3>
        </div>

        <form onSubmit={handleManualSubmit} className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <label htmlFor="manual-matricule" className="block text-xs font-medium text-slate-700">
              Matricule *
            </label>
            <input
              id="manual-matricule"
              type="text"
              required
              placeholder="ETU-2026-002"
              value={matricule}
              onChange={(e) => setMatricule(e.target.value)}
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
          </div>

          <div>
            <label htmlFor="manual-name" className="block text-xs font-medium text-slate-700">
              Nom complet
            </label>
            <input
              id="manual-name"
              type="text"
              placeholder="Sarra Trabelsi"
              value={studentName}
              onChange={(e) => setStudentName(e.target.value)}
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
          </div>

          <div>
            <label htmlFor="manual-title" className="block text-xs font-medium text-slate-700">
              Titre du projet *
            </label>
            <input
              id="manual-title"
              type="text"
              required
              minLength={5}
              placeholder="Système distribué tolérant aux pannes"
              value={projectTitle}
              onChange={(e) => setProjectTitle(e.target.value)}
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
          </div>

          <div>
            <label htmlFor="manual-supervisor" className="block text-xs font-medium text-slate-700">
              Encadrant *
            </label>
            <div className="mt-1 flex gap-2">
              <input
                id="manual-supervisor"
                type="text"
                required
                placeholder="PROF-01"
                value={supervisorCode}
                onChange={(e) => setSupervisorCode(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
              />
              <button
                type="submit"
                disabled={manualCreateMutation.isPending}
                className="shrink-0 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 disabled:opacity-50"
              >
                {manualCreateMutation.isPending ? 'Envoi…' : 'Ajouter'}
              </button>
            </div>
          </div>
        </form>

        {manualCreateMutation.isError && (
          <div className="mt-3 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
            {formatError(manualCreateMutation.error)}
          </div>
        )}

        {manualSuccess && (
          <div className="mt-3 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
            {manualSuccess}
          </div>
        )}
      </section>

      {/* 3. Liste des demandes */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h3 className="text-base font-semibold text-slate-900">
              Demandes enregistrées ({defenses.length})
            </h3>
            <p className="text-xs text-slate-500">
              Liste synchronisée depuis le backend avec revérification et suppression.
            </p>
          </div>

          <div className="relative w-full sm:w-72">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              value={filterInput}
              onChange={(e) => setFilterInput(e.target.value)}
              placeholder="Filtrer par matricule (ex. ETU-2026-001)"
              className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-8 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-1 focus:ring-indigo-500"
            />
            {filterInput && (
              <button
                type="button"
                aria-label="Effacer le filtre"
                onClick={() => setFilterInput('')}
                className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600"
              >
                <X className="h-4 w-4" />
              </button>
            )}
          </div>
        </div>

        {recheckFeedback && (
          <div
            className={`mt-4 rounded-lg border px-4 py-2.5 text-sm ${
              recheckFeedback.type === 'success'
                ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
                : 'border-amber-200 bg-amber-50 text-amber-800'
            }`}
          >
            {recheckFeedback.message}
          </div>
        )}

        {deleteError && (
          <div className="mt-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
            {deleteError}
          </div>
        )}

        <div className="mt-4 overflow-x-auto rounded-lg border border-slate-200">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
              <tr>
                <th className="px-4 py-2.5">Matricule</th>
                <th className="px-4 py-2.5">Étudiant</th>
                <th className="px-4 py-2.5">Projet</th>
                <th className="px-4 py-2.5">Jury</th>
                <th className="px-4 py-2.5">Statut</th>
                <th className="px-4 py-2.5 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 bg-white">
              {defensesQuery.isLoading ? (
                <tr>
                  <td colSpan={6} className="px-4 py-8 text-center text-sm text-slate-500">
                    Chargement des demandes…
                  </td>
                </tr>
              ) : defensesQuery.isError ? (
                <tr>
                  <td colSpan={6} className="px-4 py-8 text-center text-sm text-rose-600">
                    {formatError(defensesQuery.error)}
                  </td>
                </tr>
              ) : defenses.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-4 py-8 text-center text-sm text-slate-500">
                    {debouncedFilter
                      ? `Aucune demande trouvée pour « ${debouncedFilter} ».`
                      : 'Aucune demande de soutenance enregistrée.'}
                  </td>
                </tr>
              ) : (
                defenses.map((defense) => {
                  const statusMeta = DEFENSE_STATUS_META[defense.status];
                  const isRechecking =
                    recheckMutation.isPending && recheckMutation.variables === defense.id;
                  const isLocked =
                    defense.status === 'SCHEDULED' || defense.status === 'PUBLISHED';

                  return (
                    <tr key={defense.id} className="hover:bg-slate-50/60">
                      <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-medium text-slate-900">
                        {defense.studentMatricule}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3 text-slate-700">
                        {defense.studentName || '—'}
                      </td>
                      <td className="max-w-xs truncate px-4 py-3 text-slate-700" title={defense.projectTitle}>
                        {defense.projectTitle}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3 font-mono text-xs text-slate-600">
                        {[
                          defense.supervisorCode,
                          defense.presidentCode,
                          defense.rapporteurCode,
                        ]
                          .filter(Boolean)
                          .join(' · ')}
                      </td>
                      <td className="whitespace-nowrap px-4 py-3">
                        <span
                          className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${statusMeta.badgeClass}`}
                        >
                          {statusMeta.label}
                        </span>
                      </td>
                      <td className="whitespace-nowrap px-4 py-3 text-right">
                        <div className="inline-flex items-center justify-end gap-2">
                          {defense.status === 'PROVISIONAL_PENDING_CLEARANCE' && (
                            <button
                              type="button"
                              disabled={isRechecking}
                              onClick={() => {
                                setRecheckFeedback(null);
                                recheckMutation.mutate(defense.id);
                              }}
                              className="inline-flex items-center gap-1 rounded-md border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-800 hover:bg-amber-100 disabled:opacity-50"
                            >
                              <RefreshCw
                                className={`h-3.5 w-3.5 ${isRechecking ? 'animate-spin' : ''}`}
                              />
                              Revérifier
                            </button>
                          )}

                          {confirmDeleteId === defense.id ? (
                            <div className="inline-flex items-center gap-1.5">
                              <button
                                type="button"
                                disabled={deleteMutation.isPending}
                                onClick={() => deleteMutation.mutate(defense.id)}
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
                              disabled={isLocked}
                              title={
                                isLocked
                                  ? 'Impossible de supprimer une soutenance planifiée ou publiée'
                                  : 'Supprimer la demande'
                              }
                              onClick={() => {
                                setDeleteError(null);
                                setConfirmDeleteId(defense.id);
                              }}
                              className="inline-flex items-center gap-1 rounded-md border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-600 hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700 disabled:cursor-not-allowed disabled:opacity-40"
                            >
                              <Trash2 className="h-3.5 w-3.5" />
                              Supprimer
                            </button>
                          )}
                        </div>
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
