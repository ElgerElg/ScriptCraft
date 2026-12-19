package com.scriptcraft.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Компактный построчный diff (LCS) для анализа истории скриптов в Studio (v1.5.0):
 * выделяет добавленные строки зелёным (+), удалённые красным (-) и считает статистику (+N / -M).
 */
public final class StudioLineDiff {
    public enum Kind { EQUAL, ADDED, REMOVED }

    public record Row(Kind kind, int oldLine, int newLine, String text) {}

    public record Result(List<Row> rows, int addedCount, int removedCount) {}

    private static final int MAX_LCS_CELLS = 1_600_000;

    private StudioLineDiff() {
    }

    public static Result compute(String baseText, String targetText) {
        String[] a = splitLines(baseText);
        String[] b = splitLines(targetText);
        int n = a.length;
        int m = b.length;

        // Обрезаем общий префикс и суффикс для быстрого O(k) диффа на больших файлах
        int prefix = 0;
        while (prefix < n && prefix < m && a[prefix].equals(b[prefix])) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < (n - prefix) && suffix < (m - prefix)
                && a[n - 1 - suffix].equals(b[m - 1 - suffix])) {
            suffix++;
        }

        List<Row> out = new ArrayList<>(Math.max(n, m) + 8);
        for (int i = 0; i < prefix; i++) {
            out.add(new Row(Kind.EQUAL, i + 1, i + 1, b[i]));
        }

        int midN = n - prefix - suffix;
        int midM = m - prefix - suffix;
        int added = 0;
        int removed = 0;

        if (midN == 0 && midM == 0) {
            // без отличий
        } else if (midN == 0) {
            for (int j = 0; j < midM; j++) {
                out.add(new Row(Kind.ADDED, -1, prefix + j + 1, b[prefix + j]));
                added++;
            }
        } else if (midM == 0) {
            for (int i = 0; i < midN; i++) {
                out.add(new Row(Kind.REMOVED, prefix + i + 1, -1, a[prefix + i]));
                removed++;
            }
        } else if ((long) (midN + 1) * (long) (midM + 1) <= MAX_LCS_CELLS) {
            int[][] dp = new int[midN + 1][midM + 1];
            for (int i = midN - 1; i >= 0; i--) {
                String ai = a[prefix + i];
                for (int j = midM - 1; j >= 0; j--) {
                    if (ai.equals(b[prefix + j])) {
                        dp[i][j] = dp[i + 1][j + 1] + 1;
                    } else {
                        dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                    }
                }
            }
            int i = 0, j = 0;
            while (i < midN && j < midM) {
                if (a[prefix + i].equals(b[prefix + j])) {
                    out.add(new Row(Kind.EQUAL, prefix + i + 1, prefix + j + 1, b[prefix + j]));
                    i++;
                    j++;
                } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                    out.add(new Row(Kind.REMOVED, prefix + i + 1, -1, a[prefix + i]));
                    removed++;
                    i++;
                } else {
                    out.add(new Row(Kind.ADDED, -1, prefix + j + 1, b[prefix + j]));
                    added++;
                    j++;
                }
            }
            while (i < midN) {
                out.add(new Row(Kind.REMOVED, prefix + i + 1, -1, a[prefix + i]));
                removed++;
                i++;
            }
            while (j < midM) {
                out.add(new Row(Kind.ADDED, -1, prefix + j + 1, b[prefix + j]));
                added++;
                j++;
            }
        } else {
            // Запасной линейный проход для огромных файлов (>1200 изменённых строк)
            for (int i = 0; i < midN; i++) {
                out.add(new Row(Kind.REMOVED, prefix + i + 1, -1, a[prefix + i]));
                removed++;
            }
            for (int j = 0; j < midM; j++) {
                out.add(new Row(Kind.ADDED, -1, prefix + j + 1, b[prefix + j]));
                added++;
            }
        }

        for (int k = 0; k < suffix; k++) {
            int oi = n - suffix + k;
            int ni = m - suffix + k;
            out.add(new Row(Kind.EQUAL, oi + 1, ni + 1, b[ni]));
        }

        return new Result(Collections.unmodifiableList(out), added, removed);
    }

    private static String[] splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return new String[0];
        }
        return text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    }
}
