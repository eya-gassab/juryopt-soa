import { Activity, CheckCircle2, Loader2, RotateCcw } from 'lucide-react';
import { useEffect, useState } from 'react';
import type { OptimizationStep } from '../../types';

interface TimelineChartProps {
  steps: OptimizationStep[];
  isRunning: boolean;
}

const EXPECTED_STAGES = [
  'GREEDY_PLACEMENT',
  'JURY_COMPOSITION',
  'LOAD_BALANCING_PASS',
  'COMPLETED',
] as const;

function formatStageLabel(stage: string, passNumber?: number): string {
  switch (stage) {
    case 'GREEDY_PLACEMENT':
      return 'Placement glouton';
    case 'JURY_COMPOSITION':
      return 'Composition jurys';
    case 'LOAD_BALANCING_PASS':
      return passNumber && passNumber > 0
        ? `Équilibrage #${passNumber}`
        : 'Équilibrage';
    case 'COMPLETED':
      return 'Terminé';
    default:
      return stage;
  }
}

interface MetricSvgChartProps {
  title: string;
  subtitle: string;
  values: number[];
  labels: string[];
  strokeColor: string;
  fillColor: string;
  formatValue: (val: number) => string;
  targetZero?: boolean;
}

function MetricSvgChart({
  title,
  subtitle,
  values,
  labels,
  strokeColor,
  fillColor,
  formatValue,
  targetZero = false,
}: MetricSvgChartProps) {
  const width = 460;
  const height = 165;
  const padLeft = 42;
  const padRight = 18;
  const padTop = 18;
  const padBottom = 30;
  const innerW = width - padLeft - padRight;
  const innerH = height - padTop - padBottom;

  const rawMax = values.length > 0 ? Math.max(...values) : 1;
  const maxVal = rawMax > 0 ? rawMax : 1;

  const points = values.map((val, idx) => {
    const x =
      values.length === 1
        ? padLeft + innerW / 2
        : padLeft + (idx / (values.length - 1)) * innerW;
    const y = padTop + innerH - (val / maxVal) * innerH;
    return { x, y, val, label: labels[idx] ?? `#${idx + 1}` };
  });

  const polylinePoints = points.map((p) => `${p.x},${p.y}`).join(' ');
  const areaPath =
    points.length > 1
      ? `M ${points[0].x},${padTop + innerH} ` +
        points.map((p) => `L ${p.x},${p.y}`).join(' ') +
        ` L ${points[points.length - 1].x},${padTop + innerH} Z`
      : '';

  const latestVal = values[values.length - 1];

  return (
    <div className="rounded-lg border border-slate-200 bg-slate-50/50 p-4">
      <div className="mb-2 flex items-baseline justify-between gap-2">
        <div>
          <h4 className="text-sm font-semibold text-slate-900">{title}</h4>
          <p className="text-xs text-slate-500">{subtitle}</p>
        </div>
        {latestVal !== undefined && (
          <span
            className={`rounded-full px-2.5 py-0.5 font-mono text-xs font-semibold ${
              targetZero && latestVal === 0
                ? 'bg-emerald-50 text-emerald-700 ring-1 ring-inset ring-emerald-200'
                : 'bg-white text-slate-800 ring-1 ring-inset ring-slate-200'
            }`}
          >
            {formatValue(latestVal)}
          </span>
        )}
      </div>

      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="h-44 w-full overflow-visible"
        role="img"
        aria-label={title}
      >
        {[0, 0.5, 1].map((ratio) => {
          const y = padTop + innerH - ratio * innerH;
          const tickVal = ratio * maxVal;
          return (
            <g key={ratio}>
              <line
                x1={padLeft}
                y1={y}
                x2={width - padRight}
                y2={y}
                stroke="#e2e8f0"
                strokeDasharray={ratio === 0 ? undefined : '3 3'}
              />
              <text
                x={padLeft - 8}
                y={y + 4}
                textAnchor="end"
                className="fill-slate-400 font-mono text-[10px]"
              >
                {formatValue(tickVal)}
              </text>
            </g>
          );
        })}

        {areaPath && <path d={areaPath} fill={fillColor} opacity={0.14} />}

        {points.length > 1 && (
          <polyline
            fill="none"
            stroke={strokeColor}
            strokeWidth={2.5}
            strokeLinecap="round"
            strokeLinejoin="round"
            points={polylinePoints}
          />
        )}

        {points.map((p, idx) => (
          <g key={`${p.label}-${idx}`}>
            <circle
              cx={p.x}
              cy={p.y}
              r={4}
              fill="#ffffff"
              stroke={strokeColor}
              strokeWidth={2.5}
            />
            <text
              x={p.x}
              y={p.y - 9}
              textAnchor="middle"
              className="fill-slate-700 font-mono text-[10px] font-semibold"
            >
              {formatValue(p.val)}
            </text>
            <text
              x={p.x}
              y={height - 8}
              textAnchor="middle"
              className="fill-slate-500 text-[10px]"
            >
              {p.label}
            </text>
          </g>
        ))}
      </svg>
    </div>
  );
}

export function TimelineChart({ steps, isRunning }: TimelineChartProps) {
  const [visibleCount, setVisibleCount] = useState(0);
  const [replayKey, setReplayKey] = useState(0);

  useEffect(() => {
    if (isRunning || steps.length === 0) {
      setVisibleCount(0);
      return;
    }

    setVisibleCount(1);
    if (steps.length === 1) return;

    const timer = window.setInterval(() => {
      setVisibleCount((prev) => {
        if (prev >= steps.length) {
          window.clearInterval(timer);
          return prev;
        }
        return prev + 1;
      });
    }, 320);

    return () => window.clearInterval(timer);
  }, [steps, isRunning, replayKey]);

  const visibleSteps = steps.slice(0, visibleCount);
  const currentStep = visibleSteps[visibleSteps.length - 1];
  const isReplayDone = !isRunning && steps.length > 0 && visibleCount >= steps.length;

  const seenStages = new Set(visibleSteps.map((s) => s.stage));

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <Activity className="h-5 w-5 text-indigo-600" />
          <div>
            <h3 className="text-base font-semibold text-slate-900">
              Timeline d&apos;optimisation gRPC
            </h3>
            <p className="text-xs text-slate-500">
              Progression réelle issue des étapes retournées par le moteur
              d&apos;optimisation.
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          {currentStep && (
            <span className="rounded-full bg-slate-100 px-3 py-1 text-xs font-medium text-slate-700">
              Étape {visibleSteps.length}/{steps.length} ·{' '}
              {currentStep.assignedCount} affectée(s)
            </span>
          )}
          {isReplayDone && steps.length > 1 && (
            <button
              type="button"
              onClick={() => setReplayKey((k) => k + 1)}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              Rejouer
            </button>
          )}
        </div>
      </div>

      {/* Stage pipeline */}
      <ol className="mt-4 grid grid-cols-2 gap-2 sm:grid-cols-4">
        {EXPECTED_STAGES.map((stage, idx) => {
          const isReached = seenStages.has(stage);
          const isCurrent = currentStep?.stage === stage && !isReplayDone;
          return (
            <li
              key={stage}
              className={`flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-medium transition-colors ${
                isRunning
                  ? 'animate-pulse border-indigo-200 bg-indigo-50/60 text-indigo-700'
                  : isCurrent
                    ? 'border-indigo-400 bg-indigo-50 text-indigo-700'
                    : isReached
                      ? 'border-emerald-200 bg-emerald-50/70 text-emerald-800'
                      : 'border-slate-200 bg-slate-50 text-slate-400'
              }`}
            >
              {isRunning ? (
                <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin" />
              ) : isReached ? (
                <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-emerald-600" />
              ) : (
                <span className="flex h-4 w-4 shrink-0 items-center justify-center rounded-full bg-slate-200 text-[10px] font-semibold text-slate-600">
                  {idx + 1}
                </span>
              )}
              <span className="truncate">{formatStageLabel(stage)}</span>
            </li>
          );
        })}
      </ol>

      {isRunning ? (
        <div className="mt-5 flex items-center justify-center gap-3 rounded-lg border border-dashed border-indigo-200 bg-indigo-50/40 px-6 py-10 text-sm text-indigo-700">
          <Loader2 className="h-5 w-5 animate-spin" />
          Exécution du streaming gRPC en cours (récupération des étapes réelles)…
        </div>
      ) : visibleSteps.length === 0 ? (
        <div className="mt-5 rounded-lg border border-dashed border-slate-200 bg-slate-50 px-6 py-8 text-center text-sm text-slate-500">
          Cliquez sur <strong>Optimiser</strong> pour exécuter le solveur gRPC
          et visualiser les courbes réelles de convergence.
        </div>
      ) : (
        <div className="mt-5 grid grid-cols-1 gap-4 lg:grid-cols-2">
          <MetricSvgChart
            title="Conflits détectés"
            subtitle="Doit converger vers 0 conflit"
            values={visibleSteps.map((s) => s.conflictCount)}
            labels={visibleSteps.map((s, i) =>
              s.stage === 'LOAD_BALANCING_PASS'
                ? `P${s.passNumber || i}`
                : s.stage === 'GREEDY_PLACEMENT'
                  ? 'Glouton'
                  : s.stage === 'JURY_COMPOSITION'
                    ? 'Jurys'
                    : 'Fin',
            )}
            strokeColor={
              currentStep?.conflictCount === 0 ? '#10b981' : '#e11d48'
            }
            fillColor={
              currentStep?.conflictCount === 0 ? '#10b981' : '#e11d48'
            }
            formatValue={(v) => String(Math.round(v))}
            targetZero
          />

          <MetricSvgChart
            title="Déséquilibre de charge (balanceScore)"
            subtitle="Écart-type des jurys par enseignant"
            values={visibleSteps.map((s) => s.balanceScore)}
            labels={visibleSteps.map((s, i) =>
              s.stage === 'LOAD_BALANCING_PASS'
                ? `P${s.passNumber || i}`
                : s.stage === 'GREEDY_PLACEMENT'
                  ? 'Glouton'
                  : s.stage === 'JURY_COMPOSITION'
                    ? 'Jurys'
                    : 'Fin',
            )}
            strokeColor="#4f46e5"
            fillColor="#4f46e5"
            formatValue={(v) => v.toFixed(2)}
          />
        </div>
      )}
    </section>
  );
}
