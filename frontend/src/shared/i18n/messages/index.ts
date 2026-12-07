import { en } from "./en";
import { zh } from "./zh";

/**
 * 消息表注册处。`zh` 是类型真相：
 *   MessageKey = keyof typeof zh
 * 每种语言都必须实现全部 key（en/index.ts 里的字典已被类型约束住），
 * 因此新增一条中文文案会在英文文件里立刻报“缺少属性”。
 *
 * 新增一个模块（后续做全套双语时的标准流程）：
 *   1. 建 messages/zh/<namespace>.ts 与 messages/en/<namespace>.ts，key 统一 <namespace>. 前缀；
 *   2. 两个语言各自的 index.ts 里展开合并（zh 在前，en 用同一个 keyof 约束）；
 *   3. 组件里用 useI18n().t("<namespace>.<section>.<item>")，不需要改本文件。
 *
 * 新增一种语言：把 messages/<locale>/ 补齐，再在 MESSAGES 里加一项（类型写 MessageCatalog）。
 */
export type MessageKey = keyof typeof zh;

export type MessageCatalog = { readonly [K in MessageKey]: string };

/** 新增语言：在这里补一项即可（值类型写 MessageCatalog）。 */
export const MESSAGES: { readonly zh: MessageCatalog; readonly en: MessageCatalog } = {
  zh,
  en,
};
