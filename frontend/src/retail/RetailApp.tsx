import { useEffect, useState } from "react";
import type { User } from "oidc-client-ts";
import {
  RETAIL_CALLBACK_PATH,
  completeRetailSigninCallback,
  retailUserManager,
  signinRetail,
  signoutRetail,
} from "./userManager";

function isCallbackPath(): boolean {
  return window.location.pathname === RETAIL_CALLBACK_PATH;
}

export function RetailApp() {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        if (isCallbackPath()) {
          await completeRetailSigninCallback();
        }
        const current = await retailUserManager.getUser();
        if (active) {
          setUser(current);
        }
      } catch (err) {
        if (active) {
          setError(err instanceof Error ? err.message : "登录失败");
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    };
    void load();
    const onUserLoaded = retailUserManager.events.addUserLoaded((loaded) => setUser(loaded));
    const onUserUnloaded = retailUserManager.events.addUserUnloaded(() => setUser(null));
    return () => {
      active = false;
      onUserLoaded();
      onUserUnloaded();
    };
  }, []);

  return (
    <main style={{ maxWidth: 720, margin: "48px auto", padding: "0 24px" }}>
      <h1>零售平台</h1>
      <p>家具全渠道销售及库存协同（个人学习模块）</p>
      {loading && <p>加载中…</p>}
      {error && <p role="alert">{error}</p>}
      {!loading && !user && (
        <button type="button" onClick={() => void signinRetail()}>
          登录
        </button>
      )}
      {!loading && user && (
        <section>
          <p>当前用户：{user.profile.preferred_username ?? user.profile.sub}</p>
          <button type="button" onClick={() => void signoutRetail()}>
            退出
          </button>
        </section>
      )}
    </main>
  );
}
