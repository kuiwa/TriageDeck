import {
  InMemoryWebStorage,
  UserManager,
  WebStorageStateStore
} from "oidc-client-ts";
import { keycloakBaseUrl } from "./runtimeConfig";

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
