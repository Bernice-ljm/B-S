import axios, { type AxiosRequestConfig } from "axios";

export const http = axios.create({
  baseURL: "/api",
  timeout: 10_000,
  withCredentials: true,
  headers: {
    Accept: "application/json",
  },
});

type SessionAwareConfig = AxiosRequestConfig & {
  __sessionGeneration?: number;
  __silentError?: boolean;
};

let sessionGeneration = 0;
let sessionInvalidating = false;
let anonymousSession = false;

http.interceptors.request.use((config) => {
  const sessionConfig = config as SessionAwareConfig;
  sessionConfig.__sessionGeneration = sessionGeneration;
  if (sessionInvalidating) sessionConfig.__silentError = true;
  return config;
});

http.interceptors.response.use(
  (response) => {
    const config = response.config as SessionAwareConfig;
    if (
      config.__sessionGeneration !== undefined &&
      config.__sessionGeneration < sessionGeneration
    ) {
      config.__silentError = true;
      return Promise.reject(
        new axios.CanceledError(
          "The authenticated session changed before the request completed",
          response.config,
          response.request,
        ),
      );
    }
    return response;
  },
  (error) => {
    const config = error?.config as SessionAwareConfig | undefined;
    if (
      config?.__sessionGeneration !== undefined &&
      config.__sessionGeneration < sessionGeneration
    ) {
      config.__silentError = true;
    }
    return Promise.reject(error);
  },
);

export function invalidateSessionRequests(): void {
  sessionGeneration += 1;
  sessionInvalidating = true;
  anonymousSession = true;
}

export function finishSessionInvalidation(): void {
  sessionInvalidating = false;
}

export function markAuthenticatedSession(): void {
  anonymousSession = false;
}

export function isSilentHttpError(error: unknown): boolean {
  if (!axios.isAxiosError(error)) return false;
  const config = error.config as SessionAwareConfig | undefined;
  return Boolean(config?.__silentError) ||
    (anonymousSession &&
      error.response?.status === 401 &&
      !isCredentialSubmission(config?.url));
}

function isCredentialSubmission(url: string | undefined): boolean {
  return url === "/auth/login";
}

let csrfHeader = "X-XSRF-TOKEN";
let csrfToken: string | null = null;

export async function refreshCsrf(): Promise<void> {
  const response = await http.get<{ headerName: string; token: string }>(
    "/auth/csrf",
  );
  csrfHeader = response.data.headerName;
  csrfToken = response.data.token;
}

export async function csrfHeaders(): Promise<Record<string, string>> {
  if (!csrfToken) await refreshCsrf();
  return { [csrfHeader]: csrfToken as string };
}

export function clearCsrf(): void {
  csrfToken = null;
}

export function readableHttpError(error: unknown): string {
  if (isSilentHttpError(error)) return "";
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { message?: string } | undefined;
    if (data?.message) return data.message;
    if (error.code === "ECONNABORTED") return "请求超时，请稍后重试。";
    if (!error.response) return "暂时无法连接服务器，请检查网络或服务状态。";
    if (error.response.status === 401) return "登录状态已失效，请重新登录。";
    if (error.response.status === 403) return "当前账号无权执行此操作。";
    if (error.response.status >= 500) return "服务暂时不可用，请稍后重试。";
    return "请求未能完成，请检查填写内容后重试。";
  }
  return "请求未能完成，请稍后重试。";
}
