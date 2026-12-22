//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.Data;

// import javax.crypto.Cipher;
// import javax.crypto.spec.IvParameterSpec;
// import javax.crypto.spec.SecretKeySpec;
// import java.io.ByteArrayOutputStream;
// import java.io.File;
// import java.io.IOException;
// import java.nio.charset.StandardCharsets;
// import java.nio.file.Files;
// import java.util.ArrayList;
// import java.util.Arrays;
// import java.util.List;

// /**
//  * @Classname QishuiAudioDecryptor
//  * @Description 汽水音乐加密音源解密工具（MP4 Box 解析 + AES-CTR 逐样本解密）
//  * <p>
//  * 移植自 musicdl 的 {@code sodautils.AudioDecryptor}（原地回填 mdat + enca→mp4a），
//  * 并补充 qishui-api {@code audioDecryptor.js} 的 FLAC 识别能力：
//  * 当样本容器为 FLAC-in-MP4（stsd 中出现 dfLa）时，输出裸 FLAC 文件，否则输出 m4a。
//  * </p>
//  * <p>
//  * 注意：QQ音乐等插件的下载走基类「拿链接 → 下载 → 写标签」，汽水不同——登录态 VIP 音源是
//  * spade 加密的 mp4，必须在落盘前解密，因此本类由
//  * {@code QishuiHander#downloadEncrypted} 在「加密音源」分支中调用（明文音源仍走基类流程）。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/9/18
//  * @Created by SQ
//  */
// public class QishuiAudioDecryptor {

//     private static final String MP4A = "mp4a";
//     private static final String ENCA = "enca";

//     /**
//      * 样本数量上限，防止异常文件导致内存问题
//      */
//     private static final int MAX_SAMPLE_COUNT = 200000;

//     private QishuiAudioDecryptor() {
//     }

//     /**
//      * 解密内存中的音频数据
//      *
//      * @param fileData   原始（加密）文件内容
//      * @param playAuth   汽水返回的 PlayAuth（或 spade_a）
//      * @param outputPath 期望的输出路径（实际扩展名会根据音频编码自动修正）
//      * @return 解密结果
//      */
//     public static DecryptResult decrypt(byte[] fileData, String playAuth, String outputPath) {
//         if (fileData == null || fileData.length == 0) {
//             return DecryptResult.fail(outputPath, "音频数据为空");
//         }
//         if (StringUtils.isBlank(outputPath)) {
//             return DecryptResult.fail(outputPath, "输出路径不能为空");
//         }
//         String hexKey = QishuiSpadeDecryptor.extractKey(playAuth);
//         if (StringUtils.isBlank(hexKey) && QishuiSpadeDecryptor.isHexKey(playAuth)) {
//             //允许直接传入 hex 密钥
//             hexKey = playAuth.trim();
//         }
//         if (StringUtils.isBlank(hexKey)) {
//             return DecryptResult.fail(outputPath, "无法从 playAuth 中解析出解密密钥");
//         }
//         byte[] keyBytes = QishuiSpadeDecryptor.hexToBytes(hexKey);
//         if (keyBytes == null || keyBytes.length != 16) {
//             return DecryptResult.fail(outputPath, "解密密钥非法（需要 AES-128 的 32 位十六进制密钥）");
//         }

//         byte[] data = fileData.clone();
//         Box moov = findBox(data, "moov", 0, null);
//         if (moov == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 moov box");
//         }
//         int moovStart = moov.getOffset() + 8;
//         int moovEnd = moov.getOffset() + moov.getSize();

//         Box trak = findBox(data, "trak", moovStart, moovEnd);
//         if (trak == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 trak box");
//         }
//         Box mdia = findBox(data, "mdia", trak.getOffset() + 8, trak.getOffset() + trak.getSize());
//         if (mdia == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 mdia box");
//         }
//         Box minf = findBox(data, "minf", mdia.getOffset() + 8, mdia.getOffset() + mdia.getSize());
//         if (minf == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 minf box");
//         }
//         Box stbl = findBox(data, "stbl", minf.getOffset() + 8, minf.getOffset() + minf.getSize());
//         if (stbl == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 stbl box");
//         }
//         int stblStart = stbl.getOffset() + 8;
//         int stblEnd = stbl.getOffset() + stbl.getSize();

//         Box stsz = findBox(data, "stsz", stblStart, stblEnd);
//         if (stsz == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 stsz box");
//         }
//         int[] sampleSizes = parseStsz(stsz.getData());
//         if (sampleSizes == null) {
//             return DecryptResult.fail(outputPath, "stsz box 样本数据不完整");
//         }

//         //musicdl 优先在 moov 内查找 senc，找不到再在 stbl 内查找
//         Box senc = findBox(data, "senc", moovStart, moovEnd);
//         if (senc == null) {
//             senc = findBox(data, "senc", stblStart, stblEnd);
//         }
//         if (senc == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 senc box，可能未加密");
//         }
//         List<byte[]> ivs = parseSenc(senc.getData());
//         if (ivs == null) {
//             return DecryptResult.fail(outputPath, "senc box IV 数据不完整");
//         }

//         Box mdat = findBox(data, "mdat", 0, null);
//         if (mdat == null) {
//             return DecryptResult.fail(outputPath, "音频容器缺少 mdat box");
//         }

//         //逐样本 AES-CTR 解密
//         ByteArrayOutputStream decryptedStream = new ByteArrayOutputStream();
//         int readPointer = mdat.getOffset() + 8;
//         for (int i = 0; i < sampleSizes.length; i++) {
//             int sampleSize = sampleSizes[i];
//             if (sampleSize < 0 || readPointer + sampleSize > data.length) {
//                 return DecryptResult.fail(outputPath, "音频样本数据不完整");
//             }
//             if (i < ivs.size()) {
//                 byte[] plain = decryptCtr(data, readPointer, sampleSize, keyBytes, ivs.get(i));
//                 if (plain == null) {
//                     return DecryptResult.fail(outputPath, "AES-CTR 解密失败");
//                 }
//                 decryptedStream.write(plain, 0, plain.length);
//             } else {
//                 //超出 senc 记录的样本按明文处理，与 musicdl 行为一致
//                 decryptedStream.write(data, readPointer, sampleSize);
//             }
//             readPointer += sampleSize;
//         }
//         byte[] decryptedSamples = decryptedStream.toByteArray();

//         //FLAC-in-MP4：输出裸 flac
//         Box stsd = findBox(data, "stsd", stblStart, stblEnd);
//         byte[] flacMetadata = (stsd == null) ? null : scanForFlacMetadata(stsd.getData());
//         if (flacMetadata != null) {
//             byte[] flacData = buildFlacFile(flacMetadata, decryptedSamples);
//             if (flacData == null) {
//                 return DecryptResult.fail(outputPath, "FLAC 元数据解析失败");
//             }
//             String flacPath = resolveOutputPath(outputPath, ".flac");
//             if (!writeFile(flacPath, flacData)) {
//                 return DecryptResult.fail(outputPath, "写出 FLAC 文件失败：" + flacPath);
//             }
//             DecryptResult result = new DecryptResult();
//             result.setSuccess(true);
//             result.setOutputPath(flacPath);
//             result.setExtension(".flac");
//             result.setCodec("flac");
//             result.setSampleCount(sampleSizes.length);
//             result.setHexKey(hexKey);
//             return result;
//         }

//         //普通 m4a：原地回填 mdat 数据区 + stsd 中 enca → mp4a（长度不变，容器偏移全部保持有效）
//         if (decryptedSamples.length != mdat.getSize() - 8) {
//             return DecryptResult.fail(outputPath, "解密后样本总长度与 mdat 不一致");
//         }
//         System.arraycopy(decryptedSamples, 0, data, mdat.getOffset() + 8, decryptedSamples.length);

//         if (stsd != null) {
//             byte[] original = Arrays.copyOfRange(data, stsd.getOffset(),
//                     Math.min(stsd.getOffset() + stsd.getSize(), data.length));
//             byte[] patched = replaceFirst(original,
//                     ENCA.getBytes(StandardCharsets.US_ASCII),
//                     MP4A.getBytes(StandardCharsets.US_ASCII));
//             if (patched != null) {
//                 System.arraycopy(patched, 0, data, stsd.getOffset(), patched.length);
//             }
//         }

//         String m4aPath = resolveOutputPath(outputPath, ".m4a");
//         if (!writeFile(m4aPath, data)) {
//             return DecryptResult.fail(outputPath, "写出 M4A 文件失败：" + m4aPath);
//         }
//         DecryptResult result = new DecryptResult();
//         result.setSuccess(true);
//         result.setOutputPath(m4aPath);
//         result.setExtension(".m4a");
//         result.setCodec("mp4");
//         result.setSampleCount(sampleSizes.length);
//         result.setHexKey(hexKey);
//         return result;
//     }

//     /**
//      * 解密本地文件
//      *
//      * @param inputPath  加密音频路径
//      * @param playAuth   汽水返回的 PlayAuth（或 spade_a / hex 密钥）
//      * @param outputPath 期望输出路径
//      * @return 解密结果
//      */
//     public static DecryptResult decryptFile(String inputPath, String playAuth, String outputPath) {
//         if (StringUtils.isBlank(inputPath)) {
//             return DecryptResult.fail(outputPath, "输入路径不能为空");
//         }
//         File input = new File(inputPath);
//         if (!input.isFile()) {
//             return DecryptResult.fail(outputPath, "输入文件不存在：" + inputPath);
//         }
//         try {
//             byte[] fileData = Files.readAllBytes(input.toPath());
//             return decrypt(fileData, playAuth, outputPath);
//         } catch (IOException e) {
//             return DecryptResult.fail(outputPath, "读取输入文件失败：" + e.getMessage());
//         }
//     }

//     /**
//      * 扫描 stsd 中的 dfLa（FLAC 配置）box，返回其内容
//      *
//      * @param stsdData stsd box 的数据区（不含 box 头）
//      * @return dfLa box 的内容（不含 'dfLa' 四字节）；未找到返回 null
//      */
//     public static byte[] scanForFlacMetadata(byte[] stsdData) {
//         if (stsdData == null || stsdData.length < 8) {
//             return null;
//         }
//         byte[] marker = {'d', 'f', 'L', 'a'};
//         for (int index = 4; index < stsdData.length - 4; index++) {
//             if (stsdData[index] != marker[0]
//                     || stsdData[index + 1] != marker[1]
//                     || stsdData[index + 2] != marker[2]
//                     || stsdData[index + 3] != marker[3]) {
//                 continue;
//             }
//             int boxSize = (int) readUInt32BE(stsdData, index - 4);
//             if (boxSize >= 8 && index - 4 + boxSize <= stsdData.length) {
//                 return Arrays.copyOfRange(stsdData, index + 4, index - 4 + boxSize);
//             }
//         }
//         return null;
//     }

//     /**
//      * 组装裸 FLAC 文件：fLaC 魔数 + 元数据（跳过 4 字节 STREAMINFO size 前缀）+ 解密样本
//      */
//     private static byte[] buildFlacFile(byte[] flacMetadata, byte[] decryptedSamples) {
//         if (flacMetadata == null) {
//             return null;
//         }
//         int metadataStart = flacMetadata.length > 4 ? 4 : 0;
//         byte[] magic = {'f', 'L', 'a', 'C'};
//         ByteArrayOutputStream output = new ByteArrayOutputStream();
//         output.write(magic, 0, magic.length);
//         output.write(flacMetadata, metadataStart, flacMetadata.length - metadataStart);
//         output.write(decryptedSamples, 0, decryptedSamples.length);
//         return output.toByteArray();
//     }

//     /**
//      * 解析 stsz box，返回每个样本的大小
//      */
//     private static int[] parseStsz(byte[] stszData) {
//         if (stszData == null || stszData.length < 12) {
//             return null;
//         }
//         long sampleSizeFixed = readUInt32BE(stszData, 4);
//         long sampleCount = readUInt32BE(stszData, 8);
//         if (sampleCount <= 0 || sampleCount > MAX_SAMPLE_COUNT) {
//             return null;
//         }
//         int[] sizes = new int[(int) sampleCount];
//         if (sampleSizeFixed != 0) {
//             Arrays.fill(sizes, (int) sampleSizeFixed);
//             return sizes;
//         }
//         if (12L + sampleCount * 4 > stszData.length) {
//             return null;
//         }
//         for (int i = 0; i < sizes.length; i++) {
//             sizes[i] = (int) readUInt32BE(stszData, 12 + i * 4);
//         }
//         return sizes;
//     }

//     /**
//      * 解析 senc box，返回每个样本的 16 字节 CTR 计数器（8 字节 IV + 8 字节 0）
//      */
//     private static List<byte[]> parseSenc(byte[] sencData) {
//         if (sencData == null || sencData.length < 8) {
//             return null;
//         }
//         int flags = (int) (readUInt32BE(sencData, 0) & 0x00FFFFFF);
//         long sampleCount = readUInt32BE(sencData, 4);
//         if (sampleCount <= 0 || sampleCount > MAX_SAMPLE_COUNT) {
//             return null;
//         }
//         List<byte[]> ivs = new ArrayList<>();
//         int pointer = 8;
//         for (int i = 0; i < sampleCount; i++) {
//             if (pointer + 8 > sencData.length) {
//                 return null;
//             }
//             byte[] iv = new byte[16];
//             System.arraycopy(sencData, pointer, iv, 0, 8);
//             ivs.add(iv);
//             pointer += 8;
//             if ((flags & 0x02) != 0) {
//                 if (pointer + 2 > sencData.length) {
//                     return null;
//                 }
//                 int subSampleCount = ((sencData[pointer] & 0xFF) << 8) | (sencData[pointer + 1] & 0xFF);
//                 pointer += 2 + subSampleCount * 6;
//             }
//         }
//         return ivs;
//     }

//     /**
//      * AES-CTR 解密单个样本
//      */
//     private static byte[] decryptCtr(byte[] data, int offset, int length, byte[] keyBytes, byte[] iv) {
//         try {
//             Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
//             cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(iv));
//             return cipher.doFinal(data, offset, length);
//         } catch (Exception e) {
//             return null;
//         }
//     }

//     /**
//      * 查找指定类型的 box
//      *
//      * @param data    文件数据
//      * @param boxType box 类型（4 个 ASCII 字符）
//      * @param start    搜索起点
//      * @param end      搜索终点（不含），null 表示到文件末尾
//      * @return 命中的 box；未找到返回 null
//      */
//     private static Box findBox(byte[] data, String boxType, int start, Integer end) {
//         int position = start;
//         int searchEnd = (end == null || end > data.length) ? data.length : end;
//         while (position + 8 <= searchEnd) {
//             long rawSize = readUInt32BE(data, position);
//             int headerSize = 8;
//             long boxSize = rawSize;
//             if (rawSize == 1) {
//                 //64 位长度：box 头 16 字节
//                 if (position + 16 > searchEnd) {
//                     break;
//                 }
//                 boxSize = readUInt64BE(data, position + 8);
//                 headerSize = 16;
//             }
//             if (boxSize < headerSize || boxSize > searchEnd - position) {
//                 break;
//             }
//             String currentType = new String(data, position + 4, 4, StandardCharsets.US_ASCII);
//             if (currentType.equals(boxType)) {
//                 int size = (int) boxSize;
//                 byte[] boxData = Arrays.copyOfRange(data, position + headerSize,
//                         Math.min(position + size, data.length));
//                 return new Box(position, size, boxData);
//             }
//             position += (int) boxSize;
//         }
//         return null;
//     }

//     /**
//      * 大端读取无符号 32 位
//      */
//     private static long readUInt32BE(byte[] data, int offset) {
//         return ((long) (data[offset] & 0xFF) << 24)
//                 | ((long) (data[offset + 1] & 0xFF) << 16)
//                 | ((long) (data[offset + 2] & 0xFF) << 8)
//                 | (long) (data[offset + 3] & 0xFF);
//     }

//     /**
//      * 大端读取无符号 64 位
//      */
//     private static long readUInt64BE(byte[] data, int offset) {
//         return (readUInt32BE(data, offset) << 32) | readUInt32BE(data, offset + 4);
//     }

//     /**
//      * 替换首个匹配的字节序列
//      */
//     private static byte[] replaceFirst(byte[] source, byte[] target, byte[] replacement) {
//         if (source == null || target == null || replacement == null
//                 || target.length == 0 || target.length != replacement.length) {
//             return null;
//         }
//         for (int i = 0; i + target.length <= source.length; i++) {
//             boolean matched = true;
//             for (int j = 0; j < target.length; j++) {
//                 if (source[i + j] != target[j]) {
//                     matched = false;
//                     break;
//                 }
//             }
//             if (matched) {
//                 byte[] result = source.clone();
//                 System.arraycopy(replacement, 0, result, i, replacement.length);
//                 return result;
//             }
//         }
//         return null;
//     }

//     /**
//      * 根据真实扩展名修正输出路径（去掉常见的占位扩展名后追加真实扩展名）
//      */
//     private static String resolveOutputPath(String outputPath, String extension) {
//         String path = outputPath;
//         String lower = path.toLowerCase();
//         for (String suffix : new String[]{".m4a", ".mp4", ".enc", ".bin", ".flac", ".aac", ".mp3"}) {
//             if (lower.endsWith(suffix)) {
//                 path = path.substring(0, path.length() - suffix.length());
//                 break;
//             }
//         }
//         return path + extension;
//     }

//     /**
//      * 写文件（自动创建父目录）
//      */
//     private static boolean writeFile(String path, byte[] data) {
//         try {
//             File file = new File(path);
//             File parent = file.getParentFile();
//             if (parent != null && !parent.exists() && !parent.mkdirs()) {
//                 return false;
//             }
//             Files.write(file.toPath(), data);
//             return true;
//         } catch (IOException e) {
//             return false;
//         }
//     }

//     /**
//      * box 描述
//      */
//     private static final class Box {
//         private final int offset;
//         private final int size;
//         private final byte[] data;

//         private Box(int offset, int size, byte[] data) {
//             this.offset = offset;
//             this.size = size;
//             this.data = data;
//         }

//         private int getOffset() {
//             return offset;
//         }

//         private int getSize() {
//             return size;
//         }

//         private byte[] getData() {
//             return data;
//         }
//     }

//     /**
//      * 解密结果
//      */
//     @Data
//     public static class DecryptResult {
//         /**
//          * 是否成功
//          */
//         private boolean success;
//         /**
//          * 实际写出的文件路径
//          */
//         private String outputPath;
//         /**
//          * 实际扩展名（.m4a / .flac）
//          */
//         private String extension;
//         /**
//          * 编码（mp4 / flac）
//          */
//         private String codec;
//         /**
//          * 样本数量
//          */
//         private int sampleCount;
//         /**
//          * 解出的十六进制密钥
//          */
//         private String hexKey;
//         /**
//          * 失败原因
//          */
//         private String errorMsg;

//         private static DecryptResult fail(String outputPath, String errorMsg) {
//             DecryptResult result = new DecryptResult();
//             result.setSuccess(false);
//             result.setOutputPath(outputPath);
//             result.setErrorMsg(errorMsg);
//             return result;
//         }
//     }
// }
