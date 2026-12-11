package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.base.enums.PlugBrType;
import com.sqmusicplus.v3.utils.StringUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * apple 下载内容校验
 * <p>框架自己的校验只有 {@code file.exists() && file.length() > 0}，一个 200 的 JSON 错误页
 * 也能算"下载成功"。这里补两层：</p>
 * <ul>
 *     <li>{@link #validatePlan}：进下载前——清单来源、编码器是否降级、密钥是不是 KID、分片是否为空</li>
 *     <li>{@link #validateFile}：解密后——ftyp/moov 是否在、stsd 是不是 alac/mp4a、
 *         有没有残留 enca、时长是否和 Apple 返回的 durationInMillis 对得上</li>
 * </ul>
 * <p>判据都来自实测：alac 流的 sample entry 是 {@code alac}，AAC 是 {@code mp4a}，
 * 解密后 stsd 必须已经从 {@code enca} 改回来，否则播放器仍按加密处理。</p>
 *
 * @author shang
 */
@Slf4j
public final class AppleDownloadValidator {

    /**
     * 小于这个体积的音频基本不可能是正常歌曲（128k 的 1 分钟也有 1MB）
     */
    private static final long MIN_FILE_BYTES = 200_000L;

    /**
     * 时长容差：mdhd 里的时长与 Apple 元数据的毫秒数允许差这么多
     */
    private static final long DURATION_TOLERANCE_MS = 3_000L;

    /**
     * 单个 box 头最大长度（size==1 时是 16 字节）
     */
    private static final int MAX_BOX_HEADER = 16;

    /**
     * moov 最大读取长度，超过就认为文件异常，避免一次读几百 MB
     */
    private static final int MAX_MOOV_BYTES = 64 * 1024 * 1024;

    private AppleDownloadValidator() {
    }

    /**
     * 下载前校验：这条流到底能不能解出目标档位
     *
     * @param plan 已解析的流计划
     * @param br   请求的音质档位，可为 null（不校验档位）
     * @throws IOException 校验不通过，消息直接可以给用户看
     */
    public static void validatePlan(AppleStreamUtils.StreamPlan plan, PlugBrType br) throws IOException {
        if (plan == null) {
            AppleDownloadTrace.error("计划校验失败：apple 流计划为空");
            throw new IOException("apple 流计划为空");
        }
        if (StringUtils.isBlank(plan.getCodec())) {
            AppleDownloadTrace.error("计划校验失败：清单里没解析出编码器（playlist={}）", plan.getPlaylistUrl());
            throw new IOException("清单里没解析出音频编码器，无法确认下到的是什么档位：" + plan.getPlaylistUrl());
        }
        if (plan.getSegments() == null || plan.getSegments().isEmpty()) {
            AppleDownloadTrace.error("计划校验失败：清单里没有音频分片（playlist={}）", plan.getPlaylistUrl());
            throw new IOException("清单里没有音频分片（segmentCount=0），可能是签名过期或 wrapper 返回了空清单");
        }
        if (plan.isKeyIsKid()) {
            //拿到 KID 当密钥解出来是纯噪声，ffmpeg 还会返回 0，不拦下来只会得到"能播但是噪音"的文件
            AppleDownloadTrace.error("计划校验失败：wrapper 给的 decryptionKey 与 tenc 的 KID 相同（{}），解出来是噪声",
                    AppleDownloadTrace.secret("decryptionKey", plan.getDecryptionKey()));
            throw new IOException("拿到的不是内容密钥：decryptionKey 与 tenc 里的 KID 相同，解出来是噪声。"
                    + "需要走 wrapper /m3u8 的每曲密钥（skd://），/webplayback 这条拿不到真密钥");
        }
        if (StringUtils.isNotBlank(plan.getKeyUri()) && !plan.isEncryptionChecked()) {
            AppleDownloadTrace.error("计划校验失败：有 EXT-X-KEY（{}）却没解析到 tenc，无法确认解密方式",
                    abbreviate(plan.getKeyUri()));
            throw new IOException("清单里有 EXT-X-KEY 但没解析到 tenc 加密信息，无法确认解密方式（keyUri="
                    + abbreviate(plan.getKeyUri()) + "）");
        }
        if (isFairplay(plan) && StringUtils.isBlank(plan.getContentKey())) {
            AppleDownloadTrace.error("计划校验失败：FairPlay 流没有拿到模板（contentKey 为空），检查 wrapper 登录态/订阅");
            throw new IOException("FairPlay 流没有拿到模板（contentKey 为空），检查 wrapper 登录态 / 订阅");
        }
        if (br != null) {
            checkCodecNotDowngraded(plan.getCodec(), br);
        }
        AppleDownloadTrace.info("计划校验逐项通过：加密方式={}（FairPlay={}），清单来源={}，编码器={}，"
                        + "分片 {} 个，密钥 {} 把，自检={}",
                plan.getKeyMethod(), isFairplay(plan), plan.getPlaylistSource(), plan.getCodec(),
                plan.getSegments().size(), plan.getKeys() == null ? 0 : plan.getKeys().size(),
                plan.isEncryptionChecked() ? "已做（keyIsKid=" + plan.isKeyIsKid() + "）" : "未做（缺 init/tenc）");
    }

    /**
     * 请求的是无损却拿到有损，直接判失败——否则用户以为下了 ALAC，实际是 AAC
     *
     * @param actualCodec 清单里的编码器
     * @param br          请求档位
     * @throws IOException 发生降级
     */
    private static void checkCodecNotDowngraded(String actualCodec, PlugBrType br) throws IOException {
        String want = br.getValue();
        if (StringUtils.isBlank(want)) {
            return;
        }
        String actual = actualCodec.toLowerCase();
        String expected = want.toLowerCase();
        if (expected.startsWith("alac")) {
            //无损与高解析无损是同一条 alac 流，实际档位由 init 的采样率决定（见 fillAlacInfo），
            //这里只拦「要无损却拿到有损」
            if (!actual.startsWith("alac")) {
                throw new IOException("请求的是无损 ALAC，但清单给的是 " + actualCodec
                        + "（通常是 wrapper 回落 /webplayback 导致的，检查 wrapper 登录态/订阅）");
            }
            return;
        }
        if ("atmos".equals(expected) && !actual.startsWith("atmos")) {
            throw new IOException("请求的是 Atmos，但清单给的是 " + actualCodec + "，本曲可能没有空间音频版本");
        }
    }

    /**
     * 校验解密后的音频文件
     *
     * @param file               待校验文件
     * @param expectedCodec      期望的编码器（alac / aac / atmos / ac3），可为 null
     * @param expectedDurationMs 期望时长（毫秒，取 Apple 的 durationInMillis），可为 null
     * @throws IOException 校验不通过
     */
    public static void validateFile(File file, String expectedCodec, Long expectedDurationMs) throws IOException {
        long checkStart = System.nanoTime();
        if (file == null || !file.isFile() || file.length() == 0) {
            AppleDownloadTrace.error("文件校验失败：文件不存在或为空（{}）", file);
            throw new IOException("解密后的文件不存在或为空");
        }
        if (file.length() < MIN_FILE_BYTES) {
            AppleDownloadTrace.error("文件校验失败：只有 {} 字节，低于下限 {}，多半是错误页或截断（{}）",
                    file.length(), MIN_FILE_BYTES, file.getName());
            throw new IOException("解密后的文件只有 " + file.length() + " 字节，明显不是完整音频（多半是错误页或截断）");
        }
        Info info = readInfo(file);
        AppleDownloadTrace.debug("box 解析：文件={}，{} 字节，首 box={}，moov={}，分片={}，stsd={}，"
                        + "timescale={}，时长={}ms",
                file.getName(), file.length(), info.getFirstBox(), info.isHasMoov(), info.isFragmented(),
                info.getSampleEntry(), info.getTimescale(), info.getDurationMs());
        if (!info.isHasMoov()) {
            AppleDownloadTrace.error("文件校验失败：找不到 moov（首 box={}，{} 字节，{}）",
                    info.getFirstBox(), file.length(), file.getName());
            throw new IOException("不是合法的 MP4/M4A：找不到 moov box（文件头：" + info.getFirstBox() + "）");
        }
        String entry = info.getSampleEntry();
        if (StringUtils.isBlank(entry)) {
            AppleDownloadTrace.error("文件校验失败：moov 里没有 stsd sample entry（{}）", file.getName());
            throw new IOException("moov 里找不到 stsd sample entry，文件结构不完整");
        }
        if ("enca".equals(entry) || "encv".equals(entry) || "drms".equals(entry)) {
            AppleDownloadTrace.error("文件校验失败：stsd 仍是加密 entry={}，sinf 没清干净（{}）",
                    entry, file.getName());
            throw new IOException("stsd 里仍是加密 entry（" + entry + "），sinf 没清干净，播放器会当成加密文件");
        }
        if (info.isFragmented()) {
            //分片 MP4 能播，但 jaudiotagger 往里写标签可能破坏 moov，提示一下
            AppleDownloadTrace.warn("解密结果仍是分片 MP4（含 moof/mvex）：{}，写标签前建议先重封装", file.getName());
        }
        if (StringUtils.isNotBlank(expectedCodec)) {
            checkSampleEntry(entry, expectedCodec, file);
        }
        if (expectedDurationMs != null && expectedDurationMs > 0 && info.getDurationMs() > 0) {
            long diff = Math.abs(info.getDurationMs() - expectedDurationMs);
            long tolerance = Math.max(DURATION_TOLERANCE_MS, expectedDurationMs / 100L);
            AppleDownloadTrace.debug("时长比对：文件 {}ms vs 期望 {}ms，差 {}ms（容差 {}ms）",
                    info.getDurationMs(), expectedDurationMs, diff, tolerance);
            if (diff > tolerance) {
                AppleDownloadTrace.error("文件校验失败：时长对不上，文件 {}ms，Apple 元数据 {}ms，差 {}ms",
                        info.getDurationMs(), expectedDurationMs, diff);
                throw new IOException("时长对不上：文件 " + info.getDurationMs() + "ms，Apple 元数据 "
                        + expectedDurationMs + "ms，差 " + diff + "ms（多半有分片没下全）");
            }
        }
        AppleDownloadTrace.info("文件校验通过：{}，{} 字节（{}MB），sampleEntry={}，timescale={}，时长 {}ms，"
                        + "分片结构={}，校验耗时 {}ms",
                file.getName(), file.length(), file.length() / 1024 / 1024, entry, info.getTimescale(),
                info.getDurationMs(), info.isFragmented() ? "是（moof/mvex）" : "否（标准 m4a）",
                (System.nanoTime() - checkStart) / 1_000_000L);
    }

    /**
     * 期望编码器与实际 sample entry 对不上就报错
     *
     * @param entry         实际 sample entry
     * @param expectedCodec 期望编码器
     * @param file          文件（只用于日志）
     * @throws IOException 不匹配
     */
    private static void checkSampleEntry(String entry, String expectedCodec, File file) throws IOException {
        String expected = expectedCodec.toLowerCase();
        boolean ok;
        switch (expected) {
            case "alac":
            case "alac-hires":
                ok = "alac".equals(entry);
                break;
            case "aac":
            case "aac-he":
            case "aac-legacy":
            case "aac-binaural":
            case "aac-downmix":
                ok = "mp4a".equals(entry);
                break;
            case "ac3":
                ok = "ac-3".equals(entry) || "ec-3".equals(entry);
                break;
            case "atmos":
                //Atmos 在 HLS 里是 ec-3；个别曲目降级成 ac-3/mp4a
                ok = "ec-3".equals(entry) || "ac-3".equals(entry) || "mp4a".equals(entry);
                break;
            default:
                ok = true;
                break;
        }
        if (!ok) {
            throw new IOException("编码器不符：期望 " + expectedCodec + "，文件里是 " + entry
                    + "（" + file.getName() + "）");
        }
    }

    /**
     * 这条流是不是 FairPlay 模板解密（cbcs）
     * <p>两种判据取其一：清单/init 明确写了 cbcs；或者 wrapper 给的 contentKey 长成模板形态
     * （几百个字符，不是 16 字节）。</p>
     *
     * @param plan 流计划
     * @return true 表示要走进程内 temari 解密
     */
    public static boolean isFairplay(AppleStreamUtils.StreamPlan plan) {
        if (plan == null) {
            return false;
        }
        AppleStreamUtils.EncryptionInfo info = plan.getEncryption();
        if (info != null && "cbcs".equalsIgnoreCase(info.getScheme())) {
            return true;
        }
        String contentKey = plan.getContentKey();
        return contentKey != null && contentKey.length() > 64;
    }

    /**
     * 遍历顶层 box，取出 moov 里的关键信息
     *
     * @param file 待解析文件
     * @return 解析结果
     * @throws IOException 读取失败或 box 结构损坏
     */
    public static Info readInfo(File file) throws IOException {
        Info info = new Info();
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            boolean first = true;
            while (pos + 8 <= length) {
                raf.seek(pos);
                long size = readU32(raf);
                byte[] typeBytes = new byte[4];
                raf.readFully(typeBytes);
                String type = new String(typeBytes, StandardCharsets.ISO_8859_1);
                int header = 8;
                if (size == 1) {
                    size = raf.readLong();
                    header = 16;
                } else if (size == 0) {
                    size = length - pos;
                }
                if (first) {
                    info.setFirstBox(type);
                    first = false;
                }
                if (size < header || pos + size > length) {
                    throw new IOException("MP4 box 结构损坏：" + type + " @ " + pos + "，size=" + size);
                }
                if ("moof".equals(type)) {
                    info.setFragmented(true);
                } else if ("moov".equals(type)) {
                    info.setHasMoov(true);
                    long payload = size - header;
                    if (payload > MAX_MOOV_BYTES) {
                        throw new IOException("moov 异常大（" + payload + " 字节），文件可能损坏");
                    }
                    byte[] moov = new byte[(int) payload];
                    raf.seek(pos + header);
                    raf.readFully(moov);
                    walk(moov, 0, moov.length, info);
                }
                pos += size;
            }
        }
        return info;
    }

    /**
     * 递归遍历 box，找 stsd / mdhd / mvhd
     *
     * @param data 缓冲
     * @param from 起始偏移
     * @param to   结束偏移（不含）
     * @param info 结果收集
     */
    private static void walk(byte[] data, int from, int to, Info info) {
        int pos = from;
        while (pos + 8 <= to) {
            long size = u32(data, pos);
            String type = new String(data, pos + 4, 4, StandardCharsets.ISO_8859_1);
            int header = 8;
            if (size == 1) {
                if (pos + MAX_BOX_HEADER > to) {
                    return;
                }
                size = u64(data, pos + 8);
                header = 16;
            } else if (size == 0) {
                size = to - pos;
            }
            if (size < header || pos + size > to) {
                return;
            }
            int payload = pos + header;
            int boxEnd = (int) (pos + size);
            switch (type) {
                case "stsd":
                    info.setSampleEntry(sampleEntry(data, payload, boxEnd));
                    break;
                case "mdhd":
                    readTimeBox(data, payload, boxEnd, info, true);
                    break;
                case "mvhd":
                    readTimeBox(data, payload, boxEnd, info, false);
                    break;
                case "mvex":
                    info.setFragmented(true);
                    break;
                case "moov":
                case "trak":
                case "mdia":
                case "minf":
                case "stbl":
                    walk(data, payload, boxEnd, info);
                    break;
                default:
                    break;
            }
            pos = boxEnd;
        }
    }

    /**
     * 取 stsd 里第一个 sample entry 的 4 字节格式码
     *
     * @param data 缓冲
     * @param from stsd 负载起点
     * @param to   结束偏移
     * @return 格式码，如 alac / mp4a / enca；取不到返回 null
     */
    private static String sampleEntry(byte[] data, int from, int to) {
        //version+flags(4) + entry_count(4) + 第一条 entry(size 4 + format 4)
        if (to - from < 16) {
            return null;
        }
        long count = u32(data, from + 4);
        if (count <= 0) {
            return null;
        }
        return new String(data, from + 12, 4, StandardCharsets.ISO_8859_1);
    }

    /**
     * 读 mdhd / mvhd 的 timescale 与 duration
     *
     * @param data   缓冲
     * @param from   负载起点（version+flags 起点）
     * @param to     结束偏移
     * @param info   结果收集
     * @param isMdhd true=mdhd（音轨时长，优先级最高，覆盖 mvhd）；false=mvhd（只在还没有值时兜底）
     */
    private static void readTimeBox(byte[] data, int from, int to, Info info, boolean isMdhd) {
        if (to - from < 20) {
            return;
        }
        int version = data[from] & 0xFF;
        long timescale;
        long duration;
        if (version == 1) {
            if (to - from < 32) {
                return;
            }
            timescale = u32(data, from + 20);
            duration = u64(data, from + 24);
        } else {
            timescale = u32(data, from + 12);
            duration = u32(data, from + 16);
        }
        if (timescale <= 0) {
            return;
        }
        if (!isMdhd && info.getDurationMs() > 0) {
            return;
        }
        info.setTimescale(timescale);
        info.setDurationMs(duration * 1000L / timescale);
    }

    private static long readU32(RandomAccessFile raf) throws IOException {
        return raf.readInt() & 0xFFFFFFFFL;
    }

    private static long u32(byte[] b, int off) {
        return ((b[off] & 0xFFL) << 24) | ((b[off + 1] & 0xFFL) << 16)
                | ((b[off + 2] & 0xFFL) << 8) | (b[off + 3] & 0xFFL);
    }

    private static long u64(byte[] b, int off) {
        return (u32(b, off) << 32) | u32(b, off + 4);
    }

    private static String abbreviate(String uri) {
        if (uri == null) {
            return "";
        }
        return uri.length() <= 48 ? uri : uri.substring(0, 48) + "...";
    }

    /**
     * MP4 结构解析结果
     */
    @Getter
    public static class Info {
        /** 第一个 box 类型，正常是 ftyp */
        private String firstBox;
        /** 有没有 moov */
        private boolean hasMoov;
        /** 是不是分片 MP4（有 moof/mvex） */
        private boolean fragmented;
        /** stsd 里第一个 sample entry 的格式码 */
        private String sampleEntry;
        /** 时间基 */
        private long timescale;
        /** 时长（毫秒） */
        private long durationMs;

        void setFirstBox(String firstBox) {
            this.firstBox = firstBox;
        }

        void setHasMoov(boolean hasMoov) {
            this.hasMoov = hasMoov;
        }

        void setFragmented(boolean fragmented) {
            this.fragmented = fragmented;
        }

        void setSampleEntry(String sampleEntry) {
            this.sampleEntry = sampleEntry;
        }

        void setTimescale(long timescale) {
            this.timescale = timescale;
        }

        void setDurationMs(long durationMs) {
            this.durationMs = durationMs;
        }
    }
}
