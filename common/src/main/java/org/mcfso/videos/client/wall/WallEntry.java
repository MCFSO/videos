package org.mcfso.videos.client.wall;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import org.mcfso.videos.player.VideoPlayer;
import org.mcfso.videos.player.VideoTexture;

/**
 * 一面视频墙的运行时实例：解码器 + 纹理 + 距离/音量/活跃状态，
 * 以及一份“哪些格子真的有方块”的掩码（视频只贴在真实方块面上）。
 */
public final class WallEntry implements AutoCloseable {
    private final WallSpec spec;
    private final VideoPlayer player;
    private final VideoTexture texture;

    private boolean[] mask;
    private int present;
    private long lastScan;
    private boolean scanned;

    private double distance = Double.MAX_VALUE;
    private float volume = -1f;
    private boolean active = true;

    WallEntry(WallSpec spec, VideoPlayer player, VideoTexture texture) {
        this.spec = spec;
        this.player = player;
        this.texture = texture;
        this.player.setVolume(0f);
        this.mask = new boolean[Math.max(1, spec.width() * spec.height())];
    }

    public WallSpec spec() {
        return spec;
    }

    public VideoPlayer player() {
        return player;
    }

    public VideoTexture texture() {
        return texture;
    }

    public boolean[] mask() {
        return mask;
    }

    public int present() {
        return present;
    }

    public double distance() {
        return distance;
    }

    /** 当前实际施加的音量（0~1，-1 表示还没设过） */
    public float appliedVolume() {
        return volume;
    }

    void setDistance(double distance) {
        this.distance = distance;
    }

    void applyVolume(float value) {
        if (Math.abs(value - volume) > 0.02f) {
            volume = value;
            player.setVolume(value);
        }
    }

    void setActive(boolean value) {
        if (active == value) {
            return;
        }
        active = value;
        player.setPaused(!value);
    }

    /** 重新扫描一遍：记录每个格子是不是完整方块（air / 非满方块都不贴视频） */
    void scan(Level level) {
        long now = System.currentTimeMillis();
        if (scanned && now - lastScan < 300L) {
            return;
        }
        scanned = true;
        lastScan = now;
        int width = spec.width();
        int height = spec.height();
        if (mask.length != width * height) {
            mask = new boolean[width * height];
        }
        int count = 0;
        for (int j = 0; j < height; j++) {
            for (int i = 0; i < width; i++) {
                BlockPos pos = WallRegistry.cellPos(spec, i, j);
                boolean solid = isScreenBlock(level, pos);
                mask[j * width + i] = solid;
                if (solid) {
                    count++;
                }
            }
        }
        present = count;
    }

    private static boolean isScreenBlock(Level level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return false;
        }
        var state = level.getBlockState(pos);
        return !state.isAir() && state.isSolidRender();
    }

    /** 渲染线程：把最新解码帧传给纹理；返回这次是否真的上传了新帧 */
    public boolean upload() {
        boolean uploaded = player.uploadTo(texture);
        texture.ensureRegistered();
        return uploaded;
    }

    @Override
    public void close() {
        player.close();
        texture.close();
    }
}
