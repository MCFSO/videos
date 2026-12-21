package org.mcfso.videos.client.gui;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import org.mcfso.videos.ExampleMod;
import org.mcfso.videos.client.MediaResolver;
import org.mcfso.videos.player.VideoPlayer;
import org.mcfso.videos.player.VideoTexture;

/**
 * 玩家 GUI 自己的预览解码器（静音、独立于墙上那台）。
 *
 * <p>打开/解析媒体在后台线程（http 直链可能要下载），解码器在客户端主线程接管；
 * 拖动进度条时用 {@link VideoPlayer#previewSeek(long)} 在暂停状态下一帧一帧地抽画面。</p>
 */
public final class GuiPreview {
    private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("videos", "gui_preview");
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "videos-gui-preview");
        thread.setDaemon(true);
        return thread;
    });

    private int generation;
    private boolean disposed;
    private boolean loading;
    private String error;
    private String source;
    private VideoPlayer player;
    private VideoTexture texture;

    public void open(String source, int maxWidth, boolean loop, long startMicros, boolean paused) {
        closePlayer();
        this.error = null;
        this.source = source;
        this.loading = true;
        final int myGeneration = ++generation;
        Minecraft minecraft = Minecraft.getInstance();
        CompletableFuture.supplyAsync(() -> {
            try {
                Path path = MediaResolver.resolve(source);
                return VideoPlayer.open(path.toString(), maxWidth, loop, false);
            } catch (Throwable t) {
                throw new CompletionException(t);
            }
        }, LOADER).whenComplete((opened, failure) -> {
            if (minecraft == null) {
                if (opened != null) {
                    opened.close();
                }
                return;
            }
            minecraft.execute(() -> accept(myGeneration, opened, failure, paused, startMicros));
        });
    }

    private void accept(int myGeneration, VideoPlayer opened, Throwable failure, boolean paused, long startMicros) {
        if (myGeneration != generation || disposed) {
            if (opened != null) {
                opened.close();
            }
            return;
        }
        loading = false;
        if (failure != null || opened == null) {
            error = describe(failure);
            return;
        }
        try {
            player = opened;
            texture = new VideoTexture(TEXTURE_ID, "videos:gui-preview", opened.width(), opened.height());
            opened.setPaused(paused);
            opened.seek(startMicros);
        } catch (Throwable t) {
            error = describe(t);
            closePlayer();
        }
    }

    private static String describe(Throwable failure) {
        if (failure == null) {
            return "未知错误";
        }
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    /** 渲染线程每帧调用：把最新解码帧传给纹理 */
    public void upload() {
        if (player == null || texture == null) {
            return;
        }
        player.uploadTo(texture);
        texture.ensureRegistered();
    }

    public void close() {
        disposed = true;
        generation++;
        loading = false;
        error = null;
        closePlayer();
    }

    private void closePlayer() {
        VideoTexture oldTexture = texture;
        VideoPlayer oldPlayer = player;
        texture = null;
        player = null;
        if (oldTexture != null) {
            try {
                oldTexture.close();
            } catch (Throwable t) {
                ExampleMod.LOGGER.debug("videos: 关闭预览纹理失败 {}", t.toString());
            }
        }
        if (oldPlayer != null) {
            try {
                oldPlayer.close();
            } catch (Throwable t) {
                ExampleMod.LOGGER.debug("videos: 关闭预览解码器失败 {}", t.toString());
            }
        }
    }

    public boolean isReady() {
        return player != null;
    }

    public boolean isLoading() {
        return loading;
    }

    public String error() {
        return error;
    }

    public String source() {
        return source;
    }

    public VideoPlayer player() {
        return player;
    }

    public VideoTexture texture() {
        return texture;
    }
}
