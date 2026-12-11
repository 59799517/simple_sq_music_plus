package com.sqmusicplus.v3.plug.apple.utils;

import lombok.extern.slf4j.Slf4j;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Method;

/**
 * @Classname AppleCencUtilsTest
 * @Description CENC 密钥自检算法的单测（不联网：自己加密再解回来）
 * <p>校验 {@code decryptSample} 的两条硬约束：<b>8 字节 IV 要左对齐补零</b>、
 * <b>subsample 的明文段不参与 AES-CTR 计数</b>（跳过明文段不能消耗密钥流）。</p>
 * <p>运行方式：直接执行 main 方法（本项目接口类测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/4
 * @Created by SQ
 */
@Slf4j
public class AppleCencUtilsTest {

    private static int passCount;
    private static int failCount;

    public static void main(String[] args) throws Exception {
        testSubsampleRoundTrip();
        testFullSampleRoundTrip();
        testCbcsRoundTrip();
        log.info("\n======================================================");
        log.info("  AppleCencUtilsTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
        if (failCount > 0) {
            throw new IllegalStateException("有 " + failCount + " 项未通过");
        }
    }

    /**
     * subsample 部分加密：前 4 字节明文 + 其余加密，解回来必须和原文一致
     * <p>这条同时覆盖「跳过明文段不消耗密钥流」——写错的话从第 5 字节起就全错。</p>
     */
    private static void testSubsampleRoundTrip() throws Exception {
        log.info("\n########## subsample 往返 ##########");
        byte[] key = hex("000102030405060708090a0b0c0d0e0f");
        byte[] iv8 = hex("1122334455667788");
        byte[] plain = buildSample(300);

        //info = iv(8) + subsample_count(2)=1 + clear(2)=4 + encrypted(4)=296
        byte[] info = new byte[16];
        System.arraycopy(iv8, 0, info, 0, 8);
        info[9] = 1;
        info[11] = 4;
        info[14] = (byte) 0x01;
        info[15] = (byte) 0x28;

        byte[] encrypted = encryptSubsample(plain, key, iv8, 4);
        check("加密后前 4 字节仍是明文", java.util.Arrays.equals(
                java.util.Arrays.copyOf(plain, 4), java.util.Arrays.copyOf(encrypted, 4)));
        check("加密后第 5 字节起被改掉", plain[4] != encrypted[4]);

        byte[] decrypted = decrypt(encrypted, key, info, 8);
        check("解回来和原文完全一致", java.util.Arrays.equals(plain, decrypted));
        check("首字节元素类型仍是 CPE", ((decrypted[0] & 0xFF) >> 5) == 1);
    }

    /**
     * 整样本加密（subsample_count=0，无子样本信息）：IV 也只有 8 字节
     */
    private static void testFullSampleRoundTrip() throws Exception {
        log.info("\n########## 整样本往返 ##########");
        byte[] key = hex("00112233445566778899aabbccddeeff");
        byte[] iv8 = hex("a1b2c3d4e5f60718");
        byte[] plain = buildSample(500);

        byte[] info = new byte[16];
        System.arraycopy(iv8, 0, info, 0, 8);

        byte[] encrypted = encryptFull(plain, key, iv8);
        byte[] decrypted = decrypt(encrypted, key, info, 8);
        check("整样本解回来一致", java.util.Arrays.equals(plain, decrypted));

        //IV 错一个字节也必须解错，否则说明 IV 根本没参与运算
        byte[] wrongIv = info.clone();
        wrongIv[0] ^= 0xFF;
        byte[] wrong = decrypt(encrypted, key, wrongIv, 8);
        check("IV 改动后解出来不同", !java.util.Arrays.equals(plain, wrong));
    }

    /**
     * cbcs 往返：AES-CBC + pattern 加密（Apple alac 用的是 crypt 1 / skip 9）
     * <p>每 160 字节只加密前 16 字节，skip 段保持明文；段与段之间用上一段末尾密文接链。
     * 这里自己按规范加密再解回来，确保线上那段 cbcs 实现没有把 pattern 或 IV 链搞错。</p>
     */
    private static void testCbcsRoundTrip() throws Exception {
        log.info("\n########## cbcs 往返（crypt 1 / skip 9） ##########");
        byte[] key = hex("0f0e0d0c0b0a09080706050403020100");
        byte[] constantIv = hex("00112233445566778899aabbccddeeff");
        byte[] plain = buildSample(160 * 3 + 32);

        byte[] encrypted = encryptCbcs(plain, key, constantIv, 1, 9);
        check("cbcs 加密后首块被改掉", !java.util.Arrays.equals(
                java.util.Arrays.copyOf(plain, 16), java.util.Arrays.copyOf(encrypted, 16)));
        check("cbcs 的 skip 段仍是明文", java.util.Arrays.equals(
                java.util.Arrays.copyOfRange(plain, 16, 160), java.util.Arrays.copyOfRange(encrypted, 16, 160)));

        byte[] decrypted = decryptCbcs(encrypted, key, constantIv, 1, 9);
        check("cbcs 解回来和原文完全一致", java.util.Arrays.equals(plain, decrypted));
        check("cbcs 首字节元素类型仍是 CPE", ((decrypted[0] & 0xFF) >> 5) == 1);
    }

    private static byte[] encryptCbcs(byte[] plain, byte[] key, byte[] iv, int crypt, int skip) throws Exception {
        byte[] out = plain.clone();
        byte[] chain = iv.clone();
        int cBytes = crypt * 16;
        int step = cBytes + skip * 16;
        for (int off = 0; off < plain.length; off += step) {
            int use = Math.min(cBytes, plain.length - off);
            use -= use % 16;
            if (use <= 0) {
                break;
            }
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(chain));
            byte[] enc = cipher.doFinal(plain, off, use);
            System.arraycopy(enc, 0, out, off, use);
            System.arraycopy(enc, use - 16, chain, 0, 16);
        }
        return out;
    }

    /**
     * 反射调私有 decryptSampleCbcs，保持和线上同一段实现
     */
    private static byte[] decryptCbcs(byte[] src, byte[] key, byte[] constantIv, int crypt, int skip)
            throws Exception {
        Method method = AppleCencUtils.class.getDeclaredMethod("decryptSampleCbcs",
                byte[].class, int.class, int.class, byte[].class, byte[].class,
                int.class, int.class, byte[].class, int.class, int.class);
        method.setAccessible(true);
        return (byte[]) method.invoke(null, src, 0, src.length, key, constantIv, crypt, skip, src, 0, 0);
    }

    /**
     * 造一个首元素为 CPE(001) 的假 AAC 样本（其余字节递增，便于发现错位）
     */
    private static byte[] buildSample(int size) {
        byte[] data = new byte[size];
        data[0] = 0x21;
        for (int i = 1; i < size; i++) {
            data[i] = (byte) (i * 7);
        }
        return data;
    }

    /**
     * 按 cenc 规则加密：前 clear 字节明文，其余用 CTR 加密（密钥流从块 0 开始，跳过明文不消耗）
     */
    private static byte[] encryptSubsample(byte[] plain, byte[] key, byte[] iv8, int clear) throws Exception {
        byte[] out = plain.clone();
        int len = plain.length - clear;
        Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, iv8);
        byte[] tail = cipher.doFinal(plain, clear, len);
        System.arraycopy(tail, 0, out, clear, len);
        return out;
    }

    private static byte[] encryptFull(byte[] plain, byte[] key, byte[] iv8) throws Exception {
        Cipher cipher = cipher(Cipher.ENCRYPT_MODE, key, iv8);
        return cipher.doFinal(plain);
    }

    /**
     * 反射调私有 decryptSample，把它当黑盒验证（保证单测覆盖的就是线上跑的那段）
     */
    private static byte[] decrypt(byte[] src, byte[] key, byte[] info, int ivSize) throws Exception {
        Method method = AppleCencUtils.class.getDeclaredMethod("decryptSample",
                byte[].class, int.class, int.class, byte[].class, byte[].class, int.class, int.class);
        method.setAccessible(true);
        return (byte[]) method.invoke(null, src, 0, src.length, key, info, 0, ivSize);
    }

    private static Cipher cipher(int mode, byte[] key, byte[] iv8) throws Exception {
        byte[] iv16 = new byte[16];
        System.arraycopy(iv8, 0, iv16, 0, 8);
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv16));
        return cipher;
    }

    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passCount++;
            log.info("  ✅ {}", name);
        } else {
            failCount++;
            log.info("  ❌ {}", name);
        }
    }
}
