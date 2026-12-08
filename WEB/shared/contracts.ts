export interface ApiHealthResponse {
  service: "superate-web-api";
  status: "ready" | "degraded" | "needs_configuration";
  phase: "2-B";
  checks: { auth: "available" | "unavailable" | "not_checked"; database: "available" | "unavailable" | "not_checked" };
}
export interface SessionUser {
  id: string;
  username: string;
  displayName: string;
  isAdmin: boolean;
  email?: string;
}
export type SessionResponse =
  | { authenticated: false }
  | { authenticated: true; user: SessionUser };
export type ApiErrorCode =
  | "unauthenticated" | "rate_limited" | "invalid_request" | "not_found"
  | "method_not_allowed" | "not_implemented" | "internal_error";
export interface ApiErrorResponse { error: ApiErrorCode; message: string; }
export interface ApiErrorEnvelope { error: ApiErrorResponse; }
export interface CatalogSpecialty {
  id: number; code: string | null; name: string; category_id: number; badge_path: string | null;
}
export interface CatalogCategory { id:number; name:string; sort_order:number; }
export interface CatalogPrerequisite { specialty_id:number; prerequisite_specialty_id:number; }
export interface CatalogResponse {
  specialties: CatalogSpecialty[];
  categories: CatalogCategory[];
  prerequisites: CatalogPrerequisite[];
  accreditedIds: number[];
  badgeBaseUrl: string;
  manifest: { catalogVersion:number; entries:{specialtyCode:string;sha256:string}[]; signature:string };
}
export interface RpcRequest { name:string; args?:Record<string,unknown>; }
