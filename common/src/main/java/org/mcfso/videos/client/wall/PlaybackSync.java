package org.mcfso.videos.client.wall;

import org.mcfso.videos.client.ServerClock;
import org.mcfso.videos.player.VideoPlayer;

/**
 * 让“服务器下发的墙”按服务器时间轴播放：所有人看到的进度一致。
 *
 * <p>客户端不自己跑时钟，而是每 tick 用 {@code 服务器当前时间 - startedAtMillis}
 * 算出目标位置，偏差超过阈值才 seek，既省 CPU 又不会晃。</p>
 */
public final class PlaybackSync {
    /** 允许的进度偏差：超过就跳一下 */
    private static final long DRIFT_TOLERANCE_MS = 500L;

    private PlaybackSync() {
    }

    public static void drive(WallEntry entry) {
        WallSpec spec = entry.spec();
        if (!spec.isSynced()) {
            return;   // 本地墙自己跑
        }
        VideoPlayer player = entry.player();
        long targetMillis;
        if (spec.paused()) {
            targetMillis = Math.max(0L, spec.pausedPositionMillis());
        } else {
            targetMillis = Math.max(0L, ServerClock.now() - spec.startedAtMillis());
            long duration = player.durationMicros() / 1000L;
            if (duration > 0L) {
                if (spec.loop()) {
                    targetMillis %= duration;
                } else if (targetMillis > duration) {
                    targetMillis = duration;
                }
            }
        }

        long current = player.positionMicros() / 1000L;
        boolean drift = Math.abs(current - targetMillis) > DRIFT_TOLERANCE_MS;

        if (spec.paused()) {
            if (!player.isPaused()) {
                player.setPaused(true);
            }
            if (drift) {
                player.seek(targetMillis * 1000L);
            }
        } else {
            if (player.isPaused()) {
                player.setPaused(false);
            }
            if (drift) {
                player.seek(targetMillis * 1000L);
            }
        }
    }
}
