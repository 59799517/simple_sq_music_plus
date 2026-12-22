//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import lombok.extern.slf4j.Slf4j;

// /**
//  * 汽水音乐 App 通道整曲解密验证：
//  * 输入密文文件 + spade_a，走 QishuiSpadeDecryptor.extractKey / QishuiAudioDecryptor.decryptFile，
//  * 输出可播放音频并打印样本数、密钥等信息。
//  */
// @Slf4j
// public class QishuiAppDecryptTest {

//     public static void main(String[] args) {
//         if (args.length < 3) {
//             log.error("usage: QishuiAppDecryptTest <input> <spadeA> <output>");
//             return;
//         }
//         String input = args[0];
//         String spadeA = args[1];
//         String output = args[2];

//         long t0 = System.currentTimeMillis();
//         String hexKey = QishuiSpadeDecryptor.extractKey(spadeA);
//         log.info("spade_a={} -> hexKey={}", spadeA, hexKey);
//         if (hexKey == null || hexKey.length() != 32) {
//             log.error("extractKey failed, hexKey={}", hexKey);
//             return;
//         }
//         QishuiAudioDecryptor.DecryptResult result = QishuiAudioDecryptor.decryptFile(input, spadeA, output);
//         log.info("decrypt done in {}ms, success={}, errorMsg={}, codec={}, extension={}, output={}, sampleCount={}, hexKey={}",
//                 System.currentTimeMillis() - t0, result.isSuccess(), result.getErrorMsg(), result.getCodec(),
//                 result.getExtension(), result.getOutputPath(), result.getSampleCount(), result.getHexKey());
//     }
// }
