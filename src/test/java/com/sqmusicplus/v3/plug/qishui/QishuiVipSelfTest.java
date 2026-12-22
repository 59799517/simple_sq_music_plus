//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui;

// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.base.entity.SqConfig;
// import com.sqmusicplus.v3.base.enums.SetConfigEnum;
// import com.sqmusicplus.v3.config.SqConfigCache;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiVipInfo;
// import com.sqmusicplus.v3.plug.qishui.hander.QishuiHander;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiCommerceApi;
// import com.sqmusicplus.v3.plug.qishui.util.QishuiRequestUtil;
// import lombok.extern.slf4j.Slf4j;
// import org.springframework.boot.context.properties.bind.BindResult;
// import org.springframework.boot.context.properties.bind.Bindable;
// import org.springframework.boot.context.properties.bind.Binder;
// import org.springframework.boot.env.YamlPropertySourceLoader;
// import org.springframework.core.env.ConfigurableEnvironment;
// import org.springframework.core.env.PropertySource;
// import org.springframework.core.env.StandardEnvironment;
// import org.springframework.core.io.ClassPathResource;
// import org.springframework.test.util.ReflectionTestUtils;

// import java.time.LocalDate;
// import java.util.ArrayList;
// import java.util.HashMap;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;
// import java.util.concurrent.ExecutorService;
// import java.util.concurrent.Executors;

// /**
//  * @Classname QishuiVipSelfTest
//  * @Description 汽水音乐会员 / 免费VIP领取 / 看广告奖励 自测（不启动 Spring，直接跑 main）
//  * <p>
//  * 覆盖：
//  * <ol>
//  *     <li>{@code queryVipInfo}：匿名读活动日历、今日状态解析</li>
//  *     <li>{@code claimAdReward}：空 transaction_id / 未登录的拒绝行为</li>
//  *     <li>{@code getMediaAds}：未登录直接返回 null</li>
//  *     <li>解析分支：今天已领 / 今天可领 / 无活动 三种日历状态的判定</li>
//  * </ol>
//  * 说明：已移除「自动领取免费VIP」定时任务——看广告奖励必须由 App 广告 SDK 下发 transaction_id，
//  * 服务端无法自动完成；请在手机汽水音乐 App 看广告领取后调用刷新接口查看。
//  * 运行方式：{@code mvn -o test-compile} 后
//  * {@code java -cp <classpath> com.sqmusicplus.v3.plug.qishui.QishuiVipSelfTest}。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiVipSelfTest {

//     private static final List<String[]> RESULT_ROWS = new ArrayList<>();

//     public static void main(String[] args) {
//         log.info("==================== 汽水音乐签到/VIP 自测 ====================");
//         QishuiConfig config = loadConfig();
//         if (config == null) {
//             log.error("application-qishui.yml 绑定失败，自测终止");
//             return;
//         }
//         log.info("配置：commerceInfo={}，validateReward={}",
//                 config.getCommerceInfoUrl(), config.getValidateRewardUrl());

//         prepareUnloginConfigCache();
//         QishuiHander hander = newQishuiHander(config);

//         testQueryVipInfo(hander);
//         testClaimAdRewardUnlogin(hander);
//         testMediaAdsUnlogin(hander);
//         testParseBranches();

//         printSummary();
//     }

//     // ==================================================================== 用例

//     /**
//      * 匿名查询会员信息：上游 commerce_info 免登录可读，应能解析出活动日历
//      */
//     private static void testQueryVipInfo(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         QishuiVipInfo info = hander.queryVipInfo();
//         boolean ok = info != null && Boolean.TRUE.equals(info.getFreeVipActive()) && info.getCalendar() != null
//                 && !info.getCalendar().isEmpty();
//         record("queryVipInfo", "匿名读取免费VIP活动日历", ok,
//                 info == null ? "返回 null"
//                         : "活动 " + info.getFreeVipStartDate() + "~" + info.getFreeVipEndDate()
//                         + "，日历 " + info.getCalendar().size() + " 天"
//                         + "，今日状态=" + info.getTodayStatusDesc()
//                         + "，可领=" + info.getTodayClaimable()
//                         + "，已领=" + info.getTodayClaimed()
//                         + "，提示=" + info.getMessage(), start);

//         if (info != null) {
//             record("queryVipInfo", "看广告畅听权益解析", info.getRewardTasksTimeMs() != null,
//                     "已获任务数=" + info.getRewardTasksFinished()
//                             + "，各档时长(ms)=" + info.getRewardTasksTimeMs()
//                             + "，畅听到期=" + info.getPlayExpireAt()
//                             + "，广告任务可用=" + info.getIncentiveAvailable(), start);
//         }
//         long start2 = System.currentTimeMillis();
//         JSONObject raw = QishuiCommerceApi.commerceInfo(loadConfig());
//         record("commerceInfo", "上游原始响应 status_code", raw != null
//                         && raw.getIntValue("status_code", -1) == 0,
//                 QishuiCommerceApi.brief(raw), start2);
//     }

//     /**
//      * 未登录核销广告奖励：必须被本地拦截
//      */
//     private static void testClaimAdRewardUnlogin(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         QishuiVipInfo info = hander.claimAdReward("TEST-TRANSACTION-ID");
//         boolean ok = info != null && info.getMessage() != null && info.getMessage().contains("未登录");
//         record("claimAdReward", "未登录时拦截（不发核销请求）", ok,
//                 info == null ? "返回 null" : "提示=" + info.getMessage(), start);

//         start = System.currentTimeMillis();
//         QishuiVipInfo blank = hander.claimAdReward("");
//         record("claimAdReward", "transaction_id 为空", blank != null
//                         && blank.getMessage() != null && blank.getMessage().contains("未登录"),
//                 blank == null ? "返回 null" : "提示=" + blank.getMessage(), start);
//     }

//     /**
//      * 未登录查广告位：直接返回 null，不发请求
//      */
//     private static void testMediaAdsUnlogin(QishuiHander hander) {
//         long start = System.currentTimeMillis();
//         JSONObject ads = hander.getMediaAds(null);
//         record("getMediaAds", "未登录时直接返回 null", ads == null,
//                 ads == null ? "返回 null（符合预期）" : QishuiCommerceApi.brief(ads), start);
//     }

//     /**
//      * 解析分支：用合成 JSON 验证「今天已领 / 今天可领 / 无活动」判定
//      */
//     private static void testParseBranches() {
//         int today = LocalDate.now().getDayOfMonth();
//         String todayDate = LocalDate.now().toString();

//         //1. 日历今天状态=8（今天已领取）
//         JSONObject claimed = freeVipJson(today, 8, todayDate);
//         QishuiVipInfo claimedInfo = QishuiCommerceApi.parse(claimed);
//         long start = System.currentTimeMillis();
//         record("parse", "日历今日状态=8(今天已领取)", Boolean.TRUE.equals(claimedInfo.getTodayClaimed())
//                         && !Boolean.TRUE.equals(claimedInfo.getTodayClaimable()),
//                 "已领=" + claimedInfo.getTodayClaimed() + "，可领=" + claimedInfo.getTodayClaimable(), start);

//         //2. 日历今天状态=6（今天可领取）
//         QishuiVipInfo claimableInfo = QishuiCommerceApi.parse(freeVipJson(today, 6, ""));
//         record("parse", "日历今日状态=6(今天可领取)", Boolean.TRUE.equals(claimableInfo.getTodayClaimable())
//                         && !Boolean.TRUE.equals(claimableInfo.getTodayClaimed()),
//                 "已领=" + claimableInfo.getTodayClaimed() + "，可领=" + claimableInfo.getTodayClaimable(), start);

//         //3. 日历今天状态=1（无活动）且无最近领取
//         QishuiVipInfo noneInfo = QishuiCommerceApi.parse(freeVipJson(today, 1, ""));
//         record("parse", "日历今日状态=1(无活动)", !Boolean.TRUE.equals(noneInfo.getTodayClaimable())
//                         && !Boolean.TRUE.equals(noneInfo.getTodayClaimed()),
//                 "状态描述=" + noneInfo.getTodayStatusDesc()
//                         + "，可领=" + noneInfo.getTodayClaimable(), start);

//         //4. 日历没有今天，但 latest_apply_date=今天（已领）
//         QishuiVipInfo latestInfo = QishuiCommerceApi.parse(freeVipJson(today + 1, 5, todayDate));
//         record("parse", "latest_apply_date=今天(已领)", Boolean.TRUE.equals(latestInfo.getTodayClaimed()),
//                 "已领=" + latestInfo.getTodayClaimed() + "，最近领取=" + latestInfo.getLatestApplyDate(), start);

//         //5. 上游完全没返回 activity_free_vip
//         QishuiVipInfo emptyInfo = QishuiCommerceApi.parse(new JSONObject());
//         record("parse", "响应缺少 activity_free_vip", !Boolean.TRUE.equals(emptyInfo.getFreeVipActive())
//                         && "无活动".equals(emptyInfo.getTodayStatusDesc()),
//                 "活动=" + emptyInfo.getFreeVipActive() + "，描述=" + emptyInfo.getTodayStatusDesc(), start);

//         //6. null 响应不抛异常
//         QishuiVipInfo nullInfo = QishuiCommerceApi.parse(null);
//         record("parse", "响应为 null 不抛异常", nullInfo != null, "返回对象非空", start);
//     }

//     // ==================================================================== 工具

//     /**
//      * 合成 activity_free_vip 响应
//      *
//      * @param dayOfMonth 日历里「今天」那一项写几号
//      * @param status     今天那一项的状态
//      * @param latestDate latest_apply_date
//      */
//     private static JSONObject freeVipJson(int dayOfMonth, int status, String latestDate) {
//         JSONObject json = new JSONObject();
//         json.put("status_code", 0);
//         JSONObject freeVip = new JSONObject();
//         freeVip.put("start_date", LocalDate.now().toString());
//         freeVip.put("end_date", LocalDate.now().plusDays(30).toString());
//         freeVip.put("applied_cnt", 0);
//         freeVip.put("latest_apply_date", latestDate);
//         com.alibaba.fastjson2.JSONArray dates = new com.alibaba.fastjson2.JSONArray();
//         JSONObject item = new JSONObject();
//         item.put("date", String.valueOf(dayOfMonth));
//         item.put("status", status);
//         dates.add(item);
//         freeVip.put("calendar_dates", dates);
//         json.put("activity_free_vip", freeVip);

//         JSONObject entitlements = new JSONObject();
//         entitlements.put("expire_at", 0L);
//         entitlements.put("reward_tasks_finished", 0);
//         entitlements.put("reward_tasks_time_ms", List.of(1800000L, 1800000L, -1L));
//         json.put("play_entitlements", entitlements);

//         JSONObject incentive = new JSONObject();
//         incentive.put("available", false);
//         json.put("incentive", incentive);
//         return json;
//     }

//     /**
//      * 读取 application-qishui.yml
//      */
//     private static QishuiConfig loadConfig() {
//         try {
//             ConfigurableEnvironment environment = new StandardEnvironment();
//             List<PropertySource<?>> sources = new YamlPropertySourceLoader()
//                     .load("application-qishui", new ClassPathResource("application-qishui.yml"));
//             for (PropertySource<?> source : sources) {
//                 environment.getPropertySources().addLast(source);
//             }
//             BindResult<QishuiConfig> bindResult = Binder.get(environment)
//                     .bind("qishui", Bindable.of(QishuiConfig.class));
//             if (!bindResult.isBound()) {
//                 log.error("未绑定到 qishui 配置");
//                 return null;
//             }
//             return bindResult.get();
//         } catch (Exception e) {
//             log.error("读取 application-qishui.yml 失败", e);
//             return null;
//         }
//     }

//     /**
//      * 手工构造 Hander 并注入配置与线程池
//      */
//     private static QishuiHander newQishuiHander(QishuiConfig config) {
//         QishuiHander hander = new QishuiHander();
//         ReflectionTestUtils.setField(hander, "config", config);
//         ExecutorService executorService = Executors.newVirtualThreadPerTaskExecutor();
//         ReflectionTestUtils.setField(hander, "executorService", executorService);
//         return hander;
//     }

//     /**
//      * 造一份「未登录」的配置缓存
//      */
//     private static void prepareUnloginConfigCache() {
//         Map<String, String> values = new LinkedHashMap<>();
//         for (SetConfigEnum item : SetConfigEnum.values()) {
//             if (item.getKey().startsWith("plug.qishui.")) {
//                 values.put(item.getKey(), "");
//             }
//         }
//         values.put(SetConfigEnum.PLUG_QISHUI_OPEN.getKey(), "true");
//         values.put(SetConfigEnum.PLUG_QISHUI_AUTO_REFRESH_LOGIN.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_MUSIC.getKey(), "false");
//         values.put(SetConfigEnum.PLUG_QISHUI_SYNC_MY_LIKE_PLAYLIST.getKey(), "false");

//         HashMap<String, SqConfig> cache = new HashMap<>();
//         for (Map.Entry<String, String> entry : values.entrySet()) {
//             SqConfig sqConfig = new SqConfig();
//             sqConfig.setConfigKey(entry.getKey());
//             sqConfig.setConfigValue(entry.getValue());
//             cache.put(entry.getKey(), sqConfig);
//         }
//         SqConfigCache.setSqConfigMap(cache);
//         log.info("已构造未登录配置缓存，共 {} 项", cache.size());
//     }

//     private static void record(String api, String scene, boolean ok, String note, long start) {
//         long cost = System.currentTimeMillis() - start;
//         RESULT_ROWS.add(new String[]{api, scene, ok ? "正常" : "异常", note + "（耗时 " + cost + "ms）"});
//         if (ok) {
//             log.info("  [通过] {} / {}：{}（{}ms）", api, scene, note, cost);
//         } else {
//             log.warn("  [失败] {} / {}：{}（{}ms）", api, scene, note, cost);
//         }
//     }

//     private static void printSummary() {
//         long pass = RESULT_ROWS.stream().filter(row -> "正常".equals(row[2])).count();
//         long fail = RESULT_ROWS.size() - pass;
//         StringBuilder builder = new StringBuilder();
//         builder.append("\n| 接口名称 | 测试场景 | 是否正常 | 问题备注 |\n");
//         builder.append("| --- | --- | --- | --- |\n");
//         for (String[] row : RESULT_ROWS) {
//             builder.append("| ").append(row[0])
//                     .append(" | ").append(row[1])
//                     .append(" | ").append(row[2])
//                     .append(" | ").append(row[3].replace("|", "/"))
//                     .append(" |\n");
//         }
//         log.info(builder.toString());
//         log.info("==================== 自测结束：通过 {} 项，失败 {} 项 ====================", pass, fail);
//     }
// }
