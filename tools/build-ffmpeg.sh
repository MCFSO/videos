#!/bin/sh
# 编译“精简版” FFmpeg 静态库（MinGW-w64 工具链，产出只依赖 msvcrt/KERNEL32/bcrypt 的 .a）。
#
# 用法：
#   FF_SRC=/path/to/ffmpeg W64DEVKIT=/path/to/w64devkit ./tools/build-ffmpeg.sh
#
# 默认值：
#   FF_SRC    = <项目根>/vendor/ffmpeg   （把 ffmpeg-snapshot.tar.bz2 解压到这里）
#   W64DEVKIT = D:/videos/tools/w64devkit
#
# 裁剪思路：只保留“播放视频”这条路 —— 解复用 + 解码 + 缩放 + 重采样，
# 关掉所有编码器/复用器/滤镜/网络/硬件加速/命令行程序，再用 --enable-small 压体积。
set -e

ROOT=$(cd "$(dirname "$0")/.." && pwd)
W64=${W64DEVKIT:-D:/videos/tools/w64devkit}
FF_SRC=${FF_SRC:-$ROOT/vendor/ffmpeg}
JOBS=${JOBS:-16}

export PATH="$W64/bin:$PATH"

if [ ! -x "$FF_SRC/configure" ]; then
    echo "找不到 $FF_SRC/configure，请先把 ffmpeg-snapshot.tar.bz2 解压到 $ROOT/vendor/ffmpeg" >&2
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
--enable-encoder=pcm_s16le
--enable-muxer=wav
--enable-swscale
--enable-swresample
--enable-w32threads
--extra-cflags=-O2
--extra-ldflags=-static
"

echo "=== CONFIGURE ($FF_SRC) ==="
./configure $CFG 2>&1 | tail -40

echo "=== MAKE ==="
make -j"$JOBS" 2>&1 | tail -25

echo "=== ARTIFACTS ==="
ls -la libavcodec/libavcodec.a libavformat/libavformat.a libavutil/libavutil.a \
       libswscale/libswscale.a libswresample/libswresample.a
echo "=== DONE ==="
