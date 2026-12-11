package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.plug.apple.temari.TemariTemplate;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * @Classname AppleFairplayCli
 * @Description 本地解密命令行：把 /encrypted 下到的原始文件和 /template 导出的模板放在一起解
 * <p>为什么需要独立命令行：alac/atmos 是 SAMPLE-AES(cbcs) + FairPlay 模板，<b>没有可以贴给 ffmpeg 的 hex 密钥</b>，
 * 真正密钥由 temari 引擎从 ctx 表现算，只能在进程内解。aac(cenc) 才走 {@code ffmpeg -decryption_key}。</p>
 * <p>用法：</p>
 * <pre>
 * java -cp "target/classes;target/test-classes;依赖" com.sqmusicplus.v3.plug.apple.utils.AppleFairplayCli \
 *      536115195_alac_enc.m4a 536115195_template.json 536115195_alac.m4a
 * </pre>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
@Slf4j
public final class AppleFairplayCli {

    private AppleFairplayCli() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 3) {
            log.info("用法: AppleFairplayCli <加密文件 enc.m4a> <模板 template.json> <输出 明文.m4a>");
            log.info("  加密文件：GET /api/plug/apple/stream/encrypted?adamId=xxx 下载所得");
            log.info("  模板文件：GET /api/plug/apple/stream/template?adamId=xxx 下载所得");
            log.info("提示：aac(cenc) 不需要模板，直接用 ffmpeg -decryption_key <hex> 解；只有 alac/atmos 才走这里");
            return;
        }
        Path encFile = Path.of(args[0]);
        Path tplFile = Path.of(args[1]);
        Path outFile = Path.of(args[2]);
        if (!Files.isRegularFile(encFile)) {
            log.error("加密文件不存在：{}", encFile.toAbsolutePath());
            return;
        }
        if (!Files.isRegularFile(tplFile)) {
            log.error("模板文件不存在：{}", tplFile.toAbsolutePath());
            return;
        }

        JSONObject payload = JSON.parseObject(Files.readString(tplFile, StandardCharsets.UTF_8));
        TemariTemplate template;
        try {
            template = TemariTemplate.fromJson(payload);
        } catch (IllegalArgumentException e) {
            log.error("模板解析失败（{}）：这个 json 不像 wrapper /key 返回的 40020 模板，确认是不是下错了文件", e.getMessage());
            return;
        }

        byte[] data = Files.readAllBytes(encFile);
        log.info("输入 {} 字节，开始解密：{}", data.length, encFile.getFileName());
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(outFile), 1 << 16)) {
            //整份文件喂进去：init 等非 moof 的 box 会原样透传，遇到 moof 才按 cbcs 解样本
            long written = AppleFairplayUtils.decryptFragment(data, template, out);
            out.flush();
            log.info("解密完成：写出 {} 字节 -> {}", written, outFile.toAbsolutePath());
        }
        log.info("校验: ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 {}",
                outFile.getFileName());
    }
}
