//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.utils.OkHttpUtils;
// import com.sqmusicplus.v3.plug.qishui.util.XGorgon;

// import java.nio.charset.StandardCharsets;
// import java.util.LinkedHashMap;
// import java.util.Map;

// /**
//  * 临时探测：验证 PC 客户端扫码登录 sessionid 能否直接调 media_v2（aid=8478）。
//  * 用法：java -Dqishui.app.sessionid=<sid> -cp ... QishuiPcSessionProbe <trackId>
//  */
// public class QishuiPcSessionProbe {
//     static final String APP_AID = "8478";
//     static final String APP_NAME = "luna";
//     static final String APP_VERSION_CODE = "100220030";
//     static final String APP_VERSION_NAME = "22.0.0";
//     static final String MEDIA_V2_URL = "https://beta-luna.douyin.com/luna/media_v2";

//     static String buildQuery(long nowMs) {
//         return "device_platform=android&os=android&ssmix=a&_rticket=" + nowMs
//                 + "&aid=" + APP_AID + "&app_name=" + APP_NAME
//                 + "&version_code=" + APP_VERSION_CODE + "&version_name=" + APP_VERSION_NAME
//                 + "&manifest_version_code=" + APP_VERSION_CODE + "&update_version_code=" + APP_VERSION_CODE;
//     }

//     static String buildBody(String trackId) {
//         return "{\"media\":[{\"id\":\"" + trackId + "\",\"type\":\"track\"}],"
//                 + "\"scene\":\"load_guide_user_track_list\",\"limited_free_scene\":2}";
//     }

//     public static void main(String[] args) throws Exception {
//         String sid = System.getProperty("qishui.app.sessionid");
//         System.out.println("注入 sessionid = " + sid);
//         String trackId = args.length > 0 ? args[0] : "6696408449359562754";
//         long nowMs = System.currentTimeMillis();
//         long ts = nowMs / 1000L;
//         String query = buildQuery(nowMs);
//         String body = buildBody(trackId);
//         byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
//         String gorgon = XGorgon.gorgon(query, ts, bodyBytes);
//         String stub = XGorgon.ssStub(bodyBytes);

//         Map<String, String> headers = new LinkedHashMap<>();
//         headers.put("Cookie", "sessionid=" + (sid == null ? "" : sid.trim()) + ";");
//         headers.put("X-Gorgon", gorgon);
//         headers.put("X-Khronos", String.valueOf(ts));
//         headers.put("X-SS-STUB", stub);
//         headers.put("X-SS-REQ-TICKET", String.valueOf(nowMs));
//         headers.put("User-Agent", "okhttp/3.14.9");

//         String raw = OkHttpUtils.builder().url(MEDIA_V2_URL + "?" + query)
//                 .addHeader(headers).post(true, body).sync();
//         System.out.println("trackId=" + trackId + " 响应长度=" + (raw == null ? 0 : raw.length()));
//         if (raw == null || !raw.trim().startsWith("{")) {
//             System.out.println("非 JSON: " + (raw == null ? "null" : raw.substring(0, Math.min(200, raw.length()))));
//             return;
//         }
//         JSONObject root = JSONObject.parseObject(raw);
//         System.out.println("status_code=" + root.getIntValue("status_code") + " status_msg=" + root.getString("status_msg"));
//         JSONObject vm = root.getJSONObject("video_model");
//         if (vm == null && root.getJSONArray("media") != null && !root.getJSONArray("media").isEmpty()) {
//             JSONObject first = root.getJSONArray("media").getJSONObject(0);
//             JSONObject entity = first.getJSONObject("entity");
//             if (entity != null) {
//                 JSONObject tw = entity.getJSONObject("track_wrapper");
//                 JSONObject track = tw != null ? tw.getJSONObject("track") : entity.getJSONObject("track");
//                 if (track != null) {
//                     JSONObject pi = track.getJSONObject("player_info");
//                     if (pi != null) {
//                         Object o = pi.get("video_model");
//                         vm = o instanceof String ? JSONObject.parseObject((String) o) : (JSONObject) o;
//                         System.out.println("track.name=" + track.getString("name"));
//                     }
//                 }
//             }
//         }
//         if (vm != null && vm.getJSONArray("video_list") != null) {
//             System.out.println("取链成功，档位：");
//             for (int i = 0; i < vm.getJSONArray("video_list").size(); i++) {
//                 JSONObject v = vm.getJSONArray("video_list").getJSONObject(i);
//                 JSONObject m = v.getJSONObject("video_meta");
//                 System.out.println("  " + (m == null ? "?" : m.getString("quality")) + " " + (m == null ? "?" : m.getString("codec_type")));
//             }
//         } else {
//             System.out.println("无 video_model（被权益/风控拦截）");
//         }
//     }
// }
