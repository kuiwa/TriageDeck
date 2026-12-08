import { ApiRequestError } from "./apiError";
import { getCurrentLocale } from "../i18n/locales";
import { ensureFreshToken, renewAccessToken } from "../../auth/accessToken";

function acceptLanguage(): string {
  return getCurrentLocale() === "zh" ? "zh-CN" : "en";
}

export interface ApiFetchOptions {
  /** 是否携带 Bearer token，默认 true。 */
  auth?: boolean;
  /** 401 时是否先静默续期再重试一次，默认 true。 */
  retryOn401?: boolean;
}

/**
 * 统一的后端请求入口：
 * 1. 每次请求都取最新 access token（必要时先静默续期），不再依赖组件里的旧 state；
 * 2. 401 时强制续期并重试一次；
 * 3. 统一注入 Accept-Language。
 *
 * 续期失败返回原始 401 响应，由调用方转成 ApiRequestError("UNAUTHORIZED")。
 */
export async function apiFetch(
  path: string,
  init: RequestInit = {},
  options: ApiFetchOptions = {},
): Promise<Response> {
  const auth = options.auth ?? true;
  const retryOn401 = options.retryOn401 ?? true;

  const send = async (token: string | null): Promise<Response> => {
    const headers = new Headers(init.headers);
    headers.set("Accept-Language", acceptLanguage());
    if (auth) {
      if (!token) {
        throw new ApiRequestError("UNAUTHORIZED");
      }
      headers.set("Authorization", `Bearer ${token}`);
    }
    return fetch(path, { ...init, headers });
  };

  const initialToken = auth ? await ensureFreshToken() : null;
  const response = await send(initialToken);
  if (response.status !== 401 || !auth || !retryOn401) {
    return response;
  }

  const renewed = await renewAccessToken();
  if (!renewed) {
    return response;
  }
  return send(renewed);
}
