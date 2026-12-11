import { InMemoryWebStorage, UserManager, WebStorageStateStore } from "oidc-client-ts";
import { keycloakBaseUrl } from "../auth/runtimeConfig";
import { getCurrentLocale } from "../shared/i18n/locales";

/** 学习中心自己的 OIDC 回调路径（与控制台的 /callback 区分，见 SpaWebConfig / ADR-0037）。 */
export const LEARN_CALLBACK_PATH = "/learn/callback";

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

/** 登录跳转把当前语言带给 Keycloak 登录页。 */
export function signinWithLocaleLearn(): Promise<void> {
  return learnUserManager.signinRedirect({
    ui_locales: getCurrentLocale() === "zh" ? "zh-CN" : "en",
  });
}
