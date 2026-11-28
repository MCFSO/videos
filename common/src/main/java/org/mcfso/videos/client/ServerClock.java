package org.mcfso.videos.client;

/**
 * 服务器时钟估计：同步包里带 {@code serverNowMillis}，客户端据此估算“服务器现在几点”。
 *
 * <p>网络延迟只会让样本偏小（服务器打时间戳在前、客户端收到在后），
 * 所以取最近若干个样本里的**最大值**作为偏移，再慢慢衰减，避免时钟跳变。</p>
 */
public final class ServerClock {
    private static volatile long offsetMillis;
    private static volatile long sampleCount;
    private static volatile boolean synced;

    private ServerClock() {
    }

    /** 收到同步包时调用 */
    public static void sample(long serverNowMillis) {
        long sample = serverNowMillis - System.currentTimeMillis();
        long current = offsetMillis;
        if (!synced || sample > current) {
            offsetMillis = sample;
        } else {
            // 慢慢回落到略小于最大样本的位置，抵消长期漂移
            offsetMillis = current - Math.max(0L, (current - sample) / 32L);
        }
        sampleCount++;
        synced = true;
    }

    /** 估算的服务器当前时间（ms） */
    public static long now() {
        return System.currentTimeMillis() + offsetMillis;
    }

    public static boolean synced() {
        return synced;
    }

    public static long offset() {
        return offsetMillis;
    }

    public static void reset() {
        offsetMillis = 0L;
        sampleCount = 0L;
        synced = false;
    }
}
