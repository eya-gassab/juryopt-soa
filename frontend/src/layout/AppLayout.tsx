import { useQuery } from '@tanstack/react-query';
import {
  CalendarClock,
  CalendarRange,
  GraduationCap,
  Send,
  Users,
  type LucideIcon,
} from 'lucide-react';
import { NavLink, Outlet } from 'react-router-dom';
import { apiFetch } from '../api/client';
import { useApiError } from '../hooks/useApiError';
import type { ScheduleStatus, ScheduleSummary } from '../types';

interface WorkflowStep {
  step: number;
  label: string;
  to: string;
  icon: LucideIcon;
}

const WORKFLOW_STEPS: WorkflowStep[] = [
  { step: 1, label: 'Étudiants', to: '/etudiants', icon: GraduationCap },
  { step: 2, label: 'Enseignants', to: '/enseignants', icon: Users },
  { step: 3, label: 'Créneaux', to: '/creneaux', icon: CalendarClock },
  { step: 4, label: 'Planning', to: '/planning', icon: CalendarRange },
  { step: 5, label: 'Publication', to: '/publication', icon: Send },
];

interface StatusBadgeConfig {
  label: string;
  dotClass: string;
  pillClass: string;
}

const SCHEDULE_STATUS_MAP: Record<ScheduleStatus, StatusBadgeConfig> = {
  PUBLISHED: {
    label: 'Planning publié',
    dotClass: 'bg-emerald-500',
    pillClass: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
  },
  DRAFT: {
    label: 'Brouillon en cours',
    dotClass: 'bg-indigo-500',
    pillClass: 'bg-indigo-50 text-indigo-700 ring-indigo-200',
  },
  UNOPTIMIZED_FALLBACK: {
    label: 'Repli non optimisé',
    dotClass: 'bg-amber-500',
    pillClass: 'bg-amber-50 text-amber-700 ring-amber-200',
  },
};

function GlobalStatusPill() {
  const { formatError } = useApiError();
  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['schedules'],
    queryFn: () => apiFetch<ScheduleSummary[]>('/api/v1/schedules'),
    retry: false,
    refetchOnWindowFocus: false,
  });

  let badge: StatusBadgeConfig;
  let title: string | undefined;

  if (isLoading) {
    badge = {
      label: 'Synchronisation…',
      dotClass: 'bg-slate-400 animate-pulse',
      pillClass: 'bg-slate-100 text-slate-600 ring-slate-200',
    };
  } else if (isError) {
    badge = {
      label: 'Hors ligne',
      dotClass: 'bg-slate-400',
      pillClass: 'bg-slate-100 text-slate-600 ring-slate-200',
    };
    title = formatError(error);
  } else if (!data || data.length === 0) {
    badge = {
      label: 'Aucun planning',
      dotClass: 'bg-slate-400',
      pillClass: 'bg-slate-100 text-slate-700 ring-slate-200',
    };
  } else {
    badge = SCHEDULE_STATUS_MAP[data[0].status];
  }

  return (
    <span
      title={title}
      className={`inline-flex items-center gap-2 rounded-full px-3 py-1 text-xs font-medium ring-1 ring-inset ${badge.pillClass}`}
    >
      <span className={`h-2 w-2 rounded-full ${badge.dotClass}`} />
      {badge.label}
    </span>
  );
}

export function AppLayout() {
  return (
    <div className="flex min-h-screen bg-slate-50 text-slate-900 print:block print:min-h-0 print:bg-white">
      <aside className="flex w-64 shrink-0 flex-col border-r border-slate-800 bg-slate-900 text-slate-100 print:hidden">
        <div className="flex h-16 items-center gap-3 border-b border-slate-800 px-5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-600 text-sm font-bold text-white shadow-sm">
            J
          </div>
          <div className="flex flex-col">
            <span className="text-sm font-semibold tracking-tight text-white">
              JuryOpt
            </span>
            <span className="text-xs text-slate-400">
              Soutenances PFE
            </span>
          </div>
        </div>

        <nav aria-label="Étapes de planification" className="flex-1 px-3 py-5">
          <p className="mb-3 px-2.5 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
            Workflow
          </p>
          <ol className="space-y-1.5">
            {WORKFLOW_STEPS.map(({ step, label, to, icon: Icon }) => (
              <li key={to}>
                <NavLink
                  to={to}
                  className={({ isActive }) =>
                    `group flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition-colors ${
                      isActive
                        ? 'bg-indigo-600/20 text-indigo-300 ring-1 ring-inset ring-indigo-500/40'
                        : 'text-slate-300 hover:bg-slate-800/80 hover:text-white'
                    }`
                  }
                >
                  {({ isActive }) => (
                    <>
                      <span
                        className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold transition-colors ${
                          isActive
                            ? 'bg-indigo-600 text-white'
                            : 'bg-slate-800 text-slate-400 group-hover:bg-slate-700 group-hover:text-slate-200'
                        }`}
                      >
                        {step}
                      </span>
                      <Icon
                        className={`h-4 w-4 shrink-0 ${
                          isActive
                            ? 'text-indigo-400'
                            : 'text-slate-400 group-hover:text-slate-200'
                        }`}
                      />
                      <span>{label}</span>
                    </>
                  )}
                </NavLink>
              </li>
            ))}
          </ol>
        </nav>

        <div className="border-t border-slate-800 px-5 py-3 text-xs text-slate-400">
          Passerelle <code className="text-slate-300">/api</code>
        </div>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex h-16 shrink-0 items-center justify-between border-b border-slate-200 bg-white px-6 print:hidden">
          <h1 className="text-base font-semibold tracking-tight text-slate-900">
            JuryOpt
          </h1>
          <GlobalStatusPill />
        </header>

        <main className="flex-1 p-6 lg:p-8 print:p-0">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
