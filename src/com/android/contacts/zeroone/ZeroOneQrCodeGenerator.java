/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.graphics.Bitmap;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Pure-Java ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..10)
 * for instant offline vCard 3.0 contact sharing with zero external library dependencies.
 */
public final class ZeroOneQrCodeGenerator {

    // Level L capacity & block layout for Versions 1..10:
    // {totalDataCodewords, eccPerBlock, numBlocksGroup1, dataPerBlockG1, numBlocksGroup2}
    private static final int[][] VERSION_SPEC_L = {
            null,
            {19,  7, 1, 19, 0}, // V1 (21x21)
            {34, 10, 1, 34, 0}, // V2 (25x25)
            {55, 15, 1, 55, 0}, // V3 (29x29)
            {80, 20, 1, 80, 0}, // V4 (33x33)
            {108, 26, 1, 108, 0}, // V5 (37x37)
            {136, 18, 2, 68, 0}, // V6 (41x41)
            {156, 20, 2, 78, 0}, // V7 (45x45)
            {194, 24, 2, 97, 0}, // V8 (49x49)
            {232, 30, 2, 116, 0}, // V9 (53x53)
            {274, 18, 2, 68, 2}, // V10 (57x57): 2x68 + 2x69
    };

    private static final int[][] ALIGN_POS = {
            null,
            {},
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

    // Format info bits for Level L (01) and masks 0..7 (pre-masked with 0x5412)
    private static final int[] FORMAT_BITS_L = {
            0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    };

    // Version info 18-bit BCH codes for V7..V10
    private static final int[] VERSION_INFO = {
            0, 0, 0, 0, 0, 0, 0, 0x07C94, 0x085BC, 0x09A99, 0x0A4D3
    };

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private ZeroOneQrCodeGenerator() {}

    public static String buildVCardPayload(String name, String phone, String email) {
        StringBuilder sb = new StringBuilder();
        sb.append("BEGIN:VCARD\n");
        sb.append("VERSION:3.0\n");
        String safeName = sanitizeField(name);
        sb.append("FN:").append(safeName.isEmpty() ? "Contact" : safeName).append('\n');
        sb.append("N:;").append(safeName).append(";;;\n");
        String safePhone = sanitizeField(phone);
        if (!safePhone.isEmpty()) {
            sb.append("TEL;TYPE=CELL:").append(safePhone).append('\n');
        }
        String safeEmail = sanitizeField(email);
        if (!safeEmail.isEmpty()) {
            sb.append("EMAIL:").append(safeEmail).append('\n');
        }
        sb.append("END:VCARD");
        return sb.toString();
    }

    private static String sanitizeField(String s) {
        if (s == null) return "";
        return s.replace('\r', ' ').replace('\n', ' ').trim();
    }

    public static Bitmap generateBitmap(String text, int sizePx, int fgColor, int bgColor) {
        boolean[][] matrix = encode(text);
        if (matrix == null) return null;
        int modules = matrix.length;
        int quiet = 4;
        int total = modules + quiet * 2;
        int scale = Math.max(1, sizePx / total);
        int outSize = total * scale;
        int[] pixels = new int[outSize * outSize];
        Arrays.fill(pixels, bgColor);
        for (int y = 0; y < modules; y++) {
            for (int x = 0; x < modules; x++) {
                if (!matrix[y][x]) continue;
                int px = (x + quiet) * scale;
                int py = (y + quiet) * scale;
                for (int dy = 0; dy < scale; dy++) {
                    int rowOffset = (py + dy) * outSize + px;
                    for (int dx = 0; dx < scale; dx++) {
                        pixels[rowOffset + dx] = fgColor;
                    }
                }
            }
        }
        Bitmap bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        bmp.setPixels(pixels, 0, outSize, 0, 0, outSize, outSize);
        return bmp;
    }

    public static boolean[][] encode(String text) {
        if (text == null) return null;
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version = pickVersion(payload.length);
        if (version < 0) {
            // Trim to max V10 capacity (271 bytes)
            payload = Arrays.copyOf(payload, 271);
            version = 10;
        }

        int[] spec = VERSION_SPEC_L[version];
        int totalData = spec[0];
        int eccLen = spec[1];
        int g1Blocks = spec[2];
        int g1Data = spec[3];
        int g2Blocks = spec[4];
        int g2Data = g1Data + 1;

        // 1. Encode byte-mode bit stream
        byte[] data = new byte[totalData];
        BitWriter bw = new BitWriter(data);
        bw.append(0x4, 4); // Byte mode
        bw.append(payload.length, version <= 9 ? 8 : 16);
        for (byte b : payload) {
            bw.append(b & 0xFF, 8);
        }
        int remainingBits = totalData * 8 - bw.bitLen;
        bw.append(0, Math.min(4, remainingBits));
        if ((bw.bitLen & 7) != 0) {
            bw.append(0, 8 - (bw.bitLen & 7));
        }
        int padIdx = 0;
        while (bw.bitLen < totalData * 8) {
            bw.append((padIdx++ & 1) == 0 ? 0xEC : 0x11, 8);
        }

        // 2. Split into RS blocks & compute ECC
        int totalBlocks = g1Blocks + g2Blocks;
        byte[][] dataBlocks = new byte[totalBlocks][];
        byte[][] eccBlocks = new byte[totalBlocks][];
        int offset = 0;
        for (int i = 0; i < totalBlocks; i++) {
            int len = (i < g1Blocks) ? g1Data : g2Data;
            dataBlocks[i] = Arrays.copyOfRange(data, offset, offset + len);
            eccBlocks[i] = computeReedSolomon(dataBlocks[i], eccLen);
            offset += len;
        }

        // 3. Interleave data and ECC codewords
        byte[] finalCodewords = new byte[totalData + totalBlocks * eccLen];
        int outIdx = 0;
        int maxDataLen = Math.max(g1Data, g2Blocks > 0 ? g2Data : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    finalCodewords[outIdx++] = dataBlocks[b][i];
                }
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                finalCodewords[outIdx++] = eccBlocks[b][i];
            }
        }

        // 4. Build matrix with function patterns
        int size = version * 4 + 17;
        boolean[][] isFunction = new boolean[size][size];
        boolean[][] modules = new boolean[size][size];
        drawFunctionPatterns(version, size, modules, isFunction);

        // 5. Place data bits (zigzag)
        placeDataBits(size, modules, isFunction, finalCodewords);

        // 6. Pick best mask (0..7)
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(size, modules, isFunction, mask);
            drawFormatBits(size, modules, FORMAT_BITS_L[mask]);
            int penalty = calcPenalty(size, modules);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
            }
            applyMask(size, modules, isFunction, mask); // undo
        }
        applyMask(size, modules, isFunction, bestMask);
        drawFormatBits(size, modules, FORMAT_BITS_L[bestMask]);
        return modules;
    }

    private static int pickVersion(int byteLen) {
        for (int v = 1; v < VERSION_SPEC_L.length; v++) {
            int headerBits = 4 + (v <= 9 ? 8 : 16);
            int capacityBits = VERSION_SPEC_L[v][0] * 8;
            if (headerBits + byteLen * 8 <= capacityBits) {
                return v;
            }
        }
        return -1;
    }

    private static byte[] computeReedSolomon(byte[] data, int eccLen) {
        int[] gen = new int[eccLen + 1];
        gen[0] = 1;
        for (int i = 0; i < eccLen; i++) {
            int root = GF_EXP[i];
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j - 1] ^ gfMul(gen[j], root);
            }
            gen[0] = gfMul(gen[0], root);
        }
        // Standard generator has leading coefficient 1 at index eccLen -> flip for division
        int[] poly = new int[eccLen + 1];
        for (int i = 0; i <= eccLen; i++) {
            poly[i] = gen[eccLen - i];
        }

        int[] rem = new int[eccLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, eccLen - 1);
            rem[eccLen - 1] = 0;
            if (factor != 0) {
                for (int j = 0; j < eccLen; j++) {
                    rem[j] ^= gfMul(poly[j + 1], factor);
                }
            }
        }
        byte[] out = new byte[eccLen];
        for (int i = 0; i < eccLen; i++) {
            out[i] = (byte) rem[i];
        }
        return out;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static void drawFunctionPatterns(
            int version, int size, boolean[][] modules, boolean[][] isFunc) {
        // Timing patterns
        for (int i = 0; i < size; i++) {
            setFunc(modules, isFunc, 6, i, (i & 1) == 0);
            setFunc(modules, isFunc, i, 6, (i & 1) == 0);
        }
        // Finder patterns + separators
        drawFinder(modules, isFunc, size, 3, 3);
        drawFinder(modules, isFunc, size, size - 4, 3);
        drawFinder(modules, isFunc, size, 3, size - 4);

        // Alignment patterns
        int[] pos = ALIGN_POS[version];
        for (int r : pos) {
            for (int c : pos) {
                boolean nearTopLeft = r < 9 && c < 9;
                boolean nearTopRight = r < 9 && c > size - 9;
                boolean nearBotLeft = r > size - 9 && c < 9;
                if (nearTopLeft || nearTopRight || nearBotLeft) continue;
                drawAlignment(modules, isFunc, c, r);
            }
        }

        // Reserve format info areas + dark module
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                setFunc(modules, isFunc, 8, i, false);
                setFunc(modules, isFunc, i, 8, false);
            }
        }
        for (int i = 0; i < 8; i++) {
            setFunc(modules, isFunc, size - 1 - i, 8, false);
            setFunc(modules, isFunc, 8, size - 1 - i, false);
        }
        setFunc(modules, isFunc, 8, size - 8, true);

        // Version info for V7..V10
        if (version >= 7) {
            int bits = VERSION_INFO[version];
            for (int i = 0; i < 18; i++) {
                boolean bit = ((bits >>> i) & 1) != 0;
                int a = size - 11 + (i % 3);
                int b = i / 3;
                setFunc(modules, isFunc, a, b, bit);
                setFunc(modules, isFunc, b, a, bit);
            }
        }
    }

    private static void drawFinder(
            boolean[][] modules, boolean[][] isFunc, int size, int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x < 0 || x >= size || y < 0 || y >= size) continue;
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                boolean dark = dist != 2 && dist != 4;
                setFunc(modules, isFunc, x, y, dark);
            }
        }
    }

    private static void drawAlignment(boolean[][] modules, boolean[][] isFunc, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunc(modules, isFunc, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void setFunc(
            boolean[][] modules, boolean[][] isFunc, int x, int y, boolean dark) {
        modules[y][x] = dark;
        isFunc[y][x] = true;
    }

    private static void placeDataBits(
            int size, boolean[][] modules, boolean[][] isFunc, byte[] data) {
        int bitIdx = 0;
        int totalBits = data.length * 8;
        boolean upward = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int i = 0; i < size; i++) {
                int y = upward ? (size - 1 - i) : i;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!isFunc[y][x]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = ((data[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        modules[y][x] = dark;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static void applyMask(
            int size, boolean[][] modules, boolean[][] isFunc, int mask) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (isFunc[y][x]) continue;
                boolean invert;
                switch (mask) {
                    case 0: invert = ((x + y) & 1) == 0; break;
                    case 1: invert = (y & 1) == 0; break;
                    case 2: invert = (x % 3) == 0; break;
                    case 3: invert = ((x + y) % 3) == 0; break;
                    case 4: invert = (((y / 2) + (x / 3)) & 1) == 0; break;
                    case 5: invert = ((x * y) % 2 + (x * y) % 3) == 0; break;
                    case 6: invert = ((((x * y) % 2) + ((x * y) % 3)) & 1) == 0; break;
                    default: invert = ((((x + y) % 2) + ((x * y) % 3)) & 1) == 0; break;
                }
                if (invert) modules[y][x] = !modules[y][x];
            }
        }
    }

    private static void drawFormatBits(int size, boolean[][] modules, int bits) {
        // First copy around top-left
        for (int i = 0; i <= 5; i++) modules[8][i] = bitAt(bits, 14 - i);
        modules[8][7] = bitAt(bits, 8);
        modules[8][8] = bitAt(bits, 7);
        modules[7][8] = bitAt(bits, 6);
        for (int i = 9; i < 15; i++) modules[14 - i][8] = bitAt(bits, 14 - i);
        // Second copy along top-right & bottom-left
        for (int i = 0; i < 8; i++) modules[8][size - 1 - i] = bitAt(bits, i);
        for (int i = 8; i < 15; i++) modules[size - 15 + i][8] = bitAt(bits, i);
        modules[size - 8][8] = true;
    }

    private static boolean bitAt(int bits, int idx) {
        return ((bits >>> idx) & 1) != 0;
    }

    private static int calcPenalty(int size, boolean[][] m) {
        int score = 0;
        // Rule 1: adjacent modules in row/col
        for (int y = 0; y < size; y++) {
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    run++;
                } else {
                    if (run >= 5) score += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) score += 3 + (run - 5);
        }
        for (int x = 0; x < size; x++) {
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    run++;
                } else {
                    if (run >= 5) score += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) score += 3 + (run - 5);
        }
        // Rule 2: 2x2 blocks
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) {
                    score += 3;
                }
            }
        }
        return score;
    }

    private static final class BitWriter {
        final byte[] out;
        int bitLen = 0;

        BitWriter(byte[] out) {
            this.out = out;
        }

        void append(int val, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                if (((val >>> i) & 1) != 0) {
                    out[bitLen >>> 3] |= (byte) (1 << (7 - (bitLen & 7)));
                }
                bitLen++;
            }
        }
    }
}
