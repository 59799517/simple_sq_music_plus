//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.util;

// import com.alibaba.fastjson2.JSON;
// import com.alibaba.fastjson2.JSONArray;
// import com.alibaba.fastjson2.JSONObject;
// import com.sqmusicplus.v3.plug.qishui.config.QishuiConfig;
// import com.sqmusicplus.v3.plug.qishui.entity.QishuiVipInfo;
// import com.sqmusicplus.v3.utils.StringUtils;
// import lombok.extern.slf4j.Slf4j;

// import java.time.LocalDate;
// import java.util.ArrayList;
// import java.util.LinkedHashMap;
// import java.util.List;
// import java.util.Map;

// /**
//  * @Classname QishuiCommerceApi
//  * @Description 汽水音乐商业化接口（会员信息 / 免费VIP领取 / 看广告奖励）
//  * <p>
//  * 全部接口来自官方客户端 IDL（commerce_membership 模块），不是第三方站点：
//  * <ul>
//  *     <li>{@code POST /luna/pc/commerce/v2/commerce_info} —— 会员中心聚合信息，免登录可读</li>
//  *     <li>{@code POST /luna/commerce/validate_reward} —— 凭广告回传的 transaction_id 核销奖励（需登录）</li>
//  *     <li>{@code POST /luna/media_ads} —— 获取广告位素材（需登录，PC 端常常无广告位）</li>
//  * </ul>
//  * </p>
//  * <p>
//  * <b>关于「看广告得VIP」的边界：</b>广告奖励的 {@code transaction_id} 由广告 SDK（穿山甲/巨量）
//  * 在<b>真实播放完广告后</b>通过服务端回调下发，服务端会向广告平台核对这次曝光。
//  * 因此本类只做「查询任务状态」「提交真实 transaction_id 核销」两件事，
//  * <b>不构造、不伪造</b>任何曝光数据。
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Slf4j
// public class QishuiCommerceApi {

//     /**
//      * 未登录状态码
//      */
//     private static final int CODE_NOT_LOGIN = 1000003;

//     /**
//      * 免费VIP日历状态：无活动
//      */
//     private static final int STATUS_NO_ACTIVITY = 1;

//     /**
//      * 免费VIP日历状态：待领取
//      */
//     private static final int STATUS_TO_REDEEM = 5;

//     /**
//      * 免费VIP日历状态：今天可领取
//      */
//     private static final int STATUS_TODAY_TO_REDEEM = 6;

//     /**
//      * 免费VIP日历状态：已领取
//      */
//     private static final int STATUS_REDEEMED = 7;

//     /**
//      * 免费VIP日历状态：今天已领取
//      */
//     private static final int STATUS_TODAY_REDEEMED = 8;

//     private QishuiCommerceApi() {
//     }

//     // ------------------------------------------------------------------ 请求

//     /**
//      * 查询会员中心聚合信息
//      *
//      * @param config   插件配置
//      * @param includes 需要的板块，可空（默认取免费VIP / 畅听权益 / 看广告任务）
//      * @return 上游 JSON；失败返回 null
//      */
//     public static JSONObject commerceInfo(QishuiConfig config, String... includes) {
//         String[] parts = (includes == null || includes.length == 0)
//                 ? new String[]{"activity_free_vip", "play_entitlements", "incentive", "membership"}
//                 : includes;
//         JSONObject body = new JSONObject();
//         body.put("includes", List.of(parts));
//         JSONObject json = QishuiRequestUtil.postJson(config, config.getCommerceInfoUrl(),
//                 QishuiRequestUtil.pcQuery(config, null, null), body);
//         if (json == null) {
//             log.warn("汽水音乐会员信息查询失败（接口 {}）", config.getCommerceInfoUrl());
//             return null;
//         }
//         int code = json.getIntValue("status_code", 0);
//         if (code != 0) {
//             log.warn("汽水音乐会员信息查询返回异常：code={} msg={}", code, statusMessage(json));
//             return null;
//         }
//         return json;
//     }

//     /**
//      * 核销广告奖励
//      * <p>
//      * {@code transaction_id} 必须来自广告 SDK 的真实回调，服务端会与广告平台核对；
//      * 这里不做任何伪造，只负责把外部拿到的 id 提交上去。
//      * </p>
//      *
//      * @param config        插件配置
//      * @param transactionId 广告回传的交易号
//      * @return 上游 JSON；参数为空或请求失败返回 null
//      */
//     public static JSONObject validateReward(QishuiConfig config, String transactionId) {
//         if (StringUtils.isBlank(transactionId)) {
//             log.warn("汽水音乐广告奖励核销失败：transaction_id 为空");
//             return null;
//         }
//         JSONObject body = new JSONObject();
//         body.put("transaction_id", transactionId.trim());
//         JSONObject json = QishuiRequestUtil.postJson(config, config.getValidateRewardUrl(),
//                 QishuiRequestUtil.pcQuery(config, null, null), body);
//         if (json == null) {
//             log.warn("汽水音乐广告奖励核销请求失败（接口 {}）", config.getValidateRewardUrl());
//             return null;
//         }
//         return json;
//     }

//     /**
//      * 查询广告位素材
//      *
//      * @param config 插件配置
//      * @param slotId 广告位 id（上游为空时会用默认位）
//      * @return 上游 JSON；失败返回 null
//      */
//     public static JSONObject mediaAds(QishuiConfig config, String slotId) {
//         JSONObject body = new JSONObject();
//         if (StringUtils.isNotBlank(slotId)) {
//             body.put("slot_id", slotId.trim());
//         }
//         body.put("client_extra_params", "");
//         return QishuiRequestUtil.postJson(config, config.getMediaAdsUrl(),
//                 QishuiRequestUtil.pcQuery(config, null, null), body);
//     }

//     // ------------------------------------------------------------------ 解析

//     /**
//      * 解析会员中心响应为结构化状态
//      *
//      * @param json commerce_info 的原始响应（可为 null）
//      * @return 结构化状态，永不返回 null
//      */
//     public static QishuiVipInfo parse(JSONObject json) {
//         QishuiVipInfo info = new QishuiVipInfo()
//                 .setLoggedIn(QishuiRequestUtil.hasLogin())
//                 .setTodayClaimable(false)
//                 .setTodayClaimed(false)
//                 .setFreeVipActive(false)
//                 .setIncentiveAvailable(false);
//         if (json == null) {
//             return info;
//         }
//         info.setRaw(json.toJSONString());
//         parseMembership(json, info);
//         parseFreeVip(json, info);
//         parsePlayEntitlements(json, info);
//         parseIncentive(json, info);
//         return info;
//     }

//     /**
//      * 会员状态（membership 板块，仅登录态返回）
//      */
//     private static void parseMembership(JSONObject json, QishuiVipInfo info) {
//         JSONObject membership = firstObject(json, "membership", "member_info", "vip_info");
//         if (membership == null) {
//             return;
//         }
//         Boolean vip = membership.getBoolean("is_vip");
//         if (vip == null) {
//             vip = membership.getBoolean("isVip");
//         }
//         info.setVip(vip);
//         info.setVipExpireDate(QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(membership, "expire_date"),
//                 QishuiRequestUtil.getString(membership, "expireDate"),
//                 QishuiRequestUtil.getString(membership, "vip_expire_date")));
//     }

//     /**
//      * 免费VIP领取日历
//      */
//     private static void parseFreeVip(JSONObject json, QishuiVipInfo info) {
//         JSONObject freeVip = json.getJSONObject("activity_free_vip");
//         if (freeVip == null) {
//             info.setTodayStatusDesc(desc(STATUS_NO_ACTIVITY));
//             return;
//         }
//         info.setFreeVipActive(true);
//         info.setFreeVipStartDate(QishuiRequestUtil.getString(freeVip, "start_date"));
//         info.setFreeVipEndDate(QishuiRequestUtil.getString(freeVip, "end_date"));
//         Integer appliedCnt = freeVip.getInteger("applied_cnt");
//         info.setAppliedCnt(appliedCnt == null ? 0 : appliedCnt);
//         String latestDate = QishuiRequestUtil.getString(freeVip, "latest_apply_date");
//         info.setLatestApplyDate(latestDate);

//         int today = LocalDate.now().getDayOfMonth();
//         Integer todayStatus = null;
//         List<Map<String, Object>> calendar = new ArrayList<>();
//         JSONArray dates = freeVip.getJSONArray("calendar_dates");
//         if (dates != null) {
//             for (int i = 0; i < dates.size(); i++) {
//                 JSONObject item = dates.getJSONObject(i);
//                 if (item == null) {
//                     continue;
//                 }
//                 Map<String, Object> row = new LinkedHashMap<>(4);
//                 row.put("date", QishuiRequestUtil.getString(item, "date"));
//                 row.put("status", item.getInteger("status"));
//                 row.put("content", QishuiRequestUtil.getString(item, "content"));
//                 calendar.add(row);
//                 //上游 date 是「几号」，不是完整日期
//                 if (matchesToday(QishuiRequestUtil.getString(item, "date"), today)) {
//                     todayStatus = item.getInteger("status");
//                 }
//             }
//         }
//         info.setCalendar(calendar);
//         info.setTodayStatus(todayStatus);
//         info.setTodayStatusDesc(desc(todayStatus == null ? STATUS_NO_ACTIVITY : todayStatus));
//         //今天已领取：日历状态为「今天已领取」，或者最近领取日期就是今天
//         boolean claimed = todayStatus != null
//                 && (todayStatus == STATUS_TODAY_REDEEMED || todayStatus == STATUS_REDEEMED);
//         if (!claimed && StringUtils.isNotBlank(latestDate)) {
//             claimed = latestDate.startsWith(LocalDate.now().toString());
//         }
//         info.setTodayClaimed(claimed);
//         //今天可领取：日历状态为「今天可领取 / 待领取」且尚未领取
//         boolean claimable = !claimed && todayStatus != null
//                 && (todayStatus == STATUS_TODAY_TO_REDEEM || todayStatus == STATUS_TO_REDEEM);
//         info.setTodayClaimable(claimable);
//     }

//     /**
//      * 免费畅听权益（看广告所得时长）
//      */
//     private static void parsePlayEntitlements(JSONObject json, QishuiVipInfo info) {
//         JSONObject entitlements = json.getJSONObject("play_entitlements");
//         if (entitlements == null) {
//             return;
//         }
//         Long expireAt = entitlements.getLong("expire_at");
//         info.setPlayExpireAt(expireAt == null ? 0L : expireAt);
//         info.setRewardTasksFinished(entitlements.getInteger("reward_tasks_finished"));
//         JSONArray times = entitlements.getJSONArray("reward_tasks_time_ms");
//         List<Long> list = new ArrayList<>();
//         if (times != null) {
//             for (int i = 0; i < times.size(); i++) {
//                 Long value = times.getLong(i);
//                 list.add(value == null ? -1L : value);
//             }
//         }
//         info.setRewardTasksTimeMs(list);
//     }

//     /**
//      * 看广告任务清单
//      * <p>
//      * 这里同时算出「今天」那条任务：手机端「看广告领 VIP」领的就是它，
//      * {@code stages[0].reward} 单位为秒（实测常见 3600 = 1 小时畅听）。
//      * </p>
//      */
//     private static void parseIncentive(JSONObject json, QishuiVipInfo info) {
//         JSONObject incentive = json.getJSONObject("incentive");
//         if (incentive == null) {
//             return;
//         }
//         info.setIncentiveAvailable(incentive.getBoolean("available"));
//         JSONArray tasks = incentive.getJSONArray("tasks");
//         List<Map<String, Object>> stages = new ArrayList<>();
//         if (tasks != null) {
//             for (int i = 0; i < tasks.size(); i++) {
//                 JSONObject task = tasks.getJSONObject(i);
//                 if (task == null) {
//                     continue;
//                 }
//                 JSONArray taskStages = task.getJSONArray("stages");
//                 if (taskStages == null) {
//                     continue;
//                 }
//                 for (int j = 0; j < taskStages.size(); j++) {
//                     JSONObject stage = taskStages.getJSONObject(j);
//                     if (stage == null) {
//                         continue;
//                     }
//                     Map<String, Object> row = new LinkedHashMap<>(8);
//                     row.put("index", j + 1);
//                     row.put("reward", stage.getInteger("reward"));
//                     row.put("completed", stage.getBoolean("is_completed"));
//                     row.put("startDate", QishuiRequestUtil.getString(task, "start_date"));
//                     row.put("endDate", QishuiRequestUtil.getString(task, "end_date"));
//                     stages.add(row);
//                 }
//                 //只认覆盖「今天」的那条任务
//                 if (info.getIncentiveTodayCompleted() == null && coversToday(task)) {
//                     info.setIncentiveTodayCompleted(Boolean.TRUE.equals(task.getBoolean("is_completed")));
//                     JSONObject firstStage = taskStages.size() > 0 ? taskStages.getJSONObject(0) : null;
//                     Integer reward = firstStage == null ? null : firstStage.getInteger("reward");
//                     //reward = -1 表示该档未解锁，不能当作可领时长
//                     info.setIncentiveTodayRewardSeconds(reward == null || reward < 0 ? 0 : reward);
//                 }
//             }
//         }
//         info.setIncentiveStages(stages);
//     }

//     /**
//      * 任务的 start_date ~ end_date 是否覆盖今天
//      * <p>上游格式为 {@code yyyy-MM-dd}；解析失败时退化为字符串前缀比较，避免异常。</p>
//      */
//     private static boolean coversToday(JSONObject task) {
//         String start = QishuiRequestUtil.getString(task, "start_date");
//         String end = QishuiRequestUtil.getString(task, "end_date");
//         if (StringUtils.isBlank(start) || StringUtils.isBlank(end)) {
//             return false;
//         }
//         LocalDate today = LocalDate.now();
//         try {
//             return !today.isBefore(LocalDate.parse(start.trim())) && !today.isAfter(LocalDate.parse(end.trim()));
//         } catch (Exception e) {
//             return today.toString().compareTo(start.trim()) >= 0
//                     && today.toString().compareTo(end.trim()) <= 0;
//         }
//     }

//     // ------------------------------------------------------------------ 辅助

//     /**
//      * 上游状态描述
//      *
//      * @param json 上游响应
//      * @return status_msg；没有则返回空串
//      */
//     public static String statusMessage(JSONObject json) {
//         if (json == null) {
//             return "";
//         }
//         JSONObject statusInfo = json.getJSONObject("status_info");
//         if (statusInfo == null) {
//             return QishuiRequestUtil.getString(json, "message");
//         }
//         return QishuiRequestUtil.firstNonBlank(
//                 QishuiRequestUtil.getString(statusInfo, "status_msg"),
//                 QishuiRequestUtil.getString(statusInfo, "statusMsg"));
//     }

//     /**
//      * 上游是否成功（status_code == 0）
//      */
//     public static boolean isSuccess(JSONObject json) {
//         return json != null && json.getIntValue("status_code", -1) == 0;
//     }

//     /**
//      * 上游是否因为「未登录」被拒绝
//      */
//     public static boolean isNotLogin(JSONObject json) {
//         return json != null && json.getIntValue("status_code", -1) == CODE_NOT_LOGIN;
//     }

//     /**
//      * 免费VIP日历状态的中文描述
//      *
//      * @param status FreeVipApplyStatus
//      * @return 中文描述
//      */
//     public static String desc(Integer status) {
//         if (status == null) {
//             return "未知状态";
//         }
//         switch (status) {
//             case 0:
//                 return "空";
//             case STATUS_NO_ACTIVITY:
//                 return "无活动";
//             case 2:
//                 return "明天解锁";
//             case 3:
//                 return "后天解锁";
//             case 4:
//                 return "待解锁";
//             case STATUS_TO_REDEEM:
//                 return "待领取";
//             case STATUS_TODAY_TO_REDEEM:
//                 return "今天可领取";
//             case STATUS_REDEEMED:
//                 return "已领取";
//             case STATUS_TODAY_REDEEMED:
//                 return "今天已领取";
//             default:
//                 return "未知状态(" + status + ")";
//         }
//     }

//     /**
//      * 日历项 date 是否指向今天（上游是「几号」，也兼容 yyyy-MM-dd）
//      */
//     private static boolean matchesToday(String date, int today) {
//         if (StringUtils.isBlank(date)) {
//             return false;
//         }
//         String value = date.trim();
//         if (value.length() > 2) {
//             return value.endsWith("-" + (today < 10 ? "0" + today : String.valueOf(today)))
//                     || value.equals(LocalDate.now().toString());
//         }
//         try {
//             return Integer.parseInt(value) == today;
//         } catch (NumberFormatException e) {
//             return false;
//         }
//     }

//     /**
//      * 取第一个非空对象
//      */
//     private static JSONObject firstObject(JSONObject json, String... keys) {
//         if (json == null || keys == null) {
//             return null;
//         }
//         for (String key : keys) {
//             JSONObject value = json.getJSONObject(key);
//             if (value != null) {
//                 return value;
//             }
//         }
//         return null;
//     }

//     /**
//      * 仅用于调试输出（避免把整个 JSON 打全）
//      */
//     public static String brief(JSONObject json) {
//         return json == null ? "null" : JSON.toJSONString(json).length() > 400
//                 ? JSON.toJSONString(json).substring(0, 400) + "..."
//                 : JSON.toJSONString(json);
//     }
// }
