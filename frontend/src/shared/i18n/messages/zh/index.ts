import { ai } from "./ai";
import { alerts } from "./alerts";
import { audit } from "./audit";
import { common } from "./common";
import { console } from "./console";
import { errors } from "./errors";
import { guestbook } from "./guestbook";
import { landing } from "./landing";
import { mock } from "./mock";
import { pagination } from "./pagination";
import { severity } from "./severity";
import { weather } from "./weather";

/**
 * 中文是消息表的类型真相：其余语言都必须实现同一组 key（见 messages/en/index.ts），
 * 因此漏译在 `npm run typecheck` 阶段就会失败，而不是等到运行期才发现空白。
 */
export const zh = {
  ...common,
  ...console,
  ...severity,
  ...pagination,
  ...alerts,
  ...audit,
  ...ai,
  ...weather,
  ...errors,
  ...mock,
  ...landing,
  ...guestbook,
} as const;
