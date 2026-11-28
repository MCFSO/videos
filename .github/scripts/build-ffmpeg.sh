#!/bin/sh
# 编译“精简版” FFmpeg 静态库（只留“播放视频”这条路）。
# 支持 Windows(MinGW) / Linux / macOS，CI 用 matrix 每个平台跑一遍。
#
#   FF_SRC=vendor/ffmpeg JOBS=4 .github/scripts/build-ffmpeg.sh
#
# 环境变量：
#   FF_SRC      FFmpeg 源码目录（默认 vendor/ffmpeg）
#   JOBS        并行度（默认 4）
#   W64DEVKIT   Windows 本地开发时的 w64devkit 目录（可选，CI 不需要）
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

# 平台相关的 configure 参数
UNAME=$(uname -s)
case "$UNAME" in
    MINGW*|MSYS*|CYGWIN*|Windows*|Windows_NT*)
        PLATFORM_FLAGS="--target-os=mingw32 --enable-w32threads --extra-ldflags=-static"
        OPT_CFLAGS="-O2"
        ;;
    Linux)
        PLATFORM_FLAGS="--enable-pthreads --enable-pic"
        OPT_CFLAGS="-O2 -fPIC"
        ;;
    Darwin)
        PLATFORM_FLAGS="--enable-pthreads --enable-pic --disable-xlib"
        OPT_CFLAGS="-O2 -fPIC"
        ;;
    *)
        echo "不认识的平台: $UNAME" >&2
        exit 1
        ;;
esac

CFG="
--arch=x86_64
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
--extra-cflags="$OPT_CFLAGS"
"

case "$(uname -m)" in
    x86_64|amd64)
        CFG="$CFG --arch=x86_64"
        ;;
    arm64|aarch64)
        CFG="$CFG --arch=aarch64"
        ;;
esac

# 每次都重新 configure：缓存恢复出来的 config.mak 可能记着上一台机器的绝对路径，
# 复用它会让 Makefile 指向不存在的 SRC_PATH（make: No rule to make target `/fftools/Makefile'）。
echo "=== CONFIGURE ($FF_SRC) ==="
    eval ./configure $CFG $PLATFORM_FLAGS 2>&1 | tail -30

echo "=== MAKE (-j$JOBS) ==="
make -j"$JOBS" 2>&1 | tail -20

echo "=== ARTIFACTS ==="
ls -la libavcodec/libavcodec.a libavformat/libavformat.a libavutil/libavutil.a \
       libswscale/libswscale.a libswresample/libswresample.a
echo "=== DONE ==="
