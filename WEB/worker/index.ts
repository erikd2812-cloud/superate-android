interface WorkerEnv {}

const jsonHeaders = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store"
};

export default {
  async fetch(request: Request, _env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/api/health" && request.method === "GET") {
      return Response.json(
        { service: "superate-web-api", status: "ready", integration: "phase-2a" },
        { headers: jsonHeaders }
      );
    }

    if (url.pathname === "/api/auth/session" && request.method === "GET") {
      return Response.json(
        { authenticated: false },
        { status: 401, headers: jsonHeaders }
      );
    }

    if (url.pathname.startsWith("/api/")) {
      return Response.json(
        { error: "endpoint_not_implemented", message: "Este servicio se habilitará durante la integración." },
        { status: 501, headers: jsonHeaders }
      );
    }

    return new Response("Not found", { status: 404 });
  }
};
