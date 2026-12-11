package com.sqmusicplus.v3.utils;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.Locale;

/**
 * ffmpeg 可执行文件定位器（全项目统一入口）。
 *
 * <p>背景：Spring Boot fat jar（{@code java -jar}）下 JavaCPP 无法从
 * {@code BOOT-INF/lib/} 嵌套 jar 里提取 .so，报
 * {@code no jniavdevice in java.library.path}；且首次失败后 avdevice 类进入
 * erroneous 状态，后续全是 {@code Could not initialize class}，重试无效。</p>
 *
 * <p>因此按 <b>JavaCV → JAVE 内置 → 显式配置 → PATH → 常见位置</b> 的顺序找。
 * JAVE 从 classpath resource 解压独立 ffmpeg 可执行文件，不依赖 java.library.path，
 * 在 fat jar 里可用。只缓存成功结果，失败下次重试（并发解压可能偶发失败）。</p>
 */
@Slf4j
public final class FfmpegLocator {

    private static volatile String cached;

    private FfmpegLocator() {
    }

    /**
     * 取可用的 ffmpeg 可执行文件路径；都拿不到返回 null。
     */
    public static String ffmpegPath() {
        String c = cached;
        if (c != null) {
            return c;
        }
        synchronized (FfmpegLocator.class) {
            if (cached != null) {
                return cached;
            }
            String p = javaCv();
            if (p == null) {
                p = jave();
            }
            if (p == null) {
                p = configured();
            }
            if (p == null) {
                p = onPath();
            }
            if (p == null) {
                p = commonLocation();
            }
            if (p != null) {
                cached = p;
                log.info("ffmpeg 定位成功：{}", p);
            } else {
                log.warn("未找到可用的 ffmpeg：JavaCV / JAVE / 配置 / PATH 均失败");
            }
            return p;
        }
    }

    /** JavaCV 内置 ffmpeg（非 fat jar 环境下通常成功） */
    private static String javaCv() {
        try {
            String path = org.bytedeco.javacpp.Loader.load(org.bytedeco.ffmpeg.ffmpeg.class);
            if (path != null && !path.isBlank() && new File(path).isFile()) {
                return path;
            }
        } catch (Throwable e) {
            // fat jar 下这里会失败，交给 JAVE 兜底；不打 error 避免刷屏
            log.debug("JavaCV ffmpeg 不可用：{}", e.toString());
        }
        return null;
    }

    /** JAVE 内置 ffmpeg：从 classpath 解压独立可执行文件，fat jar 下可用 */
    private static String jave() {
        Throwable last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                // jave 3.5.0 的方法是 getExecutablePath()（不是 getFFMPEGPath，后者是老版本 API）。
                // 用反射兼容不同版本：优先 getExecutablePath，回退 getFFMPEGPath。
                Class<?> locatorClass = Class.forName("ws.schild.jave.process.ffmpeg.DefaultFFMPEGLocator");
                Object locator = locatorClass.getDeclaredConstructor().newInstance();
                java.lang.reflect.Method m;
                try {
                    m = locatorClass.getMethod("getExecutablePath");
                } catch (NoSuchMethodException ignored) {
                    m = locatorClass.getMethod("getFFMPEGPath");
                }
                String path = (String) m.invoke(locator);
                if (path != null && !path.isBlank() && new File(path).isFile()) {
                    log.info("使用 JAVE 内置 ffmpeg：{}", path);
                    return path;
                }
            } catch (Throwable e) {
                last = e;
                if (attempt == 0) {
                    try {
                        Thread.sleep(300L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                }
            }
        }
        if (last != null) {
            log.warn("JAVE 内置 ffmpeg 加载失败：{}", last.toString());
        }
        return null;
    }

    /** 手工指定：-Dffmpeg.path 或环境变量 FFMPEG_PATH */
    private static String configured() {
        for (String candidate : new String[]{System.getProperty("ffmpeg.path"), System.getenv("FFMPEG_PATH")}) {
            if (candidate != null && !candidate.isBlank()) {
                File f = new File(candidate.trim());
                if (f.isFile()) {
                    return f.getAbsolutePath();
                }
            }
        }
        return null;
    }

    /** PATH 环境变量 */
    private static String onPath() {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return null;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String exe = windows ? "ffmpeg.exe" : "ffmpeg";
        for (String dir : pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) {
                continue;
            }
            File f = new File(dir, exe);
            if (f.isFile()) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    /** 常见安装位置 */
    private static String commonLocation() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String[] candidates = windows
                ? new String[]{"C:\\ffmpeg\\bin\\ffmpeg.exe", "C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe"}
                : new String[]{"/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg", "/opt/ffmpeg/ffmpeg"};
        for (String c : candidates) {
            File f = new File(c);
            if (f.isFile()) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }
}
