#!/bin/sh
# 编译“精简版” FFmpeg 静态库（只留“播放视频”这条路）。
#
# 本地（w64devkit）：
#   FF_SRC=vendor/ffmpeg W64DEVKIT=D:/tools/w64devkit .github/scripts/build-ffmpeg.sh
# CI（msys2 / mingw-w64，工具链在 PATH 上）：
#   FF_SRC=vendor/ffmpeg JOBS=4 .github/scripts/build-ffmpeg.sh
set -e

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
FF_SRC=${FF_SRC:-$ROOT/vendor/ffmpeg}
JOBS=${JOBS:-4}

if [ -n "${W64DEVKIT:-}" ]; then
    export PATH="$W64DEVKIT/bin:$PATH"
fi

if [ ! -x "$FF_SRC/configure" ]; then
    echo "找不到 $FF_SRC/configure —— 先把 ffmpeg-9.1.tar.xz 解压到 vendor/ffmpeg" >&2
    exit 1
fi

cd "$FF_SRC"

CFG="
--arch=x86_64
--target-os=mingw32
--disable-everything
--disable-autodetect
--disable-programs
--disable-doc
--disable-debug
--disable-avdevice
--disable-avfilter
--disable-network
--disable-encoders
--disable-muxers
--disable-filters
--disable-bsfs
--disable-hwaccels
--disable-indevs
--disable-outdevs
--enable-small
--enable-protocol=file
--enable-demuxer=mov,matroska,ogg,wav,flac,mp3,aac,avi,flv,mpegts,gif,image2,asf,mp4
--enable-decoder=aac,mp3,opus,vorbis,flac,ac3,eac3,alac,pcm_s16le,pcm_s16be,pcm_f32le,pcm_u8,h264,hevc,vp8,vp9,av1,mpeg4,mpeg2video,mjpeg,gif
--enable-parser=h264,hevc,av1,vp9,mpeg4video,mpegvideo,mjpeg,aac,aac_latm,opus,vorbis,flac,mpegaudio,gif
--enable-swscale
--enable-swresample
--enable-w32threads
--extra-cflags=-O2
--extra-ldflags=-static
"

if [ -f config.mak ]; then
    echo "=== 已有配置，跳过 configure ==="
else
    echo "=== CONFIGURE ($FF_SRC) ==="
    ./configure $CFG 2>&1 | tail -30
fi

echo "=== MAKE (-j$JOBS) ==="
make -j"$JOBS" 2>&1 | tail -20

echo "=== ARTIFACTS ==="
ls -la libavcodec/libavcodec.a libavformat/libavformat.a libavutil/libavutil.a \
       libswscale/libswscale.a libswresample/libswresample.a
echo "=== DONE ==="
