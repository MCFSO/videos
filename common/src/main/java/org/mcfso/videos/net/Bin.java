package org.mcfso.videos.net;

import java.io.ByteArrayOutputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * 极简二进制读写：varint / zigzag / UTF-8 字符串 / Deflate。
 *
 * <p>视频墙同步包要尽量小：坐标用 zigzag varint（±1 格 = 1 字节），
 * 字符串走“字符串表 + 索引”，整体再按需 Deflate（默认 level 1，速度优先）。</p>
 */
public final class Bin {
    private Bin() {
    }

    /* ----------------------------- 写 ----------------------------- */

    public static final class Writer {
        private final ByteArrayOutputStream out;

        public Writer() {
            this(256);
        }

        public Writer(int expected) {
            this.out = new ByteArrayOutputStream(expected);
        }

        public Writer u8(int value) {
            out.write(value & 0xFF);
            return this;
        }

        public Writer varint(int value) {
            int v = value;
            while ((v & ~0x7F) != 0) {
                out.write((v & 0x7F) | 0x80);
                v >>>= 7;
            }
            out.write(v);
            return this;
        }

        public Writer zigzag(int value) {
            return varint((value << 1) ^ (value >> 31));
        }

        public Writer i64(long value) {
            for (int i = 7; i >= 0; i--) {
                out.write((int) (value >>> (i * 8)) & 0xFF);
            }
            return this;
        }

        public Writer str(String value) {
            if (value == null) {
                return varint(0);
            }
            byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            varint(bytes.length);
            out.write(bytes, 0, bytes.length);
            return this;
        }

        public Writer bytes(byte[] data) {
            out.write(data, 0, data.length);
            return this;
        }

        public int size() {
            return out.size();
        }

        public byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    /* ----------------------------- 读 ----------------------------- */

    public static final class Reader {
        private final byte[] data;
        private int pos;

        public Reader(byte[] data) {
            this.data = data;
        }

        public boolean hasMore() {
            return pos < data.length;
        }

        public int remaining() {
            return data.length - pos;
        }

        public int u8() {
            if (pos >= data.length) {
                throw new IllegalStateException("包被截断");
            }
            return data[pos++] & 0xFF;
        }

        public int varint() {
            int value = 0;
            int shift = 0;
            while (true) {
                int b = u8();
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return value;
                }
                shift += 7;
                if (shift > 35) {
                    throw new IllegalStateException("varint 过长");
                }
            }
        }

        public int zigzag() {
            int raw = varint();
            return (raw >>> 1) ^ -(raw & 1);
        }

        public long i64() {
            long value = 0;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (u8() & 0xFFL);
            }
            return value;
        }

        public String str() {
            int len = varint();
            if (len < 0 || pos + len > data.length) {
                throw new IllegalStateException("字符串越界");
            }
            String value = new String(data, pos, len, java.nio.charset.StandardCharsets.UTF_8);
            pos += len;
            return value;
        }

        public byte[] bytes(int len) {
            if (len < 0 || pos + len > data.length) {
                throw new IllegalStateException("字节段越界");
            }
            byte[] copy = new byte[len];
            System.arraycopy(data, pos, copy, 0, len);
            pos += len;
            return copy;
        }
    }

    /* --------------------------- 压缩 --------------------------- */

    public static byte[] deflate(byte[] input) {
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(32, input.length / 2));
            byte[] chunk = new byte[4096];
            while (!deflater.finished()) {
                int n = deflater.deflate(chunk);
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    public static byte[] inflate(byte[] input, int maxSize) {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(input);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(32, input.length * 2));
            byte[] chunk = new byte[4096];
            while (!inflater.finished()) {
                int n = inflater.inflate(chunk);
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        break;
                    }
                }
                out.write(chunk, 0, n);
                if (out.size() > maxSize) {
                    throw new IllegalStateException("解压后超过上限 " + maxSize);
                }
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IllegalStateException("Deflate 数据损坏", e);
        } finally {
            inflater.end();
        }
    }
}
