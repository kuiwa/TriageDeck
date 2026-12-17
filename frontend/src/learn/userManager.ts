import { InMemoryWebStorage, UserManager, WebStorageStateStore } from "oidc-client-ts";
import type { SigninRedirectArgs } from "oidc-client-ts";
import { keycloakBaseUrl } from "../auth/runtimeConfig";
import { getCurrentLocale } from "../shared/i18n/locales";

const devLearnRoot =
  import.meta.env.DEV && import.meta.env.VITE_DEV_LEARN_ROOT === "true";

/**
 * 学习中心自己的 OIDC 回调路径（与控制台的 /callback 区分，见 SpaWebConfig / ADR-0037）。
 * 本地 `dev:learn`（5174 根路径模拟 learn.kevivian.com）改用 /callback，
 * 因为服务器 Keycloak 只放行 http://localhost:5174/callback。
 */
export const LEARN_CALLBACK_PATH = devLearnRoot ? "/callback" : "/learn/callback";

/**
 * 登录回调处理完与退出兜底回跳的站点入口。
 * 生产学习中心在子域根路径 `/`；本地 5173 的 `/learn/index.html` 路径模式要留在学习中心，
 * 否则刷新会落回控制台。
 */
export const LEARN_HOME_PATH =
  import.meta.env.DEV && !devLearnRoot ? "/learn/index.html" : "/";

/**
 * 学习中心复用的是同一个 Keycloak 客户端（triagedeck-spa），但**不能复用**控制台的
 * UserManager：`userStore` 是 InMemoryWebStorage（按 window 隔离），控制台那份实例在这里
 * 既读不到用户，redirect_uri 也指向控制台 SPA。
 *
 * 这里不启用 automaticSilentRenew：它的 iframe 会加载 redirect_uri，而同一个地址同时也是
 * 授权码回调地址，混在一起容易互相打断。access token 快过期时由 `api.ts` 用 refresh token
 * 调 `signinSilent()` 续期，失败再走登录跳转。
 */
export const learnUserManager = new UserManager({
  authority: `${keycloakBaseUrl()}/realms/triagedeck`,
  client_id: "triagedeck-spa",
  redirect_uri: `${window.location.origin}${LEARN_CALLBACK_PATH}`,
  post_logout_redirect_uri: window.location.origin,
  response_type: "code",
  scope: "openid profile email",
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: false,
});

let callbackCompletion: Promise<void> | undefined;

/**
 * 完成学习中心 OIDC 回调并回到干净 URL。
 * dev 的 StrictMode 会让 effect 执行两次；两次并发调用会重复兑换同一个授权码，
 * 第二次得到 invalid_grant（Code not valid）并误报「登录失败」。这里共享同一次回调处理。
 */
export function completeLearnSigninCallback(): Promise<void> {
  callbackCompletion ??= learnUserManager.signinRedirectCallback().then(() => {
    window.history.replaceState({}, "", LEARN_HOME_PATH);
  });
  return callbackCompletion;
}

/**
 * 登录跳转把当前语言带给 Keycloak 登录页。
 *
 * `mode=register` 用 OIDC 的 `prompt=create`：Keycloak 26 会直接打开注册表单
 * （实测 `.../openid-connect/auth?...&prompt=create` 渲染 register.ftl），
 * 这样学习中心自己就能给出「注册新账号」入口，不必让用户先去登录页找 Register 链接。
 */
export function signinWithLocaleLearn(mode: "login" | "register" = "login"): Promise<void> {
  const args: SigninRedirectArgs = {
    ui_locales: getCurrentLocale() === "zh" ? "zh-CN" : "en",
  };
  if (mode === "register") {
    args.prompt = "create";
  }
  return learnUserManager.signinRedirect(args);
}

/** 退出：清掉本地会话后回 Keycloak 结束 SSO；失败时退回本页登录门。 */
export async function signoutLearn(): Promise<void> {
  try {
    await learnUserManager.signoutRedirect();
  } catch {
    await learnUserManager.removeUser();
    window.location.assign(LEARN_HOME_PATH);
  }
}
