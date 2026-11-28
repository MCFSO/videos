/*
 * 本地验证工具：不启动 Minecraft，直接验证精简版 FFmpeg 的解码链路。
 *
 *   test_decode.exe <file> <out.ppm> [frames] [maxWidth]
 *
 * 打印媒体信息、解码指定帧数、把最后一帧写成 PPM，并统计音频 PCM 字节数。
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "player.h"

int main(int argc, char **argv) {
    if (argc < 3) {
        printf("usage: %s <file> <out.ppm> [frames] [maxWidth]\n", argv[0]);
        return 2;
    }
    const char *path = argv[1];
    const char *out = argv[2];
    int frames = argc > 3 ? atoi(argv[3]) : 10;
    int maxw = argc > 4 ? atoi(argv[4]) : 1280;

    printf("%s\n", vp_version());

    VideoPlayer *v = vp_open(path, VP_KIND_VIDEO, maxw);
    if (!v) {
        printf("open video failed: %s\n", vp_last_error());
        return 1;
    }
    VideoInfo info;
    vp_info(v, &info);
    printf("video: out=%dx%d src=%dx%d fps=%.3f dur=%.2fs has_audio=%d\n",
           info.width, info.height, info.src_width, info.src_height, info.fps,
           info.duration_us / 1e6, info.has_audio);

    size_t bufsize = (size_t)info.width * info.height * 4;
    unsigned char *buf = (unsigned char *)malloc(bufsize);
    int count = 0;
    int64_t last_pts = 0;
    for (int i = 0; i < frames; i++) {
        int64_t pts = 0;
        int w = 0, h = 0;
        int r = vp_next_frame(v, buf, info.width * 4, &pts, &w, &h);
        if (r <= 0) {
            printf("frame %d -> %d (eof/err: %s)\n", i, r, vp_last_error());
            break;
        }
        last_pts = pts;
        count++;
    }
    printf("decoded %d frames, last pts=%.3fs\n", count, last_pts / 1e6);

    if (count > 0) {
        FILE *f = fopen(out, "wb");
        if (!f) {
            printf("cannot write %s\n", out);
        } else {
            fprintf(f, "P6\n%d %d\n255\n", info.width, info.height);
            for (int y = 0; y < info.height; y++) {
                for (int x = 0; x < info.width; x++) {
                    unsigned char px[3];
                    memcpy(px, buf + (size_t)y * info.width * 4 + (size_t)x * 4, 3);
                    fwrite(px, 1, 3, f);
                }
            }
            fclose(f);
            printf("wrote %s\n", out);
        }
    }
    vp_close(v);

    VideoPlayer *a = vp_open(path, VP_KIND_AUDIO, 0);
    if (!a) {
        printf("audio: none (%s)\n", vp_last_error());
    } else {
        static unsigned char pcm[8192];
        long long total = 0;
        int chunks = 0;
        for (;;) {
            int n = vp_read_audio(a, pcm, sizeof(pcm));
            if (n <= 0) break;
            total += n;
            chunks++;
            if (total > 48000 * 2 * 2 * 3) break;  /* 只取前 3 秒 */
        }
        printf("audio: read %lld bytes in %d chunks (%.2fs @48k stereo)\n",
               total, chunks, total / (48000.0 * 2 * 2));
        vp_close(a);
    }
    return count > 0 ? 0 : 1;
}
