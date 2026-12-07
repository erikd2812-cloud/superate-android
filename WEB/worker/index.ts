import type {
  ApiErrorResponse,
  ApiHealthResponse,
  SessionResponse
} from "../shared/contracts";

interface WorkerEnv {}

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store"
};

function json<T>(body: T, status = 200): Response {
  return Response.json(body, { status, headers: jsonHeaders });
}

function apiError(
  error: ApiErrorResponse["error"],
  message: string,
  status: number
): Response {
  return json<ApiErrorResponse>({ error, message }, status);
}

export default {
  async fetch(request: Request, _env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);

    if (!url.pathname.startsWith("/api/")) {
      return new Response("Not found", { status: 404 });
    }

    if (request.method !== "GET") {
      return apiError(
        "method_not_allowed",
        "Este endpoint solo admite solicitudes GET.",
        405
      );
    }

    if (url.pathname === "/api/health") {
      const health: ApiHealthResponse = {
        service: "superate-web-api",
        status: "ready",
        phase: "2-A"
      };
      return json(health);
    }

    if (url.pathname === "/api/auth/session") {
      // Estado provisional de Fase 2-A: la autenticación real se habilitará en Fase 2-B.
      const session: SessionResponse = { authenticated: false };
      return json(session, 200);
    }

    return apiError(
      "not_found",
      "El endpoint solicitado no existe.",
      404
    );
  }
};
