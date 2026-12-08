import type { User } from "oidc-client-ts";
import { InMemoryWebStorage, UserManager, WebStorageStateStore } from "oidc-client-ts";
import { guestCredentials, keycloakBaseUrl } from "./runtimeConfig";
import { userManager } from "./userManager";

const GUEST_QUERY_PARAM = "guest";
/** 只记录「本次会话是游客」，不放任何令牌；刷新后据此重新做只读登录。 */
const GUEST_FLAG_KEY = "td.guest";

function markGuestSession(): void {
  try {
    window.sessionStorage.setItem(GUEST_FLAG_KEY, "1");
  } catch {
    // 隐私模式下存不下就只在本次页面生效
  }
}

export function clearGuestSession(): void {
  try {
    window.sessionStorage.removeItem(GUEST_FLAG_KEY);
  } catch {
    // ignore
  }
}

export function isGuestSession(): boolean {
  try {
    return window.sessionStorage.getItem(GUEST_FLAG_KEY) === "1";
  } catch {
    return false;
  }
}

/** 消费 URL 上的 ?guest=1，避免刷新或前进后退时重复触发。 */
function consumeGuestRequest(): boolean {
  const url = new URL(window.location.href);
  if (url.searchParams.get(GUEST_QUERY_PARAM) !== "1") return false;
  url.searchParams.delete(GUEST_QUERY_PARAM);
  const search = url.searchParams.toString();
  window.history.replaceState({}, "", `${url.pathname}${search ? `?${search}` : ""}${url.hash}`);
  return true;
}

/** 游客登录用独立的公共客户端，避免给 triagedeck-spa 打开密码模式。 */
function guestUserManager(clientId: string): UserManager {
  return new UserManager({
    authority: `${keycloakBaseUrl()}/realms/triagedeck`,
    client_id: clientId,
    redirect_uri: `${window.location.origin}/callback`,
    post_logout_redirect_uri: window.location.origin,
    response_type: "code",
    scope: "openid profile email",
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  });
}

/**
 * 官网「游客登录」：用后端公开下发的只读账号做一次密码模式登录，
 * 成功后把用户放进主 UserManager 的内存存储，后续请求与静默续期逻辑不变。
 *
 * 返回 null 表示不是游客入口（或后端未启用），调用方继续走正常 OIDC 登录。
 */
export async function signInAsGuestIfRequested(): Promise<User | null> {
  const requested = consumeGuestRequest() || isGuestSession();
  if (!requested) return null;
  const credentials = guestCredentials();
  if (!credentials) {
    clearGuestSession();
    return null;
  }
  const manager = guestUserManager(credentials.clientId);
  const user = await manager.signinResourceOwnerCredentials({
    username: credentials.username,
    password: credentials.password,
  });
  await userManager.storeUser(user);
  markGuestSession();
  return user;
}

/** 游客退出：本地清空并回到官网，不进入 Keycloak 登出流程（游客没有浏览器 SSO 会话）。 */
export async function signOutGuest(): Promise<void> {
  clearGuestSession();
  await userManager.removeUser();
  window.location.assign("/landing/index.html");
}
