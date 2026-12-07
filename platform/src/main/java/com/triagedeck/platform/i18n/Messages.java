package com.triagedeck.platform.i18n;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import org.springframework.context.i18n.LocaleContextHolder;

/**
 * 后端展示文案的唯一入口。
 *
 * <p>默认资源（{@code messages.properties}）是中文；{@code messages_en.properties}
 * 覆盖英文。请求线程由 Spring MVC 的 {@code AcceptHeaderLocaleResolver} 写入
 * {@link LocaleContextHolder}，过滤器链等 MVC 之前的代码应显式传
 * {@code request.getLocale()}。缺失 key 返回 key 本身，便于发现漏配。</p>
 */
public final class Messages {

    private static final String BASENAME = "i18n.messages";

    /**
     * 关闭「回退到 JVM 默认 Locale」的行为。否则在默认语言为英文的机器（如 CI runner）上，
     * 请求中文会先命中 {@code messages_en.properties}，与默认中文的约定相反。
     */
    private static final ResourceBundle.Control CONTROL =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT);

    private Messages() {
    }

    public static String get(String key, Object... args) {
        return get(LocaleContextHolder.getLocale(), key, args);
    }

    public static String get(Locale locale, String key, Object... args) {
        if (key == null || key.isBlank()) {
            return "";
        }
        try {
            ResourceBundle bundle = ResourceBundle.getBundle(
                    BASENAME, normalize(locale), Messages.class.getClassLoader(), CONTROL);
            String template = bundle.getString(key);
            return args == null || args.length == 0
                    ? template
                    : MessageFormat.format(template, args);
        } catch (MissingResourceException e) {
            return key;
        }
    }

    /** 只支持 zh / en；未知语言回退中文，与前端默认语言一致。 */
    public static Locale normalize(Locale locale) {
        return locale != null && "en".equalsIgnoreCase(locale.getLanguage())
                ? Locale.ENGLISH
                : Locale.SIMPLIFIED_CHINESE;
    }
}
