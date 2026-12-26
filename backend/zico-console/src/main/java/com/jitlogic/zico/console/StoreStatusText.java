package com.jitlogic.zico.console;

import com.jitlogic.zico.collector.StoreStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The header's Store line: {@code store: memory · 412 MB / 1.5 GB · 12034 spans · 3 sessions}. */
final class StoreStatusText {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    private StoreStatusText() {
    }

    /** Unknown parts ({@code -1}) are left out, and {@code sessions} when it is null. */
    static String of(StoreStatus status, Integer sessions) {
        List<String> parts = new ArrayList<>();
        parts.add("store: " + status.type());
        if (status.usedBytes() >= 0 && status.maxBytes() >= 0) {
            parts.add(size(status.usedBytes()) + " / " + size(status.maxBytes()));
        } else if (status.usedBytes() >= 0) {
            parts.add(size(status.usedBytes()));
        } else if (status.maxBytes() >= 0) {
            parts.add("max " + size(status.maxBytes()));
        }
        if (status.spanCount() >= 0) {
            parts.add(status.spanCount() + " spans");
        }
        if (sessions != null) {
            parts.add(sessions + " sessions");
        }
        return String.join(" · ", parts);
    }

    /**
     * Binary units, one decimal below 10: {@code 512 B}, {@code 1.5 GB}, {@code 412 MB}. The value is rounded to the
     * shown precision before unit and decimal are settled, so {@code 1048575} is {@code 1.0 MB}, not {@code 1024 KB}.
     */
    static String size(long bytes) {
        double v = bytes;
        int unit = 0;
        while (true) {
            boolean decimal = unit > 0 && v < 10;
            double shown = decimal ? Math.round(v * 10) / 10.0 : Math.round(v);
            if (shown >= 1024 && unit < UNITS.length - 1) {
                v /= 1024;
                unit++;
            } else if (decimal && shown < 10) {
                return String.format(Locale.ROOT, "%.1f %s", shown, UNITS[unit]);
            } else {
                return Math.round(shown) + " " + UNITS[unit];
            }
        }
    }
}
