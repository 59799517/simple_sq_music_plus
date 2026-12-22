//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.alibaba.fastjson2.JSONArray;
// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.enums.PlugBrType;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.utils.OkHttpUtils;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.extern.slf4j.Slf4j;

// import java.nio.charset.StandardCharsets;
// import java.util.ArrayList;
// import java.util.Comparator;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;

// /**
//  * 汽水音乐 App 端 {@code POST /luna/media_v2} 脱机客户端（纯 Java 签名，无需手机/Frida）
//  * <p>
//  * 官方 App 的 VIP 整曲（含 lossless FLAC）只通过该接口下发 {@code player_info.video_model}。
//  * 此前认为它「只能在 App 内发起」，真正原因是缺少新鲜的 {@code X-Gorgon}/{@code X-Khronos}/
//  * {@code X-SS-STUB} 签名头（重放旧签名会被网关回 200 + 0 字节）。现已用纯 Java 复刻
//  * {@link XGorgon}，只要本地有登录态 Cookie（sessionid），即可直接请求并拿到完整
//  * {@code video_model}，不再依赖 adb + Frida + 深链播放。
//  * </p>
//  */
// @Slf4j
// public class QishuiMediaV2Client {

//     private static final String MEDIA_V2_URL = "https://beta-luna.douyin.com/luna/media_v2";
//     private static final String APP_AID = "8478";
//     private static final String APP_NAME = "luna";
//     private static final String APP_VERSION_CODE = "100220030";
//     private static final String APP_VERSION_NAME = "22.0.0";

//     private QishuiMediaV2Client() {
//     }

//     /**
//      * 请求 {@code /luna/media_v2} 获取指定曲目的完整 video_model
//      *
//      * @param config  汽水配置
//      * @param trackId 曲目 id
//      * @return 结构（videoModel / videoDurationSec / ...）；失败返回 null
//      */
//     public static JSONObject captureTrack(QishuiConfig config, String trackId) {
//         if (config == null || StringUtils.isBlank(trackId)) {
//             return null;
//         }
//         // media_v2 只认 Android App 端 sessionid（Web sessionid 会返回 1000006 ERR_REQUEST_FORBIDDEN）
//         String appSessionid = resolveAppSessionid(config);
//         return captureTrackWithSession(config, trackId, appSessionid, true);
//     }

//     /**
//      * 实际发起 media_v2 请求。allowRenew=true 时若收到 1000006，会自动用配置的账号密码续期
//      * 并用新 sessionid 重试一次（仅一次，避免递归）。
//      */
//     private static JSONObject captureTrackWithSession(QishuiConfig config, String trackId,
//                                                       String appSessionid, boolean allowRenew) {
//         String cookie = StringUtils.isNotBlank(appSessionid)
//                 ? "sessionid=" + appSessionid.trim() + ";"
//                 : QishuiRequestUtil.cookieHeader();
//         if (StringUtils.isBlank(cookie)) {
//             log.debug("汽水音乐 media_v2 脱机取链跳过：无登录 Cookie");
//             return null;
//         }
//         String tid = trackId.trim();
//         try {
//             long nowMs = System.currentTimeMillis();
//             long ts = nowMs / 1000L;
//             String query = buildQuery(nowMs);
//             String body = buildBody(tid);
//             byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
//             String gorgon = XGorgon.gorgon(query, ts, bodyBytes);
//             String stub = XGorgon.ssStub(bodyBytes);

//             Map<String, String> headers = new LinkedHashMap<>(16);
//             headers.put("Cookie", cookie);
//             headers.put("X-Gorgon", gorgon);
//             headers.put("X-Khronos", String.valueOf(ts));
//             headers.put("X-SS-STUB", stub);
//             headers.put("X-SS-REQ-TICKET", String.valueOf(nowMs));
//             headers.put("User-Agent", "okhttp/3.14.9");

//             String raw = OkHttpUtils.builder()
//                     .url(MEDIA_V2_URL + "?" + query)
//                     .addHeader(headers)
//                     .post(true, body)
//                     .sync();
//             if (StringUtils.isBlank(raw) || !raw.trim().startsWith("{")) {
//                 log.warn("汽水音乐 media_v2 脱机取链返回异常：trackId={} body={}", tid,
//                         StringUtils.isBlank(raw) ? "空响应" : raw.substring(0, Math.min(200, raw.length())));
//                 return null;
//             }
//             JSONObject root = JSONObject.parseObject(raw);
//             if (root != null && root.getIntValue("status_code") == 1000006) {
//                 log.warn("汽水音乐 media_v2 脱机取链被拒（1000006 ERR_REQUEST_FORBIDDEN）：当前 sessionid 已失效或非 App 端登录态，"
//                         + "请重新走短信验证码登录（POST /api/plug/qishui/appLogin/sendCode → /sms）刷新 qishui.appSessionid"
//                         + "（Web sessionid 不通用，汽水音乐 App 端未开放密码登录）");
//                 return null;
//             }
//             JSONObject track = findTrack(root);
//             if (track == null) {
//                 log.warn("汽水音乐 media_v2 脱机取链未解析到 track：trackId={} status={} msg={}", tid,
//                         root == null ? null : root.get("status_code"), root == null ? null : root.get("status_msg"));
//                 return null;
//             }
//             JSONObject playerInfo = track.getJSONObject("player_info");
//             if (playerInfo == null) {
//                 log.warn("汽水音乐 media_v2 脱机取链缺少 player_info：trackId={}", tid);
//                 return null;
//             }
//             Object vmObj = playerInfo.get("video_model");
//             String vmStr;
//             JSONObject vm;
//             if (vmObj instanceof String) {
//                 vmStr = (String) vmObj;
//                 vm = JSONObject.parseObject(vmStr);
//             } else if (vmObj instanceof JSONObject) {
//                 vm = (JSONObject) vmObj;
//                 vmStr = vm.toJSONString();
//             } else {
//                 log.warn("汽水音乐 media_v2 脱机取链缺少 video_model：trackId={}", tid);
//                 return null;
//             }
//             if (vm == null || !vmStr.contains("video_list")) {
//                 log.warn("汽水音乐 media_v2 脱机取链 video_model 不含 video_list：trackId={}", tid);
//                 return null;
//             }

//             JSONObject result = new JSONObject();
//             result.put("trackId", StringUtils.firstNonBlank(track.getString("id"), tid));
//             result.put("name", track.getString("name"));
//             result.put("mediaId", playerInfo.getString("media_id"));
//             result.put("expireAt", playerInfo.getString("expire_at"));
//             result.put("urlPlayerInfo", playerInfo.getString("url_player_info"));
//             result.put("videoModel", vmStr);
//             double durationSec = vm.getDoubleValue("video_duration");
//             if (durationSec <= 0 && track.getLongValue("duration") > 0) {
//                 durationSec = track.getLongValue("duration") / 1000.0;
//             }
//             result.put("videoDurationSec", durationSec);
//             log.info("汽水音乐 media_v2 纯 Java 脱机取链成功：trackId={} name={} duration={}s quality={}",
//                     tid, track.getString("name"), durationSec, summarizeQualities(vm));
//             return result;
//         } catch (Exception e) {
//             log.warn("汽水音乐 media_v2 脱机取链异常：trackId={} - {}", tid, e.toString());
//             return null;
//         }
//     }

//     /**
//      * 是否已配置 Android App 端 sessionid（可用于脱机 media_v2 取链）
//      */
//     public static boolean hasAppSessionid(QishuiConfig config) {
//         return StringUtils.isNotBlank(resolveAppSessionid(config));
//     }

//     /**
//      * 解析 Android App 端 sessionid：系统属性 qishui.app.sessionid → 数据库配置 → yml 配置 appSessionid
//      * <p>数据库配置优先于 yml，保证运行期在配置页更新过的新 sessionid 不会被 yml 里的初始值覆盖。</p>
//      */
//     public static String resolveAppSessionid(QishuiConfig config) {
//         String prop = System.getProperty("qishui.app.sessionid");
//         if (StringUtils.isNotBlank(prop)) {
//             return prop;
//         }
//         try {
//             String cached = SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID);
//             if (StringUtils.isNotBlank(cached)) {
//                 return cached;
//             }
//         } catch (Exception ignored) {
//             // 非 Spring 环境下缓存不可用，忽略
//         }
//         if (config != null && StringUtils.isNotBlank(config.getAppSessionid())) {
//             return config.getAppSessionid();
//         }
//         return null;
//     }

//     /**
//      * 当前 App 端 sessionid 的来源：system-property / db / yml / none
//      */
//     public static String resolveAppSessionidSource(QishuiConfig config) {
//         if (StringUtils.isNotBlank(System.getProperty("qishui.app.sessionid"))) {
//             return "system-property";
//         }
//         try {
//             if (StringUtils.isNotBlank(SqConfigCache.getSqConfigValue(SetConfigEnum.PLUG_QISHUI_APP_SESSIONID))) {
//                 return "db";
//             }
//         } catch (Exception ignored) {
//             // 非 Spring 环境下缓存不可用，忽略
//         }
//         if (config != null && StringUtils.isNotBlank(config.getAppSessionid())) {
//             return "yml";
//         }
//         return "none";
//     }

//     private static String buildQuery(long nowMs) {
//         // 与 App 请求一致的 query（保持插入顺序，签名与发送逐一对应）
//         return "device_platform=android"
//                 + "&os=android"
//                 + "&ssmix=a"
//                 + "&_rticket=" + nowMs
//                 + "&aid=" + APP_AID
//                 + "&app_name=" + APP_NAME
//                 + "&version_code=" + APP_VERSION_CODE
//                 + "&version_name=" + APP_VERSION_NAME
//                 + "&manifest_version_code=" + APP_VERSION_CODE
//                 + "&update_version_code=" + APP_VERSION_CODE;
//     }

//     private static String buildBody(String trackId) {
//         // 与官方 App 深链单曲播放请求体保持一致（顺序固定，以便 MD5 可复现）
//         return "{\"media\":[{\"id\":\"" + trackId + "\",\"type\":\"track\"}],"
//                 + "\"scene\":\"load_guide_user_track_list\",\"limited_free_scene\":2}";
//     }

//     private static JSONObject findTrack(JSONObject root) {
//         if (root == null) {
//             return null;
//         }
//         JSONArray media = root.getJSONArray("media");
//         if (media != null && !media.isEmpty()) {
//             JSONObject first = media.getJSONObject(0);
//             if (first != null) {
//                 JSONObject entity = first.getJSONObject("entity");
//                 if (entity != null) {
//                     JSONObject wrapper = entity.getJSONObject("track_wrapper");
//                     if (wrapper != null && wrapper.getJSONObject("track") != null) {
//                         return wrapper.getJSONObject("track");
//                     }
//                     if (entity.getJSONObject("track") != null) {
//                         return entity.getJSONObject("track");
//                     }
//                 }
//                 if (first.getJSONObject("track") != null) {
//                     return first.getJSONObject("track");
//                 }
//             }
//         }
//         if (root.getJSONObject("track") != null) {
//             return root.getJSONObject("track");
//         }
//         if (root.getJSONObject("track_wrapper") != null && root.getJSONObject("track_wrapper").getJSONObject("track") != null) {
//             return root.getJSONObject("track_wrapper").getJSONObject("track");
//         }
//         return null;
//     }

//     /**
//      * 解析 {@code video_model} 里的 {@code video_list[]}，产出统一的档位列表
//      * <p>每项字段：main_url / backup_url / quality / bitrate / size / vtype / codec_type /
//      * encrypt / kid / spade_a / encryption_method。</p>
//      *
//      * @param videoModel {@code video_model} 原始 JSON 字符串
//      * @return 有 main_url 的档位列表；解析失败返回空列表
//      */
//     public static List<JSONObject> parseStreams(String videoModel) {
//         List<JSONObject> streams = new ArrayList<>();
//         if (isBlank(videoModel)) {
//             return streams;
//         }
//         JSONObject vm;
//         try {
//             vm = JSONObject.parseObject(videoModel);
//         } catch (Exception e) {
//             log.warn("汽水音乐 video_model 解析失败：{}", e.getMessage());
//             return streams;
//         }
//         JSONArray videoList = vm == null ? null : vm.getJSONArray("video_list");
//         if (videoList == null) {
//             return streams;
//         }
//         for (int i = 0; i < videoList.size(); i++) {
//             JSONObject v = videoList.getJSONObject(i);
//             if (v == null) {
//                 continue;
//             }
//             String mainUrl = v.getString("main_url");
//             if (isBlank(mainUrl)) {
//                 continue;
//             }
//             JSONObject meta = v.getJSONObject("video_meta") == null ? new JSONObject() : v.getJSONObject("video_meta");
//             JSONObject enc = v.getJSONObject("encrypt_info") == null ? new JSONObject() : v.getJSONObject("encrypt_info");
//             JSONObject s = new JSONObject();
//             s.put("main_url", mainUrl);
//             String backup = firstBackupUrl(v);
//             if (!isBlank(backup)) {
//                 s.put("backup_url", backup);
//             }
//             s.put("quality", meta.getString("quality"));
//             s.put("bitrate", meta.getLongValue("bitrate"));
//             s.put("size", meta.getLongValue("size"));
//             s.put("vtype", meta.getString("vtype"));
//             s.put("codec_type", meta.getString("codec_type"));
//             s.put("encrypt", enc.getBooleanValue("encrypt"));
//             s.put("kid", enc.getString("kid"));
//             s.put("spade_a", enc.getString("spade_a"));
//             s.put("encryption_method", enc.getString("encryption_method"));
//             streams.add(s);
//         }
//         return streams;
//     }

//     /**
//      * 按请求档位挑选最合适的音源档（纯 Java media_v2 取链结果使用）
//      * <p>规则：请求无损（flac）→ 优先 {@code quality=lossless}，没有则取最高码率档；
//      * 请求 m4a → 优先 quality 与请求档位同名（medium/higher/highest）的档，没有则取码率最接近的；
//      * 最后兜底为码率最高档。</p>
//      *
//      * @param capture   已取链的 video_model 载体（含 {@code videoModel}）
//      * @param requested 请求档位（可为 null）
//      * @return 选中的档位信息；无可用档位返回 null
//      */
//     public static JSONObject pickStream(JSONObject capture, PlugBrType requested) {
//         if (capture == null) {
//             return null;
//         }
//         List<JSONObject> streams = parseStreams(capture.getString("videoModel"));
//         if (streams.isEmpty()) {
//             return null;
//         }
//         JSONObject chosen = null;
//         if (requested != null && "mp3".equalsIgnoreCase(requested.getType())) {
//             //320 MP3 为本地转码档位：优先用无损 FLAC 作源（有损损失最小），没有无损再取最高码率档
//             chosen = streams.stream()
//                     .filter(s -> "lossless".equalsIgnoreCase(s.getString("quality")))
//                     .max(Comparator.comparingLong(s -> s.getLongValue("bitrate")))
//                     .orElse(null);
//             if (chosen == null) {
//                 chosen = streams.stream()
//                         .max(Comparator.comparingLong(s -> s.getLongValue("bitrate")))
//                         .orElse(null);
//             }
//             if (chosen != null) {
//                 return chosen;
//             }
//         }
//         if (requested != null && "flac".equalsIgnoreCase(requested.getType())) {
//             chosen = streams.stream()
//                     .filter(s -> "lossless".equalsIgnoreCase(s.getString("quality")))
//                     .max(Comparator.comparingLong(s -> s.getLongValue("bitrate")))
//                     .orElse(null);
//         }
//         if (chosen == null && requested != null) {
//             String wantQuality = requested.getValue();
//             if (!isBlank(wantQuality)) {
//                 chosen = streams.stream()
//                         .filter(s -> wantQuality.equalsIgnoreCase(s.getString("quality")))
//                         .max(Comparator.comparingLong(s -> s.getLongValue("bitrate")))
//                         .orElse(null);
//             }
//             if (chosen == null && requested.getBit() != null) {
//                 long wantBit = requested.getBit();
//                 chosen = streams.stream()
//                         .min(Comparator.comparingLong(s -> Math.abs(s.getLongValue("bitrate") / 1000L - wantBit)))
//                         .orElse(null);
//             }
//         }
//         if (chosen == null) {
//             chosen = streams.stream()
//                     .max(Comparator.comparingLong(s -> s.getLongValue("bitrate")))
//                     .orElse(streams.get(0));
//         }
//         return chosen;
//     }

//     private static String firstBackupUrl(JSONObject item) {
//         JSONArray arr = item == null ? null : item.getJSONArray("backup_url");
//         if (arr == null) {
//             return null;
//         }
//         for (int i = 0; i < arr.size(); i++) {
//             String u = arr.getString(i);
//             if (!isBlank(u)) {
//                 return u;
//             }
//         }
//         return null;
//     }

//     private static boolean isBlank(String s) {
//         return s == null || s.trim().isEmpty();
//     }

//     private static String summarizeQualities(JSONObject vm) {
//         JSONArray list = vm == null ? null : vm.getJSONArray("video_list");
//         if (list == null) {
//             return "";
//         }
//         StringBuilder sb = new StringBuilder();
//         for (int i = 0; i < list.size(); i++) {
//             JSONObject v = list.getJSONObject(i);
//             if (v == null) {
//                 continue;
//             }
//             JSONObject meta = v.getJSONObject("video_meta");
//             if (sb.length() > 0) {
//                 sb.append(',');
//             }
//             sb.append(meta == null ? "?" : meta.getString("quality"));
//         }
//         return sb.toString();
//     }
// }
