import { apiRequest } from "./api";

export interface SessionStatus {
  authenticated: boolean;
  user?: {
    id: string;
    username: string;
    accountType: "admin" | "standard";
  };
}

export function getSessionStatus(): Promise<SessionStatus> {
  return apiRequest<SessionStatus>("/api/auth/session");
}
