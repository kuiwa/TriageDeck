import {
  InMemoryWebStorage,
  UserManager,
  WebStorageStateStore
} from "oidc-client-ts";
import { keycloakBaseUrl } from "./runtimeConfig";
import { getCurrentLocale } from "../shared/i18n/locales";

export const userManager = new UserManager({
  authority: `${keycloakBaseUrl()}/realms/triagedeck`,
  client_id: "triagedeck-spa",
  redirect_uri: `${window.location.origin}/callback`,
  post_logout_redirect_uri: window.location.origin,
  response_type: "code",
  scope: "openid profile email",
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: true
});

/** 登录跳转把当前语言带给 Keycloak 登录页。 */
export function signinWithLocale(): Promise<void> {
  return userManager.signinRedirect({
    ui_locales: getCurrentLocale() === "zh" ? "zh-CN" : "en",
  });
}
