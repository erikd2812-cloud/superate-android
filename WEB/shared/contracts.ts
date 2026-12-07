export interface ApiHealthResponse {
  service: "superate-web-api";
  status: "ready";
  phase: "2-A";
}

export interface SessionUser {
  id: string;
  username: string;
  displayName: string;
  isAdmin: boolean;
}

export type SessionResponse =
  | { authenticated: false }
  | { authenticated: true; user: SessionUser };

export type ApiErrorCode =
  | "unauthenticated"
  | "not_found"
  | "method_not_allowed"
  | "not_implemented"
  | "internal_error";

export interface ApiErrorResponse {
  error: ApiErrorCode;
  message: string;
}

export interface ApiErrorEnvelope {
  error: ApiErrorResponse;
}
