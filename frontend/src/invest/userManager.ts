import { InMemoryWebStorage, UserManager, WebStorageStateStore } from "oidc-client-ts";
import { keycloakBaseUrl } from "../auth/runtimeConfig";
import { getCurrentLocale } from "../shared/i18n/locales";

const devInvestRoot =
  import.meta.env.DEV && import.meta.env.VITE_DEV_INVEST_ROOT === "true";

export const INVEST_CALLBACK_PATH = devInvestRoot ? "/callback" : "/invest/callback";
export const INVEST_HOME_PATH =
  import.meta.env.DEV && !devInvestRoot ? "/invest/index.html" : "/";

export const investUserManager = new UserManager({
  authority: `${keycloakBaseUrl()}/realms/triagedeck`,
  client_id: "triagedeck-spa",
  redirect_uri: `${window.location.origin}${INVEST_CALLBACK_PATH}`,
  post_logout_redirect_uri: window.location.origin,
  response_type: "code",
  scope: "openid profile email",
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: false,
});

export async function completeInvestSigninCallback(): Promise<void> {
  await investUserManager.signinRedirectCallback();
  window.history.replaceState({}, "", INVEST_HOME_PATH);
}

export async function signinInvest(): Promise<void> {
  await investUserManager.signinRedirect({
    ui_locales: getCurrentLocale() === "zh" ? "zh-CN" : "en",
  });
}

export async function signoutInvest(): Promise<void> {
  try {
    await investUserManager.signoutRedirect();
  } catch {
    await investUserManager.removeUser();
    window.location.assign(INVEST_HOME_PATH);
  }
}
