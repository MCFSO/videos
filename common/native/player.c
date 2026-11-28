/*
 * videos - 精简 FFmpeg 解码核心实现。
 *
 * 设计要点：
 *  - 每个句柄只服务一条流（视频或音频），由 Java 侧的两个线程分别驱动，
 *    因此解码路径里没有任何锁。
 *  - 视频统一去交错并 sws_scale 成 AV_PIX_FMT_RGBA，直接写进调用方提供的
 *    缓冲区（Minecraft 的 NativeImage 内存），零中间拷贝。
 *  - 音频统一 swr_convert 成 S16LE / 48kHz / 立体声，喂给 Java Sound。
 */
#include "player.h"

#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/imgutils.h>
#include <libavutil/opt.h>
#include <libavutil/samplefmt.h>
#include <libswresample/swresample.h>
#include <libswscale/swscale.h>

struct VideoPlayer {
    AVFormatContext *fmt;
    AVCodecContext *dec;
    struct SwsContext *sws;
    struct SwrContext *swr;
    AVPacket *pkt;
    AVFrame *frame;

    int kind;
    int stream;
    int width, height;
    int src_width, src_height;
    int64_t duration_us;
    double fps;
    int has_video, has_audio;

    uint8_t *abuf;
    int abuf_cap;
    int abuf_len;
    int abuf_pos;

    int64_t last_pts_us;
    /* 拖动进度条后要丢弃到目标时间点之前的帧（FFmpeg 的 seek 落在前一个关键帧上） */
    int64_t seek_target_us;
    int seeking;
    char err[512];
};

static char g_last_error[512] = "";

static void set_error(VideoPlayer *p, const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(g_last_error, sizeof(g_last_error), fmt, ap);
    va_end(ap);
    if (p) {
        memcpy(p->err, g_last_error, sizeof(p->err));
    }
}

static void set_av_error(VideoPlayer *p, int code, const char *what) {
    char buf[256];
    av_strerror(code, buf, sizeof(buf));
    set_error(p, "%s: %s", what, buf);
}

const char *vp_last_error(void) {
    return g_last_error;
}

const char *vp_version(void) {
    static char ver[256];
    if (ver[0] == 0) {
        snprintf(ver, sizeof(ver), "FFmpeg libavcodec %u.%u.%u / libavformat %u.%u.%u (%s)",
                 avcodec_version() >> 16, (avcodec_version() >> 8) & 0xFF, avcodec_version() & 0xFF,
                 avformat_version() >> 16, (avformat_version() >> 8) & 0xFF, avformat_version() & 0xFF,
                 av_version_info());
    }
    return ver;
}

static int open_decoder(VideoPlayer *p, int stream_index) {
    AVStream *st = p->fmt->streams[stream_index];
    const AVCodec *codec = avcodec_find_decoder(st->codecpar->codec_id);
    if (!codec) {
        set_error(p, "no decoder for codec id %d", (int)st->codecpar->codec_id);
        return -1;
    }
    p->dec = avcodec_alloc_context3(codec);
    if (!p->dec) {
        set_error(p, "avcodec_alloc_context3 failed");
        return -1;
    }
    int ret = avcodec_parameters_to_context(p->dec, st->codecpar);
    if (ret < 0) {
        set_av_error(p, ret, "avcodec_parameters_to_context");
        return -1;
    }
    /* 片内多线程：不引入帧级延迟，拖动进度条时响应更快 */
    p->dec->thread_count = 0;
    p->dec->thread_type = FF_THREAD_SLICE;
    p->dec->pkt_timebase = st->time_base;
    ret = avcodec_open2(p->dec, codec, NULL);
    if (ret < 0) {
        set_av_error(p, ret, "avcodec_open2");
        return -1;
    }
    p->stream = stream_index;
    return 0;
}

VideoPlayer *vp_open(const char *path, int kind, int max_width) {
    g_last_error[0] = 0;
    VideoPlayer *p = (VideoPlayer *)av_mallocz(sizeof(VideoPlayer));
    if (!p) {
        set_error(NULL, "out of memory");
        return NULL;
    }
    p->kind = kind;
    p->stream = -1;
    p->abuf_cap = 0;

    int ret = avformat_open_input(&p->fmt, path, NULL, NULL);
    if (ret < 0) {
        set_av_error(p, ret, "avformat_open_input");
        vp_close(p);
        return NULL;
    }
    ret = avformat_find_stream_info(p->fmt, NULL);
    if (ret < 0) {
        set_av_error(p, ret, "avformat_find_stream_info");
        vp_close(p);
        return NULL;
    }

    p->pkt = av_packet_alloc();
    p->frame = av_frame_alloc();

    int vstream = av_find_best_stream(p->fmt, AVMEDIA_TYPE_VIDEO, -1, -1, NULL, 0);
    int astream = av_find_best_stream(p->fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    p->has_video = vstream >= 0;
    p->has_audio = astream >= 0;
    p->duration_us = p->fmt->duration > 0 ? p->fmt->duration : 0;

    if (kind == VP_KIND_VIDEO) {
        if (vstream < 0) {
            set_error(p, "file has no video stream");
            vp_close(p);
            return NULL;
        }
        if (open_decoder(p, vstream) < 0) {
            vp_close(p);
            return NULL;
        }
        p->src_width = p->dec->width;
        p->src_height = p->dec->height;
        int dw = p->src_width, dh = p->src_height;
        if (max_width > 0 && dw > max_width) {
            dh = (int)((int64_t)p->src_height * max_width / p->src_width);
            dw = max_width;
        }
        if (dw < 2) dw = 2;
        if (dh < 2) dh = 2;
        dw &= ~1;
        dh &= ~1;
        p->width = dw;
        p->height = dh;
        p->sws = sws_getContext(p->src_width, p->src_height, p->dec->pix_fmt,
                                p->width, p->height, AV_PIX_FMT_RGBA,
                                SWS_BILINEAR, NULL, NULL, NULL);
        if (!p->sws) {
            set_error(p, "sws_getContext failed (%dx%d -> %dx%d)",
                      p->src_width, p->src_height, p->width, p->height);
            vp_close(p);
            return NULL;
        }
        AVRational fr = av_guess_frame_rate(p->fmt, p->fmt->streams[vstream], NULL);
        p->fps = (fr.num > 0 && fr.den > 0) ? av_q2d(fr) : 0.0;
    } else {
        if (astream < 0) {
            set_error(p, "file has no audio stream");
            vp_close(p);
            return NULL;
        }
        if (open_decoder(p, astream) < 0) {
            vp_close(p);
            return NULL;
        }
        AVChannelLayout in_layout;
        if (p->dec->ch_layout.nb_channels > 0) {
            av_channel_layout_copy(&in_layout, &p->dec->ch_layout);
        } else {
            av_channel_layout_default(&in_layout, 2);
        }
        AVChannelLayout out_layout;
        av_channel_layout_default(&out_layout, VP_AUDIO_CHANNELS);
        ret = swr_alloc_set_opts2(&p->swr, &out_layout, AV_SAMPLE_FMT_S16, VP_AUDIO_RATE,
                                  &in_layout, p->dec->sample_fmt, p->dec->sample_rate, 0, NULL);
        av_channel_layout_uninit(&in_layout);
        av_channel_layout_uninit(&out_layout);
        if (ret < 0 || !p->swr) {
            set_error(p, "swr_alloc_set_opts2 failed");
            vp_close(p);
            return NULL;
        }
        ret = swr_init(p->swr);
        if (ret < 0) {
            set_av_error(p, ret, "swr_init");
            vp_close(p);
            return NULL;
        }
    }
    return p;
}

void vp_close(VideoPlayer *p) {
    if (!p) return;
    if (p->sws) sws_freeContext(p->sws);
    if (p->swr) swr_free(&p->swr);
    if (p->frame) av_frame_free(&p->frame);
    if (p->pkt) av_packet_free(&p->pkt);
    if (p->dec) avcodec_free_context(&p->dec);
    if (p->fmt) avformat_close_input(&p->fmt);
    av_freep(&p->abuf);
    av_free(p);
}

int vp_info(VideoPlayer *p, VideoInfo *out) {
    if (!p || !out) return -1;
    memset(out, 0, sizeof(*out));
    out->width = p->width;
    out->height = p->height;
    out->src_width = p->src_width;
    out->src_height = p->src_height;
    out->duration_us = p->duration_us;
    out->fps = p->fps;
    out->has_video = p->has_video;
    out->has_audio = p->has_audio;
    out->sample_rate = VP_AUDIO_RATE;
    out->channels = VP_AUDIO_CHANNELS;
    return 0;
}

/* 给解码器喂一个包，返回 1=喂了包，0=流结束（已送 NULL），-1=错误 */
static int feed_packet(VideoPlayer *p) {
    while (av_read_frame(p->fmt, p->pkt) >= 0) {
        if (p->pkt->stream_index == p->stream) {
            int ret = avcodec_send_packet(p->dec, p->pkt);
            av_packet_unref(p->pkt);
            if (ret < 0 && ret != AVERROR(EAGAIN)) {
                set_av_error(p, ret, "avcodec_send_packet");
                return -1;
            }
            return 1;
        }
        av_packet_unref(p->pkt);
    }
    int ret = avcodec_send_packet(p->dec, NULL);
    if (ret < 0 && ret != AVERROR_EOF) {
        set_av_error(p, ret, "avcodec_send_packet(flush)");
        return -1;
    }
    return 0;
}

int vp_next_frame(VideoPlayer *p, uint8_t *dst, int stride,
                  int64_t *pts_us, int *out_w, int *out_h) {
    if (!p || p->kind != VP_KIND_VIDEO) {
        set_error(p, "vp_next_frame on non-video handle");
        return -1;
    }
    for (;;) {
        int ret = avcodec_receive_frame(p->dec, p->frame);
        if (ret == 0) {
            int64_t ts = p->frame->best_effort_timestamp;
            if (ts == AV_NOPTS_VALUE) ts = p->frame->pts;
            int64_t us = 0;
            if (ts != AV_NOPTS_VALUE) {
                us = av_rescale_q(ts, p->fmt->streams[p->stream]->time_base, AV_TIME_BASE_Q);
            }
            if (p->seeking) {
                if (us + 1000 < p->seek_target_us) {
                    /* 关键帧落在目标之前，丢掉这些前导帧 */
                    av_frame_unref(p->frame);
                    continue;
                }
                p->seeking = 0;
            }

            uint8_t *planes[4] = { dst, NULL, NULL, NULL };
            int strides[4] = { stride, 0, 0, 0 };
            sws_scale(p->sws, (const uint8_t *const *)p->frame->data, p->frame->linesize,
                      0, p->frame->height, planes, strides);

            p->last_pts_us = us;
            if (pts_us) *pts_us = us;
            if (out_w) *out_w = p->width;
            if (out_h) *out_h = p->height;
            av_frame_unref(p->frame);
            return 1;
        }
        if (ret == AVERROR_EOF) {
            return 0;
        }
        if (ret != AVERROR(EAGAIN)) {
            set_av_error(p, ret, "avcodec_receive_frame");
            return -1;
        }
        int fed = feed_packet(p);
        if (fed < 0) return -1;
    }
}

static int audio_convert(AVFrame *frame, VideoPlayer *p) {
    int64_t delay = swr_get_delay(p->swr, p->dec->sample_rate);
    int out_samples = (int)av_rescale_rnd(delay + frame->nb_samples, VP_AUDIO_RATE,
                                          p->dec->sample_rate, AV_ROUND_UP);
    int need = out_samples * VP_AUDIO_CHANNELS * 2;
    if (need > p->abuf_cap) {
        uint8_t *nb = (uint8_t *)av_realloc(p->abuf, need);
        if (!nb) {
            set_error(p, "out of memory for audio buffer");
            return -1;
        }
        p->abuf = nb;
        p->abuf_cap = need;
    }
    uint8_t *out[1] = { p->abuf };
    int got = swr_convert(p->swr, out, out_samples,
                          (const uint8_t **)frame->extended_data, frame->nb_samples);
    if (got < 0) {
        set_av_error(p, got, "swr_convert");
        return -1;
    }
    p->abuf_len = got * VP_AUDIO_CHANNELS * 2;
    p->abuf_pos = 0;
    return 0;
}

int vp_read_audio(VideoPlayer *p, uint8_t *dst, int max_bytes) {
    if (!p || p->kind != VP_KIND_AUDIO) {
        set_error(p, "vp_read_audio on non-audio handle");
        return -1;
    }
    int total = 0;
    for (;;) {
        if (p->abuf_pos < p->abuf_len) {
            int n = p->abuf_len - p->abuf_pos;
            if (n > max_bytes - total) n = max_bytes - total;
            memcpy(dst + total, p->abuf + p->abuf_pos, (size_t)n);
            p->abuf_pos += n;
            total += n;
            if (total >= max_bytes) return total;
            continue;
        }
        int ret = avcodec_receive_frame(p->dec, p->frame);
        if (ret == 0) {
            if (p->seeking) {
                int64_t ts = p->frame->best_effort_timestamp;
                if (ts == AV_NOPTS_VALUE) ts = p->frame->pts;
                int64_t us = 0;
                if (ts != AV_NOPTS_VALUE) {
                    us = av_rescale_q(ts, p->fmt->streams[p->stream]->time_base, AV_TIME_BASE_Q);
                }
                if (us + 2000 < p->seek_target_us) {
                    av_frame_unref(p->frame);
                    continue;
                }
                p->seeking = 0;
            }
            if (audio_convert(p->frame, p) < 0) {
                av_frame_unref(p->frame);
                return -1;
            }
            av_frame_unref(p->frame);
            continue;
        }
        if (ret == AVERROR_EOF) {
            return total;
        }
        if (ret != AVERROR(EAGAIN)) {
            set_av_error(p, ret, "avcodec_receive_frame(audio)");
            return -1;
        }
        int fed = feed_packet(p);
        if (fed < 0) return -1;
    }
}

void vp_seek(VideoPlayer *p, int64_t pts_us) {
    if (!p) return;
    int ret = avformat_seek_file(p->fmt, -1, INT64_MIN, pts_us, INT64_MAX, AVSEEK_FLAG_BACKWARD);
    if (ret < 0) {
        set_av_error(p, ret, "avformat_seek_file");
        return;
    }
    if (p->dec) avcodec_flush_buffers(p->dec);
    if (p->swr) {
        /* 丢掉重采样器里残留的旧数据 */
        swr_convert(p->swr, NULL, 0, NULL, 0);
    }
    p->abuf_len = 0;
    p->abuf_pos = 0;
    p->last_pts_us = pts_us;
    p->seek_target_us = pts_us > 0 ? pts_us : 0;
    p->seeking = 1;
}
