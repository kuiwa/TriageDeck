import { useI18n } from "../shared/i18n";
import { Modal } from "../shared/components/Modal";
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

  return (
    <Modal
      title={name}
      ariaLabel={t("landing.stack.detail.dialogAria", { name })}
      closeLabel={t("landing.stack.detail.close")}
      onClose={onClose}
      overlayClassName="stack-dialog-overlay"
      dialogClassName="stack-dialog"
      headerClassName="stack-dialog-header"
    >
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
    </Modal>
  );
}
