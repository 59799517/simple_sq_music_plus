package com.sqmusicplus.v3.controller;

import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.config.AjaxResult;
import com.sqmusicplus.v3.plug.apple.utils.AppleCencUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleDownloadTrace;
import com.sqmusicplus.v3.plug.apple.utils.AppleFairplayUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleQualityUtils;
import com.sqmusicplus.v3.plug.apple.utils.AppleStreamUtils;
import com.sqmusicplus.v3.plug.apple.utils.WrapperLiteApiUtils;
import com.sqmusicplus.v3.utils.DownloadUtils;
import com.sqmusicplus.v3.utils.StringUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * @Classname AppleStreamController
 * @Description Apple Music 下载 / 解密联调接口（本地、NAS 直接用 curl 拉）
 * <p>四个接口，按「先看计划，再决定从哪下」的顺序用：</p>
 * <ul>
 *     <li>{@code GET /api/plug/apple/stream/plan}：返回完整计划——音频流清单、init 段、分片列表、
 *         skd:// 密钥引用、contentKey（base64）与 32 位 hex 密钥、现成的 ffmpeg 命令，
 *         以及本服务上可直接下载的加密/解密地址；</li>
 *     <li>{@code GET /api/plug/apple/stream/encrypted}：服务端把 init + 分片拼好后直接下发<b>加密</b> m4a，
 *         本地用 hex 密钥自己解；</li>
 *     <li>{@code GET /api/plug/apple/stream/decrypted}：服务端下完顺手用 ffmpeg 解密，直接下发<b>明文</b> m4a；</li>
 *     <li>{@code GET /api/plug/apple/stream/key}：只取密钥（base64 + hex）。</li>
 * </ul>
 * <p>接口和项目其它接口一样要登录：先 {@code POST /api/config/login} 拿 token，
 * 之后每个请求带 {@code sqmusic: <token>} 头即可（也认 {@code Authorization: Bearer <token>}）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/3
 * @Created by SQ
 */
@Slf4j
@RestController
@RequestMapping("/api/plug/apple/stream")
public class AppleStreamController {

    /**
     * 下载计划：给本地脚本/NAS 用的全部参数
     *
     * @param adamId   歌曲 id
     * @param quality  目标音质，可填 PlugBrType 的 id（apple_alac_2000）或 value（alac），留空用清单第一条
     * @param baseUrl  生成下载地址用的前缀（服务在反代后面时手动指定，如 http://192.168.31.70:8080）
     * @param withPlaylist 是否把清单原文也带回来（调试 wrapper 输出时用）
     * @param request  用于推导本机地址
     * @return 计划 JSON
     */
    @GetMapping("/plan")
    public AjaxResult plan(@RequestParam("adamId") String adamId,
                           @RequestParam(value = "quality", required = false) String quality,
                           @RequestParam(value = "baseUrl", required = false) String baseUrl,
                           @RequestParam(value = "withPlaylist", required = false, defaultValue = "false") boolean withPlaylist,
                           HttpServletRequest request) {
        AppleDownloadTrace.info("接口请求：GET /stream/plan，adamId={}，quality={}，withPlaylist={}",
                adamId, quality, withPlaylist);
        AppleStreamUtils.StreamPlan plan;
        try {
            plan = AppleStreamUtils.resolve(adamId, qualityValue(quality));
        } catch (IOException e) {
            log.warn("apple 流计划解析失败，adamId={}，原因：{}", adamId, e.getMessage());
            return AjaxResult.error(e.getMessage());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("adamId", plan.getAdamId());
        data.put("requestedQuality", plan.getRequestedQuality());
        data.put("codec", plan.getCodec());
        //无损两档在清单里同名，实际档位看这两个值（init 的 alac magic cookie）
        data.put("alacBitDepth", plan.getAlacBitDepth());
        data.put("alacSampleRate", plan.getAlacSampleRate());
        data.put("playlistSource", plan.getPlaylistSource());
        data.put("variants", plan.getVariants());
        data.put("audioGroups", plan.getAudioGroups());
        data.put("playlistUrl", plan.getPlaylistUrl());
        data.put("initUrl", plan.getInitUrl());
        data.put("initLength", plan.getInitLength());
        data.put("keyMethod", plan.getKeyMethod());
        data.put("keyUri", plan.getKeyUri());
        data.put("keyPrefetch", plan.isKeyPrefetch());
        data.put("keyTemplateAvailable", plan.isKeyTemplateAvailable());
        data.put("keyMulti", plan.isKeyMulti());
        data.put("keys", plan.getKeys());
        data.put("contentKey", plan.getContentKey());
        data.put("decryptionKey", plan.getDecryptionKey());
        data.put("keyIsKid", plan.isKeyIsKid());
        data.put("encryptionChecked", plan.isEncryptionChecked());
        data.put("encryption", plan.getEncryption());
        data.put("segmentCount", plan.getSegments().size());
        data.put("totalBytes", plan.getTotalBytes());
        data.put("segments", plan.getSegments());
        data.put("notes", plan.getNotes());
        data.put("localCommand", localCommand(plan));
        data.put("server", serverUrls(request, baseUrl, plan.getAdamId(), plan.getRequestedQuality()));
        if (withPlaylist) {
            data.put("masterM3u8", plan.getMasterM3u8());
            data.put("playlistM3u8", plan.getPlaylistM3u8());
        }
        return AjaxResult.success(data);
    }

    /**
     * 下发加密文件：init + 分片拼好原样输出，`curl -o enc.m4a` 之后自己用 hex 密钥解
     */
    @GetMapping("/encrypted")
    public void encrypted(@RequestParam("adamId") String adamId,
                          @RequestParam(value = "quality", required = false) String quality,
                          HttpServletResponse response) throws IOException {
        AppleStreamUtils.StreamPlan plan;
        try {
            plan = AppleStreamUtils.resolve(adamId, qualityValue(quality));
        } catch (IOException e) {
            log.warn("apple 加密流下载失败，adamId={}，原因：{}", adamId, e.getMessage());
            writeError(response, e.getMessage());
            return;
        }
        prepareDownload(response, plan, "enc");
        try (OutputStream out = response.getOutputStream()) {
            long written = AppleStreamUtils.writeEncrypted(plan, out);
            out.flush();
            if (plan.getTotalBytes() > 0 && written != plan.getTotalBytes()) {
                //清单预估和实际写入不一致时，客户端拿到的文件可能是截断的，先怀疑 BYTERANGE 解析
                log.warn("apple 加密流字节数对不上，adamId={}，清单预估 {}，实际写入 {}", adamId, plan.getTotalBytes(), written);
            }
        } catch (IOException e) {
            //响应头已经发出去了，改不了状态码；调用方按文件大小/ffprobe 判断是否完整
            log.error("apple 加密流下发中断，adamId={}", adamId, e);
        }
    }

    /**
     * 下发解密后的明文：服务端下完直接用 ffmpeg 解，NAS 当普通音频文件拉就行
     * <p>代价是服务端要落一次临时文件并跑一次 ffmpeg，适合验证，不适合大批量。</p>
     */
    @GetMapping("/decrypted")
    public void decrypted(@RequestParam("adamId") String adamId,
                          @RequestParam(value = "quality", required = false) String quality,
                          HttpServletResponse response) throws IOException {
        AppleDownloadTrace.info("接口请求：GET /stream/decrypted，adamId={}，quality={}", adamId, quality);
        AppleStreamUtils.StreamPlan plan;
        try {
            plan = AppleStreamUtils.resolve(adamId, qualityValue(quality));
        } catch (IOException e) {
            log.warn("apple 明文流下载失败，adamId={}，原因：{}", adamId, e.getMessage());
            writeError(response, e.getMessage());
            return;
        }
        File encrypted = null;
        File decrypted = null;
        try {
            if (isFairplay(plan)) {
                //alac/atmos 是 cbcs + FairPlay 模板：没有 AES 密钥可给 ffmpeg，只能按样本解密
                decrypted = File.createTempFile("apple_fp_" + adamId + "_", ".m4a", DownloadUtils.getProgramTempDir());
                try (OutputStream out = Files.newOutputStream(decrypted.toPath())) {
                    AppleFairplayUtils.decrypt(plan, out);
                }
                prepareDownload(response, plan, "dec");
                response.setContentLengthLong(decrypted.length());
                try (OutputStream out = response.getOutputStream()) {
                    Files.copy(decrypted.toPath(), out);
                    out.flush();
                }
                return;
            }
            if (plan.isKeyIsKid()) {
                //KID 当密钥解出来是噪声，直接下载只会让调用方以为“解密成功”，这里提前拦下
                writeError(response, "拿到的不是内容密钥：decryptionKey 与 init 里 tenc 的 KID 相同（"
                        + plan.getDecryptionKey() + "），用它解出来是纯噪声。"
                        + "走 wrapper /m3u8（skd:// 每曲密钥）才能拿到真密钥，/webplayback 这条不行");
                return;
            }
            encrypted = AppleStreamUtils.writeEncryptedToTemp(plan);
            File target = encrypted;
            if (StringUtils.isNotBlank(plan.getDecryptionKey())) {
                decrypted = File.createTempFile("apple_dec_" + adamId + "_", ".m4a", DownloadUtils.getProgramTempDir());
                target = AppleStreamUtils.decrypt(encrypted, plan.getDecryptionKey(), decrypted);
            }
            prepareDownload(response, plan, target == encrypted ? "plain" : "dec");
            response.setContentLengthLong(target.length());
            try (OutputStream out = response.getOutputStream()) {
                Files.copy(target.toPath(), out);
                out.flush();
            }
        } catch (IOException e) {
            log.error("apple 明文流下发失败，adamId={}", adamId, e);
            if (!response.isCommitted()) {
                writeError(response, e.getMessage());
            }
        } finally {
            deleteQuietly(encrypted);
            if (decrypted != null && decrypted != encrypted) {
                deleteQuietly(decrypted);
            }
        }
    }

    /**
     * 导出 FairPlay 模板（alac / atmos 本地解密用）
     * <p><b>为什么单独一个接口</b>：alac 这条流的 wrapper {@code /key} 返回的是 40020 模板
     * （{@code ctx} 32KB 查找表 + {@code state} 8KB + 五个 x86 入口寄存器），真正的 AES 密钥由 temari
     * 轮函数从 ctx 表现算，<b>永远不以明文出现</b>，所以拿不到能贴给 ffmpeg 的 32 位 hex。
     * 要本地解，只能把这个模板原样存成 json，交给 {@code AppleFairplayCli} 在进程内解。</p>
     * <p>不传 uri 时导出主密钥（覆盖分片最多的那把）的模板。</p>
     *
     * @param adamId 歌曲 id
     * @param uri    m3u8 里 EXT-X-KEY 的 skd:// 地址，留空用主密钥
     * @return 模板 json 文件（可直接 {@code curl -o xxx_template.json}）
     */
    @GetMapping("/template")
    public void template(@RequestParam("adamId") String adamId,
                         @RequestParam(value = "uri", required = false) String uri,
                         HttpServletResponse response) throws IOException {
        String keyUri = uri;
        if (StringUtils.isBlank(keyUri)) {
            try {
                keyUri = AppleStreamUtils.resolve(adamId, null).getKeyUri();
            } catch (IOException e) {
                writeError(response, e.getMessage());
                return;
            }
        }
        if (StringUtils.isBlank(keyUri)) {
            writeError(response, "这首歌的清单里没有 EXT-X-KEY，未加密，不需要模板：/encrypted 下到的就是明文");
            return;
        }
        if (AppleStreamUtils.isInlineKey(keyUri)) {
            writeError(response, "这把密钥是清单内嵌的 data URI，不是 FairPlay 模板，不需要导出："
                    + "用 /key 拿 32 位 hex 交给 ffmpeg 即可");
            return;
        }
        JSONObject payload = WrapperLiteApiUtils.keyPayload(adamId, keyUri);
        if (payload == null) {
            writeError(response, "wrapper /key 调用失败（uri=" + abbreviateKeyUri(keyUri) + "）：检查 wrapper 是否可达、登录态是否有效");
            return;
        }
        if (StringUtils.isBlank(payload.getString("ctx")) || StringUtils.isBlank(payload.getString("state"))) {
            writeError(response, "wrapper 没返回 ctx/state 模板：这条流是 cenc（AAC），"
                    + "不用模板，直接 /key 拿 32 位 hex 交给 ffmpeg -decryption_key");
            return;
        }
        response.setContentType("application/json;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + adamId + "_template.json\"");
        response.setHeader("X-Apple-Key-Uri", abbreviateKeyUri(keyUri));
        response.getWriter().write(payload.toJSONString());
        response.getWriter().flush();
    }

    /**
     * 密钥自检：只拉第一个分片的头部，在服务端解密几百帧，看解出来的到底像不像 AAC
     * <p>不落盘、不调 ffmpeg。用来回答「这把 decryptionKey 到底能不能用」——ffmpeg 解错了也返回 0，
     * 光看退出码和时长判断不出来。</p>
     * <p>判据：正常 AAC 帧首元素只可能是 SCE(000)/CPE(001)，占比 99% 以上；
     * 密钥错则是均匀随机，八种取值各约 12.5%。</p>
     */
    @GetMapping("/verify")
    public AjaxResult verify(@RequestParam("adamId") String adamId,
                             @RequestParam(value = "quality", required = false) String quality) {
        AppleDownloadTrace.info("接口请求：GET /stream/verify，adamId={}，quality={}", adamId, quality);
        AppleStreamUtils.StreamPlan plan;
        try {
            plan = AppleStreamUtils.resolve(adamId, qualityValue(quality));
        } catch (IOException e) {
            return AjaxResult.error(e.getMessage());
        }
        AppleCencUtils.VerifyResult result = AppleCencUtils.verify(plan);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("adamId", plan.getAdamId());
        data.put("codec", plan.getCodec());
        data.put("playlistSource", plan.getPlaylistSource());
        data.put("keyIsKid", plan.isKeyIsKid());
        data.put("encryptionChecked", plan.isEncryptionChecked());
        data.put("verify", result);
        data.put("notes", plan.getNotes());
        return AjaxResult.success(data);
    }

    /**
     * 这首歌到底支持哪些音质：逐条音频流读 init 段里的真实参数
     * <p>和搜索接口里的 {@code brTypes} 不一样：那边是把清单映射成档位（够 UI 用），这里会真的拉每条流的
     * init 头部，读 ALACSpecificConfig / AudioSpecificConfig，所以能看到 24bit/96kHz 这种确切值。
     * 代价是一首歌要 2N 次 CDN 请求（N=音频流数），适合详情页/排障，别放进搜索列表。</p>
     *
     * @param adamId 歌曲 id
     * @return 每条音频流的编码器、采样率、位深、声道 + 支持档位汇总
     */
    @GetMapping("/qualities")
    public AjaxResult qualities(@RequestParam("adamId") String adamId) {
        AppleDownloadTrace.info("接口请求：GET /stream/qualities，adamId={}", adamId);
        AppleQualityUtils.ProbeResult probe = AppleQualityUtils.probe(adamId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("adamId", adamId);
        data.put("playlistSource", probe.getPlaylistSource());
        data.put("masterUrl", probe.getMasterUrl());
        data.put("brTypes", probe.getBrTypes());
        data.put("qualities", probe.getQualities());
        data.put("summary", qualitySummary(probe));
        data.put("notes", probe.getNotes());
        return AjaxResult.success(data);
    }

    /**
     * 汇总：最高采样率/位深、有没有无损/高解析/全景声，外加一句给前端直接显示的话
     *
     * @param probe 探测结果
     * @return 汇总字段
     */
    private Map<String, Object> qualitySummary(AppleQualityUtils.ProbeResult probe) {
        Map<String, Object> summary = new LinkedHashMap<>();
        Integer maxSampleRate = null;
        Integer maxBitDepth = null;
        boolean lossless = false;
        boolean hiRes = false;
        boolean atmos = false;
        String best = null;
        for (AppleQualityUtils.QualityProbe quality : probe.getQualities()) {
            if (quality.getSampleRate() != null
                    && (maxSampleRate == null || quality.getSampleRate() > maxSampleRate)) {
                maxSampleRate = quality.getSampleRate();
            }
            if (quality.getBitDepth() != null
                    && (maxBitDepth == null || quality.getBitDepth() > maxBitDepth)) {
                maxBitDepth = quality.getBitDepth();
            }
            lossless = lossless || quality.isLossless();
            hiRes = hiRes || (quality.getSampleRate() != null && quality.getSampleRate() > 48_000);
            atmos = atmos || (quality.getCodec() != null && quality.getCodec().contains("atmos"));
            //按名义码率取最高的那条当「最好档」，同码率取采样率高的
            if (best == null || better(quality, probe, best)) {
                best = quality.getQualityId();
            }
        }
        summary.put("maxQualityId", best);
        summary.put("maxSampleRate", maxSampleRate);
        summary.put("maxBitDepth", maxBitDepth);
        summary.put("lossless", lossless);
        summary.put("hiRes", hiRes);
        summary.put("atmos", atmos);
        summary.put("display", displayText(best, maxBitDepth, maxSampleRate, atmos));
        return summary;
    }

    /**
     * 两条流谁更好：名义码率大的优先，一样大再看采样率/位深
     */
    private boolean better(AppleQualityUtils.QualityProbe candidate, AppleQualityUtils.ProbeResult probe, String bestId) {
        AppleQualityUtils.QualityProbe best = null;
        for (AppleQualityUtils.QualityProbe quality : probe.getQualities()) {
            if (quality.getQualityId() != null && quality.getQualityId().equals(bestId)) {
                best = quality;
                break;
            }
        }
        if (best == null) {
            return true;
        }
        int candidateBit = candidate.getBit() == null ? 0 : candidate.getBit();
        int bestBit = best.getBit() == null ? 0 : best.getBit();
        if (candidateBit != bestBit) {
            return candidateBit > bestBit;
        }
        int candidateRate = candidate.getSampleRate() == null ? 0 : candidate.getSampleRate();
        int bestRate = best.getSampleRate() == null ? 0 : best.getSampleRate();
        return candidateRate > bestRate;
    }

    /**
     * 给人看的一句话，如「高解析无损 24bit/96kHz」「无损 16bit/44.1kHz」
     */
    private String displayText(String bestId, Integer bitDepth, Integer sampleRate, boolean atmos) {
        if (atmos) {
            return "杜比全景声（E-AC-3）";
        }
        String depth = bitDepth == null ? "" : bitDepth + "bit";
        String rate = sampleRate == null ? "" : formatSampleRate(sampleRate);
        String params = depth.isEmpty() || rate.isEmpty() ? depth + rate : depth + "/" + rate;
        if (bestId == null) {
            return params.isEmpty() ? "未知（没解析出编码器）" : params;
        }
        PlugBrType bit = PlugBrType.findById(bestId);
        String name = bit == null ? bestId : bit.getValue();
        if ("alac-hires".equals(name)) {
            return "高解析无损 " + params;
        }
        if ("alac".equals(name)) {
            return "无损 " + params;
        }
        return name + (params.isEmpty() ? "" : " " + params);
    }

    /**
     * 48000 → 48kHz，44100 → 44.1kHz
     */
    private String formatSampleRate(int sampleRate) {
        if (sampleRate % 1000 == 0) {
            return (sampleRate / 1000) + "kHz";
        }
        return String.format("%.1fkHz", sampleRate / 1000.0);
    }

    /**
     * 只取解密密钥：不传 uri 时先解析清单，按清单里每把密钥分别换
     * <p>密钥有三种来源，不能一律去问 wrapper：</p>
     * <ul>
     *     <li>{@code URI="data:;base64,xxx"}：密钥内嵌在清单里（wrapper /webplayback 的产物），
     *         本地 base64 解出来就是 contentKey，调 wrapper /key 反而拿不到；</li>
     *     <li>{@code URI="skd://itunes.apple.com/P000000000/s1/e1"}：Apple 的<b>共享 prefetch 密钥</b>，
     *         wrapper 只接受 {@code adamId=0}（传真实歌曲 id 会被 400 拒绝），换到的是模板而非每首歌的密钥；</li>
     *     <li>其他 {@code skd://xxx}：普通的每曲密钥，用真实 adamId 找 wrapper /key 换。</li>
     * </ul>
     * <p><b>一份清单可能同时有 prefetch 和每曲两种密钥</b>（Apple enhancedHls 就是：第一段用共享密钥，
     * 其余用每曲密钥），所以这里按分片把每把都换一遍，返回 {@code keys} 数组。</p>
     */
    @GetMapping("/key")
    public AjaxResult key(@RequestParam("adamId") String adamId,
                          @RequestParam(value = "uri", required = false) String uri) {
        if (StringUtils.isBlank(uri)) {
            AppleStreamUtils.StreamPlan plan;
            try {
                plan = AppleStreamUtils.resolve(adamId, null);
            } catch (IOException e) {
                return AjaxResult.error(e.getMessage());
            }
            if (plan.getKeys().isEmpty()) {
                return AjaxResult.error("清单里没有 EXT-X-KEY，这首歌未加密，/encrypted 下到的就是明文，改名 .m4a 直接能播");
            }
            AppleStreamUtils.KeyInfo main = plan.getKeys().get(0);
            for (AppleStreamUtils.KeyInfo info : plan.getKeys()) {
                //主密钥就是 /plan 里 decryptionKey 对应的那把；alac 没有 hex，按覆盖分片数取最多的一把
                if (StringUtils.isNotBlank(plan.getDecryptionKey())
                        && plan.getDecryptionKey().equals(info.getDecryptionKey())) {
                    main = info;
                    break;
                }
                if (info.getSegmentCount() > main.getSegmentCount()) {
                    main = info;
                }
            }
            if (StringUtils.isBlank(main.getDecryptionKey())) {
                //alac/atmos：没有 hex 密钥，给模板地址和本地解密工具
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("adamId", adamId);
                data.put("keyMethod", plan.getKeyMethod());
                data.put("keyUri", abbreviateKeyUri(main.getKeyUri()));
                data.put("keyTemplateAvailable", main.isTemplateAvailable());
                data.put("keyPrefetch", main.isPrefetch());
                data.put("decryptionKey", null);
                data.put("explanation", main.isTemplateAvailable()
                        ? "wrapper 只返回了 ctx/state 模板：这条流是 SAMPLE-AES(cbcs) + FairPlay，"
                        + "contentKey 是上下文 blob 而不是 16 字节密钥，没有 32 位 hex 能给 ffmpeg/mp4decrypt"
                        : "wrapper /key 没返回可用密钥，先查 wrapper 登录态与日志（key retrieval failed）");
                data.put("howTo", "本地解：GET /api/plug/apple/stream/template?adamId=" + adamId
                        + " 存成 " + adamId + "_template.json，配合 /encrypted 下到的文件用 AppleFairplayCli 解；"
                        + "省事就直接 GET /api/plug/apple/stream/decrypted?adamId=" + adamId);
                data.put("keyMulti", plan.isKeyMulti());
                data.put("keys", plan.getKeys());
                data.put("notes", plan.getNotes());
                return AjaxResult.success(data);
            }
            AjaxResult result = keyResult(adamId, main.getKeyUri(), plan.getKeyMethod(), main.getContentKey(),
                    main.getDecryptionKey(), main.isPrefetch() ? "wrapper /key（共享 prefetch，adamId=0）" : "wrapper /key",
                    main.isPrefetch(), main.isTemplateAvailable());
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) result.get(AjaxResult.DATA_TAG);
            if (data != null) {
                data.put("keyMulti", plan.isKeyMulti());
                data.put("keys", plan.getKeys());
                data.put("keyIsKid", plan.isKeyIsKid());
                data.put("encryptionChecked", plan.isEncryptionChecked());
                data.put("encryption", plan.getEncryption());
                data.put("notes", plan.getNotes());
            }
            return result;
        }

        //指定了 uri：只换这一把，方便单独验证
        if (AppleStreamUtils.isInlineKey(uri)) {
            String base64 = AppleStreamUtils.inlineKeyBase64(uri);
            String hex = AppleStreamUtils.hexKey(base64);
            if (StringUtils.isBlank(hex)) {
                return AjaxResult.error("密钥是清单内嵌的 data URI，但 base64 解不出来：" + uri);
            }
            return keyResult(adamId, uri, null, base64, hex, "清单内嵌密钥（data URI）", false, false);
        }
        JSONObject payload = WrapperLiteApiUtils.keyPayload(adamId, uri);
        if (payload == null) {
            return AjaxResult.error("wrapper /key 调用失败（uri=" + abbreviateKeyUri(uri) + "）："
                    + "检查 wrapper 是否可达、登录态是否有效；wrapper 日志里会有具体原因（如 key retrieval failed）"
                    + (WrapperLiteApiUtils.isPrefetchKey(uri) ? "。注意 prefetch 密钥已自动改用 adamId=0，仍失败就是 wrapper 侧问题" : ""));
        }
        String contentKey = payload.getString("contentKey");
        boolean template = StringUtils.isNotBlank(payload.getString("ctx"));
        boolean prefetch = WrapperLiteApiUtils.isPrefetchKey(uri);
        if (StringUtils.isBlank(contentKey)) {
            return AjaxResult.error("wrapper /key 没返回 contentKey"
                    + (template ? "，只返回了 ctx/state 上下文模板：这条流是 SAMPLE-AES(cbcs)，需要用模板解（amdl 那套），"
                    + "16 字节 hex 解不了" : "，检查 wrapper 日志"));
        }
        String hex = AppleStreamUtils.hexKey(contentKey);
        if (StringUtils.isBlank(hex)) {
            //alac/atmos 走这里：contentKey 是几百字符的上下文 blob，不是 16 字节密钥，不存在 hex 形式
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("adamId", adamId);
            data.put("keyUri", abbreviateKeyUri(uri));
            data.put("keyTemplateAvailable", template);
            data.put("keyPrefetch", prefetch);
            data.put("contentKeyLength", contentKey.length());
            data.put("decryptionKey", null);
            data.put("explanation", "这条流是 SAMPLE-AES(cbcs) + FairPlay 模板：contentKey 是 " + contentKey.length()
                    + " 字符的上下文数据，真正密钥由 temari 引擎从 ctx 表现算，没有 32 位 hex 可给外部工具");
            data.put("howTo", "本地解：GET /api/plug/apple/stream/template?adamId=" + adamId
                    + " 存成 " + adamId + "_template.json，再用 AppleFairplayCli 解；"
                    + "或者直接 GET /api/plug/apple/stream/decrypted?adamId=" + adamId + " 拿服务端解好的明文");
            return AjaxResult.success(data);
        }
        return keyResult(adamId, uri, null, contentKey, hex,
                prefetch ? "wrapper /key（共享 prefetch，adamId=0）" : "wrapper /key", prefetch, template);
    }

    /**
     * 密钥统一返回结构
     *
     * @param prefetch         是否 Apple 共享 prefetch 密钥
     * @param templateAvailable wrapper 是否返回了 ctx/state 上下文模板
     */
    private AjaxResult keyResult(String adamId, String keyUri, String keyMethod, String contentKey,
                                 String decryptionKey, String keySource,
                                 boolean prefetch, boolean templateAvailable) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("adamId", adamId);
        data.put("keyUri", abbreviateKeyUri(keyUri));
        data.put("keyMethod", keyMethod);
        data.put("contentKey", contentKey);
        data.put("decryptionKey", decryptionKey);
        data.put("keySource", keySource);
        data.put("keyPrefetch", prefetch);
        data.put("keyTemplateAvailable", templateAvailable);
        data.put("decryptCommand", "ffmpeg -hide_banner -decryption_key " + decryptionKey
                + " -i " + adamId + "_enc.m4a -c copy " + adamId + ".m4a");
        if (decryptionKey == null || decryptionKey.length() != 32) {
            data.put("warning", "解密密钥不是 32 位 hex（" + (decryptionKey == null ? 0 : decryptionKey.length())
                    + " 位），ffmpeg 大概率解不了，先确认 keyMethod 与密钥来源");
        }
        if (prefetch) {
            data.put("note", "这条是 Apple 共享 prefetch 密钥：wrapper 只接受 adamId=0，换到的是共享上下文模板；"
                    + "如果 ffmpeg 解不开，说明这条流必须靠 ctx/state 模板解（SAMPLE-AES / cbcs）");
        }
        return AjaxResult.success(data);
    }

    /**
     * data URI 形式的密钥很长（整段 base64），日志/返回里截断一下，避免刷屏
     */
    private String abbreviateKeyUri(String keyUri) {
        if (keyUri == null || keyUri.length() <= 120) {
            return keyUri;
        }
        return keyUri.substring(0, 120) + "...";
    }

    // ---------------------------------------------------------------- 内部

    /**
     * 音质参数归一化：id 和 value 都收，其他原样透传（交给清单匹配兜底）
     */
    private String qualityValue(String quality) {
        if (StringUtils.isBlank(quality)) {
            return null;
        }
        PlugBrType byId = PlugBrType.findById(quality.trim());
        return byId == null ? quality.trim() : byId.getValue();
    }

    /**
     * 这条流是不是 FairPlay 模板解密（cbcs）
     * <p>两种判据取其一：清单/init 明确写了 cbcs；或者 wrapper 给的 contentKey 长成模板形态
     * （几百个字符，不是 16 字节）。后者是 aac→alac 切换时最容易被忽略的情况。</p>
     */
    private boolean isFairplay(AppleStreamUtils.StreamPlan plan) {
        AppleStreamUtils.EncryptionInfo info = plan.getEncryption();
        if (info != null && "cbcs".equalsIgnoreCase(info.getScheme())) {
            return true;
        }
        String contentKey = plan.getContentKey();
        return contentKey != null && contentKey.length() > 64;
    }

    /**
     * 本地手动跑的命令，直接贴到 NAS/PC 上执行
     */
    private Map<String, String> localCommand(AppleStreamUtils.StreamPlan plan) {
        Map<String, String> commands = new LinkedHashMap<>();
        String suffix = StringUtils.isBlank(plan.getCodec()) ? "" : "_" + plan.getCodec();
        String encFile = plan.getAdamId() + suffix + "_enc.m4a";
        String decFile = plan.getAdamId() + suffix + ".m4a";
        String key = StringUtils.isBlank(plan.getDecryptionKey()) ? "<没有密钥，见 notes>" : plan.getDecryptionKey();
        String scheme = plan.getEncryption() == null ? null : plan.getEncryption().getScheme();
        boolean cbcs = "cbcs".equalsIgnoreCase(scheme);
        boolean fairplay = plan.isKeyTemplateAvailable()
                || (cbcs && (plan.getDecryptionKey() == null || plan.getDecryptionKey().length() != 32));
        if (fairplay) {
            //alac/atmos：wrapper 只给 ctx/state 模板，密钥在 temari 引擎里现算，没有任何 hex 能交给外部工具
            commands.put("download", "GET /api/plug/apple/stream/encrypted?adamId=" + plan.getAdamId() + "  ->  " + encFile);
            commands.put("template", "GET /api/plug/apple/stream/template?adamId=" + plan.getAdamId() + "  ->  "
                    + plan.getAdamId() + "_template.json");
            commands.put("decrypt", "AppleFairplayCli " + encFile + " " + plan.getAdamId() + "_template.json " + decFile
                    + "（类名 com.sqmusicplus.v3.plug.apple.utils.AppleFairplayCli）");
            commands.put("avoid", "别用 ffmpeg -decryption_key，也别用 mp4decrypt：alac 是 SAMPLE-AES(cbcs) + FairPlay 模板，"
                    + "没有 32 位 hex 密钥，硬解出来全是噪声，而且退出码还是 0");
            commands.put("easiest", "不想本地解就直接 GET /api/plug/apple/stream/decrypted?adamId="
                    + plan.getAdamId() + "，服务端用同一套模板解密后下发明文");
        } else if (cbcs) {
            //cbcs 是 AES-CBC + pattern 加密，ffmpeg 的 -decryption_key 只按 cenc 处理，解出来必是噪声
            commands.put("decrypt", "mp4decrypt --key 1:" + key + " " + encFile + " " + decFile);
            commands.put("avoid", "别用 ffmpeg -decryption_key：它按 cenc 解 cbcs，退出码 0 但结果全是噪声");
        } else {
            commands.put("decrypt", "ffmpeg -hide_banner -decryption_key " + key + " -i " + encFile + " -c copy " + decFile);
        }
        commands.put("ffprobe", "ffprobe -v error -show_entries format=duration,bit_rate:stream=codec_name "
                + "-of default=noprint_wrappers=1 " + decFile);
        if (plan.isKeyMulti() && plan.getKeys().size() > 1) {
            StringBuilder keys = new StringBuilder();
            for (AppleStreamUtils.KeyInfo info : plan.getKeys()) {
                keys.append(info.getSegmentCount()).append(" 片=")
                        .append(info.getDecryptionKey() == null ? "没换到" : info.getDecryptionKey()).append("；");
            }
            commands.put("multiKey", "清单中途换过密钥，上面的命令只用了主密钥（" + keys
                    + "），prefetch 覆盖的开头几片会是噪声；要完整得按分片分别解");
        }
        if (plan.isKeyIsKid()) {
            commands.put("note", "⚠ decryptionKey 与 tenc 的 KID 相同（" + plan.getDecryptionKey()
                    + "），这是密钥编号不是内容密钥：ffmpeg 会「成功」退出但解出来是噪声。"
                    + "要先让 wrapper /m3u8 通（skd:// 每曲密钥），/webplayback 这条拿不到真密钥");
        } else if (!fairplay && StringUtils.isBlank(plan.getDecryptionKey())) {
            commands.put("note", "未加密或没拿到密钥，enc 文件本身就是明文，可跳过 decrypt");
        }
        return commands;
    }

    /**
     * 本服务上的三个下载地址，NAS 直接 curl
     */
    private Map<String, String> serverUrls(HttpServletRequest request, String baseUrl,
                                           String adamId, String quality) {
        String base = StringUtils.isNotBlank(baseUrl) ? stripTrailingSlash(baseUrl.trim()) : requestBase(request);
        String query = "adamId=" + adamId + (StringUtils.isBlank(quality) ? "" : "&quality=" + quality);
        Map<String, String> urls = new LinkedHashMap<>();
        urls.put("plan", base + request.getRequestURI() + "?" + query);
        urls.put("encrypted", base + "/api/plug/apple/stream/encrypted?" + query);
        urls.put("decrypted", base + "/api/plug/apple/stream/decrypted?" + query);
        urls.put("key", base + "/api/plug/apple/stream/key?adamId=" + adamId);
        urls.put("template", base + "/api/plug/apple/stream/template?adamId=" + adamId);
        urls.put("auth", "所有地址都要带请求头 sqmusic: <登录拿到的 token>");
        return urls;
    }

    /**
     * 从当前请求推导对外地址（反代后可能不对，用 baseUrl 参数覆盖）
     */
    private String requestBase(HttpServletRequest request) {
        String scheme = request.getScheme();
        int port = request.getServerPort();
        StringBuilder builder = new StringBuilder(scheme).append("://").append(request.getServerName());
        boolean defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
        if (!defaultPort) {
            builder.append(':').append(port);
        }
        return builder.append(request.getContextPath()).toString();
    }

    /**
     * 下载响应头：文件名带歌曲 id 与编码器，方便本地区分档位
     */
    private void prepareDownload(HttpServletResponse response, AppleStreamUtils.StreamPlan plan, String tag) {
        String codec = StringUtils.isBlank(plan.getCodec()) ? "unknown" : plan.getCodec();
        String fileName = plan.getAdamId() + "_" + codec + "_" + tag + ".m4a";
        response.setContentType("audio/mp4");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        response.setHeader("X-Apple-Adam-Id", plan.getAdamId());
        response.setHeader("X-Apple-Codec", codec);
        response.setHeader("X-Apple-Encrypted", StringUtils.isBlank(plan.getKeyUri()) ? "false" : "true");
        response.setHeader("X-Apple-Segment-Count", String.valueOf(plan.getSegments().size()));
        if (StringUtils.isNotBlank(plan.getDecryptionKey())) {
            response.setHeader("X-Apple-Decryption-Key", plan.getDecryptionKey());
        }
        if (plan.isKeyIsKid()) {
            //客户端拿到这个头就该知道：key 是 KID，解出来只会是噪声
            response.setHeader("X-Apple-Key-Is-Kid", "true");
        }
        //总字节数已知时写进头里，Postman 下完可以直接对文件大小，判断有没有被截断
        if (plan.getTotalBytes() > 0) {
            response.setHeader("X-Apple-Total-Bytes", String.valueOf(plan.getTotalBytes()));
        }
        if (plan.getTotalBytes() > 0 && "enc".equals(tag)) {
            response.setContentLengthLong(plan.getTotalBytes());
        }
    }

    /**
     * 失败时给 JSON，方便 curl 直接看原因
     */
    private void writeError(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":500,\"msg\":\"" + StringUtils.defaultString(message)
                .replace("\\", "\\\\").replace("\"", "\\\"") + "\",\"data\":null}");
    }

    private void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            log.warn("apple 临时文件删不掉：{}", file.getAbsolutePath());
        }
    }

    private String stripTrailingSlash(String url) {
        String result = url;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
