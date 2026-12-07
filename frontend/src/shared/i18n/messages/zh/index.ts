import { common } from "./common";
import { landing } from "./landing";

/**
 * 中文是消息表的类型真相：其余语言都必须实现同一组 key（见 messages/en/index.ts），
 * 因此漏译在 `npm run typecheck` 阶段就会失败，而不是等到运行期才发现空白。
 */
export const zh = { ...common, ...landing } as const;
