package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.utils.DownloadUtils;
import com.sqmusicplus.v3.utils.Mp4TagFallback;
import com.sqmusicplus.v3.utils.SafeFileUtil;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.concurrent.Semaphore;

/**
 * apple 音频获取：解析清单 → 校验 → 解密落盘 → 校验 → 重封装
 * <p>替代"getDownloadUrl 返回一个 URL 再让框架 HTTP 下回来"那条路：
 * HLS 分片 + FairPlay 解密本来就要在进程内做，绕一圈 HTTP 只会多一次回环和一份磁盘拷贝。</p>
 *
 * @author shang
 */
@Slf4j
public final class AppleAudioFetcher {

    /**
     * 同时解密的歌曲数上限
     * <p>下载线程是虚拟线程、没有上限，整张专辑 20 首会同时开 20 路 Apple 分片拉取，
     * 既容易被限速也会把带宽打满。这里按 3 路排队。</p>
     */
    private static final int MAX_CONCURRENCY = 3;

    private static final Semaphore CONCURRENCY = new Semaphore(MAX_CONCURRENCY);

    /**
     * 残留清理只跑一次（进程崩过的话临时目录里可能留着上次的 200MB 文件）
     */
    private static final java.util.concurrent.atomic.AtomicBoolean SWEEP_DONE =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * 超过这个时间的中间文件视为上次异常退出的残留
     */
    private static final long STALE_MILLIS = 60 * 60 * 1000L;

    private AppleAudioFetcher() {
    }

    /**
     * 取一首歌的解密音频
     *
     * @param adamId             Apple 歌曲 id
     * @param br                 目标档位（决定 quality 与码率），可为 null（用清单第一条）
     * @param expectedDurationMs Apple 返回的时长，用于校验完整性，可为 null
     * @return 解密并重封装后的临时文件（调用方负责删除或移走）
     * @throws IOException 解析/解密/校验失败
     */
    public static FetchResult fetch(String adamId, PlugBrType br, Long expectedDurationMs) throws IOException {
        if (StringUtils.isBlank(adamId)) {
            throw new IOException("adamId 为空");
        }
        String quality = br == null ? null : br.getValue();
        sweepStaleTempFiles();
        AppleDownloadTrace.info("获取任务受理：adamId={}，quality={}，期望时长={}ms，临时目录={}",
                adamId, quality, expectedDurationMs, DownloadUtils.getProgramTempDir().getAbsolutePath());

        long waitStart = System.nanoTime();
        int using = MAX_CONCURRENCY - CONCURRENCY.availablePermits();
        if (using >= MAX_CONCURRENCY) {
            AppleDownloadTrace.info("解密并发已满（{}/{} 路在跑），本首排队等待许可", using, MAX_CONCURRENCY);
        }
        CONCURRENCY.acquireUninterruptibly();
        long waitedMs = (System.nanoTime() - waitStart) / 1_000_000L;
        if (waitedMs > 50) {
            AppleDownloadTrace.info("已拿到解密许可（排队 {}ms，当前并行 {} 路）", waitedMs,
                    MAX_CONCURRENCY - CONCURRENCY.availablePermits());
        } else {
            AppleDownloadTrace.debug("已拿到解密许可（无需排队，当前并行 {} 路）",
                    MAX_CONCURRENCY - CONCURRENCY.availablePermits());
        }
        try {
            AppleDownloadTrace.stage("解析播放清单");
            long resolveStart = System.nanoTime();
            AppleStreamUtils.StreamPlan plan = AppleStreamUtils.resolve(adamId, quality);
            AppleDownloadTrace.mark("清单解析", resolveStart);
            logPlan(plan);

            AppleDownloadTrace.stage("校验下载计划");
            AppleDownloadValidator.validatePlan(plan, br);
            AppleDownloadTrace.info("计划校验通过：来源 {}，编码器 {}，{} 个分片，加密方式 {}",
                    plan.getPlaylistSource(), plan.getCodec(), plan.getSegments().size(), plan.getKeyMethod());

            AppleDownloadTrace.stage("拉流解密");
            File raw = File.createTempFile("apple_dl_" + adamId + "_", ".m4a",
                    DownloadUtils.getProgramTempDir());
            AppleDownloadTrace.info("临时文件：{}（父目录可写={}，剩余空间={}）",
                    raw.getAbsolutePath(), raw.getParentFile().canWrite(),
                    raw.getParentFile().getUsableSpace() / 1024 / 1024 + "MB");
            //重封装产物；交付出去的是它还是 raw，看 ffmpeg 是否可用
            File standard = null;
            //最终要交给调用方的文件，finally 里除了它，其余中间产物全部删掉
            File deliver = null;
            try {
                long decryptStart = System.nanoTime();
                decryptTo(plan, raw);
                AppleDownloadTrace.mark("解密写出", decryptStart);
                AppleDownloadTrace.info("解密产物：{} 字节（清单预估 {}{}）", raw.length(), plan.getTotalBytes(),
                        plan.getTotalBytes() > 0
                                ? "，差 " + (raw.length() - plan.getTotalBytes()) + " 字节" : "（清单未给总大小）");

                AppleDownloadTrace.stage("解密结果校验");
                AppleDownloadValidator.validateFile(raw, plan.getCodec(), expectedDurationMs);

                AppleDownloadTrace.stage("重封装为标准 m4a");
                long remuxStart = System.nanoTime();
                //分片 MP4 写标签有风险，先重封装成标准 m4a；ffmpeg 不可用时保持原样
                standard = AppleTranscodeUtils.remuxToStandardM4a(raw);
                if (standard != null) {
                    AppleDownloadTrace.mark("重封装", remuxStart);
                    AppleDownloadTrace.info("重封装结果：{} → {}（{} → {} 字节）",
                            raw.getName(), standard.getName(), raw.length(), standard.length());
                    AppleDownloadValidator.validateFile(standard, plan.getCodec(), expectedDurationMs);
                    //提前体检：顶层没有合法 mdat 的容器，标签库一定写不进（现在 m4a 走 ffmpeg，体检只用于排障）
                    if (Mp4TagFallback.hasLocatableMdat(standard)) {
                        AppleDownloadTrace.debug("重封装产物容器体检通过：{}", Mp4TagFallback.inspect(standard));
                    } else {
                        AppleDownloadTrace.warn("重封装产物顶层找不到合法 mdat，标签写入由 ffmpeg 重新封装：{}，盒子=[{}]",
                                standard.getName(), Mp4TagFallback.inspect(standard));
                    }
                    deliver = standard;
                    return new FetchResult(standard, plan);
                }
                AppleDownloadTrace.warn("重封装被跳过（ffmpeg 不可用或执行失败），直接用解密产物继续：{}",
                        raw.getName());
                deliver = raw;
                return new FetchResult(raw, plan);
            } catch (IOException e) {
                AppleDownloadTrace.error("拉流/解密阶段失败：{}", e.getMessage(), e);
                throw e;
            } catch (RuntimeException e) {
                AppleDownloadTrace.error("解密过程抛未预期异常", e);
                throw new IOException("apple 解密失败：" + e.getMessage(), e);
            } finally {
                //不论成功失败，只留交付文件：解密但未重封装的 raw、校验失败的 standard 一律删除
                cleanup(raw, deliver);
                if (standard != null) {
                    cleanup(standard, deliver);
                }
            }
        } finally {
            CONCURRENCY.release();
        }
    }

    /**
     * 清掉上次异常退出留下的中间文件
     * <p>只认本插件自己的命名（{@code apple_dl_*}、{@code *_std.m4a}、{@code *.ffmpeg-tag.m4a}、
     * {@code *.tagbak}），并且只删 1 小时前的，避免误删正在跑的任务。</p>
     */
    private static void sweepStaleTempFiles() {
        if (!SWEEP_DONE.compareAndSet(false, true)) {
            return;
        }
        File dir = DownloadUtils.getProgramTempDir();
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long deadline = System.currentTimeMillis() - STALE_MILLIS;
        int removed = 0;
        long bytes = 0;
        for (File file : files) {
            if (file == null || !file.isFile()) {
                continue;
            }
            String name = file.getName();
            boolean ours = name.startsWith("apple_dl_")
                    || name.startsWith("apple_stream_")
                    || name.endsWith("_std.m4a")
                    || name.endsWith(".ffmpeg-tag.m4a")
                    || name.endsWith(".tagbak");
            if (!ours || file.lastModified() > deadline) {
                continue;
            }
            long size = file.length();
            if (file.delete()) {
                removed++;
                bytes += size;
            }
        }
        if (removed > 0) {
            log.info("清理上次残留的中间文件 {} 个，释放 {}MB（目录 {}）",
                    removed, bytes / 1024 / 1024, dir.getAbsolutePath());
        }
    }

    /**
     * 删掉中间文件：只要不是最终交付的那个，不管本次成功还是失败都清掉
     * <p>之前成功时留 raw、失败时留 {@code _std.m4a}，200MB 的歌一首失败就能在临时目录堆一份垃圾；
     * 现在统一成"只留交付文件"。</p>
     *
     * @param file    待清理文件
     * @param deliver 本次要交给调用方的文件（可能为 null，表示本次没有交付物）
     */
    private static void cleanup(File file, File deliver) {
        if (file == null || (deliver != null && deliver.equals(file))) {
            return;
        }
        if (!file.exists()) {
            return;
        }
        long size = file.length();
        AppleDownloadTrace.info("清理中间文件：{}（{} 字节）", file.getName(), size);
        SafeFileUtil.safeDelete(file);
    }

    /**
     * 把流计划打印成一段可读的排查信息
     * <p>密钥类字段一律走 {@link AppleDownloadTrace#secret}，只打长度和哈希前缀，
     * 避免日志里出现可直接使用的密钥/令牌。</p>
     *
     * @param plan 流计划
     */
    private static void logPlan(AppleStreamUtils.StreamPlan plan) {
        if (!log.isInfoEnabled()) {
            return;
        }
        AppleDownloadTrace.info("清单摘要：请求音质={}，实际编码器={}，来源={}，变体 {} 个，分片 {} 个，总字节 {}",
                plan.getRequestedQuality(), plan.getCodec(), plan.getPlaylistSource(),
                plan.getVariants() == null ? 0 : plan.getVariants().size(),
                plan.getSegments() == null ? 0 : plan.getSegments().size(), plan.getTotalBytes());
        AppleDownloadTrace.info("清单地址：{}", plan.getPlaylistUrl());
        AppleDownloadTrace.info("init 段：{}（offset={}，length={}）",
                plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength());

        if (plan.getVariants() != null && !plan.getVariants().isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (AppleStreamUtils.Variant variant : plan.getVariants()) {
                if (sb.length() > 0) {
                    sb.append("；");
                }
                sb.append("audio=").append(variant.getAudio())
                        .append(",codecs=").append(variant.getCodecs())
                        .append(",bandwidth=").append(variant.getBandwidth());
            }
            AppleDownloadTrace.debug("可选变体：{}", sb);
        }
        if (plan.getAudioGroups() != null && !plan.getAudioGroups().isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (AppleStreamUtils.AudioGroup group : plan.getAudioGroups()) {
                if (sb.length() > 0) {
                    sb.append("；");
                }
                sb.append(group.getGroupId()).append("=").append(group.getName());
            }
            AppleDownloadTrace.info("音频组：{}", sb);
        }

        AppleDownloadTrace.info("加密：method={}，keyUri={}，多密钥={}，prefetch={}，模板可用={}",
                plan.getKeyMethod(), plan.getKeyUri(), plan.isKeyMulti(), plan.isKeyPrefetch(),
                plan.isKeyTemplateAvailable());
        if (plan.getKeys() != null) {
            for (int i = 0; i < plan.getKeys().size(); i++) {
                AppleStreamUtils.KeyInfo key = plan.getKeys().get(i);
                AppleDownloadTrace.info("密钥[{}]：覆盖 {} 片，uri={}，prefetch={}，模板={}，{}{}",
                        i, key.getSegmentCount(), shorten(key.getKeyUri()), key.isPrefetch(),
                        key.isTemplateAvailable(),
                        AppleDownloadTrace.secret("contentKey", key.getContentKey()),
                        key.getDecryptionKey() == null ? "，decryptionKey=null"
                                : "，" + AppleDownloadTrace.secret("decryptionKey", key.getDecryptionKey()));
            }
        }
        AppleDownloadTrace.info("主密钥：{}，{}",
                AppleDownloadTrace.secret("contentKey", plan.getContentKey()),
                AppleDownloadTrace.secret("decryptionKey", plan.getDecryptionKey()));

        AppleStreamUtils.EncryptionInfo enc = plan.getEncryption();
        if (enc == null) {
            AppleDownloadTrace.warn("加密头信息为空：没拉到 init 段或清单没有 tenc，无法判断密钥是否为 KID");
        } else {
            AppleDownloadTrace.info("加密头：scheme={}，perSampleIvSize={}，constantIvSize={}，"
                            + "crypt={}/skip={}，protectedSample={}，sampleInfoSize={}，首片样本数={}，"
                            + "首样本明文={}/密文={}",
                    enc.getScheme(), enc.getPerSampleIvSize(), enc.getConstantIvSize(),
                    enc.getCryptByteBlock(), enc.getSkipByteBlock(), enc.isProtectedSample(),
                    enc.getSampleInfoSize(), enc.getSampleCount(),
                    enc.getFirstSampleClear(), enc.getFirstSampleEncrypted());
            if (StringUtils.isNotBlank(enc.getKid())) {
                AppleDownloadTrace.info("加密头 KID={}（与主密钥 decryptionKey 相同={}）",
                        enc.getKid(), enc.getKid().equalsIgnoreCase(plan.getDecryptionKey()));
            }
        }
        AppleDownloadTrace.info("密钥自检：encryptionChecked={}，keyIsKid={}{}",
                plan.isEncryptionChecked(), plan.isKeyIsKid(),
                plan.isKeyIsKid() ? "（⚠ 上游给的是 KID，用它解密只会得到噪声）" : "");

        if (plan.getNotes() != null && !plan.getNotes().isEmpty()) {
            for (String note : plan.getNotes()) {
                AppleDownloadTrace.warn("清单提示：{}", note);
            }
        }
        if (plan.getSegments() != null && !plan.getSegments().isEmpty()) {
            AppleStreamUtils.Segment first = plan.getSegments().get(0);
            AppleStreamUtils.Segment last = plan.getSegments().get(plan.getSegments().size() - 1);
            AppleDownloadTrace.debug("首片：offset={}，length={}，keyUri={}",
                    first.getOffset(), first.getLength(), shorten(first.getKeyUri()));
            AppleDownloadTrace.debug("末片：offset={}，length={}，keyUri={}",
                    last.getOffset(), last.getLength(), shorten(last.getKeyUri()));
        }
    }

    /**
     * 密钥 URI 太长，日志里只留尾部（skd://itunes.apple.com/...）
     *
     * @param uri URI
     * @return 缩短后的 URI
     */
    private static String shorten(String uri) {
        if (uri == null) {
            return "null";
        }
        return uri.length() <= 60 ? uri : "..." + uri.substring(uri.length() - 57);
    }

    /**
     * 按加密方式选解密路径
     *
     * @param plan 流计划
     * @param out  输出文件
     * @throws IOException 解密失败
     */
    private static void decryptTo(AppleStreamUtils.StreamPlan plan, File out) throws IOException {
        if (AppleDownloadValidator.isFairplay(plan)) {
            //cbcs + FairPlay：没有可交给 ffmpeg 的 AES 密钥，只能按样本解
            AppleDownloadTrace.info("解密方式：FairPlay 模板（cbcs），{} 个分片，逐片 moof 重建", plan.getSegments().size());
            try (OutputStream os = Files.newOutputStream(out.toPath())) {
                AppleFairplayUtils.decrypt(plan, os);
            }
            return;
        }
        String keyHex = plan.getDecryptionKey();
        if (StringUtils.isBlank(keyHex)) {
            throw new IOException("清单未加密但没有解密密钥，无法确认下到的是明文（检查 wrapper /key 返回）");
        }
        //cenc：先落加密文件，再交给 ffmpeg 解（这条是真正的 AES-CTR，-decryption_key 可用）
        AppleDownloadTrace.info("解密方式：cenc（AES-CTR），{} 个分片，密钥 {}",
                plan.getSegments().size(), AppleDownloadTrace.secret("key", keyHex));
        File encrypted = AppleStreamUtils.writeEncryptedToTemp(plan);
        AppleDownloadTrace.info("已拼出加密流：{}（{} 字节），交给 ffmpeg -decryption_key 解密",
                encrypted.getName(), encrypted.length());
        try {
            AppleStreamUtils.decrypt(encrypted, keyHex, out);
        } finally {
            SafeFileUtil.safeDelete(encrypted);
        }
    }

    /**
     * 获取结果
     */
    @Getter
    public static class FetchResult {
        /** 解密后的音频文件（临时文件，调用方负责移走或删除） */
        private final File file;
        /** 流计划，含编码器等元信息 */
        private final AppleStreamUtils.StreamPlan plan;

        FetchResult(File file, AppleStreamUtils.StreamPlan plan) {
            this.file = file;
            this.plan = plan;
        }
    }
}
