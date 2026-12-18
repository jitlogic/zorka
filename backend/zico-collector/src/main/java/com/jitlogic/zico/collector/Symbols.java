package com.jitlogic.zico.collector;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import java.util.ArrayList;
import java.util.List;

/** Symbol lookups that never fail: unknown ids become {@code <unknown:id>}. */
public final class Symbols {

    private Symbols() {
    }

    /**
     * The name of Symbol {@code id}, or {@code <unknown:id>} when the registry lacks it or maps it to {@code <?>}
     * (the placeholder {@code SymbolDataExtractor} writes for unknown ids).
     */
    public static String name(SymbolRegistry r, int id) {
        if (!r.hasSymbol(id)) {
            return unknown(id);
        }
        String s = r.symbolName(id);
        return s == null || "<?>".equals(s) ? unknown(id) : s;
    }

    /**
     * @param stack frames {@code [classId, methodId, fileId, line]}, innermost first; null = none
     */
    public static ExceptionInfo exception(SymbolRegistry r, int classId, String msg, List<int[]> stack,
                                          ExceptionInfo cause) {
        List<String> frames = new ArrayList<>(stack != null ? stack.size() : 0);
        if (stack != null) {
            for (int[] f : stack) {
                frames.add(name(r, f[0]) + "." + name(r, f[1]) + " (" + name(r, f[2]) + ":" + f[3] + ")");
            }
        }
        return new ExceptionInfo(name(r, classId), msg, frames, cause);
    }

    static String unknown(int id) {
        return "<unknown:" + id + ">";
    }
}
