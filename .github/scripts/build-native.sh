#!/bin/sh
# 构建 JNI 解码 DLL（videos_ffmpeg.dll）和离线解码测试程序（test_decode.exe）。
#
# 产物：
#   common/src/main/resources/natives/windows-x64/videos_ffmpeg.dll  ← 会被打进 mod jar
#   build/natives/test_decode.exe                                    ← 不启动 MC 的解码验证工具
#
# 本地：FF_SRC=vendor/ffmpeg W64DEVKIT=D:/tools/w64devkit .github/scripts/build-native.sh
# CI  ：FF_SRC=vendor/ffmpeg .github/scripts/build-native.sh
set -e

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
FF=${FF_BUILD:-${FF_SRC:-$ROOT/vendor/ffmpeg}}

if [ -n "${W64DEVKIT:-}" ]; then
    export PATH="$W64DEVKIT/bin:$PATH"
fi

# JAVA_HOME 在 Windows 上可能是 C:\... 形式，转成 msys 路径给 gcc -I 用
JHI=${JAVA_HOME:-}
if [ -z "$JHI" ]; then
    echo "JAVA_HOME 没设置（需要 JDK 25 的 include/ 目录编 JNI）" >&2
    exit 1
fi
if command -v cygpath >/dev/null 2>&1; then
    JHI=$(cygpath -u "$JHI")
fi
JNI="$JHI/include"

OUT=$ROOT/common/src/main/resources/natives/windows-x64
TESTDIR=$ROOT/build/natives
mkdir -p "$OUT" "$TESTDIR"

FFLIBS="-L$FF/libavformat -L$FF/libavcodec -L$FF/libswscale -L$FF/libswresample -L$FF/libavutil"
FFORDER="-lavformat -lavcodec -lswscale -lswresample -lavutil"
SYSLIBS="-lws2_32 -lsecur32 -lbcrypt -lole32 -luuid -luser32 -lgdi32 -lm"

echo "=== DLL: videos_ffmpeg.dll ==="
gcc -O2 -shared -o "$OUT/videos_ffmpeg.dll" \
  "$ROOT/common/native/player.c" \
  "$ROOT/common/native/jni_bridge.c" \
  -I"$ROOT/common/native" \
  -I"$JNI" -I"$JNI/win32" \
  -I"$FF" \
  -static -static-libgcc \
  $FFLIBS $FFORDER $SYSLIBS

if command -v strip >/dev/null 2>&1; then
    strip "$OUT/videos_ffmpeg.dll" || true
fi
ls -la "$OUT/videos_ffmpeg.dll"

echo "=== TEST: test_decode.exe ==="
gcc -O2 -o "$TESTDIR/test_decode.exe" \
  "$ROOT/common/native/player.c" \
  "$ROOT/common/native/test_decode.c" \
  -I"$ROOT/common/native" \
  -I"$FF" \
  -static -static-libgcc \
  $FFLIBS $FFORDER $SYSLIBS
ls -la "$TESTDIR/test_decode.exe"

if command -v objdump >/dev/null 2>&1; then
  echo "=== 依赖的 DLL（应只有 KERNEL32 / msvcrt / bcrypt） ==="
  objdump -p "$OUT/videos_ffmpeg.dll" | grep -i "DLL Name" || true
  echo "=== 导出的 JNI 符号 ==="
  objdump -p "$OUT/videos_ffmpeg.dll" | grep -i "Java_org_mcfso" || echo "(none found)"
fi
echo "=== DONE ==="
