package com.triagedeck.invest.market;

import java.util.Locale;

public final class Symbols {

    private Symbols() {
    }

    /** 规范化代码：sh000001 / sz000001 / bj430047；纯 6 位数字按 A 股规则补市场前缀。 */
    public static String normalize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("股票代码不能为空");
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            throw new IllegalArgumentException("股票代码不能为空");
        }
        String exchange;
        String code;
        if (value.matches("(sh|sz|bj)\\d{6}")) {
            exchange = value.substring(0, 2);
            code = value.substring(2);
        } else if (value.matches("hk\\d{5}")) {
            exchange = "hk";
            code = value.substring(2);
        } else if (value.matches("\\d{6}")) {
            code = value;
            if (code.startsWith("6") || code.startsWith("9")) {
                exchange = "sh";
            } else if (code.startsWith("4") || code.startsWith("8")) {
                exchange = "bj";
            } else {
                exchange = "sz";
            }
        } else if (value.matches("\\d{1,5}")) {
            // 5 位以内纯数字默认视为港股代码（如 700 / 00700 → hk00700）
            exchange = "hk";
            code = String.format("%05d", Integer.parseInt(value));
        } else {
            throw new IllegalArgumentException("股票代码格式非法: " + raw);
        }
        return exchange + code;
    }

    public static String exchange(String symbol) {
        return normalize(symbol).substring(0, 2);
    }

    public static String code(String symbol) {
        return normalize(symbol).substring(2);
    }

    /** 东方财富 secid：沪市 1.，深市/北交所 0.，港股 116.。 */
    public static String secid(String symbol) {
        String normalized = normalize(symbol);
        if (normalized.startsWith("hk")) {
            return "116." + normalized.substring(2);
        }
        String market = normalized.startsWith("sh") ? "1" : "0";
        return market + "." + normalized.substring(2);
    }

    /** 指数/个股类型未在代码中体现时的兜底（常见宽基指数）。 */
    public static String inferType(String symbol) {
        String normalized = normalize(symbol);
        return switch (normalized) {
            case "sh000001", "sz399001", "sz399006", "sh000300", "sh000905", "sh000852",
                 "sh000016", "sh000688", "sz399005", "sz399300", "sh000010" -> "INDEX";
            default -> "STOCK";
        };
    }
}
