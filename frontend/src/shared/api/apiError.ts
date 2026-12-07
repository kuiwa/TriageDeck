/**
 * 统一的 API 错误类型：`message` 保持等于 `code`，兼容现有的
 * `error.message === "UNAUTHORIZED"` 判断；后端返回的本地化文案放在
 * `serverMessage`，由 `describeApiError` 决定是否展示。
 */
export class ApiRequestError extends Error {
  readonly code: string;
  readonly serverMessage?: string;

  constructor(code: string, serverMessage?: string) {
    super(code);
    this.name = "ApiRequestError";
    this.code = code;
    this.serverMessage = serverMessage;
  }
}
