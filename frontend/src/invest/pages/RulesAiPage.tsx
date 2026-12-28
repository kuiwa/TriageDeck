import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage, type AiSettingView, type PromptVersionView, type RuleView } from "../api";
import { fmtTime, ruleLabel } from "../util";
import { SymbolSearch } from "../components/SymbolSearch";

const RULE_TYPES = ["DAILY_CHANGE_PCT", "PRICE_ABOVE", "PRICE_BELOW", "PROFIT_PCT_ABOVE", "PROFIT_PCT_BELOW"];

export function RulesAiPage() {
  return (
    <div className="inv-page">
      <RulesSection />
      <AiSettingSection />
      <PromptSection />
    </div>
  );
}

function RulesSection() {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");
  const [symbol, setSymbol] = useState("");
  const [ruleType, setRuleType] = useState("DAILY_CHANGE_PCT");
  const [threshold, setThreshold] = useState("3");
  const [cooldownSeconds, setCooldownSeconds] = useState("3600");

  const rules = useQuery({ queryKey: ["invest", "rules"], queryFn: () => investApi.rules() });
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ["invest", "rules"] });
  const create = useMutation({
    mutationFn: () => investApi.createRule({
      symbol: symbol.trim(), ruleType, threshold: Number(threshold),
      cooldownSeconds: Number(cooldownSeconds), enabled: true, aiEnabled: true,
    }),
    onSuccess: () => { setMessage("规则已创建"); setSymbol(""); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  return (
    <section className="inv-card">
      <div className="inv-card-head">
        <div><h2>触发规则</h2><p className="inv-muted inv-small">规则命中且通过冷却后才触发 LLM 建议或通知</p></div>
      </div>
      <div className="inv-form-row">
        <SymbolSearch
          value={symbol}
          onChange={(next) => setSymbol(next)}
          onSelect={(item) => setSymbol(item.symbol)}
          placeholder="代码或名称，如 600519 / 00700 / 贵州茅台"
          actionLabel="选择"
        />
        <select className="inv-select" value={ruleType} onChange={(e) => setRuleType(e.target.value)}>
          {RULE_TYPES.map((type) => <option key={type} value={type}>{ruleLabel(type)}</option>)}
        </select>
        <input className="inv-input inv-input-sm" type="number" step="0.01" value={threshold}
          onChange={(e) => setThreshold(e.target.value)} placeholder="阈值" />
        <input className="inv-input inv-input-sm" type="number" min="0" value={cooldownSeconds}
          onChange={(e) => setCooldownSeconds(e.target.value)} placeholder="冷却(秒)" />
        <button type="button" className="inv-btn inv-btn-primary" disabled={!symbol.trim() || create.isPending}
          onClick={() => create.mutate()}>添加规则</button>
      </div>
      {message && <p className="inv-hint">{message}</p>}
      {rules.isError && <p className="inv-error">{investErrorMessage(rules.error)}</p>}
      <div className="inv-rule-list">
        {(rules.data ?? []).map((rule) => <RuleRow key={rule.id} rule={rule} onMessage={setMessage} />)}
        {(rules.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无规则，添加涨跌幅或止盈止损条件来自动触发 AI 分析。</div>}
      </div>
    </section>
  );
}

function RuleRow({ rule, onMessage }: { rule: RuleView; onMessage: (message: string) => void }) {
  const queryClient = useQueryClient();
  const [threshold, setThreshold] = useState(String(rule.threshold));
  const [cooldown, setCooldown] = useState(String(rule.cooldownSeconds));
  const [enabled, setEnabled] = useState(rule.enabled);
  const [aiEnabled, setAiEnabled] = useState(rule.aiEnabled);

  useEffect(() => {
    setThreshold(String(rule.threshold));
    setCooldown(String(rule.cooldownSeconds));
    setEnabled(rule.enabled);
    setAiEnabled(rule.aiEnabled);
  }, [rule]);

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ["invest", "rules"] });
  const save = useMutation({
    mutationFn: () => investApi.updateRule(rule.id, {
      symbol: rule.symbol, ruleType: rule.ruleType, threshold: Number(threshold),
      cooldownSeconds: Number(cooldown), enabled, aiEnabled,
    }),
    onSuccess: () => { onMessage("规则已更新，立即生效"); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: () => investApi.deleteRule(rule.id),
    onSuccess: () => { onMessage("规则已删除"); refresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });

  return (
    <div className="inv-rule-row">
      <div className="inv-rule-main">
        <strong>{rule.symbol}</strong>
        <span className="inv-tag">{ruleLabel(rule.ruleType)}</span>
        <span className="inv-muted inv-small">上次触发 {rule.lastTriggeredAt ? fmtTime(rule.lastTriggeredAt) : "从未"}</span>
      </div>
      <div className="inv-rule-controls">
        <label className="inv-inline-label">阈值<input className="inv-input inv-input-sm" type="number" step="0.01" value={threshold} onChange={(e) => setThreshold(e.target.value)} /></label>
        <label className="inv-inline-label">冷却秒<input className="inv-input inv-input-sm" type="number" min="0" value={cooldown} onChange={(e) => setCooldown(e.target.value)} /></label>
        <label className="inv-check"><input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />启用</label>
        <label className="inv-check"><input type="checkbox" checked={aiEnabled} onChange={(e) => setAiEnabled(e.target.checked)} />触发 LLM</label>
        <button type="button" className="inv-btn inv-btn-sm inv-btn-primary" disabled={save.isPending} onClick={() => save.mutate()}>保存</button>
        <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => remove.mutate()}>删除</button>
      </div>
    </div>
  );
}

function AiSettingSection() {
  const queryClient = useQueryClient();
  const setting = useQuery({ queryKey: ["invest", "ai-setting"], queryFn: () => investApi.aiSetting() });
  const [message, setMessage] = useState("");
  const [form, setForm] = useState<AiSettingView | null>(null);

  useEffect(() => {
    if (setting.data) setForm(setting.data);
  }, [setting.data]);

  const save = useMutation({
    mutationFn: () => {
      if (!form) throw new Error("设置尚未加载");
      return investApi.updateAiSetting({
        enabled: form.enabled, triggerOnRule: form.triggerOnRule,
        autoIterationReview: form.autoIterationReview, dailySummaryEnabled: form.dailySummaryEnabled,
        dailySummaryTime: form.dailySummaryTime, cooldownSeconds: form.cooldownSeconds,
        notifyEnabled: form.notifyEnabled, modelId: form.modelId,
        investmentHorizon: form.investmentHorizon, riskTolerance: form.riskTolerance,
        maxSingleWeightPct: form.maxSingleWeightPct, maxDrawdownPct: form.maxDrawdownPct,
        historyYears: form.historyYears,
      });
    },
    onSuccess: () => {
      setMessage("AI 设置已保存，立即生效");
      void queryClient.invalidateQueries({ queryKey: ["invest", "ai-setting"] });
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  if (!form) return <section className="inv-card"><div className="inv-loading">加载 AI 设置…</div></section>;

  return (
    <section className="inv-card">
      <div className="inv-card-head">
        <div><h2>AI 触发设置</h2><p className="inv-muted inv-small">总开关、自动触发、每日总结、冷却与通知均由你决定</p></div>
        <span className="inv-tag">当前提示词：{form.activePromptName || "默认"}</span>
      </div>
      <div className="inv-toggle-grid">
        <ToggleRow label="启用 AI 建议（总开关）" hint="关闭后规则命中仅通知或忽略" checked={form.enabled} onChange={(v) => setForm({ ...form, enabled: v })} />
        <ToggleRow label="规则自动触发" hint="规则命中后自动调用 LLM" checked={form.triggerOnRule} onChange={(v) => setForm({ ...form, triggerOnRule: v })} />
        <ToggleRow label="通知开关" hint="站内通知 + 已启用 Webhook" checked={form.notifyEnabled} onChange={(v) => setForm({ ...form, notifyEnabled: v })} />
        <ToggleRow label="每日定时总结" hint="交易日按设定时间汇总" checked={form.dailySummaryEnabled} onChange={(v) => setForm({ ...form, dailySummaryEnabled: v })} />
        <ToggleRow label="自动迭代复盘" hint="积累样本后自动生成迭代提案（可选）" checked={form.autoIterationReview} onChange={(v) => setForm({ ...form, autoIterationReview: v })} />
      </div>
      <div className="inv-form-row">
        <label className="inv-inline-label">每日总结时间
          <input className="inv-input inv-input-sm" value={form.dailySummaryTime}
            onChange={(e) => setForm({ ...form, dailySummaryTime: e.target.value })} placeholder="15:30" />
        </label>
        <label className="inv-inline-label">AI 冷却秒
          <input className="inv-input inv-input-sm" type="number" min="0" value={form.cooldownSeconds}
            onChange={(e) => setForm({ ...form, cooldownSeconds: Number(e.target.value) })} />
        </label>
        <label className="inv-inline-label">模型 ID（留空用默认）
          <input className="inv-input" value={form.modelId}
            onChange={(e) => setForm({ ...form, modelId: e.target.value })} placeholder="如 siliconflow" />
        </label>
        <label className="inv-inline-label">投资期限
          <select className="inv-select" value={form.investmentHorizon}
            onChange={(e) => setForm({ ...form, investmentHorizon: e.target.value })}>
            <option value="BOTH">中长期为主，兼顾波段</option>
            <option value="LONG_TERM">中长期</option>
            <option value="SWING">短期波段</option>
          </select>
        </label>
        <label className="inv-inline-label">风险承受
          <select className="inv-select" value={form.riskTolerance}
            onChange={(e) => setForm({ ...form, riskTolerance: e.target.value })}>
            <option value="LOW">保守</option>
            <option value="MEDIUM">平衡</option>
            <option value="HIGH">进取</option>
          </select>
        </label>
        <label className="inv-inline-label">单票仓位上限 %
          <input className="inv-input inv-input-sm" type="number" min="0" max="100" step="1"
            value={form.maxSingleWeightPct}
            onChange={(e) => setForm({ ...form, maxSingleWeightPct: Number(e.target.value) })} />
        </label>
        <label className="inv-inline-label">最大回撤容忍 %
          <input className="inv-input inv-input-sm" type="number" min="0" max="100" step="1"
            value={form.maxDrawdownPct}
            onChange={(e) => setForm({ ...form, maxDrawdownPct: Number(e.target.value) })} />
        </label>
        <label className="inv-inline-label">历史分析年数
          <input className="inv-input inv-input-sm" type="number" min="1" max="20"
            value={form.historyYears}
            onChange={(e) => setForm({ ...form, historyYears: Number(e.target.value) })} />
        </label>
        <button type="button" className="inv-btn inv-btn-primary" disabled={save.isPending} onClick={() => save.mutate()}>保存设置</button>
      </div>
      {message && <p className="inv-hint">{message}</p>}
    </section>
  );
}

function ToggleRow({ label, hint, checked, onChange }: { label: string; hint: string; checked: boolean; onChange: (value: boolean) => void }) {
  return (
    <label className="inv-toggle-card">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span><strong>{label}</strong><small>{hint}</small></span>
    </label>
  );
}

function PromptSection() {
  const queryClient = useQueryClient();
  const [message, setMessage] = useState("");
  const [editingId, setEditingId] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [systemPrompt, setSystemPrompt] = useState("");
  const [userTemplate, setUserTemplate] = useState("");
  const [note, setNote] = useState("");
  const [previewSymbol, setPreviewSymbol] = useState("sh000001");
  const [preview, setPreview] = useState<{ name: string; systemPrompt: string; userPrompt: string; context: string } | null>(null);
  const prompts = useQuery({ queryKey: ["invest", "prompts"], queryFn: () => investApi.prompts() });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "prompts"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "ai-setting"] });
  };
  const resetForm = () => {
    setEditingId(null); setName(""); setSystemPrompt(""); setUserTemplate(""); setNote("");
  };
  const startEdit = (prompt: PromptVersionView) => {
    setEditingId(prompt.id); setName(prompt.name); setSystemPrompt(prompt.systemPrompt);
    setUserTemplate(prompt.userTemplate); setNote(prompt.note);
  };
  const save = useMutation({
    mutationFn: () => editingId
      ? investApi.updatePrompt(editingId, { name, systemPrompt, userTemplate, note })
      : investApi.createPrompt({ name, systemPrompt, userTemplate, note }),
    onSuccess: () => { setMessage(editingId ? "提示词已更新" : "已保存为新版本"); resetForm(); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const activate = useMutation({
    mutationFn: (id: string) => investApi.activatePrompt(id),
    onSuccess: () => { setMessage("已设为当前提示词"); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const remove = useMutation({
    mutationFn: (id: string) => investApi.deletePrompt(id),
    onSuccess: () => { setMessage("提示词版本已删除"); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const previewMutation = useMutation({
    mutationFn: (payload: { symbol: string; promptVersionId?: string | null; systemPrompt?: string; userTemplate?: string }) =>
      investApi.previewPrompt(payload),
    onSuccess: (result) => {
      setPreview({ name: result.promptVersionName, systemPrompt: result.systemPrompt,
        userPrompt: result.userPrompt, context: result.context });
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const runPreview = (promptId?: string) => {
    if (!previewSymbol.trim()) { setMessage("请先填写预览股票代码"); return; }
    if (!promptId && systemPrompt.trim() && userTemplate.trim()) {
      previewMutation.mutate({ symbol: previewSymbol.trim(), systemPrompt, userTemplate });
    } else {
      previewMutation.mutate({ symbol: previewSymbol.trim(), promptVersionId: promptId ?? null });
    }
  };

  return (
    <section className="inv-card">
      <div className="inv-card-head">
        <div><h2>提示词版本</h2><p className="inv-muted inv-small">每次迭代生成新版本，不覆盖历史；用户备注/历史文本在提示词中只作为数据</p></div>
      </div>
      <div className="inv-prompt-editor">
        <div className="inv-form-row">
          <input className="inv-input" placeholder="版本名称" value={name} onChange={(e) => setName(e.target.value)} />
          <input className="inv-input" placeholder="说明（可选）" value={note} onChange={(e) => setNote(e.target.value)} />
        </div>
        <label>System 提示词<textarea className="inv-textarea" rows={4} value={systemPrompt} onChange={(e) => setSystemPrompt(e.target.value)} /></label>
        <label>User 模板（用 <code>{"{{context}}"}</code> 插入行情/持仓数据）<textarea className="inv-textarea" rows={5} value={userTemplate} onChange={(e) => setUserTemplate(e.target.value)} /></label>
        <div className="inv-form-actions">
          <span className="inv-muted inv-small inv-grow">
            可用占位符：{"{{context}}"} {"{{longTerm}}"} {"{{midTerm}}"} {"{{shortTerm}}"} {"{{valuation}}"} {"{{benchmark}}"} {"{{position}}"} {"{{historyFeedback}}"} {"{{dataQuality}}"} {"{{userNote}}"}
          </span>
          {editingId && <button type="button" className="inv-btn inv-btn-ghost" onClick={resetForm}>取消编辑</button>}
          <button type="button" className="inv-btn inv-btn-primary" disabled={save.isPending || !name.trim() || !systemPrompt.trim() || !userTemplate.trim()}
            onClick={() => save.mutate()}>{editingId ? "保存修改" : "保存为新版本"}</button>
        </div>
      </div>
      <div className="inv-form-row inv-preview-row">
        <label className="inv-inline-label">预览标的
          <SymbolSearch
            value={previewSymbol}
            onChange={(next) => setPreviewSymbol(next)}
            onSelect={(item) => setPreviewSymbol(item.symbol)}
            placeholder="如 sh000001 / 600519 / 00700"
            actionLabel="选择"
          />
        </label>
        <button type="button" className="inv-btn" disabled={previewMutation.isPending}
          onClick={() => runPreview(editingId ?? undefined)}>
          {previewMutation.isPending ? "渲染中…" : "预览渲染后的完整提示词"}
        </button>
      </div>
      {preview && (
        <div className="inv-preview-box">
          <div className="inv-prompt-head">
            <strong>完整提示词预览（{preview.name}）</strong>
            <span className="inv-muted inv-small">预览不调用模型，不写建议记录</span>
          </div>
          <h4>System 提示词</h4>
          <pre className="inv-pre">{preview.systemPrompt}</pre>
          <h4>User 提示词（渲染后实际发送）</h4>
          <pre className="inv-pre">{preview.userPrompt}</pre>
          <details>
            <summary className="inv-link">展开上下文 JSON</summary>
            <pre className="inv-pre">{preview.context}</pre>
          </details>
        </div>
      )}
      {message && <p className="inv-hint">{message}</p>}
      <div className="inv-prompt-list">
        {(prompts.data ?? []).map((prompt) => (
          <div key={prompt.id} className={`inv-prompt-card${prompt.active ? " active" : ""}`}>
            <div className="inv-prompt-head">
              <strong>v{prompt.versionNo} {prompt.name}</strong>
              {prompt.active && <span className="inv-tag inv-tag-accent">当前使用</span>}
              <span className="inv-muted inv-small">{fmtTime(prompt.createdAt)}</span>
            </div>
            {prompt.note && <p className="inv-muted inv-small">{prompt.note}</p>}
            <pre className="inv-pre">{prompt.systemPrompt}</pre>
            <div className="inv-action-group">
              {!prompt.active && <button type="button" className="inv-btn inv-btn-sm inv-btn-primary" onClick={() => activate.mutate(prompt.id)}>设为当前</button>}
              <button type="button" className="inv-btn inv-btn-sm" onClick={() => startEdit(prompt)}>编辑</button>
              <button type="button" className="inv-btn inv-btn-sm" onClick={() => runPreview(prompt.id)}>预览完整提示词</button>
              {!prompt.active && <button type="button" className="inv-btn inv-btn-sm inv-btn-ghost" onClick={() => remove.mutate(prompt.id)}>删除</button>}
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
