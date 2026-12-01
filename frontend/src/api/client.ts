import type { Conflict, ProblemDetail } from '../types';

export class ApiError extends Error {
  readonly status: number;
  readonly title: string;
  readonly detail?: string;
  readonly reason?: string;
  readonly studentMatricule?: string;
  readonly creditsEarned?: number;
  readonly requiredCredits?: number;
  readonly conflicts?: Conflict[];
  readonly errors?: Record<string, string>;

  constructor(problem: ProblemDetail) {
    const message = problem.detail ?? problem.title ?? `Erreur HTTP ${problem.status}`;
    super(message);
    this.name = 'ApiError';
    this.status = problem.status;
    this.title = problem.title ?? 'Erreur API';
    this.detail = problem.detail;
    this.reason = problem.reason;
    this.studentMatricule = problem.studentMatricule;
    this.creditsEarned = problem.creditsEarned;
    this.requiredCredits = problem.requiredCredits;
    this.conflicts = problem.conflicts;
    this.errors = problem.errors;
  }
}

export interface ApiFetchOptions extends Omit<RequestInit, 'body'> {
  body?: unknown;
}

function normalizeApiPath(path: string): string {
  if (path === '/api' || path.startsWith('/api/')) {
    return path;
  }
  return path.startsWith('/') ? `/api${path}` : `/api/${path}`;
}

function isJsonContentType(contentType: string | null): boolean {
  if (!contentType) return false;
  return (
    contentType.includes('application/json') ||
    contentType.includes('application/problem+json')
  );
}

async function parseErrorResponse(response: Response): Promise<ProblemDetail> {
  const contentType = response.headers.get('content-type');
  if (isJsonContentType(contentType)) {
    try {
      const payload = (await response.json()) as Partial<ProblemDetail>;
      return {
        status: payload.status ?? response.status,
        title: payload.title ?? response.statusText,
        detail: payload.detail,
        reason: payload.reason,
        studentMatricule: payload.studentMatricule,
        creditsEarned: payload.creditsEarned,
        requiredCredits: payload.requiredCredits,
        conflicts: payload.conflicts,
        errors: payload.errors,
      };
    } catch {
      return {
        status: response.status,
        title: response.statusText || 'Erreur réseau',
      };
    }
  }

  return {
    status: response.status,
    title: response.statusText || 'Erreur serveur',
  };
}

export async function apiFetch<T>(
  path: string,
  options: ApiFetchOptions = {},
): Promise<T> {
  const { body, headers: customHeaders, ...restOptions } = options;
  const headers = new Headers(customHeaders);
  headers.set('Accept', 'application/json, application/problem+json');

  let serializedBody: BodyInit | undefined;
  if (body !== undefined) {
    if (body instanceof FormData || typeof body === 'string') {
      serializedBody = body;
    } else {
      if (!headers.has('Content-Type')) {
        headers.set('Content-Type', 'application/json');
      }
      serializedBody = JSON.stringify(body);
    }
  }

  let response: Response;
  try {
    response = await fetch(normalizeApiPath(path), {
      ...restOptions,
      headers,
      body: serializedBody,
    });
  } catch (err) {
    throw new ApiError({
      status: 0,
      title: 'Erreur réseau',
      detail:
        err instanceof Error
          ? err.message
          : 'Impossible de joindre le serveur API.',
    });
  }

  if (!response.ok) {
    const problem = await parseErrorResponse(response);
    throw new ApiError(problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }

  return JSON.parse(text) as T;
}
