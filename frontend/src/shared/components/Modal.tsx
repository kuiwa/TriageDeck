import { useEffect, useRef, type ReactNode } from "react";

interface ModalProps {
  title: string;
  ariaLabel: string;
  closeLabel: string;
  onClose: () => void;
  overlayClassName: string;
  dialogClassName: string;
  headerClassName: string;
  children: ReactNode;
}

/**
 * 共享弹层：遮罩/Escape 关闭、焦点管理、body 滚动锁定。
 * 官网的「技术栈详情」与「联系我」共用同一套行为，避免两份相同的 effect。
 */
export function Modal({
  title,
  ariaLabel,
  closeLabel,
  onClose,
  overlayClassName,
  dialogClassName,
  headerClassName,
  children,
}: ModalProps) {
  const closeRef = useRef<HTMLButtonElement>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    const previousFocus = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    closeRef.current?.focus();

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") onCloseRef.current();
    };
    document.addEventListener("keydown", onKeyDown);

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previousOverflow;
      previousFocus?.focus();
    };
  }, []);

  return (
    <div className={overlayClassName} onClick={onClose}>
      <div
        className={dialogClassName}
        role="dialog"
        aria-modal="true"
        aria-label={ariaLabel}
        onClick={(event) => event.stopPropagation()}
      >
        <header className={headerClassName}>
          <h3>{title}</h3>
          <button
            ref={closeRef}
            type="button"
            className="button button-quiet button-small"
            onClick={onClose}
            aria-label={closeLabel}
          >
            ✕
          </button>
        </header>
        {children}
      </div>
    </div>
  );
}
