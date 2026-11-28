/*
 * videos - minimal FFmpeg based decoder core.
 *
 * 只做两件事：把视频流解码成 RGBA8888，把音频流解码成 S16/48kHz/立体声。
 * 视频句柄与音频句柄互相独立（各自持有自己的解复用器），
 * 这样 Java 侧可以用两个线程分别驱动，互不阻塞。
 */
#ifndef VIDEOS_PLAYER_H
#define VIDEOS_PLAYER_H

#include <stdint.h>

#define VP_KIND_VIDEO 1
#define VP_KIND_AUDIO 2

/* swr 输出固定参数 */
#define VP_AUDIO_RATE 48000
#define VP_AUDIO_CHANNELS 2

typedef struct VideoPlayer VideoPlayer;

typedef struct VideoInfo {
    int width;          /* 输出（缩放后）宽 */
    int height;         /* 输出（缩放后）高 */
    int src_width;      /* 原始宽 */
    int src_height;     /* 原始高 */
    int64_t duration_us;
    double fps;
    int has_video;
    int has_audio;
    int sample_rate;    /* 输出采样率，固定 VP_AUDIO_RATE */
    int channels;       /* 输出声道数，固定 VP_AUDIO_CHANNELS */
} VideoInfo;

/* 打开媒体文件。kind = VP_KIND_VIDEO / VP_KIND_AUDIO。
 * max_width > 0 时视频按比例缩小到不超过该宽度。失败返回 NULL。 */
VideoPlayer *vp_open(const char *path, int kind, int max_width);

void vp_close(VideoPlayer *p);

/* 填充媒体信息，返回 0 成功 */
int vp_info(VideoPlayer *p, VideoInfo *out);

/* 解码下一帧视频到 dst（RGBA8888，stride 字节行距）。
 * 返回 1=解出一帧，0=文件结束，-1=错误。 */
int vp_next_frame(VideoPlayer *p, uint8_t *dst, int stride,
                  int64_t *pts_us, int *out_w, int *out_h);

/* 读取最多 max_bytes 字节的 PCM（S16LE 交错立体声 48kHz）。
 * 返回实际字节数（0 = 结束），-1 = 错误。 */
int vp_read_audio(VideoPlayer *p, uint8_t *dst, int max_bytes);

/* 跳到指定时间点（微秒） */
void vp_seek(VideoPlayer *p, int64_t pts_us);

/* 最近一次错误信息 */
const char *vp_last_error(void);

/* libavcodec / libavformat 版本串 */
const char *vp_version(void);

#endif /* VIDEOS_PLAYER_H */
