import { useEffect, useState } from "react";
import { LEGAL_DOCS, legalDocById, type LegalDocId } from "./legalDocs";
import "./legal.css";

interface LegalDialogProps {
  initialDoc: LegalDocId;
  onClose: () => void;
}

export function LegalDialog({ initialDoc, onClose }: LegalDialogProps) {
  const [docId, setDocId] = useState<LegalDocId>(initialDoc);
  const doc = legalDocById(docId);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    document.addEventListener("keydown", onKeyDown);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previousOverflow;
    };
  }, [onClose]);

  return (
    <div className="legal-overlay" onClick={onClose}>
      <div
        className="legal-dialog"
        role="dialog"
        aria-modal="true"
        aria-label={doc.title}
        onClick={event => event.stopPropagation()}
      >
        <header className="legal-header">
          <h3>{doc.title}</h3>
          <button type="button" className="legal-close" onClick={onClose} aria-label="关闭">
            ✕
          </button>
        </header>
        <nav className="legal-tabs" role="tablist" aria-label="法律条款">
          {LEGAL_DOCS.map(item => (
            <button
              key={item.id}
              type="button"
              role="tab"
              aria-selected={item.id === docId}
              className={`legal-tab${item.id === docId ? " active" : ""}`}
              onClick={() => setDocId(item.id)}
            >
              {item.title}
            </button>
          ))}
        </nav>
        <div className="legal-body">
          <p className="legal-updated">更新日期：{doc.updatedAt}</p>
          {doc.sections.map(section => (
            <section key={section.heading}>
              <h4>{section.heading}</h4>
              {section.paragraphs.map(paragraph => (
                <p key={paragraph}>{paragraph}</p>
              ))}
            </section>
          ))}
        </div>
      </div>
    </div>
  );
}
