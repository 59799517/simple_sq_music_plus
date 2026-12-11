package com.sqmusicplus.v3.plug.apple.utils;

import com.alibaba.fastjson2.JSONObject;
import com.sqmusicplus.v3.plug.apple.temari.TemariTemplate;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @Classname AppleFairplayUtils
 * @Description alac / atmos 的解密：FairPlay 模板（temari）+ cbcs 逐样本解密
 * <p>为什么单独一条路：aac 是 cenc，一把 AES-128 密钥交给 ffmpeg 就能解；alac 是 SAMPLE-AES(cbcs)，
 * wrapper {@code /key} 返回的是 40020 模板（ctx/state/寄存器），真正密钥由 {@link TemariTemplate}
 * 现算，{@code contentKey} 那几百个字符不是密钥。两条路的分片处理也不同：cenc 是 IV + subsample，
 * cbcs 是 pattern（每 {@code crypt} 个块加密、跳 {@code skip} 个块）。</p>
 * <p>每个 fragment 解完必须重写 moof：删掉 {@code senc/saiz/saio} 和 {@code pssh}（否则播放器仍认为样本加密），
 * 并把 {@code trun.data_offset} 减去被删字节数，否则 mdat 会错位。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
@Slf4j
public final class AppleFairplayUtils {

    /**
     * 解密时要剔除的 box（加密元数据）
     */
    private static final List<String> DROP_IN_TRAF = List.of("senc", "saiz", "saio");

    private AppleFairplayUtils() {
    }

    /**
     * 下载整条流并按 fragment 解密，结果写入 out
     *
     * @param plan 已解析的计划（需要 initUrl 与分片各自的 keyUri）
     * @param out  输出（明文 fMP4）
     * @return 写入字节数
     */
    public static long decrypt(AppleStreamUtils.StreamPlan plan, OutputStream out) throws IOException {
        int segmentCount = plan.getSegments().size();
        AppleDownloadTrace.info("FairPlay 解密开始：{} 个分片，预估 {} 字节，init={}",
                segmentCount, plan.getTotalBytes(), plan.getInitUrl());
        if (StringUtils.isNotBlank(plan.getInitUrl())) {
            long initStart = System.nanoTime();
            byte[] init = AppleStreamUtils.fetchRange(plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength());
            if (init == null || init.length == 0) {
                AppleDownloadTrace.error("init 段拉不下来：{}（offset={}，length={}）",
                        plan.getInitUrl(), plan.getInitOffset(), plan.getInitLength());
                throw new IOException("init 段拉不下来：" + plan.getInitUrl());
            }
            //stsd 里的 enca/sinf 必须清掉，否则解出来的文件仍被当成加密
            byte[] cleaned = sanitizeInit(init);
            AppleDownloadTrace.info("init 段：{} 字节（offset={}，length={}），清洗后 {} 字节，耗时 {}ms",
                    init.length, plan.getInitOffset(), plan.getInitLength(), cleaned.length,
                    (System.nanoTime() - initStart) / 1_000_000L);
            out.write(cleaned);
        } else {
            AppleDownloadTrace.warn("清单没有 init 段（EXT-X-MAP）：解出来的文件可能缺 moov，播放器可能认不出");
        }
        Map<String, TemariTemplate> cache = new HashMap<>();
        long total = 0;
        int index = 0;
        for (AppleStreamUtils.Segment segment : plan.getSegments()) {
            String keyUri = StringUtils.isNotBlank(segment.getKeyUri()) ? segment.getKeyUri() : plan.getKeyUri();
            long segStart = System.nanoTime();
            boolean cached = cache.containsKey(keyUri);
            TemariTemplate template = template(plan.getAdamId(), keyUri, cache);
            if (!cached) {
                //模板换取（wrapper /key）是这条链路上最容易慢的一步，单独打出来
                AppleDownloadTrace.info("  · FairPlay 模板已换取并缓存：keyUri={}，耗时 {}ms",
                        shorten(keyUri), (System.nanoTime() - segStart) / 1_000_000L);
            }
            long offset = segment.getOffset() > 0 ? segment.getOffset() : 0;
            long length = segment.getLength() > 0 ? segment.getLength() : -1;
            byte[] fragment = AppleStreamUtils.fetchRange(segment.getUrl(), offset, length);
            if (fragment == null || fragment.length == 0) {
                AppleDownloadTrace.error("分片 {}/{} 拉不下来：range={}-{}，url={}",
                        index + 1, segmentCount, offset, length > 0 ? (offset + length - 1) : -1,
                        segment.getUrl());
                throw new IOException("分片拉不下来：" + segment.getUrl());
            }
            long wrote = decryptFragment(fragment, template, out);
            total += wrote;
            index++;
            AppleDownloadTrace.debug("分片 {}/{}：拉取 {} 字节 → 写出 {} 字节，累计 {}，耗时 {}ms，"
                            + "keyUri={}，模板来自{}",
                    index, segmentCount, fragment.length, wrote, total,
                    (System.nanoTime() - segStart) / 1_000_000L, shorten(keyUri),
                    cached ? "缓存" : "新换取");
            if (index % 5 == 0 || index == segmentCount) {
                AppleDownloadTrace.info("  解密进度 {}/{}（{}%），已写 {} 字节（{}MB）", index, segmentCount,
                        index * 100 / Math.max(1, segmentCount), total, total / 1024 / 1024);
            }
        }
        if (plan.getTotalBytes() > 0) {
            AppleDownloadTrace.info("FairPlay 解密完成：{} 个分片，{} 字节（清单预估 {}，差 {}），模板缓存 {} 把",
                    segmentCount, total, plan.getTotalBytes(), total - plan.getTotalBytes(), cache.size());
        } else {
            AppleDownloadTrace.info("FairPlay 解密完成：{} 个分片，{} 字节，模板缓存 {} 把",
                    segmentCount, total, cache.size());
        }
        return total;
    }

    /**
     * 密钥 URI 太长，日志只留尾部
     *
     * @param uri keyUri
     * @return 缩略后的 uri
     */
    private static String shorten(String uri) {
        if (uri == null) {
            return "null";
        }
        return uri.length() <= 60 ? uri : "..." + uri.substring(uri.length() - 57);
    }

    /**
     * 取（并缓存）某个 keyUri 对应的 FairPlay 模板
     * <p>prefetch 密钥必须用 {@code adamId=0} 换，{@link WrapperLiteApiUtils#keyPayload} 已按 uri 自动处理。</p>
     */
    public static TemariTemplate template(String adamId, String keyUri, Map<String, TemariTemplate> cache) throws IOException {
        if (StringUtils.isBlank(keyUri)) {
            throw new IOException("分片没有 keyUri，无法确定用哪把 FairPlay 模板");
        }
        TemariTemplate cached = cache.get(keyUri);
        if (cached != null) {
            return cached;
        }
        JSONObject payload = WrapperLiteApiUtils.keyPayload(adamId, keyUri);
        if (payload == null) {
            throw new IOException("wrapper /key 没返回模板（uri=" + keyUri + "），检查 wrapper 登录态");
        }
        TemariTemplate template;
        try {
            template = TemariTemplate.fromJson(payload);
        } catch (IllegalArgumentException e) {
            throw new IOException("这条流的密钥不是 FairPlay 模板（" + e.getMessage() + "）："
                    + "说明它是 cenc，应该走 ffmpeg -decryption_key，不该走模板解密");
        }
        cache.put(keyUri, template);
        return template;
    }

    /**
     * 解一个分片：moof + mdat，重写 moof 后写出
     *
     * @return 写出的字节数
     */
    static long decryptFragment(byte[] data, TemariTemplate template, OutputStream out) throws IOException {
        int pos = 0;
        long written = 0;
        while (pos + 8 <= data.length) {
            AppleStreamUtils.Box moof = readBox(data, pos);
            if (moof == null) {
                //不是合法的 box 头，剩余字节原样吐出，至少不丢数据
                byte[] rest = new byte[data.length - pos];
                System.arraycopy(data, pos, rest, 0, rest.length);
                out.write(rest);
                written += rest.length;
                break;
            }
            if (!"moof".equals(moof.getType())) {
                //init 里的 moov 要顺手清洗，否则下完的文件播放器仍认为加密
                if ("moov".equals(moof.getType())) {
                    byte[] raw = new byte[moof.getSize()];
                    System.arraycopy(data, pos, raw, 0, raw.length);
                    byte[] cleaned = sanitizeInit(raw);
                    out.write(cleaned, 0, cleaned.length);
                    written += cleaned.length;
                } else {
                    out.write(data, pos, moof.getSize());
                    written += moof.getSize();
                }
                pos += moof.getSize();
                continue;
            }
            //moof 之后应当是 mdat
            int mdatStart = moof.end();
            AppleStreamUtils.Box mdat = mdatStart + 8 <= data.length ? readBox(data, mdatStart) : null;
            if (mdat == null || !"mdat".equals(mdat.getType())) {
                throw new IOException("moof 后面没有紧跟 mdat（offset=" + mdatStart + "），分片结构异常");
            }
            List<AppleStreamUtils.Box> trafs = trafsOf(data, moof);
            Map<String, Integer> decryptInfo = null;
            for (AppleStreamUtils.Box traf : trafs) {
                decryptTraf(data, moof, traf, template);
            }
            byte[] rebuilt = rebuildMoof(data, moof, trafs);
            out.write(rebuilt);
            int mdatLen = Math.min(mdat.getSize(), data.length - mdatStart);
            out.write(data, mdatStart, mdatLen);
            written += rebuilt.length + mdatLen;
            pos = mdatStart + mdatLen;
        }
        return written;
    }

    /**
     * 解一个 traf 下的所有样本（就地改 mdat 数据）
     */
    private static void decryptTraf(byte[] data, AppleStreamUtils.Box moof, AppleStreamUtils.Box traf,
                                    TemariTemplate template) throws IOException {
        List<AppleStreamUtils.Box> kids = AppleStreamUtils.boxes(data, traf.body(), traf.end());
        AppleStreamUtils.Box tfhd = pick(kids, "tfhd");
        AppleStreamUtils.Box trun = pick(kids, "trun");
        AppleStreamUtils.Box senc = pick(kids, "senc");
        AppleStreamUtils.Box saiz = pick(kids, "saiz");
        if (trun == null) {
            return;
        }
        long[] sizes = sampleSizes(data, tfhd, trun);
        long start = sampleStart(data, moof, tfhd, trun);
        int infoSize = saiz != null && saiz.body() + 5 <= saiz.end() ? data[saiz.body() + 4] & 0xFF : 0;
        int sencCount = 0;
        int sencStart = -1;
        if (senc != null && senc.body() + 8 <= senc.end()) {
            sencCount = (int) readU32(data, senc.body() + 4);
            sencStart = senc.body() + 8;
        }
        long pos = start;
        for (int i = 0; i < sizes.length; i++) {
            int size = (int) sizes[i];
            if (size <= 0 || pos + size > data.length) {
                break;
            }
            int[] patterns = null;
            if (i < sencCount && infoSize > 0) {
                patterns = subsamples(data, sencStart + i * infoSize, infoSize);
            } else if (i < sencCount) {
                patterns = new int[0];
            }
            decryptSample(data, (int) pos, size, patterns, template);
            pos += size;
        }
    }

    /**
     * 解一个样本：有 subsample 就逐段只解 protected 部分，没有就整样本
     * <p>用的是 cbcs：每个「需要解密的连续区间」交给 temari 按 16 字节块处理。</p>
     */
    private static void decryptSample(byte[] data, int pos, int size, int[] patterns, TemariTemplate template)
            throws IOException {
        if (patterns == null) {
            //整个样本都是受保护的（以整样本为单位加密）
            decryptRaw(data, pos, size, template);
            return;
        }
        if (patterns.length == 0) {
            decryptRaw(data, pos, size, template);
            return;
        }
        int cursor = pos;
        for (int i = 0; i + 1 < patterns.length; i += 2) {
            int clear = patterns[i];
            int encrypted = patterns[i + 1];
            cursor += clear;
            if (encrypted <= 0) {
                continue;
            }
            int len = Math.min(encrypted, pos + size - cursor);
            if (len <= 0) {
                break;
            }
            decryptRaw(data, cursor, len, template);
            cursor += len;
        }
    }

    /**
     * 解一段连续密文（不足 16 字节的尾巴原样保留）
     */
    private static void decryptRaw(byte[] data, int pos, int len, TemariTemplate template) {
        byte[] block = new byte[len];
        System.arraycopy(data, pos, block, 0, len);
        template.decryptInto(block, block);
        System.arraycopy(block, 0, data, pos, len);
    }

    /**
     * 解析 senc 里某个样本的子样本表，返回 {clear, encrypted, clear, encrypted, ...}
     *
     * @return 空数组表示「整样本加密」；null 表示没有该样本的加密信息
     */
    private static int[] subsamples(byte[] data, int infoOff, int infoSize) {
        if (infoOff + 2 > data.length) {
            return null;
        }
        int count = ((data[infoOff] & 0xFF) << 8) | (data[infoOff + 1] & 0xFF);
        if (count <= 0) {
            return new int[0];
        }
        if (infoOff + 2 + count * 6 > data.length || 2 + count * 6 > infoSize + 2) {
            return new int[0];
        }
        int[] out = new int[count * 2];
        int p = infoOff + 2;
        for (int i = 0; i < count; i++) {
            out[i * 2] = ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
            out[i * 2 + 1] = (int) readU32(data, p + 2);
            p += 6;
        }
        return out;
    }

    /**
     * 重写 moof：删掉 senc/saiz/saio、pssh，并把 trun.data_offset 减去被删字节数
     */
    static byte[] rebuildMoof(byte[] data, AppleStreamUtils.Box moof, List<AppleStreamUtils.Box> trafs) {
        //先算要删多少字节
        int removed = 0;
        List<AppleStreamUtils.Box> moofKids = AppleStreamUtils.boxes(data, moof.body(), moof.end());
        for (AppleStreamUtils.Box kid : moofKids) {
            if ("pssh".equals(kid.getType())) {
                removed += kid.getSize();
            }
        }
        for (AppleStreamUtils.Box traf : trafs) {
            for (AppleStreamUtils.Box kid : AppleStreamUtils.boxes(data, traf.body(), traf.end())) {
                if (DROP_IN_TRAF.contains(kid.getType())) {
                    removed += kid.getSize();
                }
            }
        }
        int headerSize = moof.getHeaderSize();
        ByteArrayOutputStream moofOut = new ByteArrayOutputStream();
        moofOut.write(new byte[headerSize], 0, headerSize);
        for (AppleStreamUtils.Box kid : moofKids) {
            if ("pssh".equals(kid.getType())) {
                continue;
            }
            if ("traf".equals(kid.getType())) {
                byte[] rebuilt = rebuildTraf(data, kid, removed);
                moofOut.write(rebuilt, 0, rebuilt.length);
            } else {
                moofOut.write(data, kid.getOffset(), kid.getSize());
            }
        }
        byte[] out = moofOut.toByteArray();
        patchHeader(out, moof, data, headerSize);
        return out;
    }

    /**
     * 重写 traf：删掉加密元数据，trun 的 data_offset 减去 removed
     */
    private static byte[] rebuildTraf(byte[] data, AppleStreamUtils.Box traf, int removed) {
        int headerSize = traf.getHeaderSize();
        ByteArrayOutputStream trafOut = new ByteArrayOutputStream();
        trafOut.write(new byte[headerSize], 0, headerSize);
        for (AppleStreamUtils.Box kid : AppleStreamUtils.boxes(data, traf.body(), traf.end())) {
            if (DROP_IN_TRAF.contains(kid.getType())) {
                continue;
            }
            if ("trun".equals(kid.getType())) {
                byte[] copy = new byte[kid.getSize()];
                System.arraycopy(data, kid.getOffset(), copy, 0, copy.length);
                patchDataOffset(copy, kid.getHeaderSize(), removed);
                trafOut.write(copy, 0, copy.length);
            } else {
                trafOut.write(data, kid.getOffset(), kid.getSize());
            }
        }
        byte[] out = trafOut.toByteArray();
        patchHeader(out, traf, data, headerSize);
        return out;
    }

    /**
     * 写回 box 头：size + type
     * <p>只 patchSize 不写 type 的话，重建出来的 moof/traf 类型是全零字节，播放器会把整个分片当成
     * 未知 box 丢掉（ffmpeg 报 moov/moof 缺失、时长只有首片）。type 固定在头 4 字节之后。</p>
     */
    private static void patchHeader(byte[] out, AppleStreamUtils.Box box, byte[] src, int headerSize) {
        patchSize(out, 0, out.length, headerSize == 16);
        System.arraycopy(src, box.getOffset() + 4, out, 4, 4);
    }

    /**
     * trun.data_offset 是在文件里相对 moof 起点的偏移，moof 变短后要同步减去删掉的字节
     */
    private static void patchDataOffset(byte[] trun, int headerSize, int removed) {
        int flags = ((trun[headerSize + 1] & 0xFF) << 16)
                | ((trun[headerSize + 2] & 0xFF) << 8) | (trun[headerSize + 3] & 0xFF);
        if ((flags & 0x1) == 0) {
            return;
        }
        int p = headerSize + 8;   //version/flags(4) + sample_count(4)
        if (p + 4 > trun.length) {
            return;
        }
        int old = (int) readU32(trun, p);
        int now = old - removed;
        trun[p] = (byte) (now >>> 24);
        trun[p + 1] = (byte) (now >>> 16);
        trun[p + 2] = (byte) (now >>> 8);
        trun[p + 3] = (byte) now;
    }

    private static void patchSize(byte[] out, int offset, int size, boolean large) {
        if (large) {
            out[offset] = 0;
            out[offset + 1] = 0;
            out[offset + 2] = 0;
            out[offset + 3] = 1;
            out[offset + 8] = (byte) (size >>> 56);
            out[offset + 9] = (byte) (size >>> 48);
            out[offset + 10] = (byte) (size >>> 40);
            out[offset + 11] = (byte) (size >>> 32);
            out[offset + 12] = (byte) (size >>> 24);
            out[offset + 13] = (byte) (size >>> 16);
            out[offset + 14] = (byte) (size >>> 8);
            out[offset + 15] = (byte) size;
            return;
        }
        out[offset] = (byte) (size >>> 24);
        out[offset + 1] = (byte) (size >>> 16);
        out[offset + 2] = (byte) (size >>> 8);
        out[offset + 3] = (byte) size;
    }

    /**
     * 清洗 init 段：把 {@code enca}/{@code encv} 换回原始 sample entry（alac/mp4a）、删掉 {@code sinf}
     * <p>为什么必须做：样本数据解开了，但 init 里的 {@code stsd} 还是 {@code enca} + {@code sinf(schm=cbcs)}，
     * 播放器和 ffmpeg 看到这个标记仍然按「加密」处理——ffprobe 会报 unsupported、播放器直接不放。
     * amdl 同样在解密后 sanitize 这一步。</p>
     * <p>实现上只动 {@code moov} 这条链，逐层重建 box 头重新算 length，其它字节原样拷贝。</p>
     *
     * @param init init 段原始字节
     * @return 清洗后的 init；没有 {@code enca} 时原样返回
     */
    public static byte[] sanitizeInit(byte[] init) {
        if (init == null || init.length < 8) {
            return init;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(init.length);
        for (AppleStreamUtils.Box box : AppleStreamUtils.boxes(init, 0, init.length)) {
            byte[] rebuilt = rewriteInitBox(init, box);
            out.write(rebuilt, 0, rebuilt.length);
        }
        return out.toByteArray();
    }

    /**
     * init 里需要递归下去的容器（都不带 version/flags 前缀）
     */
    private static final List<String> INIT_CONTAINERS = List.of(
            "moov", "trak", "mdia", "minf", "stbl", "dinf", "edts", "mvex", "tref");

    /**
     * 重建单个 init box：容器递归、stsd 特殊、enca/encv 换壳，其余原样
     */
    private static byte[] rewriteInitBox(byte[] data, AppleStreamUtils.Box box) {
        String type = box.getType();
        if ("enca".equals(type) || "encv".equals(type)) {
            //audio/video sample entry 固定头 28 字节（6 reserved + 2 dref + 20 字段），之后才是子 box
            int fixed = 28;
            if (box.body() + fixed > box.end()) {
                return copy(data, box);
            }
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(data, box.body(), fixed);
            String original = "enca".equals(type) ? "alac" : "avc1";
            for (AppleStreamUtils.Box kid : AppleStreamUtils.boxes(data, box.body() + fixed, box.end())) {
                if ("sinf".equals(kid.getType())) {
                    //frma 里写的就是原始格式，比猜靠谱
                    for (AppleStreamUtils.Box sub : AppleStreamUtils.boxes(data, kid.body(), kid.end())) {
                        if ("frma".equals(sub.getType()) && sub.body() + 4 <= sub.end()) {
                            original = new String(data, sub.body(), 4, StandardCharsets.ISO_8859_1);
                        }
                    }
                    continue;
                }
                byte[] child = rewriteInitBox(data, kid);
                payload.write(child, 0, child.length);
            }
            return makeBox(original, payload.toByteArray());
        }
        if ("stsd".equals(type)) {
            //full box：version/flags(4) + entry_count(4) + entries
            if (box.body() + 8 > box.end()) {
                return copy(data, box);
            }
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(data, box.body(), 8);
            for (AppleStreamUtils.Box entry : AppleStreamUtils.boxes(data, box.body() + 8, box.end())) {
                byte[] child = rewriteInitBox(data, entry);
                payload.write(child, 0, child.length);
            }
            return makeBox("stsd", payload.toByteArray());
        }
        if (INIT_CONTAINERS.contains(type)) {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            for (AppleStreamUtils.Box kid : AppleStreamUtils.boxes(data, box.body(), box.end())) {
                byte[] child = rewriteInitBox(data, kid);
                payload.write(child, 0, child.length);
            }
            return makeBox(type, payload.toByteArray());
        }
        return copy(data, box);
    }

    private static byte[] copy(byte[] data, AppleStreamUtils.Box box) {
        byte[] out = new byte[box.getSize()];
        System.arraycopy(data, box.getOffset(), out, 0, out.length);
        return out;
    }

    private static byte[] makeBox(String type, byte[] payload) {
        byte[] out = new byte[8 + payload.length];
        int size = out.length;
        out[0] = (byte) (size >>> 24);
        out[1] = (byte) (size >>> 16);
        out[2] = (byte) (size >>> 8);
        out[3] = (byte) size;
        byte[] tag = type.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(tag, 0, out, 4, Math.min(4, tag.length));
        System.arraycopy(payload, 0, out, 8, payload.length);
        return out;
    }

    private static List<AppleStreamUtils.Box> trafsOf(byte[] data, AppleStreamUtils.Box moof) {
        List<AppleStreamUtils.Box> out = new ArrayList<>();
        for (AppleStreamUtils.Box kid : AppleStreamUtils.boxes(data, moof.body(), moof.end())) {
            if ("traf".equals(kid.getType())) {
                out.add(kid);
            }
        }
        return out;
    }

    private static AppleStreamUtils.Box pick(List<AppleStreamUtils.Box> boxes, String type) {
        for (AppleStreamUtils.Box box : boxes) {
            if (type.equals(box.getType())) {
                return box;
            }
        }
        return null;
    }

    /**
     * 读一个 box 头
     */
    private static AppleStreamUtils.Box readBox(byte[] data, int pos) {
        if (pos + 8 > data.length) {
            return null;
        }
        long size = readU32(data, pos);
        String type = new String(data, pos + 4, 4, StandardCharsets.ISO_8859_1);
        int header = 8;
        if (size == 1) {
            if (pos + 16 > data.length) {
                return null;
            }
            size = (readU32(data, pos + 8) << 32) | readU32(data, pos + 12);
            header = 16;
        } else if (size == 0) {
            size = data.length - pos;
        }
        if (size < header || pos + size > data.length) {
            return null;
        }
        return new AppleStreamUtils.Box(type, pos, (int) size, header);
    }

    /**
     * 每样本长度（tfhd.default_sample_size 与 trun 的逐样本长度）
     */
    private static long[] sampleSizes(byte[] data, AppleStreamUtils.Box tfhd, AppleStreamUtils.Box trun) {
        int tflags = tfhd == null ? 0 : (int) readU32(data, tfhd.body()) & 0xFFFFFF;
        //body 指向 version/flags，后面紧跟 track_ID(4)，可选字段从 +8 开始
        int p = (tfhd == null ? 0 : tfhd.body()) + 8;
        long defaultSize = 0;
        if ((tflags & 0x1) != 0) {
            p += 8;
        }
        if ((tflags & 0x2) != 0) {
            p += 4;
        }
        if ((tflags & 0x8) != 0) {
            p += 4;
        }
        if ((tflags & 0x10) != 0) {
            defaultSize = readU32(data, p);
        }
        int rflags = (int) readU32(data, trun.body()) & 0xFFFFFF;
        int q = trun.body() + 4;
        int count = (int) readU32(data, q);
        q += 4;
        if ((rflags & 0x1) != 0) {
            q += 4;
        }
        if ((rflags & 0x4) != 0) {
            q += 4;
        }
        long[] sizes = new long[count];
        for (int i = 0; i < count; i++) {
            if ((rflags & 0x100) != 0) {
                q += 4;
            }
            long size = defaultSize;
            if ((rflags & 0x200) != 0) {
                size = readU32(data, q);
                q += 4;
            }
            if ((rflags & 0x400) != 0) {
                q += 4;
            }
            if ((rflags & 0x800) != 0) {
                q += 4;
            }
            sizes[i] = size;
        }
        return sizes;
    }

    /**
     * 首个样本在分片里的位置
     */
    private static long sampleStart(byte[] data, AppleStreamUtils.Box moof, AppleStreamUtils.Box tfhd,
                                    AppleStreamUtils.Box trun) {
        int rflags = (int) readU32(data, trun.body()) & 0xFFFFFF;
        if ((rflags & 0x1) != 0) {
            int dataOffset = (int) readU32(data, trun.body() + 8);
            return moof.getOffset() + dataOffset;
        }
        if (tfhd != null) {
            int tflags = (int) readU32(data, tfhd.body()) & 0xFFFFFF;
            if ((tflags & 0x1) != 0) {
                return (readU32(data, tfhd.body() + 8) << 32) | readU32(data, tfhd.body() + 12);
            }
        }
        return moof.end();
    }

    private static long readU32(byte[] data, int p) {
        if (p + 4 > data.length) {
            return 0;
        }
        return ((long) (data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
    }
}
