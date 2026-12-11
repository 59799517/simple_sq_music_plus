package com.sqmusicplus.v3.plug.apple.utils;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * apple 下载链路的日志跟踪器
 * <p>一条歌的下载会跨 5~7 个类（wrapper → 清单解析 → 分片解密 → 校验 → 重封装 → 转码 → 打标签），
 * 日志散在各自类里，出问题时很难对上"哪一行属于哪首歌"。这里给每次下载分配一个
 * {@code [apple-dl#xxxx]} 标记，全链路统一前缀，排查时按标记一过滤就是这条歌的完整时间线。</p>
 *
 * <p>另外负责阶段计时：每个阶段结束时把耗时记下来，最后打一条汇总，
 * 一眼看出是卡在拉流、解密还是转码。线程绑定用 ThreadLocal，下载线程是虚拟线程、
 * 解密/转码都在同一线程内完成，所以不需要跨线程传递。</p>
 *
 * @author shang
 */
@Slf4j
public final class AppleDownloadTrace implements AutoCloseable {

    /**
     * ThreadLocal 里保存的当前下载上下文
     */
    private static final ThreadLocal<AppleDownloadTrace> CURRENT = new ThreadLocal<>();

    /**
     * 用来找真正的调用类，让日志的 logger 名/行号仍然指向业务代码而不是本工具类
     */
    private static final StackWalker WALKER =
            StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    /**
     * 本类全名，栈回溯时用来跳过自身（含 lambda）
     */
    private static final String SELF = AppleDownloadTrace.class.getName();

    /**
     * 日志里截断长文本的默认长度（清单内容动辄几十 KB，不能整段打）
     */
    private static final int ABBR_LENGTH = 400;

    /**
     * 日志标记，形如 {@code [apple-dl#3f2a]}
     */
    private final String tag;

    /**
     * 歌名（汇总和异常时用）
     */
    private final String musicName;

    /**
     * 开始时间（纳秒）
     */
    private final long startNanos = System.nanoTime();

    /**
     * 已结束的阶段耗时
     */
    private final List<Stage> stages = new ArrayList<>(8);

    /**
     * 当前阶段；为空表示还没进第一个阶段
     */
    private Stage current;

    private AppleDownloadTrace(String tag, String musicName) {
        this.tag = tag;
        this.musicName = musicName;
    }

    /**
     * 开启一次下载跟踪，并把当前线程绑定到它
     *
     * @param adamId Apple 歌曲 id（只用于生成标记，便于和接口日志对照）
     * @param musicName 歌名
     * @return 跟踪器（务必 try-with-resources，否则 ThreadLocal 会残留到下一个任务）
     */
    public static AppleDownloadTrace start(String adamId, String musicName) {
        String tail = adamId != null && adamId.length() > 4
                ? adamId.substring(adamId.length() - 4) : String.valueOf(adamId);
        String tag = "[apple-dl#" + tail + "-"
                + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000, 0xFFFF)) + "]";
        AppleDownloadTrace trace = new AppleDownloadTrace(tag, musicName);
        CURRENT.set(trace);
        return trace;
    }

    /**
     * 当前线程的跟踪器，没有则为 null
     *
     * @return 跟踪器
     */
    public static AppleDownloadTrace current() {
        return CURRENT.get();
    }

    /**
     * 日志前缀；没有跟踪器时给一个通用标记，保证日志格式统一
     *
     * @return 形如 {@code [apple-dl#...]} 的标记
     */
    public static String tag() {
        AppleDownloadTrace trace = CURRENT.get();
        return trace == null ? "[apple-dl]" : trace.tag;
    }

    /**
     * 打一条 info（自动带标记）
     *
     * @param format 日志格式
     * @param args   参数，最后一个可以是异常
     */
    public static void info(String format, Object... args) {
        callerLogger().info(tag() + " " + format, args);
    }

    /**
     * 打一条 warn（自动带标记）
     *
     * @param format 日志格式
     * @param args   参数，最后一个可以是异常
     */
    public static void warn(String format, Object... args) {
        callerLogger().warn(tag() + " " + format, args);
    }

    /**
     * 打一条 error（自动带标记）
     *
     * @param format 日志格式
     * @param args   参数，最后一个可以是异常
     */
    public static void error(String format, Object... args) {
        callerLogger().error(tag() + " " + format, args);
    }

    /**
     * 打一条 debug（自动带标记），用于分片级、box 级的细节
     *
     * @param format 日志格式
     * @param args   参数
     */
    public static void debug(String format, Object... args) {
        Logger caller = callerLogger();
        if (!caller.isDebugEnabled()) {
            return;
        }
        caller.debug(tag() + " " + format, args);
    }

    /**
     * 找出真正调用日志方法的业务类对应的 logger
     * <p>直接用本类的 {@code log} 打，日志里的 {@code %logger} 和行号永远是
     * {@code AppleDownloadTrace}，排查时看不出是哪个类打的。这里沿栈回溯跳过本类
     * （包括 lambda），拿到业务类名再取 logger，输出位置就还原成调用点。</p>
     *
     * @return 调用方 logger；拿不到时退回本类 logger
     */
    private static Logger callerLogger() {
        try {
            return WALKER.walk(frames -> frames
                    .dropWhile(frame -> frame.getClassName().startsWith(SELF))
                    .findFirst()
                    .map(frame -> LoggerFactory.getLogger(frame.getClassName()))
                    .orElse(log));
        } catch (Exception e) {
            return log;
        }
    }

    /**
     * 开始一个新阶段（自动结算上一个阶段的耗时）
     *
     * @param name 阶段名，如"拉流解密"
     */
    public static void stage(String name) {
        AppleDownloadTrace trace = CURRENT.get();
        if (trace == null) {
            log.info("[apple-dl] ---- {} ----", name);
            return;
        }
        trace.beginStage(name);
    }

    /**
     * 记录一个阶段内的小步骤耗时，不切换阶段
     *
     * @param name  步骤名
     * @param startNanos 起始纳秒（{@link System#nanoTime()}）
     */
    public static void mark(String name, long startNanos) {
        long ms = (System.nanoTime() - startNanos) / 1_000_000L;
        info("  · {}：{}ms", name, ms);
    }

    /**
     * 打印全链路汇总（成功/失败都打，失败时附当前阶段）
     *
     * @param success 是否成功
     */
    public static void summary(boolean success) {
        AppleDownloadTrace trace = CURRENT.get();
        if (trace == null) {
            return;
        }
        trace.doSummary(success);
    }

    /**
     * 长文本缩略：换行压成 ⏎，超长截断，避免把整份 m3u8 打进日志
     *
     * @param text   原文
     * @param maxLen 最大长度
     * @return 缩略文本
     */
    public static String abbr(String text, int maxLen) {
        if (text == null) {
            return "null";
        }
        String one = text.replace("\r", "").replace("\n", "⏎");
        if (one.length() <= maxLen) {
            return one;
        }
        return one.substring(0, maxLen) + "...(共 " + one.length() + " 字符)";
    }

    /**
     * 长文本缩略（默认 400 字符）
     *
     * @param text 原文
     * @return 缩略文本
     */
    public static String abbr(String text) {
        return abbr(text, ABBR_LENGTH);
    }

    /**
     * 敏感串脱敏：只留长度、是否 hex、哈希前缀，绝不把密钥/令牌原文写进日志
     *
     * @param name  字段名（如 decryptionKey）
     * @param value 原值
     * @return 形如 {@code decryptionKey=len32/hex/sha1:a1b2c3d4}
     */
    public static String secret(String name, String value) {
        if (value == null) {
            return name + "=null";
        }
        if (value.isEmpty()) {
            return name + "=空";
        }
        String shape = value.matches("[0-9a-fA-F]+") ? "hex" : "b64/other";
        return name + "=len" + value.length() + "/" + shape + "/sha1:" + sha1Prefix(value);
    }

    /**
     * 取字符串 sha1 前 8 位，用于"同一个值/不同值"的比对，不泄露原文
     *
     * @param value 原值
     * @return 8 位十六进制
     */
    public static String sha1Prefix(String value) {
        if (value == null) {
            return "null";
        }
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", bytes[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "n/a";
        }
    }

    /**
     * 进入新阶段
     *
     * @param name 阶段名
     */
    private void beginStage(String name) {
        closeStage();
        current = new Stage(name, System.nanoTime());
        info("---- {} ----", name);
    }

    /**
     * 结算当前阶段
     */
    private void closeStage() {
        if (current == null) {
            return;
        }
        current.costMs = (System.nanoTime() - current.startNanos) / 1_000_000L;
        stages.add(current);
        current = null;
    }

    /**
     * 汇总输出
     *
     * @param success 是否成功
     */
    private void doSummary(boolean success) {
        closeStage();
        long totalMs = (System.nanoTime() - startNanos) / 1_000_000L;
        StringBuilder sb = new StringBuilder();
        for (Stage stage : stages) {
            if (sb.length() > 0) {
                sb.append("，");
            }
            sb.append(stage.name).append(" ").append(stage.costMs).append("ms");
        }
        if (success) {
            info("======== 下载链路结束：成功，总耗时 {}ms（{}）========", totalMs, sb);
        } else {
            error("======== 下载链路中断：失败，总耗时 {}ms，已完成阶段（{}）========", totalMs, sb);
        }
    }

    @Override
    public void close() {
        CURRENT.remove();
    }

    /**
     * 一个阶段的耗时记录
     */
    private static final class Stage {
        private final String name;
        private final long startNanos;
        private long costMs;

        private Stage(String name, long startNanos) {
            this.name = name;
            this.startNanos = startNanos;
        }
    }
}
