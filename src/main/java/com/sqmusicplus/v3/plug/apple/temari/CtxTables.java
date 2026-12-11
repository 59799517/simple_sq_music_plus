package com.sqmusicplus.v3.plug.apple.temari;

/**
 * @Classname CtxTables
 * @Description FairPlay 模板里的 ctx 查找表（32KB），按 amdl/temari 的切法拆成独立数组
 * <p>ctx 是 40020 模板 JSON 里 {@code ctx} 字段 base64 解码后的 0x8000 字节。轮函数只按
 * 「常量基址 + 单字节下标」访问它，所以这里预先切成 8 张 256 项 u32 表 + 3 张 256 项字节表，
 * 查表就是一次数组访问，不用做边界检查。</p>
 * <p>表名里的数字是它在 ctx 里的字节偏移，与上游 temari 的命名保持一致，方便对照排查。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
final class CtxTables {

    /**
     * ctx 长度，模板里必须至少有这么多字节
     */
    static final int CTX_SIZE = 0x8000;

    final int[] t12272 = new int[256];
    final int[] t13328 = new int[256];
    final int[] t14672 = new int[256];
    final int[] t15728 = new int[256];
    final int[] t17040 = new int[256];
    final int[] t18080 = new int[256];
    final int[] t19136 = new int[256];
    final int[] t20208 = new int[256];

    final byte[] s12000 = new byte[256];
    final byte[] s16768 = new byte[256];
    final byte[] s21248 = new byte[256];

    /**
     * 单值常量，偏移 14573
     */
    final int c14573;

    CtxTables(byte[] raw) {
        if (raw == null || raw.length < CTX_SIZE) {
            throw new IllegalArgumentException("ctx 长度不足："
                    + (raw == null ? 0 : raw.length) + " < " + CTX_SIZE);
        }
        fill(t12272, raw, 12272);
        fill(t13328, raw, 13328);
        fill(t14672, raw, 14672);
        fill(t15728, raw, 15728);
        fill(t17040, raw, 17040);
        fill(t18080, raw, 18080);
        fill(t19136, raw, 19136);
        fill(t20208, raw, 20208);
        System.arraycopy(raw, 12000, s12000, 0, 256);
        System.arraycopy(raw, 16768, s16768, 0, 256);
        System.arraycopy(raw, 21248, s21248, 0, 256);
        c14573 = raw[14573] & 0xFF;
    }

    /**
     * 从 ctx 的小端字节里解出一张 256 项 u32 表
     */
    private static void fill(int[] table, byte[] raw, int offset) {
        for (int i = 0; i < 256; i++) {
            int p = offset + i * 4;
            table[i] = (raw[p] & 0xFF)
                    | ((raw[p + 1] & 0xFF) << 8)
                    | ((raw[p + 2] & 0xFF) << 16)
                    | ((raw[p + 3] & 0xFF) << 24);
        }
    }

    /**
     * u32 表查表，下标只取低 8 位
     */
    static int t4(int[] table, int idx) {
        return table[idx & 0xFF];
    }

    /**
     * 字节表查表，返回无符号值
     */
    static int ctxb(byte[] table, int idx) {
        return table[idx & 0xFF] & 0xFF;
    }
}
