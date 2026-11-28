#!/bin/sh
# 构建 JNI 解码 DLL（videos_ffmpeg.dll）与本地解码测试程序（test_decode.exe）。
#
# 用法：
#   FF_SRC=/path/to/ffmpeg W64DEVKIT=/path/to/w64devkit JAVA_HOME=/path/to/jdk25 ./tools/build-native.sh
#
# 产物：
#   common/src/main/resources/natives/windows-x64/videos_ffmpeg.dll   （会被打进 mod jar）
#   build/natives/test_decode.exe                                     （不启动 MC 的解码验证工具）
set -e

ROOT=$(cd "$(dirname "$0")/.." && pwd)
W64=${W64DEVKIT:-D:/videos/tools/w64devkit}
FF=${FF_BUILD:-${FF_SRC:-$ROOT/vendor/ffmpeg}}
JAVA_HOME_DIR=${JAVA_HOME:-C:/Program Files/Microsoft/jdk-25.0.3.9-hotspot}
JNI="$JAVA_HOME_DIR/include"
OUT=$ROOT/common/src/main/resources/natives/windows-x64
TESTDIR=$ROOT/build/natives

export PATH="$W64/bin:$PATH"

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

strip "$OUT/videos_ffmpeg.dll"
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

echo "=== 依赖检查（应只有 KERNEL32 / msvcrt / bcrypt） ==="
objdump -p "$OUT/videos_ffmpeg.dll" | grep -i "DLL Name" || true
echo "=== 导出的 JNI 符号 ==="
objdump -p "$OUT/videos_ffmpeg.dll" | grep -i "Java_org_mcfso" || echo "(none found)"
echo "=== DONE ==="
