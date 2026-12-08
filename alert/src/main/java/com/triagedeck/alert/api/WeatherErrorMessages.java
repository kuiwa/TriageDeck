package com.triagedeck.alert.api;

import java.util.Locale;

import com.triagedeck.platform.i18n.Messages;

/**
 * 天气配置/规则校验的展示层翻译。
 *
 * <p>领域异常仍保留原有中文 message（日志与既有测试依赖它），这里只在 HTTP
 * 响应边界把已知消息映射成当前语言；未知消息在中文下原样返回，英文下回退
 * 通用提示。</p>
 */
final class WeatherErrorMessages {

    private WeatherErrorMessages() {
    }

    static String localize(String message, Locale locale) {
        if (message == null || message.isBlank()) {
            return Messages.get(locale, "error.weather.invalid");
        }
        if (!"en".equals(Messages.normalize(locale).getLanguage())) {
            return message;
        }

        String exact = switch (message) {
            case "latitude 与 longitude 必须同时提供" -> "error.weather.latitudeLongitudeTogether";
            case "location 不能为空" -> "error.weather.locationRequired";
            case "天气规则 JSON 顶层必须是对象" -> "error.weather.ruleTopLevel";
            case "降水门限不能小于 0" -> "error.weather.precipitationNegative";
            default -> null;
        };
        if (exact != null) {
            return Messages.get(locale, exact);
        }

        String value = suffixAfter(message, "latitude 必须在 -90 到 90 之间: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.latitudeRange", value);
        }
        value = suffixAfter(message, "longitude 必须在 -180 到 180 之间: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.longitudeRange", value);
        }
        value = suffixAfter(message, "天气规则包含未知指标: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleUnknownMetric", value);
        }
        value = suffixAfter(message, "天气规则级别无效: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleLevelInvalid", value);
        }
        value = suffixAfter(message, "天气规则门限无效: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleThresholdInvalid", value);
        }
        value = suffixAfter(message, "天气规则门限必须按严重级别单调递减: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleMonotonicLow", value);
        }
        value = suffixAfter(message, "天气规则门限必须按严重级别单调递增: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleMonotonic", value);
        }
        value = suffixAfter(message, "天气指标格式无效: ");
        if (value != null) {
            return Messages.get(locale, "error.weather.metricInvalid", value);
        }
        value = between(message, "天气规则 ", " 必须是对象");
        if (value != null) {
            return Messages.get(locale, "error.weather.ruleMetricObject", value);
        }

        return Messages.get(locale, "error.weather.invalid");
    }

    private static String suffixAfter(String message, String prefix) {
        return message.startsWith(prefix) ? message.substring(prefix.length()) : null;
    }

    private static String between(String message, String prefix, String suffix) {
        return message.startsWith(prefix) && message.endsWith(suffix)
                ? message.substring(prefix.length(), message.length() - suffix.length())
                : null;
    }
}
