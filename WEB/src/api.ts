import type {
  ApiErrorResponse,
  ApiHealthResponse,
  SessionResponse
} from "../shared/contracts";

export class ApiError extends Error {
  readonly status: number;
  readonly code: ApiErrorResponse["error"];

  constructor(status: number, payload: ApiErrorResponse) {
    super(payload.message);
    this.name = "ApiError";
    this.status = status;
    this.code = payload.error;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: {
      accept: "application/json",
      ...init?.headers
    },
    credentials: "same-origin",
    cache: "no-store"
  });

  const payload: unknown = await response.json().catch(() => null);

  if (!response.ok) {
    const error = payload as Partial<ApiErrorResponse> | null;
    throw new ApiError(response.status, {
      error: error?.error ?? "internal_error",
      message: error?.message ?? "No fue posible completar la solicitud."
    });
  }

  return payload as T;
}

/** Comprueba la disponibilidad de la única API de Supérate Web. */
export function getApiHealth(): Promise<ApiHealthResponse> {
  return request<ApiHealthResponse>("/api/health");
}

/** Consulta la sesión actual a través del Worker; nunca accede a Supabase desde el navegador. */
export function getCurrentSession(): Promise<SessionResponse> {
  return request<SessionResponse>("/api/auth/session");
}
