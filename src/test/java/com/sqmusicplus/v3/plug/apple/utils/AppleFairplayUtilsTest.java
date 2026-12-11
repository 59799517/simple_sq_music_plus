package com.sqmusicplus.v3.plug.apple.utils;

import com.sqmusicplus.v3.plug.apple.temari.TemariTemplate;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * @Classname AppleFairplayUtilsTest
 * @Description FairPlay 分片解密的单测：moof 重写、data_offset 修正、样本解密
 * <p>这里不联网，自己拼一个最小 fMP4 分片：moof(traf(tfhd, trun, senc, saiz)) + mdat。
 * 重点验证两件事——<b>重建后的 moof 必须正好少了被删 box 的字节数</b>，
 * <b>trun.data_offset 必须同步减去同样的量</b>（否则 mdat 整体错位，解出来的文件看着有长度但全是噪声）。</p>
 * <p>运行方式：直接执行 main 方法（本项目测试统一 main 风格）。</p>
 *
 * @Version 1.0.0
 * @Date 2026/11/5
 * @Created by SQ
 */
@Slf4j
public class AppleFairplayUtilsTest {

    private static int passCount;
    private static int failCount;

    public static void main(String[] args) throws Exception {
        testRebuildMoof();
        testDecryptFragment();
        testSanitizeInit();
        testCli();
        log.info("\n======================================================");
        log.info("  AppleFairplayUtilsTest 结束：通过 {} 项，失败 {} 项", passCount, failCount);
        log.info("======================================================");
        if (failCount > 0) {
            throw new IllegalStateException("有 " + failCount + " 项未通过");
        }
    }

    /**
     * 重建 moof：删掉的 senc/saiz 字节数要等于 moof 缩短的量，且 data_offset 同步减掉
     */
    private static void testRebuildMoof() throws Exception {
        log.info("\n########## moof 重写 ##########");
        Fixture f = buildFragment(64);
        AppleStreamUtils.Box moof = box(f.data, 0);
        List<AppleStreamUtils.Box> trafs = boxList(f.data, moof);
        check("分片能解析出 moof", moof != null && "moof".equals(moof.getType()));

        byte[] rebuilt = AppleFairplayUtils.rebuildMoof(f.data, moof, trafs);
        int removed = f.senc.length + f.saiz.length;
        check("重建后的 moof 正好少了 senc+saiz 的字节数",
                rebuilt.length == moof.getSize() - removed);
        check("重建后不含 senc", indexOf(rebuilt, "senc") < 0);
        check("重建后不含 saiz", indexOf(rebuilt, "saiz") < 0);
        check("重建后 mdat 前的 trun 还在", indexOf(rebuilt, "trun") > 0);

        //类型字段必须写回：只 patch size 会让 moof/traf 的 type 变成四个零字节，
        //播放器把整片当未知 box 丢掉（现象是时长只剩首片）
        AppleStreamUtils.Box rebuiltMoof = box(rebuilt, 0);
        check("重建后 moof 的 type 仍是 moof", "moof".equals(rebuiltMoof.getType()));
        check("重建后 moof 声明长度自洽", rebuiltMoof.getSize() == rebuilt.length);
        boolean trafTyped = false;
        for (AppleStreamUtils.Box kid : boxList(rebuilt, rebuiltMoof)) {
            if ("traf".equals(kid.getType())) {
                trafTyped = true;
                check("重建后 traf 的 type 仍是 traf", "traf".equals(kid.getType()));
                check("重建后 traf 声明长度自洽",
                        kid.getSize() > 0 && kid.getOffset() + kid.getSize() <= rebuilt.length);
            }
        }
        check("重建后能找到 traf", trafTyped);

        int oldOffset = readTrunDataOffset(f.data, moof);
        int newOffset = readTrunDataOffset(rebuilt, box(rebuilt, 0));
        check("data_offset 同步减掉了 " + removed + " 字节",
                newOffset == oldOffset - removed);
    }

    /**
     * 端到端：一个样本 + 无 subsample（整样本加密），解完必须等于模板单独解密的结果
     */
    private static void testDecryptFragment() throws Exception {
        log.info("\n########## 分片解密 ##########");
        Fixture f = buildFragment(64);
        TemariTemplate template = loadTemplate();

        byte[] expected = new byte[64];
        System.arraycopy(f.sample, 0, expected, 0, 64);
        template.decryptInto(expected, expected);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AppleFairplayUtils.decryptFragment(f.data, template, out);
        byte[] result = out.toByteArray();

        AppleStreamUtils.Box newMoof = box(result, 0);
        int mdatStart = newMoof.end();
        AppleStreamUtils.Box mdat = box(result, mdatStart);
        check("输出里 moof 后紧跟 mdat", mdat != null && "mdat".equals(mdat.getType()));

        byte[] got = new byte[64];
        System.arraycopy(result, mdat.body(), got, 0, 64);
        check("样本被正确解密（与模板单独解一致）", java.util.Arrays.equals(expected, got));
        check("样本长度不变", result.length == f.data.length - (f.senc.length + f.saiz.length));
    }

    /**
     * init 清洗：enca 换回 frma 里的原始格式、sinf 整段删掉、外层 box 长度同步缩短
     */
    private static void testSanitizeInit() {
        log.info("\n########## init 清洗 ##########");
        byte[] frmaBody = "alac".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] schmBody = new byte[12];
        System.arraycopy("cbcs".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), 0, schmBody, 4, 4);
        byte[] tencBody = new byte[41];
        tencBody[3] = 1;
        byte[] sinf = box("sinf", concat(box("frma", frmaBody), box("schm", schmBody),
                box("schi", box("tenc", tencBody))));
        byte[] audioEntry = box("alac", new byte[28]);
        //enca 的 28 字节固定头 + 子 box
        byte[] enca = box("enca", concat(new byte[28], audioEntry, sinf));
        byte[] stsdBody = new byte[8];
        stsdBody[7] = 1;
        byte[] stsd = box("stsd", concat(stsdBody, enca));
        byte[] moov = box("moov", box("trak", box("mdia", box("minf", box("stbl", stsd)))));
        byte[] ftyp = box("ftyp", "M4A ".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        byte[] init = concat(ftyp, moov);

        byte[] out = AppleFairplayUtils.sanitizeInit(init);
        check("清洗后没有 enca", indexOf(out, "enca") < 0);
        check("清洗后没有 sinf", indexOf(out, "sinf") < 0);
        check("清洗后没有 tenc", indexOf(out, "tenc") < 0);
        check("清洗后保留 alac 配置盒", indexOf(out, "alac") > 0);
        check("整体正好少了 sinf 的字节数", out.length == init.length - sinf.length);
        check("ftyp 原样保留", indexOf(out, "ftyp") == 4);
        //重建后长度自洽：moov 声明值应等于实际剩余
        int moovSize = (int) readU32(out, ftyp.length);
        check("moov 声明长度自洽", moovSize == out.length - ftyp.length);
        check("没有 enca 的 init 原样返回", AppleFairplayUtils.sanitizeInit(ftyp).length == ftyp.length);
    }

    /**
     * 本地命令行端到端：造一个分片文件 + 模板 json，跑 {@link AppleFairplayCli}，
     * 输出里必须能找到解密后的样本、且不再含 senc
     */
    private static void testCli() throws Exception {
        log.info("\n########## 本地命令行 ##########");
        Fixture f = buildFragment(64);
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("apple_cli_");
        java.nio.file.Path enc = dir.resolve("536115195_alac_enc.m4a");
        java.nio.file.Path tpl = dir.resolve("536115195_template.json");
        java.nio.file.Path out = dir.resolve("536115195_alac.m4a");
        java.nio.file.Files.write(enc, f.data);
        java.nio.file.Files.copy(java.nio.file.Path.of("src/test/resources/temari/prefetch-template.json"), tpl);

        AppleFairplayCli.main(new String[]{enc.toString(), tpl.toString(), out.toString()});
        check("命令行生成了输出文件", java.nio.file.Files.isRegularFile(out));

        byte[] dec = java.nio.file.Files.readAllBytes(out);
        byte[] expected = new byte[64];
        System.arraycopy(f.sample, 0, expected, 0, 64);
        loadTemplate().decryptInto(expected, expected);
        check("输出里能找到解密后的样本", indexOfBytes(dec, expected) >= 0);
        check("输出里不再有 senc", indexOf(dec, "senc") < 0);
        check("输出比输入少了加密元数据", dec.length == f.data.length - (f.senc.length + f.saiz.length));

        //参数不全时只打用法，不抛异常
        AppleFairplayCli.main(new String[]{});
        check("参数不足不抛异常", true);
    }

    private static int indexOfBytes(byte[] data, byte[] target) {
        outer:
        for (int i = 0; i + target.length <= data.length; i++) {
            for (int j = 0; j < target.length; j++) {
                if (data[i + j] != target[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static TemariTemplate loadTemplate() throws Exception {
        String json = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/test/resources/temari/prefetch-template.json"));
        return TemariTemplate.fromJson(com.alibaba.fastjson2.JSON.parseObject(json));
    }

    /**
     * 一个最小分片：moof(traf(tfhd, trun, senc, saiz)) + mdat
     */
    private static final class Fixture {
        byte[] data;
        byte[] senc;
        byte[] saiz;
        byte[] sample;
    }

    private static Fixture buildFragment(int sampleSize) {
        Fixture f = new Fixture();
        f.sample = new byte[sampleSize];
        for (int i = 0; i < sampleSize; i++) {
            f.sample[i] = (byte) (i * 13 + 7);
        }

        //senc：1 个样本，subsample_count=0（整样本加密）
        byte[] sencBody = new byte[4 + 4 + 2];
        sencBody[7] = 1;                 //sample_count
        f.senc = box("senc", sencBody);

        //saiz：default_sample_info_size=2（只有 subsample_count，没有 IV）
        byte[] saizBody = new byte[4 + 1 + 4];
        saizBody[4] = 2;
        saizBody[7] = 1;
        f.saiz = box("saiz", saizBody);

        //trun：data_offset + sample_size，1 个样本
        byte[] trunBody = new byte[4 + 4 + 4 + 4];
        trunBody[1] = 0x02;              //flags 高字节：sample_size_present(0x200)
        trunBody[3] = 0x01;              //flags 低字节：data_offset_present(0x1)
        trunBody[7] = 1;                 //sample_count
        byte[] trun = box("trun", trunBody);

        //tfhd：只有 track_id + default_sample_size
        byte[] tfhdBody = new byte[4 + 4 + 4];
        tfhdBody[3] = 0x10;              //default_sample_size 存在
        tfhdBody[7] = 1;                 //track_id
        tfhdBody[8] = 0;
        tfhdBody[9] = 0;
        tfhdBody[10] = 0;
        tfhdBody[11] = (byte) sampleSize;
        byte[] tfhd = box("tfhd", tfhdBody);

        byte[] trafBody = concat(tfhd, trun, f.senc, f.saiz);
        byte[] traf = box("traf", trafBody);
        byte[] moof = box("moof", traf);

        int mdatStart = moof.length;
        int trunOffsetInTraf = 8 + tfhd.length;
        int trunOffsetInMoof = 8 + trunOffsetInTraf;
        int dataOffsetPos = trunOffsetInMoof + 8 + 4 + 4;
        int dataOffset = mdatStart + 8;
        moof[dataOffsetPos] = (byte) (dataOffset >>> 24);
        moof[dataOffsetPos + 1] = (byte) (dataOffset >>> 16);
        moof[dataOffsetPos + 2] = (byte) (dataOffset >>> 8);
        moof[dataOffsetPos + 3] = (byte) dataOffset;
        int sizePos = trunOffsetInMoof + 8 + 4 + 4 + 4;
        moof[sizePos] = (byte) (sampleSize >>> 24);
        moof[sizePos + 1] = (byte) (sampleSize >>> 16);
        moof[sizePos + 2] = (byte) (sampleSize >>> 8);
        moof[sizePos + 3] = (byte) sampleSize;

        byte[] mdat = box("mdat", f.sample);
        f.data = concat(moof, mdat);
        return f;
    }

    private static int readTrunDataOffset(byte[] data, AppleStreamUtils.Box moof) {
        int p = indexOf(data, "trun") - 4;
        return (int) readU32(data, p + 8 + 4 + 4);
    }

    private static AppleStreamUtils.Box box(byte[] data, int pos) {
        if (pos + 8 > data.length) {
            return null;
        }
        long size = readU32(data, pos);
        String type = new String(data, pos + 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
        return new AppleStreamUtils.Box(type, pos, (int) size, 8);
    }

    private static List<AppleStreamUtils.Box> boxList(byte[] data, AppleStreamUtils.Box parent) {
        return AppleStreamUtils.boxes(data, parent.body(), parent.end());
    }

    private static int indexOf(byte[] data, String tag) {
        byte[] t = tag.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i + 4 <= data.length; i++) {
            for (int j = 0; j < 4; j++) {
                if (data[i + j] != t[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static long readU32(byte[] data, int p) {
        return ((long) (data[p] & 0xFF) << 24) | ((data[p + 1] & 0xFF) << 16)
                | ((data[p + 2] & 0xFF) << 8) | (data[p + 3] & 0xFF);
    }

    private static byte[] box(String type, byte[] payload) {
        byte[] out = new byte[8 + payload.length];
        int size = out.length;
        out[0] = (byte) (size >>> 24);
        out[1] = (byte) (size >>> 16);
        out[2] = (byte) (size >>> 8);
        out[3] = (byte) size;
        System.arraycopy(type.getBytes(), 0, out, 4, 4);
        System.arraycopy(payload, 0, out, 8, payload.length);
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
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
