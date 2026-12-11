package com.sqmusicplus.v3.plug.apple.temari;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * @Classname TemariTemplateTest
 * @Description FairPlay 模板解密的移植校验：同一份输入，Java 的输出必须和 amdl(Go) 逐字节一致
 * <p>测试向量来自 amdl 的 {@code internal/temari/temari_test.go}：
 * prefetch 模板 + {@code rand.New(rand.NewSource(1)).Read()} 生成的 4101 字节，
 * Go 侧解密后的 sha256 是 {@code d325a0e0...}。<b>只有移植完全正确才会命中这个值</b>，
 * 任何一处 uint32 环绕、逻辑右移或表偏移写错都会得到不同的哈希。</p>
 * <p>输入文件由 {@code gorand.py} 复现 Go 的 (607,273) 加法滞后斐波那契发生器生成，
 * 前 8 字节 {@code 52fdfc072182654f} 是 Go seed=1 的固定开头，可用来核对生成器本身没跑偏。</p>
 * <p>运行方式：直接执行 main 方法（本项目测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
@Slf4j
public class TemariTemplateTest {

    /**
     * Go 侧 sha256(temari.Decrypt(4101 字节)) 的期望值
     */
    private static final String GOLDEN_SHA256 =
            "d325a0e0dfb2d9bf0637bfd0b4addbcabea266708e5989cea4b30707f930e302";

    private static final Path RES = Path.of("src/test/resources/temari");

    private static int passCount;
    private static int failCount;

    public static void main(String[] args) throws Exception {
        testGolden();
        testTailAndInPlace();
        log.info("\n======================================================");
        log.info("  TemariTemplateTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
        if (failCount > 0) {
            throw new IllegalStateException("有 " + failCount + " 项未通过");
        }
    }

    /**
     * 核心用例：输入相同 → 输出必须完全相同（比 sha256，不是"看起来像音频"）
     */
    private static void testGolden() throws Exception {
        log.info("\n########## 与 Go 版逐字节比对（prefetch golden） ##########");
        TemariTemplate template = loadTemplate();
        byte[] input = Files.readAllBytes(RES.resolve("golden-input-4101.bin"));
        check("输入长度 4101", input.length == 4101);
        check("输入开头是 Go seed=1 的固定序列",
                "52fdfc072182654f".equals(hex(Arrays.copyOf(input, 8))));

        byte[] out = new byte[input.length];
        template.decryptInto(out, input);
        String sha = sha256(out);
        log.info("  Java 输出 sha256 = {}", sha);
        log.info("  Go   期望 sha256 = {}", GOLDEN_SHA256);
        check("解密结果与 Go 版完全一致", GOLDEN_SHA256.equals(sha));
        check("确实解密了（不是原样返回）", !Arrays.equals(input, out));
    }

    /**
     * 尾巴不足 16 字节要原样保留，且就地解密与分开数组结果一致
     */
    private static void testTailAndInPlace() throws Exception {
        log.info("\n########## 尾巴与就地解密 ##########");
        TemariTemplate template = loadTemplate();
        byte[] input = Files.readAllBytes(RES.resolve("golden-input-4101.bin"));

        byte[] out = new byte[input.length];
        template.decryptInto(out, input);
        int head = input.length / 16 * 16;
        check("尾巴 5 字节原样保留", Arrays.equals(
                Arrays.copyOfRange(input, head, input.length),
                Arrays.copyOfRange(out, head, out.length)));

        byte[] inPlace = input.clone();
        template.decryptInto(inPlace, inPlace);
        check("就地解密结果与分开数组一致", Arrays.equals(out, inPlace));

        //长度不足 16 时不应该有任何改动
        byte[] tiny = Arrays.copyOf(input, 15);
        byte[] tinyOut = new byte[15];
        template.decryptInto(tinyOut, tiny);
        check("不足 16 字节原样返回", Arrays.equals(tiny, tinyOut));
    }

    private static TemariTemplate loadTemplate() throws Exception {
        String json = Files.readString(RES.resolve("prefetch-template.json"), StandardCharsets.UTF_8);
        JSONObject payload = JSON.parseObject(json);
        return TemariTemplate.fromJson(payload);
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return hex(digest.digest(data));
    }

    private static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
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
