import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage } from "../api";
import { DISCLAIMER, fmtTime } from "../util";

export function NotificationsPage() {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");
  const [permission, setPermission] = useState<NotificationPermission>(
    "Notification" in window ? Notification.permission : "denied",
  );
  const notifications = useQuery({
    queryKey: ["invest", "notifications"],
    queryFn: () => investApi.notifications(),
    refetchInterval: 20000,
  });
  const channels = useQuery({ queryKey: ["invest", "channels"], queryFn: () => investApi.channels() });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "notifications"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "channels"] });
  };
  const read = useMutation({
    mutationFn: (id: string) => investApi.markRead(id),
    onSuccess: refresh,
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const readAll = useMutation({
    mutationFn: () => investApi.markAllRead(),
    onSuccess: refresh,
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  useEffect(() => {
    if ("Notification" in window) setPermission(Notification.permission);
  }, []);

  const requestBrowserNotify = async () => {
    if (!("Notification" in window)) {
      setMessage("当前浏览器不支持系统通知");
      return;
    }
    const result = await Notification.requestPermission();
    setPermission(result);
    setMessage(result === "granted" ? "已开启浏览器系统通知（页面打开时生效）" : "浏览器未授权系统通知");
  };

  return (
    <div className="inv-page">
      <section className="inv-card">
        <div className="inv-card-head">
          <div><h2>站内通知</h2><p className="inv-muted inv-small">未读 {notifications.data?.unread ?? 0} 条 · SSE 实时弹窗</p></div>
          <div className="inv-action-group">
            <button type="button" className="inv-btn inv-btn-sm" onClick={() => void requestBrowserNotify()}>
              {permission === "granted" ? "浏览器通知已开启" : "开启浏览器系统通知"}
            </button>
            <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => readAll.mutate()}>全部已读</button>
          </div>
        </div>
        {message && <p className="inv-hint">{message}</p>}
        {notifications.isError && <p className="inv-error">{investErrorMessage(notifications.error)}</p>}
        <div className="inv-notification-list">
          {(notifications.data?.items ?? []).map((item) => (
            <div key={item.id} className={`inv-notification-row${item.readAt ? "" : " unread"}`}>
              <span className={`inv-tag inv-tag-channel`}>{item.channel}</span>
              <div className="inv-notification-body">
                <strong>{item.title}</strong>
                <p>{item.body}</p>
                <small className="inv-muted">{fmtTime(item.createdAt)} · {item.status}{item.lastError ? ` · ${item.lastError}` : ""}</small>
              </div>
              {!item.readAt && (
                <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => read.mutate(item.id)}>标为已读</button>
              )}
            </div>
          ))}
          {(notifications.data?.items ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无通知</div>}
        </div>
      </section>

      <ChannelsSection onMessage={setMessage} />
      <p className="inv-muted inv-small inv-footnote">{DISCLAIMER} 浏览器通知仅在页面打开时生效；Webhook 地址与密钥加密存储、接口脱敏。</p>
    </div>
  );
}

function ChannelsSection({ onMessage }: { onMessage: (message: string) => void }) {
  const queryClient = useQueryClient();
  const [channelType, setChannelType] = useState("DINGTALK");
  const [name, setName] = useState("");
  const [endpoint, setEndpoint] = useState("");
  const [secret, setSecret] = useState("");
  const channels = useQuery({ queryKey: ["invest", "channels"], queryFn: () => investApi.channels() });

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ["invest", "channels"] });
  const create = useMutation({
    mutationFn: () => investApi.createChannel({ channelType, name: name || channelType, endpoint: endpoint.trim(), secret: secret.trim() }),
    onSuccess: () => { onMessage("Webhook 渠道已添加"); setName(""); setEndpoint(""); setSecret(""); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const toggle = useMutation({
    mutationFn: (payload: { id: string; enabled: boolean }) =>
      investApi.updateChannel(payload.id, { enabled: payload.enabled }),
    onSuccess: refresh,
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: (id: string) => investApi.deleteChannel(id),
    onSuccess: refresh,
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const test = useMutation({
    mutationFn: (id: string) => investApi.testChannel(id),
    onSuccess: (result) => onMessage(result.ok ? "测试消息发送成功" : `测试失败：${result.message}`),
    onError: (err) => onMessage(investErrorMessage(err)),
  });

  return (
    <section className="inv-card">
      <div className="inv-card-head">
        <div><h2>Webhook 渠道</h2><p className="inv-muted inv-small">钉钉群机器人 / 企业微信群机器人 / Server酱；地址和密钥 AES-GCM 加密，接口只返回脱敏地址</p></div>
      </div>
      <div className="inv-form-row">
        <select className="inv-select" value={channelType} onChange={(e) => setChannelType(e.target.value)}>
          <option value="DINGTALK">钉钉机器人</option>
          <option value="WECOM">企业微信群机器人</option>
          <option value="SERVERCHAN">Server酱</option>
        </select>
        <input className="inv-input" placeholder="名称（可选）" value={name} onChange={(e) => setName(e.target.value)} />
        <input className="inv-input inv-grow" placeholder="Webhook / Server酱地址" value={endpoint} onChange={(e) => setEndpoint(e.target.value)} />
        <input className="inv-input" type="password" placeholder="加签密钥（可选）" value={secret} onChange={(e) => setSecret(e.target.value)} />
        <button type="button" className="inv-btn inv-btn-primary" disabled={!endpoint.trim() || create.isPending} onClick={() => create.mutate()}>添加渠道</button>
      </div>
      <div className="inv-channel-list">
        {(channels.data ?? []).map((channel) => (
          <div key={channel.id} className="inv-channel-row">
            <div>
              <strong>{channel.name || channel.channelType}</strong>
              <span className="inv-tag">{channel.channelType}</span>
              {channel.hasSecret && <span className="inv-tag">已配置密钥</span>}
              <p className="inv-muted inv-small">{channel.endpointMasked}</p>
            </div>
            <div className="inv-action-group">
              <button type="button" className="inv-btn inv-btn-sm" onClick={() => test.mutate(channel.id)}>测试发送</button>
              <button type="button" className="inv-btn inv-btn-sm" onClick={() => toggle.mutate({ id: channel.id, enabled: !channel.enabled })}>
                {channel.enabled ? "停用" : "启用"}
              </button>
              <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => remove.mutate(channel.id)}>删除</button>
            </div>
          </div>
        ))}
        {(channels.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">尚未配置 Webhook 渠道</div>}
      </div>
    </section>
  );
}
