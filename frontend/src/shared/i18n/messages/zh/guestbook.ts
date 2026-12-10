/** 留言板文案。key 前缀固定为 guestbook.，与 namespace 规则一致。 */
export const guestbook = {
  "guestbook.title": "留言板",
  "guestbook.description": "登录用户（包括游客）都可以留言；留言仅管理员可见。",

  "guestbook.form.label": "留言内容",
  "guestbook.form.placeholder": "写下你想说的话…",
  "guestbook.form.counter": "{count}/1000",
  "guestbook.form.submit": "提交留言",
  "guestbook.form.submitting": "提交中…",
  "guestbook.form.success": "留言已提交，管理员可见。",
  "guestbook.form.empty": "留言内容不能为空。",
  "guestbook.form.tooLong": "留言不能超过 1000 个字符。",

  "guestbook.list.title": "全部留言",
  "guestbook.list.empty": "还没有留言。",
  "guestbook.list.author": "留言人",
  "guestbook.list.content": "内容",
  "guestbook.list.createdAt": "时间",
  "guestbook.list.aria": "留言列表",
  "guestbook.list.refresh": "刷新",
  "guestbook.list.adminOnly": "只有管理员可以查看全部留言。",
} as const;
