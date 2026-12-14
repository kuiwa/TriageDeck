package com.triagedeck.learn.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.triagedeck.learn.api.LearnUnitView;

/**
 * 把教材根级章节标题整理成任务创建时的单元下拉选项（ADR-0050 §2）。
 *
 * <p>英文取 {@code UNIT n} / {@code Starter Unit n}，中文取 {@code 第N单元}；识别不到结构时
 * 按根节点顺序编号，标签沿用原标题，不假装是单元。</p>
 */
final class LearnUnitCatalog {

    private static final Pattern ENGLISH_UNIT = Pattern.compile(
            "^(starter\\s+)?unit\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHINESE_UNIT = Pattern.compile(
            "^第\\s*([0-9零〇一二三四五六七八九十百两]+)\\s*单元");

    private LearnUnitCatalog() {
    }

    static List<LearnUnitView> options(List<String> rootTitles) {
        if (rootTitles == null || rootTitles.isEmpty()) {
            return List.of();
        }
        Map<Integer, LearnUnitView> byNumber = new LinkedHashMap<>();
        int ordinal = 0;
        for (String raw : rootTitles) {
            ordinal++;
            String title = raw == null ? "" : raw.strip();
            Parsed parsed = parse(title, ordinal);
            byNumber.putIfAbsent(parsed.unitNo, new LearnUnitView(parsed.unitNo, parsed.label));
        }
        return byNumber.values().stream()
                .sorted((a, b) -> Integer.compare(a.unitNo(), b.unitNo()))
                .toList();
    }

    private record Parsed(int unitNo, String label) {
    }

    private static Parsed parse(String title, int ordinal) {
        Matcher english = ENGLISH_UNIT.matcher(title);
        if (english.find()) {
            int number = parseNumber(english.group(2), ordinal);
            String prefix = english.group(1) == null ? "UNIT " : "Starter Unit ";
            return new Parsed(number, prefix + number);
        }
        Matcher chinese = CHINESE_UNIT.matcher(title);
        if (chinese.find()) {
            int number = parseNumber(chinese.group(1), ordinal);
            return new Parsed(number, "第" + toChineseNumber(number) + "单元");
        }
        String fallback = title.length() <= 40 ? title : title.substring(0, 40);
        return new Parsed(ordinal, fallback.isBlank() ? "第" + ordinal + "单元" : fallback);
    }

    private static int parseNumber(String text, int fallback) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            int number = Integer.parseInt(value);
            return number > 0 ? number : fallback;
        } catch (NumberFormatException ignored) {
            // 中文数字或非法值走下面
        }
        int chinese = parseChineseNumber(value);
        return chinese > 0 ? chinese : fallback;
    }

    private static int parseChineseNumber(String text) {
        int total = 0;
        int current = 0;
        for (char ch : text.toCharArray()) {
            int digit = digitOf(ch);
            if (digit >= 0) {
                current = digit;
            } else if (ch == '十') {
                total += (current == 0 ? 1 : current) * 10;
                current = 0;
            } else if (ch == '百') {
                total += (current == 0 ? 1 : current) * 100;
                current = 0;
            } else {
                return 0;
            }
        }
        total += current;
        return total;
    }

    private static int digitOf(char ch) {
        return switch (ch) {
            case '零', '〇' -> 0;
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            default -> Character.isDigit(ch) ? ch - '0' : -1;
        };
    }

    private static String toChineseNumber(int number) {
        String digits = "零一二三四五六七八九";
        if (number <= 0) {
            return String.valueOf(number);
        }
        if (number < 10) {
            return String.valueOf(digits.charAt(number));
        }
        if (number < 20) {
            int ones = number % 10;
            return "十" + (ones == 0 ? "" : String.valueOf(digits.charAt(ones)));
        }
        if (number < 100) {
            int tens = number / 10;
            int ones = number % 10;
            return digits.charAt(tens) + "十" + (ones == 0 ? "" : String.valueOf(digits.charAt(ones)));
        }
        return String.valueOf(number);
    }
}
