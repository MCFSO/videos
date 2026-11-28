package org.mcfso.videos.client;

import java.util.Locale;

/** 小工具：把微秒格式化成 mm:ss / h:mm:ss */
public final class VideoFormat {
    private VideoFormat() {
    }

    public static String time(long micros) {
        long totalSeconds = Math.max(0L, micros) / 1_000_000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        long hours = minutes / 60L;
        minutes %= 60L;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }
}
