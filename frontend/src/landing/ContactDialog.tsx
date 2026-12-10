import { useI18n } from "../shared/i18n";
import { Modal } from "../shared/components/Modal";
import qrCode from "./assets/wechat-qr.jpeg";

interface ContactDialogProps {
  onClose: () => void;
}

/** 联系我：显示微信二维码（真实图片，直接替换 assets/wechat-qr.jpeg 即可）。 */
export function ContactDialog({ onClose }: ContactDialogProps) {
  const { t } = useI18n();

  return (
    <Modal
      title={t("landing.contact.title")}
      ariaLabel={t("landing.contact.title")}
      closeLabel={t("landing.contact.close")}
      onClose={onClose}
      overlayClassName="contact-dialog-overlay"
      dialogClassName="contact-dialog"
      headerClassName="contact-dialog-header"
    >
      <div className="contact-dialog-body">
        <img
          className="contact-qr"
          src={qrCode}
          alt={t("landing.contact.qrAlt")}
          width={260}
          height={260}
        />
        <p className="landing-hint">{t("landing.contact.hint")}</p>
      </div>
    </Modal>
  );
}
