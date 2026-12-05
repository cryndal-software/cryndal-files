/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/**
 * Small QR code encoder (byte mode, error correction level M, versions 1-10).
 * Enough for a share link like "http://192.168.0.5:8090". No external library.
 */
public final class QrCode {

    public static final class Matrix {
        public final boolean[][] modules; // [row][col], true = dark
        public final int size;
        Matrix(int size) {
            this.size = size;
            modules = new boolean[size][size];
        }
        public boolean get(int x, int y) { return modules[y][x]; }
    }

    private static final int ECL_M = 0; // format bits for level M

    // Level M block structure: {ecCodewordsPerBlock, count1, dataCw1, count2, dataCw2}
    private static final int[][] BLOCKS_M = {
        {10, 1, 16, 0, 0},   // v1
        {16, 1, 28, 0, 0},   // v2
        {26, 1, 44, 0, 0},   // v3
        {18, 2, 32, 0, 0},   // v4
        {24, 2, 43, 0, 0},   // v5
        {16, 4, 27, 0, 0},   // v6
        {18, 4, 31, 0, 0},   // v7
        {22, 2, 38, 2, 39},  // v8
        {22, 3, 36, 2, 37},  // v9
        {26, 4, 43, 1, 44},  // v10
    };

    private static final int[][] ALIGN = {
        {},                 // v1
        {6, 18},
        {6, 22},
        {6, 26},
        {6, 30},
        {6, 34},
        {6, 22, 38},
        {6, 24, 42},
        {6, 26, 46},
        {6, 28, 50},
    };

    private QrCode() {}

    /** Returns null when the text is too long for version 10 (about 213 bytes). */
    public static Matrix encode(String text) {
        byte[] data;
        try {
            data = text.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            data = text.getBytes();
        }

        int version = -1;
        for (int v = 1; v <= 10; v++) {
            int countBits = v <= 9 ? 8 : 16;
            int capacity = dataCodewords(v) * 8;
            if (4 + countBits + data.length * 8 <= capacity) {
                version = v;
                break;
            }
        }
        if (version < 0) return null;

        byte[] codewords = buildCodewords(version, data);
        return buildMatrix(version, codewords);
    }

    private static int dataCodewords(int version) {
        int[] b = BLOCKS_M[version - 1];
        return b[1] * b[2] + b[3] * b[4];
    }

    // ---------- data + error correction ----------

    private static byte[] buildCodewords(int version, byte[] data) {
        int countBits = version <= 9 ? 8 : 16;
        BitBuffer bb = new BitBuffer();
        bb.append(0x4, 4);              // byte mode
        bb.append(data.length, countBits);
        for (byte b : data) bb.append(b & 0xFF, 8);

        int capacityBits = dataCodewords(version) * 8;
        int terminator = Math.min(4, capacityBits - bb.length());
        bb.append(0, terminator);
        bb.append(0, (8 - bb.length() % 8) % 8);
        boolean pad = true;
        while (bb.length() < capacityBits) {
            bb.append(pad ? 0xEC : 0x11, 8);
            pad = !pad;
        }
        byte[] dataBytes = bb.toBytes();

        int[] spec = BLOCKS_M[version - 1];
        int ecLen = spec[0];
        int[] divisor = rsDivisor(ecLen);

        List<byte[]> blocks = new ArrayList<byte[]>();
        List<byte[]> eccs = new ArrayList<byte[]>();
        int offset = 0;
        int[][] groups = {{spec[1], spec[2]}, {spec[3], spec[4]}};
        for (int[] g : groups) {
            for (int i = 0; i < g[0]; i++) {
                byte[] block = new byte[g[1]];
                System.arraycopy(dataBytes, offset, block, 0, g[1]);
                offset += g[1];
                blocks.add(block);
                eccs.add(rsRemainder(block, divisor));
            }
        }

        int total = 0;
        for (byte[] b : blocks) total += b.length;
        for (byte[] e : eccs) total += e.length;
        byte[] out = new byte[total];
        int pos = 0;
        int maxData = 0;
        for (byte[] b : blocks) maxData = Math.max(maxData, b.length);
        for (int i = 0; i < maxData; i++) {
            for (byte[] b : blocks) {
                if (i < b.length) out[pos++] = b[i];
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (byte[] e : eccs) out[pos++] = e[i];
        }
        return out;
    }

    private static int[] rsDivisor(int degree) {
        int[] result = new int[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = mul(result[j], root);
                if (j + 1 < degree) result[j] ^= result[j + 1];
            }
            root = mul(root, 0x02);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, int[] divisor) {
        int[] result = new int[divisor.length];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ result[0];
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) {
                result[i] ^= mul(divisor[i], factor);
            }
        }
        byte[] out = new byte[result.length];
        for (int i = 0; i < result.length; i++) out[i] = (byte) result[i];
        return out;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    // ---------- matrix ----------

    private static Matrix buildMatrix(int version, byte[] codewords) {
        int size = version * 4 + 17;
        Matrix m = new Matrix(size);
        boolean[][] fn = new boolean[size][size];

        for (int i = 0; i < size; i++) {
            setFn(m, fn, 6, i, i % 2 == 0);
            setFn(m, fn, i, 6, i % 2 == 0);
        }
        drawFinder(m, fn, 3, 3);
        drawFinder(m, fn, size - 4, 3);
        drawFinder(m, fn, 3, size - 4);

        int[] pos = ALIGN[version - 1];
        int n = pos.length;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                boolean skip = (i == 0 && j == 0) || (i == 0 && j == n - 1)
                        || (i == n - 1 && j == 0);
                if (!skip) drawAlign(m, fn, pos[i], pos[j]);
            }
        }

        // reserve format areas (values written later for the chosen mask)
        drawFormatBits(m, fn, 0);

        if (version >= 7) drawVersion(m, fn, version);

        // data bits, zigzag from bottom right
        int i = 0;
        int totalBits = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < totalBits) {
                        m.modules[y][x] = getBit(codewords[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }

        // pick the mask with the lowest penalty
        int bestMask = 0;
        long bestScore = Long.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(m, fn, mask);
            drawFormatBits(m, fn, mask);
            long score = penalty(m);
            if (score < bestScore) {
                bestScore = score;
                bestMask = mask;
            }
            applyMask(m, fn, mask); // undo
        }
        applyMask(m, fn, bestMask);
        drawFormatBits(m, fn, bestMask);
        return m;
    }

    private static void setFn(Matrix m, boolean[][] fn, int x, int y, boolean dark) {
        m.modules[y][x] = dark;
        fn[y][x] = true;
    }

    private static void drawFinder(Matrix m, boolean[][] fn, int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= m.size || y >= m.size) continue;
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFn(m, fn, x, y, dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlign(Matrix m, boolean[][] fn, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                setFn(m, fn, cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private static void drawFormatBits(Matrix m, boolean[][] fn, int mask) {
        int data = (ECL_M << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;
        int size = m.size;

        for (int i = 0; i <= 5; i++) setFn(m, fn, 8, i, getBit(bits, i));
        setFn(m, fn, 8, 7, getBit(bits, 6));
        setFn(m, fn, 8, 8, getBit(bits, 7));
        setFn(m, fn, 7, 8, getBit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(m, fn, 14 - i, 8, getBit(bits, i));

        for (int i = 0; i < 8; i++) setFn(m, fn, size - 1 - i, 8, getBit(bits, i));
        for (int i = 8; i < 15; i++) setFn(m, fn, 8, size - 15 + i, getBit(bits, i));
        setFn(m, fn, 8, size - 8, true);
    }

    private static void drawVersion(Matrix m, boolean[][] fn, int version) {
        int rem = version;
        for (int i = 0; i < 12; i++) {
            rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        }
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean bit = getBit(bits, i);
            int a = m.size - 11 + i % 3;
            int b = i / 3;
            setFn(m, fn, a, b, bit);
            setFn(m, fn, b, a, bit);
        }
    }

    private static void applyMask(Matrix m, boolean[][] fn, int mask) {
        int size = m.size;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (fn[y][x]) continue;
                boolean invert;
                switch (mask) {
                    case 0: invert = (x + y) % 2 == 0; break;
                    case 1: invert = y % 2 == 0; break;
                    case 2: invert = x % 3 == 0; break;
                    case 3: invert = (x + y) % 3 == 0; break;
                    case 4: invert = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: invert = x * y % 2 + x * y % 3 == 0; break;
                    case 6: invert = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: invert = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (invert) m.modules[y][x] = !m.modules[y][x];
            }
        }
    }

    private static long penalty(Matrix m) {
        int size = m.size;
        long result = 0;

        // rule 1: runs of 5+ same colour in rows and columns
        for (int y = 0; y < size; y++) {
            boolean color = m.modules[y][0];
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (m.modules[y][x] == color) {
                    run++;
                    if (run == 5) result += 3;
                    else if (run > 5) result++;
                } else {
                    color = m.modules[y][x];
                    run = 1;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            boolean color = m.modules[0][x];
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (m.modules[y][x] == color) {
                    run++;
                    if (run == 5) result += 3;
                    else if (run > 5) result++;
                } else {
                    color = m.modules[y][x];
                    run = 1;
                }
            }
        }

        // rule 2: 2x2 blocks
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m.modules[y][x];
                if (c == m.modules[y][x + 1] && c == m.modules[y + 1][x]
                        && c == m.modules[y + 1][x + 1]) {
                    result += 3;
                }
            }
        }

        // rule 3: finder-like patterns 1:1:3:1:1 with 4 light modules
        int[][] patterns = {
            {1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0},
            {0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1},
        };
        for (int y = 0; y < size; y++) {
            for (int x = 0; x + 11 <= size; x++) {
                for (int[] p : patterns) {
                    boolean ok = true;
                    for (int k = 0; k < 11; k++) {
                        boolean want = p[k] == 1;
                        if (m.modules[y][x + k] != want) { ok = false; break; }
                    }
                    if (ok) result += 40;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            for (int y = 0; y + 11 <= size; y++) {
                for (int[] p : patterns) {
                    boolean ok = true;
                    for (int k = 0; k < 11; k++) {
                        boolean want = p[k] == 1;
                        if (m.modules[y + k][x] != want) { ok = false; break; }
                    }
                    if (ok) result += 40;
                }
            }
        }

        // rule 4: dark/light balance
        int dark = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) if (m.modules[y][x]) dark++;
        }
        int total = size * size;
        int k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1;
        result += (long) Math.max(0, k) * 10;
        return result;
    }

    private static boolean getBit(int value, int index) {
        return ((value >>> index) & 1) != 0;
    }

    private static final class BitBuffer {
        private final List<Boolean> bits = new ArrayList<Boolean>();

        void append(int value, int length) {
            for (int i = length - 1; i >= 0; i--) {
                bits.add(((value >>> i) & 1) != 0);
            }
        }

        int length() { return bits.size(); }

        byte[] toBytes() {
            byte[] out = new byte[(bits.size() + 7) / 8];
            for (int i = 0; i < bits.size(); i++) {
                if (bits.get(i)) out[i >>> 3] |= (byte) (0x80 >>> (i & 7));
            }
            return out;
        }
    }
}
