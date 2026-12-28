import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage } from "../api";

export function AdminPage() {
  const queryClient = useQueryClient();
  const [username, setUsername] = useState("");
  const [email, setEmail] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [message, setMessage] = useState("");
  const [tempSecret, setTempSecret] = useState<{ username: string; password: string } | null>(null);

  const users = useQuery({ queryKey: ["invest", "admin-users"], queryFn: () => investApi.adminUsers() });
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ["invest", "admin-users"] });
  const create = useMutation({
    mutationFn: () => investApi.adminCreateUser({
      username: username.trim(), email: email.trim() || undefined, displayName: displayName.trim() || undefined,
    }),
    onSuccess: (result) => {
      setTempSecret({ username: result.user.username, password: result.temporaryPassword });
      setMessage("用户已创建并授予 invest-user 角色；临时密码只显示这一次");
      setUsername(""); setEmail(""); setDisplayName("");
      refresh();
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const disable = useMutation({
    mutationFn: (id: string) => investApi.adminDisableUser(id),
    onSuccess: () => { setMessage("已停用用户"); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const reset = useMutation({
    mutationFn: (id: string) => investApi.adminResetPassword(id),
    onSuccess: (result, id) => {
      const target = (users.data ?? []).find((u) => u.id === id)?.username ?? id;
      setTempSecret({ username: target, password: result.temporaryPassword });
      setMessage("临时密码已重置，只显示这一次");
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  return (
    <div className="inv-page">
      <section className="inv-card">
        <div className="inv-card-head">
          <div><h2>投资助手用户管理</h2><p className="inv-muted inv-small">仅管理员可用；用户只能由管理员创建，不开放自助注册。所有操作写入审计。</p></div>
        </div>
        <div className="inv-form-row">
          <input className="inv-input" placeholder="用户名（3-64 位）" value={username} onChange={(e) => setUsername(e.target.value)} />
          <input className="inv-input" placeholder="邮箱（可选）" value={email} onChange={(e) => setEmail(e.target.value)} />
          <input className="inv-input" placeholder="显示名（可选）" value={displayName} onChange={(e) => setDisplayName(e.target.value)} />
          <button type="button" className="inv-btn inv-btn-primary" disabled={!username.trim() || create.isPending} onClick={() => create.mutate()}>创建用户</button>
        </div>
        {message && <p className="inv-hint">{message}</p>}
        {tempSecret && (
          <div className="inv-temp-secret">
            <strong>一次性临时密码（请立即转交，关闭后不可再查看）</strong>
            <p>用户 {tempSecret.username}：<code>{tempSecret.password}</code></p>
            <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => setTempSecret(null)}>我已记录，关闭</button>
          </div>
        )}
        {users.isError && <p className="inv-error">{investErrorMessage(users.error)}</p>}
        <div className="inv-user-list">
          {(users.data ?? []).map((user) => (
            <div key={user.id} className="inv-user-row">
              <div>
                <strong>{user.displayName || user.username}</strong>
                <span className="inv-muted inv-small">@{user.username} · {user.email || "无邮箱"}</span>
                <div>{user.realmRoles.map((role) => <span key={role} className="inv-tag">{role}</span>)}</div>
              </div>
              <div className="inv-action-group">
                <span className={`inv-tag ${user.enabled ? "inv-tag-accent" : "inv-tag-warn"}`}>{user.enabled ? "启用" : "已停用"}</span>
                <button type="button" className="inv-btn inv-btn-sm" onClick={() => reset.mutate(user.id)}>重置密码</button>
                {user.enabled && (
                  <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => disable.mutate(user.id)}>停用</button>
                )}
              </div>
            </div>
          ))}
          {(users.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无用户</div>}
        </div>
      </section>
    </div>
  );
}
