/** VITE_MOCK_MODE=true 的静态演示数据文案。 */
export const mock = {
  "mock.alert.paymentTimeout": "支付网关交易超时，未在 30s 内收到 upstream 响应",
  "mock.alert.dbExhausted": "订单服务数据库连接池耗尽，活跃连接数达到上限",
  "mock.alert.stockLow": "SKU-998877 库存低于安全阈值，建议补货",
  "mock.alert.emailQueue": "邮件队列处理延迟，当前积压 150 封",
  "mock.alert.maintenance": "认证集群计划内维护窗口，预计持续 30 分钟",
  "mock.alert.upstream502": "网关上游服务返回 502 Bad Gateway，失败率 12%",
  "mock.alert.historyTimeout": "支付网关交易超时（已清除）",
  "mock.alert.historyReason": "已处理，故障恢复",
} as const;
