import { useEffect, useRef } from "react";
import { useI18n } from "../shared/i18n";
import type { StackDetail } from "./stackDetails";
import { StackPreviewView } from "./StackPreviewView";

interface StackDetailDialogProps {
  name: string;
  detail: StackDetail;
  onClose: () => void;
}

/** 技术栈详情弹层：左侧代码片段，右侧该技术栈的专属实现示意（纯 CSS + SVG，无外部素材）。 */
export function StackDetailDialog({ name, detail, onClose }: StackDetailDialogProps) {
  const { t } = useI18n();
  const closeRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    closeRef.current?.focus();
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    document.addEventListener("keydown", onKeyDown);
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previous;
    };
  }, [onClose]);

  return (
    <div className="stack-dialog-overlay" onClick={onClose}>
      <div
        className="stack-dialog"
        role="dialog"
        aria-modal="true"
        aria-label={t("landing.stack.detail.dialogAria", { name })}
        onClick={(event) => event.stopPropagation()}
      >
        <header className="stack-dialog-header">
          <h3>{name}</h3>
          <button
            ref={closeRef}
            type="button"
            className="button button-quiet button-small"
            onClick={onClose}
            aria-label={t("landing.stack.detail.close")}
          >
            ✕
          </button>
        </header>
        <div className="stack-dialog-body">
          <section className="stack-dialog-code" aria-label={t("landing.stack.detail.code")}>
            <h4>{t("landing.stack.detail.code")}</h4>
            <pre>
              <code data-language={detail.language}>{detail.snippet}</code>
            </pre>
          </section>
          <section className="stack-dialog-preview" aria-label={t("landing.stack.detail.preview")}>
            <h4>{t("landing.stack.detail.preview")}</h4>
            <StackPreviewView preview={detail.preview} />
            <p className="landing-hint">{t("landing.stack.detail.note")}</p>
          </section>
        </div>
      </div>
    </div>
  );
}
