import { reactive } from "vue";
import {
  clearCsrf,
  csrfHeaders,
  finishSessionInvalidation,
  http,
  invalidateSessionRequests,
  markAuthenticatedSession,
  refreshCsrf,
} from "./http";
import type { DepartmentSummary, UserSession } from "./types";

export interface RegistrationRoleOption {
  roleKey: string;
  displayName: string;
  description: string;
  permissions: string[];
  elevated: boolean;
}

export interface RegistrationOptions {
  departments: DepartmentSummary[];
  roles: RegistrationRoleOption[];
}

export const authState = reactive<{
  user: UserSession | null;
  ready: boolean;
  loggingOut: boolean;
}>({ user: null, ready: false, loggingOut: false });

http.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error?.response?.status === 401) {
      authState.user = null;
      clearCsrf();
    }
    return Promise.reject(error);
  },
);

export async function restoreSession(): Promise<void> {
  try {
    authState.user = (await http.get<UserSession>("/auth/me")).data;
    markAuthenticatedSession();
  } catch {
    authState.user = null;
  } finally {
    authState.ready = true;
  }
}

export async function login(username: string, password: string): Promise<void> {
  await refreshCsrf();
  authState.user = (
    await http.post<UserSession>(
      "/auth/login",
      { username, password },
      { headers: await csrfHeaders() },
    )
  ).data;
  markAuthenticatedSession();
  clearCsrf();
  await refreshCsrf();
  authState.ready = true;
}

export async function logout(): Promise<void> {
  authState.loggingOut = true;
  authState.ready = true;
  invalidateSessionRequests();
  authState.user = null;
  try {
    await http.post("/auth/logout", null, { headers: await csrfHeaders() });
  } finally {
    clearCsrf();
  }
}

export function completeLogout(): void {
  authState.user = null;
  authState.loggingOut = false;
  finishSessionInvalidation();
}

export async function registrationOptions(): Promise<RegistrationOptions> {
  return (await http.get<RegistrationOptions>("/auth/registration-options"))
    .data;
}
export async function register(payload: {
  username: string;
  fullName: string;
  email: string;
  password: string;
  requestedDepartmentId?: number;
  requestedRoleKey: string;
}): Promise<UserSession> {
  return (
    await http.post<UserSession>("/auth/register", payload, {
      headers: await csrfHeaders(),
    })
  ).data;
}
export async function refreshProfile(): Promise<void> {
  authState.user = (await http.get<UserSession>("/auth/me")).data;
}
export async function updateProfile(payload: {
  fullName?: string;
  email?: string;
}): Promise<void> {
  authState.user = (
    await http.patch<UserSession>("/auth/me", payload, {
      headers: await csrfHeaders(),
    })
  ).data;
}

export async function uploadAvatar(file: File): Promise<void> {
  const data = new FormData();
  data.append("file", file);
  const response = await http.put<{ avatarVersion: number }>(
    "/auth/me/avatar",
    data,
    { headers: await csrfHeaders() },
  );
  if (authState.user) authState.user.avatarVersion = response.data.avatarVersion;
}

export async function deleteAvatar(): Promise<void> {
  await http.delete("/auth/me/avatar", { headers: await csrfHeaders() });
  if (authState.user) authState.user.avatarVersion = null;
}
