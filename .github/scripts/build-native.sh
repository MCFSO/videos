#!/bin/sh
# 构建 JNI 解码动态库 + 离线解码测试程序。支持 Windows(MinGW) / Linux / macOS。
#
# 产物（按平台落进 jar 要用的目录）：
#   common/src/main/resources/natives/windows-x64/videos_ffmpeg.dll
#   common/src/main/resources/natives/linux-x64/libvideos_ffmpeg.so
#   common/src/main/resources/natives/linux-arm64/libvideos_ffmpeg.so
#   common/src/main/resources/natives/macos-x64/libvideos_ffmpeg.dylib
#   common/src/main/resources/natives/macos-arm64/libvideos_ffmpeg.dylib
#   build/natives/test_decode（不启动 MC 的解码验证工具）
#
# 环境变量：
#   FF_SRC / FF_BUILD   FFmpeg 源码目录（含编好的 .a）
#   JAVA_HOME           JDK（要 include/jni.h）
#   TARGET              可选，覆盖平台标识（默认按 uname 推断）
set -e

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
FF=${FF_BUILD:-${FF_SRC:-$ROOT/vendor/ffmpeg}}

if [ -n "${W64DEVKIT:-}" ]; then
    export PATH="$W64DEVKIT/bin:$PATH"
fi

if [ -z "${JAVA_HOME:-}" ]; then
    echo "JAVA_HOME 没设置（需要 JDK 的 include/ 目录编 JNI）" >&2
    exit 1
fi
JHI=$JAVA_HOME
if command -v cygpath >/dev/null 2>&1; then
    JHI=$(cygpath -u "$JHI")
fi
JNI="$JHI/include"

UNAME=$(uname -s)
MACHINE=$(uname -m)
case "$MACHINE" in
    x86_64|amd64) BITS=x64 ;;
    arm64|aarch64) BITS=arm64 ;;
    *) echo "不认识的架构: $MACHINE" >&2; exit 1 ;;
esac

case "$UNAME" in
    MINGW*|MSYS*|CYGWIN*|Windows*|Windows_NT*)
        DEFAULT_TARGET="windows-$BITS"
        LIBFILE="videos_ffmpeg.dll"
        SHARED="-shared -static -static-libgcc"
        SYSLIBS="-lws2_32 -lsecur32 -lbcrypt -lole32 -luuid -luser32 -lgdi32 -lm"
        EXE=".exe"
        JNI_OS="win32"
        ;;
    Linux)
        DEFAULT_TARGET="linux-$BITS"
        LIBFILE="libvideos_ffmpeg.so"
        # -Bsymbolic：FFmpeg 的 x86/neon 汇编对象不是 PIC，绑成本地符号才能链进 .so
        SHARED="-shared -fPIC -Wl,-Bsymbolic"
        SYSLIBS="-lm -lpthread -ldl"
        EXE=""
        JNI_OS="linux"
        ;;
    Darwin)
        DEFAULT_TARGET="macos-$BITS"
        LIBFILE="libvideos_ffmpeg.dylib"
        SHARED="-dynamiclib -fPIC -Wl,-undefined,dynamic_lookup"
        SYSLIBS="-lm -lpthread"
        EXE=""
        JNI_OS="darwin"
        ;;
    *)
        echo "不认识的平台: $UNAME" >&2
        exit 1
        ;;
esac

TARGET=${TARGET:-$DEFAULT_TARGET}
OUT=$ROOT/common/src/main/resources/natives/$TARGET
TESTDIR=$ROOT/build/natives
mkdir -p "$OUT" "$TESTDIR"

FFLIBS="-L$FF/libavformat -L$FF/libavcodec -L$FF/libswscale -L$FF/libswresample -L$FF/libavutil"
FFORDER="-lavformat -lavcodec -lswscale -lswresample -lavutil"

echo "=== $TARGET: $LIBFILE ==="
# JAVA_HOME 里可能有空格（"C:/Program Files/..."），所以 -I 直接内联加引号
# shellcheck disable=SC2086
${CC:-gcc} -O2 -fPIC \
  -I"$ROOT/common/native" -I"$JNI" -I"$JNI/$JNI_OS" -I"$FF" \
  $SHARED -o "$OUT/$LIBFILE" \
  "$ROOT/common/native/player.c" \
  "$ROOT/common/native/jni_bridge.c" \
  $FFLIBS $FFORDER $SYSLIBS

if [ "$UNAME" = "Darwin" ] && command -v install_name_tool >/dev/null 2>&1; then
    install_name_tool -id "@rpath/$LIBFILE" "$OUT/$LIBFILE" || true
fi

if command -v strip >/dev/null 2>&1; then
    strip "$OUT/$LIBFILE" 2>/dev/null || true
fi
ls -la "$OUT/$LIBFILE"

echo "=== TEST: test_decode ==="
# shellcheck disable=SC2086
${CC:-gcc} -O2 -o "$TESTDIR/test_decode$EXE" \
  "$ROOT/common/native/player.c" \
  "$ROOT/common/native/test_decode.c" \
  -I"$ROOT/common/native" -I"$FF" \
  $FFLIBS $FFORDER $SYSLIBS
ls -la "$TESTDIR/test_decode$EXE"

if command -v objdump >/dev/null 2>&1; then
    echo "=== 导出的 JNI 符号 ==="
    (objdump -T "$OUT/$LIBFILE" 2>/dev/null || objdump -p "$OUT/$LIBFILE" 2>/dev/null) \
      | grep -i "Java_org_mcfso" || echo "(none found)"
fi
echo "=== DONE ($TARGET) ==="
