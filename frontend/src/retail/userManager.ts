import { InMemoryWebStorage, UserManager, WebStorageStateStore } from "oidc-client-ts";
import { keycloakBaseUrl } from "../auth/runtimeConfig";
import { getCurrentLocale } from "../shared/i18n/locales";

const devRetailRoot =
  import.meta.env.DEV && import.meta.env.VITE_DEV_RETAIL_ROOT === "true";

export const RETAIL_CALLBACK_PATH = devRetailRoot ? "/callback" : "/retail/callback";
export const RETAIL_HOME_PATH =
  import.meta.env.DEV && !devRetailRoot ? "/retail/index.html" : "/";

export const retailUserManager = new UserManager({
  authority: `${keycloakBaseUrl()}/realms/triagedeck`,
  client_id: "triagedeck-spa",
  redirect_uri: `${window.location.origin}${RETAIL_CALLBACK_PATH}`,
  post_logout_redirect_uri: window.location.origin,
  response_type: "code",
  scope: "openid profile email",
  userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
  automaticSilentRenew: false,
});

export async function completeRetailSigninCallback(): Promise<void> {
  await retailUserManager.signinRedirectCallback();
  window.history.replaceState({}, "", RETAIL_HOME_PATH);
}

export async function signinRetail(): Promise<void> {
  await retailUserManager.signinRedirect({
    ui_locales: getCurrentLocale() === "zh" ? "zh-CN" : "en",
  });
}

export async function signoutRetail(): Promise<void> {
  try {
    await retailUserManager.signoutRedirect();
  } catch {
    await retailUserManager.removeUser();
    window.location.assign(RETAIL_HOME_PATH);
  }
}
