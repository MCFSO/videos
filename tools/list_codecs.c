/*
 * 打印这一份“精简 FFmpeg”实际编进去的解码器 / 解复用器 / 协议。
 * 用来核对裁剪结果，也是 README 里那张清单的来源。
 */
#include <stdio.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>

int main(void) {
    const AVCodec *c;
    void *it = NULL;
    printf("decoders:");
    while ((c = av_codec_iterate(&it))) {
        if (av_codec_is_decoder(c)) {
            printf(" %s", c->name);
        }
    }
    printf("\n");

    const AVInputFormat *f;
    void *it2 = NULL;
    printf("demuxers:");
    while ((f = av_demuxer_iterate(&it2))) {
        printf(" %s", f->name);
    }
    printf("\n");

    const char *p;
    void *it3 = NULL;
    printf("protocols:");
    while ((p = avio_enum_protocols(&it3, 0))) {
        printf(" %s", p);
    }
    printf("\n");
    return 0;
}
