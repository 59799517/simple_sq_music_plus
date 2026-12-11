package com.sqmusicplus.v3.plug.apple.temari;

import com.alibaba.fastjson2.JSONObject;

/**
 * @Classname TemariTemplate
 * @Description FairPlay 模板解密（Temari 的 Java 移植），用于解 alac / atmos 的 SAMPLE-AES 样本
 * <p>为什么需要它：Apple Music 的 alac 不是「一把 AES-128 密钥」能解的。wrapper {@code /key} 返回的是
 * 40020 风格的模板 JSON：{@code ctx}（32KB 查找表）、{@code state}（初始状态）、{@code rcx/rax/rdx/r9/rbp}
 * 五个入口寄存器，真正的内容密钥在轮函数里由这些表派生，永远不以明文密钥形式出现。
 * 所以 {@code contentKey} 字段（几百字符 base64）不是 AES 密钥，拿它喂 ffmpeg / mp4decrypt 只会得到噪声。</p>
 * <p>移植自 <a href="https://github.com/zhaarey/apple-music-downloader">amdl</a> 的
 * {@code internal/temari}（上游 WorldObservationLog/Temari，MIT）。轮函数见 {@link TemariRounds}。</p>
 * <p>用法：每个样本按 cbcs 的 pattern 切出「需要解密的连续区间」，把这个区间交给
 * {@link #decryptInto(byte[], byte[])}；不足 16 字节的尾巴原样输出。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
public final class TemariTemplate {

    /**
     * 模板状态槽数量，轮函数只读 st[0..=1920]
     */
    private static final int ST_SIZE = 2048;

    /**
     * state 原始块长度下界
     */
    private static final int STATE_MIN = 0x2000;

    /**
     * 40020 state 里有效槽的偏移表（与上游 stSlots 一一对应，不要改顺序）
     */
    private static final int[] ST_SLOTS = {
            0x30, 0x40, 0x48, 0x50, 0x58, 0x5a, 0x60, 0x68, 0x70, 0x72,
            0x78, 0x80, 0x88, 0x90, 0x96, 0x98, 0xa0, 0xb0, 0xc0, 0xc8,
            0xd0, 0xd8, 0xe0, 0xe8, 0xf0, 0xf8, 0x100, 0x104, 0x108, 0x112,
            0x118, 0x120, 0x130, 0x144, 0x150, 0x152, 0x158, 0x160, 0x168, 0x170,
            0x178, 0x180, 0x188, 0x190, 0x192, 0x198, 0x1a0, 0x1a8, 0x1b0, 0x1b8,
            0x1c0, 0x200, 0x208, 0x210, 0x216, 0x218, 0x220, 0x224, 0x228, 0x230,
            0x232, 0x238, 0x240, 0x248, 0x250, 0x256, 0x258, 0x260, 0x264, 0x268,
            0x270, 0x280, 0x288, 0x290, 0x298, 0x2a0, 0x2a8, 0x2b0, 0x2b8, 0x2c0,
            0x2c8, 0x2d0, 0x2d8, 0x2e0, 0x2e8, 0x2f0, 0x2f8, 0x300, 0x304, 0x308,
            0x310, 0x318, 0x320, 0x328, 0x330, 0x336, 0x338, 0x340, 0x344, 0x348,
            0x350, 0x352, 0x358, 0x360, 0x368, 0x370, 0x376, 0x378, 0x380, 0x384,
            0x388, 0x390, 0x392, 0x398, 0x3b0, 0x3b8, 0x3c0, 0x3c8, 0x3d0, 0x3e0,
            0x3e8, 0x3f8, 0x400, 0x408, 0x410, 0x416, 0x418, 0x420, 0x424, 0x428,
            0x430, 0x432, 0x440, 0x448, 0x450, 0x460, 0x468, 0x470, 0x478, 0x480,
            0x488, 0x490, 0x4d8, 0x4e0, 0x4e8, 0x4f0, 0x4f8, 0x500, 0x508, 0x510,
            0x512, 0x518, 0x520, 0x528, 0x530, 0x536, 0x538, 0x540, 0x548, 0x550,
            0x552, 0x558, 0x560, 0x568, 0x570, 0x576, 0x578, 0x580, 0x584, 0x588,
            0x590, 0x592, 0x598, 0x5a0, 0x5a8, 0x5b0, 0x5b8, 0x5c0, 0x5c8, 0x5d8,
            0x5e8, 0x5f0, 0x5f8, 0x600, 0x608, 0x610, 0x616, 0x618, 0x620, 0x624,
            0x628, 0x638, 0x640, 0x648, 0x656, 0x658, 0x660, 0x664, 0x668, 0x670,
            0x672, 0x678, 0x680, 0x688, 0x690, 0x696, 0x698, 0x6a8, 0x6b0, 0x6b8,
            0x6c0, 0x6c8, 0x6d8, 0x6e0, 0x6e8, 0x6f0, 0x6f8, 0x700, 0x708, 0x720,
            0x728, 0x736, 0x740, 0x752, 0x760, 0x768, 0x770, 0x778, 0x780, 0x792,
            0x816, 0x824, 0x872, 0x912, 0x944, 0x952, 0x960, 0x992, 0x1040, 0x1088,
            0x1328, 0x1360, 0x1368, 0x1384, 0x1408, 0x1416, 0x1424, 0x1432, 0x1440, 0x1448,
            0x1456, 0x1480, 0x1512, 0x1528, 0x1536, 0x1552, 0x1560, 0x1568, 0x1576, 0x1632,
            0x1704, 0x1720, 0x1760,
    };

    private final CtxTables ctx;
    private final int[] stInit = new int[ST_SIZE];
    private final int rcx;
    private final int rax;

    private TemariTemplate(CtxTables ctx, int[] stInit, int rcx, int rax) {
        System.arraycopy(stInit, 0, this.stInit, 0, ST_SIZE);
        this.ctx = ctx;
        this.rcx = rcx;
        this.rax = rax;
    }

    /**
     * 用 wrapper {@code /key} 返回的 data 构造模板
     *
     * @param payload 含 ctx / state / rcx / rax / rdx / r9 / rbp 的 JSON
     * @return 模板
     * @throws IllegalArgumentException 缺字段或长度不够
     */
    public static TemariTemplate fromJson(JSONObject payload) {
        if (payload == null) {
            throw new IllegalArgumentException("模板为空");
        }
        String ctxB64 = payload.getString("ctx");
        String stateB64 = payload.getString("state");
        if (ctxB64 == null || stateB64 == null) {
            throw new IllegalArgumentException("模板缺 ctx 或 state 字段（不是 FairPlay 模板？）");
        }
        byte[] rawCtx = base64Decode(ctxB64);
        if (rawCtx.length < CtxTables.CTX_SIZE) {
            throw new IllegalArgumentException("ctx 太短：" + rawCtx.length + " < " + CtxTables.CTX_SIZE);
        }
        byte[] rawState = base64Decode(stateB64);
        if (rawState.length < STATE_MIN) {
            throw new IllegalArgumentException("state 太短：" + rawState.length + " < " + STATE_MIN);
        }
        int[] st = new int[ST_SIZE];
        for (int off : ST_SLOTS) {
            if (off >= ST_SIZE) {
                //模板里带了这个槽，但轮函数永远不读它
                continue;
            }
            int pos = STATE_MIN - off;
            if (pos + 4 <= rawState.length) {
                st[off] = (rawState[pos] & 0xFF)
                        | ((rawState[pos + 1] & 0xFF) << 8)
                        | ((rawState[pos + 2] & 0xFF) << 16)
                        | ((rawState[pos + 3] & 0xFF) << 24);
            }
        }
        return new TemariTemplate(new CtxTables(rawCtx), st,
                parseHex(payload.getString("rcx")), parseHex(payload.getString("rax")));
    }

    /**
     * 就地解密一段数据：前 16 字节对齐的部分解密，尾巴原样保留
     *
     * @param out    输出（可传同一个数组实现就地）
     * @param sample 密文
     */
    public void decryptInto(byte[] out, byte[] sample) {
        int head = sample.length / 16 * 16;
        if (head > 0) {
            int[] st = stInit.clone();
            byte[] blk = new byte[16];
            for (int bi = 0; bi < head / 16; bi++) {
                processBlock(st, sample, bi, blk);
                System.arraycopy(blk, 0, out, bi * 16, 16);
            }
        }
        if (sample.length > head) {
            System.arraycopy(sample, head, out, head, sample.length - head);
        }
    }

    /**
     * 解一个 16 字节块：R1 → R2 → R3 → 输出
     * <p>只有 R1 读密文 {@code ct}，所以就地解密安全：块内所有读都在写之前完成。</p>
     */
    private void processBlock(int[] st, byte[] ct, int bi, byte[] out16) {
        int b = bi;
        TemariRounds.Round1MidOut mid = TemariRounds.round1Mid(ctx, st, ct,
                0x1EB2C6B4 ^ (b << 4), 0x8 + (b << 4), rcx, rax);
        TemariRounds.Round1TailOut r2 = TemariRounds.round1Tail(ctx, st,
                mid.rax, mid.r13 & 0xFF, mid.r15 & 0xFF, mid.r8 & 0xFF, mid.r14 & 0xFF);
        TemariRounds.Round2Vars r2v = TemariRounds.round2Sub6400(ctx, st,
                r2.rdi, r2.rsi, r2.rdx, r2.rcx, r2.r8, r2.r9, r2.rax, r2.rbx,
                r2.r10, r2.r11, r2.r13, r2.r14, r2.r15, 0);

        int[] cp12 = r2v.cp12;
        int r8p = cp12[2] ^ st[0x5B8] ^ cp12[1];
        int v6 = CtxTables.t4(ctx.t18080, st[0x390] ^ 0x2B)
                ^ st[0x5F0]
                ^ CtxTables.t4(ctx.t19136, ((r8p >>> 24) & 0xFF) ^ 0x29)
                ^ CtxTables.t4(ctx.t12272, ((st[0x298] >>> 16) & 0xFF) ^ 0xD6);
        int v9 = CtxTables.t4(ctx.t19136, cp12[0])
                ^ st[0x540]
                ^ CtxTables.t4(ctx.t12272, ((r2v.v171 >>> 16) & 0xFF) ^ 0x69);
        int v11 = CtxTables.t4(ctx.t14672, (st[0x298] & 0xFF) ^ 0x57)
                ^ st[0x538]
                ^ CtxTables.t4(ctx.t18080, ((r8p >>> 8) & 0xFF) ^ 0x2F);

        int a2 = st[0x270];
        int a6 = st[0x280];
        TemariRounds.round3Sub8000(ctx, st, a2, r2v.v189, r8p & 0xFF, (r8p >>> 16) & 0xFFFF, a6, v6,
                (r8p >>> 16) & 0xFF, v9, r2v.v187 & 0xFF, v11, r2v.v189, out16);

        //CBC 状态贯通到下一块
        st[0x108] = st[0x180];
        st[0x220] += 0x10;
    }

    /**
     * 解析 {@code 0x..} 形式的寄存器初值（r9/rbp 是 64 位指针，只用低 32 位）
     */
    private static int parseHex(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        String h = value.trim();
        if (h.startsWith("0x") || h.startsWith("0X")) {
            h = h.substring(2);
        }
        try {
            return (int) Long.parseUnsignedLong(h, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 宽松 base64：遇到 {@code =} 停止，跳过任何非字母表字符（与上游 temari 一致）
     */
    private static byte[] base64Decode(String s) {
        if (s == null || s.isEmpty()) {
            return new byte[0];
        }
        byte[] out = new byte[s.length() * 3 / 4 + 3];
        int len = 0;
        int buf = 0;
        int bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int v;
            if (c == '=') {
                break;
            } else if (c >= 'A' && c <= 'Z') {
                v = c - 'A';
            } else if (c >= 'a' && c <= 'z') {
                v = c - 'a' + 26;
            } else if (c >= '0' && c <= '9') {
                v = c - '0' + 52;
            } else if (c == '+') {
                v = 62;
            } else if (c == '/') {
                v = 63;
            } else {
                continue;
            }
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[len++] = (byte) (buf >>> bits);
            }
        }
        byte[] r = new byte[len];
        System.arraycopy(out, 0, r, 0, len);
        return r;
    }
}
