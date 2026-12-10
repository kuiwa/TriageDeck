import React, { useState } from "react";
import { useI18n, type MessageKey } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";
import { formatLocalDateTime } from "../../../shared/datetime";
import { Pagination } from "../../../shared/components/Pagination";
import {
  useGuestbookMessages,
  usePostGuestbookMessage,
} from "../hooks/useGuestbook";

const PAGE_SIZE = 20;
const MAX_LENGTH = 1000;

interface GuestbookPanelProps {
  accessToken: string | null;
  /** 由 whoami 的 guestbook:read 决定；本期只有 admin 拥有。 */
  canRead: boolean;
}

export function GuestbookPanel({ accessToken, canRead }: GuestbookPanelProps) {
  const { t } = useI18n();
  const [content, setContent] = useState("");
  const [page, setPage] = useState(0);
  const [submitted, setSubmitted] = useState(false);
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const mutation = usePostGuestbookMessage();
  const list = useGuestbookMessages(accessToken, page, PAGE_SIZE, canRead);

  const handleSubmit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSubmitted(false);
    setFormError(null);

    const normalized = content.trim();
    if (!normalized) {
      setFormError("guestbook.form.empty");
      return;
    }
    if (normalized.length > MAX_LENGTH) {
      setFormError("guestbook.form.tooLong");
      return;
    }

    mutation.mutate(normalized, {
      onSuccess: () => {
        setContent("");
        setSubmitted(true);
        if (canRead) setPage(0);
      },
    });
  };

  const items = list.data?.items ?? [];

  return (
    <section className="guestbook-panel" aria-labelledby="guestbook-title">
      <div className="panel-heading">
        <div>
          <h2 className="page-title" id="guestbook-title">{t("guestbook.title")}</h2>
          <p className="page-description">{t("guestbook.description")}</p>
        </div>
      </div>

      <form className="guestbook-form" onSubmit={handleSubmit}>
        <label className="guestbook-field">
          <span>{t("guestbook.form.label")}</span>
          <textarea
            value={content}
            maxLength={MAX_LENGTH}
            rows={5}
            placeholder={t("guestbook.form.placeholder")}
            onChange={(event) => {
              setContent(event.target.value);
              setSubmitted(false);
              setFormError(null);
            }}
          />
        </label>
        <div className="guestbook-form-footer">
          <span className="guestbook-counter">
            {t("guestbook.form.counter", { count: content.length })}
          </span>
          <button
            type="submit"
            className="button button-primary"
            disabled={mutation.isPending}
          >
            {mutation.isPending
              ? t("guestbook.form.submitting")
              : t("guestbook.form.submit")}
          </button>
        </div>
        {formError && <p className="form-error">{t(formError)}</p>}
        {mutation.isError && (
          <p className="form-error">
            {describeApiError(mutation.error, t, "errors.guestbookPost")}
          </p>
        )}
        {submitted && <p className="form-success">{t("guestbook.form.success")}</p>}
      </form>

      {canRead ? (
        <section className="guestbook-list-section" aria-labelledby="guestbook-list-title">
          <header className="guestbook-list-head">
            <h3 id="guestbook-list-title">{t("guestbook.list.title")}</h3>
            <button
              type="button"
              className="button button-secondary button-small"
              onClick={() => void list.refetch()}
              disabled={list.isFetching}
            >
              {t("guestbook.list.refresh")}
            </button>
          </header>

          {list.isError && (
            <p className="form-error">
              {describeApiError(list.error, t, "errors.guestbookList")}
            </p>
          )}

          {list.isPending ? (
            <p className="empty-state">{t("common.action.loading")}</p>
          ) : items.length === 0 ? (
            <p className="empty-state">{t("guestbook.list.empty")}</p>
          ) : (
            <ul className="guestbook-list" aria-label={t("guestbook.list.aria")}>
              {items.map((message) => (
                <li key={message.id} className="guestbook-item">
                  <header className="guestbook-item-head">
                    <strong>{message.author}</strong>
                    <time dateTime={message.createdAt}>
                      {formatLocalDateTime(message.createdAt)}
                    </time>
                  </header>
                  <p className="guestbook-item-content">{message.content}</p>
                </li>
              ))}
            </ul>
          )}

          <Pagination
            page={page}
            size={PAGE_SIZE}
            total={list.data?.total ?? 0}
            onPageChange={setPage}
            ariaLabel={t("guestbook.list.aria")}
          />
        </section>
      ) : (
        <p className="guestbook-note">{t("guestbook.list.adminOnly")}</p>
      )}
    </section>
  );
}
