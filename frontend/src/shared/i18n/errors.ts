import { ApiRequestError } from "../api/apiError";
import type { MessageKey } from "./messages";
import type { Translate } from "./I18nProvider";

/** 已知错误码 → 文案 key。后端已本地化的 message 优先于这里的兜底。 */
const ERROR_MESSAGE_KEYS: Record<string, MessageKey> = {
  UNAUTHORIZED: "errors.UNAUTHORIZED",
  ACCESS_DENIED: "errors.ACCESS_DENIED",
  ALREADY_CLEARED: "errors.ALREADY_CLEARED",
  ALERT_NOT_FOUND: "errors.ALERT_NOT_FOUND",
  VALIDATION_FAILED: "errors.VALIDATION_FAILED",
  EXPORT_TOO_LARGE: "errors.EXPORT_TOO_LARGE",
  AI_UNAVAILABLE: "errors.AI_UNAVAILABLE",
  AI_UNPARSEABLE: "errors.AI_UNPARSEABLE",
  RATE_LIMITED: "errors.RATE_LIMITED",
  NO_TOKEN: "errors.NO_TOKEN",
  NO_ALERT_ID: "errors.NO_ALERT_ID",
};

/**
 * 把任意错误转成当前语言的提示。
 * 优先级：后端本地化 message → 错误码映射 → 调用方兜底 key。
 */
export function describeApiError(
  error: unknown,
  t: Translate,
  fallbackKey: MessageKey,
): string {
  if (error instanceof ApiRequestError) {
    if (error.serverMessage && error.serverMessage !== error.code) {
      return error.serverMessage;
    }
    const key = ERROR_MESSAGE_KEYS[error.code] as MessageKey | undefined;
    return key ? t(key) : t(fallbackKey);
  }

  if (error instanceof Error) {
    const key = ERROR_MESSAGE_KEYS[error.message] as MessageKey | undefined;
    if (key) return t(key);
  }

  return t(fallbackKey);
}
