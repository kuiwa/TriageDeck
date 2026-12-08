import type { User } from "oidc-client-ts";
import { userManager } from "./userManager";

/** 提前续期的安全余量：避免请求发出途中 token 恰好过期。 */
const RENEW_LEEWAY_SECONDS = 30;

let inflightRenewal: Promise<string | null> | null = null;

function isExpiring(user: User): boolean {
  if (!user.expires_at) {
    return false;
  }
  return user.expires_at - Date.now() / 1000 < RENEW_LEEWAY_SECONDS;
}

/**
 * 刷新 access token（refresh_token 授权）。并发调用共享同一个 Promise，
 * 避免多个请求同时 401 时触发多次 signinSilent。
 */
export function renewAccessToken(): Promise<string | null> {
  inflightRenewal ??= userManager
    .signinSilent()
    .then((renewed) => renewed?.access_token ?? null)
    .catch(() => null)
    .finally(() => {
      inflightRenewal = null;
    });
  return inflightRenewal;
}

/**
 * 取一个可用的 access token：未过期直接用，临近/已过期先静默续期。
 * 续期失败（无 SSO 会话）返回 null，由调用方按 UNAUTHORIZED 处理。
 */
export async function ensureFreshToken(): Promise<string | null> {
  const user = await userManager.getUser();
  if (!user) {
    return null;
  }
  if (user.access_token && !isExpiring(user)) {
    return user.access_token;
  }
  return renewAccessToken();
}

/**
 * 订阅用户变化（含 automaticSilentRenew 续期成功后的新 user）。
 * App 用它把最新 token 同步到 React state；卸载时取消订阅。
 */
export function onAccessTokenChanged(handler: (user: User | null) => void): () => void {
  const onLoaded = userManager.events.addUserLoaded(handler);
  const onUnloaded = userManager.events.addUserUnloaded(() => handler(null));
  return () => {
    onLoaded();
    onUnloaded();
  };
}

/** 静默续期失败（例如 SSO 会话已失效）时回调；由 App 决定是否跳转登录。 */
export function onSilentRenewError(handler: () => void): () => void {
  return userManager.events.addSilentRenewError(handler);
}
