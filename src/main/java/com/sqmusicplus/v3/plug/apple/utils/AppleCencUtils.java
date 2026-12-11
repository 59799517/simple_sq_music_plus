package com.sqmusicplus.v3.plug.apple.utils;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * @Classname AppleCencUtils
 * @Description CENC 密钥自检：不落盘、不依赖 ffmpeg，直接判「这把 key 能不能解出真音频」
 * <p>为什么要自己算：Apple 的 fMP4 是 {@code cenc + subsample} 部分加密（每样本 8 字节 IV，
 * 后面跟 8 字节子样本信息），ffmpeg 对这种情况能正确解密，但<b>密钥错的时候它照样退出码 0</b>，
 * 只吐几行 {@code Sample rate index (7) in PCE} / {@code aac bitstream error}，
 * 下完才发现是噪声。这里用「解密后 AAC 帧首元素必须是 SCE/CPE」这条硬约束来判断密钥对不对。</p>
 * <p>判据：正常 AAC 帧的首 3 bit（id_syn_ele）几乎只可能是 {@code 000}(SCE) 或 {@code 001}(CPE)，
 * 占比 99% 以上；密钥错时数据是均匀随机，八种取值各约 12.5%。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/4
 * @Created by SQ
 */
@Slf4j
public final class AppleCencUtils {

    /**
     * 首 3 bit 只看这两种元素（SCE / CPE）算「像 AAC」
     */
    private static final int SCE = 0;
    private static final int CPE = 1;

    /**
     * 判定密钥可用的阈值：SCE+CPE 占比
     */
    private static final double OK_RATIO = 0.85;

    /**
     * 至少要有这么多帧才下结论，样本太少容易误判
     */
    private static final int MIN_SAMPLES = 20;

    /**
     * 单次最多读取的字节数（覆盖 moof + 一段 mdat，足够几百帧）
     */
    private static final int READ_BYTES = 512 * 1024;

    private AppleCencUtils() {
    }

    /**
     * 校验计划里的密钥能不能解出真音频
     *
     * @param plan 已解析的计划（需要 decryptionKey 与至少一个分片）
     * @return 校验结果；没有密钥、没有分片或读不到数据时 {@code checked=false}
     */
    public static VerifyResult verify(AppleStreamUtils.StreamPlan plan) {
        VerifyResult result = new VerifyResult();
        if (plan == null || plan.getSegments().isEmpty()) {
            result.setVerdict("清单里没有分片，无法校验");
            return result;
        }
        String keyHex = plan.getDecryptionKey();
        if (keyHex == null || keyHex.isEmpty()) {
            result.setVerdict("decryptionKey 为空：wrapper 没换到内容密钥，先看 /plan 的 keys 数组和 notes");
            return result;
        }
        if (!keyHex.matches("(?i)[0-9a-f]{32}")) {
            //长度不对不能只说“没有密钥”，否则看不出是 base64 没转还是别的字段被当成密钥了
            result.setKey(keyHex);
            result.setVerdict("密钥不是 16 字节（当前 " + keyHex.length() + " 位 hex：" + keyHex
                    + "）：AES-128 只接受 32 位 hex");
            return result;
        }
        byte[] key = hex(keyHex);
        if (key == null) {
            result.setVerdict("密钥不是合法 hex：" + keyHex);
            return result;
        }
        result.setKey(keyHex);
        if (plan.getEncryption() != null) {
            result.setKid(plan.getEncryption().getKid());
        }
        //cbcs 的 IV 来自 tenc 里的 constant IV，cenc 才是每样本 IV（默认 8 字节）
        boolean cbcs = plan.getEncryption() != null && "cbcs".equalsIgnoreCase(plan.getEncryption().getScheme());
        byte[] constantIv = null;
        int ivSize;
        int cryptBlock = 0;
        int skipBlock = 0;
        if (cbcs) {
            ivSize = plan.getEncryption().getPerSampleIvSize();
            cryptBlock = plan.getEncryption().getCryptByteBlock();
            skipBlock = plan.getEncryption().getSkipByteBlock();
            constantIv = hex(plan.getEncryption().getConstantIv());
            if (ivSize == 0 && (constantIv == null || constantIv.length != 16)) {
                result.setVerdict("cbcs 但 tenc 里的 constant IV 没解析出来，无法校验（encryption.constantIv="
                        + plan.getEncryption().getConstantIv() + "）");
                return result;
            }
        } else {
            ivSize = plan.getEncryption() != null && plan.getEncryption().getPerSampleIvSize() > 0
                    ? plan.getEncryption().getPerSampleIvSize() : 8;
        }

        int[] histogram = new int[8];
        int samples = 0;
        int okFrames = 0;

        //取前两个分片，凑够样本量就停
        for (AppleStreamUtils.Segment segment : plan.getSegments()) {
            if (samples >= 600) {
                break;
            }
            long offset = segment.getOffset() > 0 ? segment.getOffset() : 0;
            long length = segment.getLength() > 0 ? Math.min(segment.getLength(), READ_BYTES) : READ_BYTES;
            byte[] data = fetch(segment.getUrl(), offset, length);
            if (data == null || data.length < 64) {
                continue;
            }
            samples += scanSegment(data, key, ivSize, constantIv, cryptBlock, skipBlock, histogram, result);
            okFrames = histogram[SCE] + histogram[CPE];
        }

        result.setSamples(samples);
        if (samples < MIN_SAMPLES) {
            result.setVerdict("只解出 " + samples + " 帧，样本不足，换第一个分片再试或直接听感判断");
            return result;
        }
        result.setChecked(true);
        result.setOkFrames(okFrames);
        double ratio = (double) okFrames / samples;
        result.setOkRatio(Math.round(ratio * 10000) / 100.0);
        int top = 0;
        for (int count : histogram) {
            top = Math.max(top, count);
        }
        result.setTopShare(Math.round(10000.0 * top / samples) / 100.0);
        result.setHistogram(histogram);
        if (ratio >= OK_RATIO) {
            result.setKeyUsable(true);
            result.setVerdict("密钥可用：" + samples + " 帧里 " + okFrames
                    + " 帧首元素是 SCE/CPE（" + result.getOkRatio() + "%），是可以解码的 AAC");
        } else {
            result.setKeyUsable(false);
            result.setVerdict("密钥大概率不对：" + samples + " 帧首元素分布接近均匀（最大单类占 "
                    + result.getTopShare() + "%），正常 AAC 应集中在 SCE/CPE。「像 AAC」的只占 "
                    + result.getOkRatio() + "%，解出来是噪声，换 ffmpeg/mp4decrypt 参数都没用");
            if (result.getKid() != null && result.getKid().equalsIgnoreCase(keyHex)) {
                result.setVerdict(result.getVerdict() + "；且这把密钥等于 tenc 的 KID（" + result.getKid()
                        + "），确认是密钥编号而不是内容密钥");
            }
        }
        return result;
    }

    /**
     * 解析一个分片里的 moof/trun/senc，逐样本解密并统计首 3 bit
     *
     * @return 本次处理的样本数
     */
    private static int scanSegment(byte[] data, byte[] key, int ivSize, byte[] constantIv,
                                   int cryptBlock, int skipBlock, int[] histogram, VerifyResult result) {
        int count = 0;
        for (AppleStreamUtils.Box moof : AppleStreamUtils.boxes(data, 0, data.length)) {
            if (!"moof".equals(moof.getType())) {
                continue;
            }
            AppleStreamUtils.Box traf = AppleStreamUtils.findDeep(data, moof.body(), moof.end(), "traf");
            if (traf == null) {
                continue;
            }
            List<AppleStreamUtils.Box> kids = AppleStreamUtils.boxes(data, traf.body(), traf.end());
            AppleStreamUtils.Box tfhd = pick(kids, "tfhd");
            AppleStreamUtils.Box trun = pick(kids, "trun");
            AppleStreamUtils.Box senc = pick(kids, "senc");
            AppleStreamUtils.Box saiz = pick(kids, "saiz");
            if (tfhd == null || trun == null) {
                continue;
            }

            long[] sizes = readSizes(data, tfhd, trun);
            long start = sampleStart(data, moof, tfhd, trun);
            int infoSize = saiz != null && saiz.body() + 5 <= saiz.end() ? data[saiz.body() + 4] & 0xFF : ivSize;
            int sencCount = 0;
            int sencStart = -1;
            if (senc != null && senc.body() + 8 <= senc.end()) {
                sencCount = (int) readU32(data, senc.body() + 4);
                sencStart = senc.body() + 8;
            }
            if (result.getSampleInfoSize() == null) {
                result.setSampleInfoSize(infoSize);
            }

            long pos = start;
            for (int i = 0; i < sizes.length; i++) {
                if (sizes[i] <= 0 || pos + sizes[i] > data.length || i >= sencCount) {
                    break;
                }
                int infoOff = sencStart + i * infoSize;
                if (infoOff + infoSize > senc.end()) {
                    break;
                }
                byte[] plain = constantIv != null
                        ? decryptSampleCbcs(data, (int) pos, (int) sizes[i], key, constantIv,
                        cryptBlock, skipBlock, data, infoOff, ivSize)
                        : decryptSample(data, (int) pos, (int) sizes[i], key, data, infoOff, ivSize);
                if (plain != null && plain.length > 0) {
                    histogram[(plain[0] & 0xFF) >> 5]++;
                    count++;
                }
                pos += sizes[i];
            }
        }
        return count;
    }

    /**
     * 取 tfhd/trun 里的每样本长度
     */
    private static long[] readSizes(byte[] data, AppleStreamUtils.Box tfhd, AppleStreamUtils.Box trun) {
        int tflags = (int) readU32(data, tfhd.body()) & 0xFFFFFF;
        int p = tfhd.body() + 4;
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
            p += 4;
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
     * 样本数据起点：trun 有 data_offset 时相对 moof 起点，否则用 tfhd 的 base_data_offset
     */
    private static long sampleStart(byte[] data, AppleStreamUtils.Box moof, AppleStreamUtils.Box tfhd,
                                    AppleStreamUtils.Box trun) {
        int tflags = (int) readU32(data, tfhd.body()) & 0xFFFFFF;
        int rflags = (int) readU32(data, trun.body()) & 0xFFFFFF;
        if ((rflags & 0x1) != 0) {
            int dataOffset = (int) readU32(data, trun.body() + 8);
            return moof.getOffset() + dataOffset;
        }
        if ((tflags & 0x1) != 0) {
            return readU64(data, tfhd.body() + 4);
        }
        return moof.getOffset();
    }

    /**
     * 按 cenc 规范解一个样本：IV 取前 ivSize 字节左对齐补零，按 subsample 分段只解加密部分
     *
     * @param src     整体字节
     * @param pos     样本起点
     * @param size    样本长度
     * @param key     16 字节密钥
     * @param infoSrc 加密信息（senc）所在字节
     * @param infoOff 本样本信息起点
     * @param ivSize  每样本 IV 字节数
     * @return 解密后的样本；参数不合法返回 null
     */
    private static byte[] decryptSample(byte[] src, int pos, int size, byte[] key,
                                        byte[] infoSrc, int infoOff, int ivSize) {
        byte[] plain = new byte[size];
        System.arraycopy(src, pos, plain, 0, size);
        byte[] iv = new byte[16];
        int copyIv = Math.min(ivSize, 16);
        System.arraycopy(infoSrc, infoOff, iv, 0, copyIv);
        int subsamples = 0;
        if (infoOff + ivSize + 2 <= infoSrc.length) {
            subsamples = ((infoSrc[infoOff + ivSize] & 0xFF) << 8) | (infoSrc[infoOff + ivSize + 1] & 0xFF);
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            if (subsamples <= 0) {
                //没有 subsample 信息：整样本加密
                return cipher.doFinal(plain);
            }
            int p = infoOff + ivSize + 2;
            int cursor = 0;
            for (int i = 0; i < subsamples; i++) {
                if (p + 6 > infoSrc.length) {
                    break;
                }
                int clear = ((infoSrc[p] & 0xFF) << 8) | (infoSrc[p + 1] & 0xFF);
                int encrypted = (int) readU32(infoSrc, p + 2);
                p += 6;
                cursor += clear;
                int len = Math.min(encrypted, size - cursor);
                if (len <= 0) {
                    continue;
                }
                byte[] part = cipher.update(plain, cursor, len);
                System.arraycopy(part, 0, plain, cursor, len);
                cursor += len;
            }
            return plain;
        } catch (Exception e) {
            log.warn("apple cenc 样本解密失败，pos={}，size={}，原因：{}", pos, size, e.toString());
            return null;
        }
    }

    /**
     * 按 cbcs 规范解一个样本：AES-CBC + pattern 加密
     * <p>cbcs 不加密整个样本，而是每 (crypt+skip) 个 16 字节块里只加密前 crypt 块；
     * 第一段用 constant IV（或每样本 IV），段内 CBC 链式，段与段之间用上一段末尾的密文接上。</p>
     *
     * @return 解密后的样本；参数不合法返回 null
     */
    private static byte[] decryptSampleCbcs(byte[] src, int pos, int size, byte[] key, byte[] constantIv,
                                            int cryptBlock, int skipBlock,
                                            byte[] infoSrc, int infoOff, int ivSize) {
        if (size <= 0 || pos + size > src.length) {
            return null;
        }
        byte[] plain = new byte[size];
        System.arraycopy(src, pos, plain, 0, size);
        byte[] iv = new byte[16];
        int copyIv = Math.min(ivSize, 16);
        if (copyIv > 0 && infoOff + copyIv <= infoSrc.length) {
            System.arraycopy(infoSrc, infoOff, iv, 0, copyIv);
        } else {
            System.arraycopy(constantIv, 0, iv, 0, 16);
        }
        int cBytes = Math.max(cryptBlock, 1) * 16;
        int step = cBytes + Math.max(skipBlock, 0) * 16;
        try {
            for (int off = 0; off < size; off += step) {
                int want = Math.min(cBytes, size - off);
                int use = want - want % 16;
                if (use <= 0) {
                    break;
                }
                Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
                byte[] out = cipher.doFinal(plain, off, use);
                System.arraycopy(out, 0, plain, off, use);
                //下一段 crypt 的 IV 是本段最后一块密文（CBC 链在段之间连续）
                System.arraycopy(src, pos + off + use - 16, iv, 0, 16);
            }
            return plain;
        } catch (Exception e) {
            log.warn("apple cbcs 样本解密失败，pos={}，size={}，原因：{}", pos, size, e.toString());
            return null;
        }
    }

    private static AppleStreamUtils.Box pick(List<AppleStreamUtils.Box> boxes, String type) {
        for (AppleStreamUtils.Box box : boxes) {
            if (type.equals(box.getType())) {
                return box;
            }
        }
        return null;
    }

    private static byte[] fetch(String url, long offset, long length) {
        try {
            return AppleStreamUtils.fetchRange(url, offset, length);
        } catch (Exception e) {
            log.warn("apple 拉取分片失败：{}，原因：{}", url, e.toString());
            return null;
        }
    }

    private static long readU32(byte[] data, int p) {
        if (p + 4 > data.length) {
            return 0;
        }
        return ((long) (data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
    }

    private static long readU64(byte[] data, int p) {
        return (readU32(data, p) << 32) | readU32(data, p + 4);
    }

    private static byte[] hex(String value) {
        if (value.length() != 32) {
            return null;
        }
        byte[] out = new byte[16];
        try {
            for (int i = 0; i < 16; i++) {
                out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    /**
     * 密钥自检结果
     */
    @Getter
    @Setter
    public static class VerifyResult {
        private boolean checked;
        private boolean keyUsable;
        private String key;
        private String kid;
        private int samples;
        private int okFrames;
        /**
         * 首元素是 SCE/CPE 的占比（%）
         */
        private double okRatio;
        /**
         * 八种首元素取值里最大一类的占比（%），均匀噪声约 12.5
         */
        private double topShare;
        private int[] histogram;
        private Integer sampleInfoSize;
        private String verdict;
    }
}
