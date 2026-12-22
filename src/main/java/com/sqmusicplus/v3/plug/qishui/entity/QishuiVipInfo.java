//  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
// package com.sqmusicplus.v3.plug.qishui.entity;

// import lombok.Data;
// import lombok.experimental.Accessors;

// import java.io.Serializable;
// import java.util.List;
// import java.util.Map;

// /**
//  * @Classname QishuiVipInfo
//  * @Description 汽水音乐会员/免费VIP/看广告奖励状态
//  * <p>
//  * 数据来源：{@code POST /luna/pc/commerce/v2/commerce_info}（免登录即可读，只是未登录时
//  * {@code activity_free_vip} 里的日历状态不代表「当前账号」的领取进度）。
//  * </p>
//  * <p>
//  * ⚠️ <b>2026-12-14 实测结论（重要）：</b>{@code activity_free_vip} 是 2023-08-12 ~ 2023-09-03
//  * 那一期早已结束的老活动（{@code latest_apply_date} 停在 2023-08-26），
//  * {@code apply_free_vip} 对它只会返回 {@code apply_status=13}（不在 {@code FreeVipApplyStatus}
//  * 枚举 0~8 内，属于网关侧的「活动已结束/无资格」）。
//  * <b>手机端每天真正能领的「看广告领 VIP」走的是 {@code incentive} 这条通道</b>：
//  * {@code incentive.tasks[]} 里当天的任务，{@code stages[0].reward} 单位为秒（常见 3600 = 1 小时），
//  * 条件是看完激励视频广告，凭广告 SDK 回调的 {@code transaction_id} 调 {@code validate_reward} 核销。
//  * 因此判断「今天能不能领」要看 {@code incentiveTodayRewardSeconds} / {@code incentiveTodayCompleted}，
//  * 不要再看 {@code activity_free_vip} 的日历状态。
//  * </p>
//  * <p>
//  * 字段说明：
//  * <ul>
//  *     <li>{@code activity_free_vip}：免费VIP领取日历（2023 年已结束的老活动，仅留作历史信息），
//  *         日历项的 {@code status} 取值为 {@code FreeVipApplyStatus}：
//  *         1 无活动 / 2 明天解锁 / 3 后天解锁 / 4 待解锁 / 5 待领取 / 6 今天可领取 / 7 已领取 / 8 今天已领取</li>
//  *     <li>{@code play_entitlements}：免费畅听权益，{@code expireAt} 为到期时间（秒），
//  *         {@code rewardTasksTimeMs} 为每一档看广告任务可得的时长（毫秒，{@code -1} 表示无此档）</li>
//  *     <li>{@code incentive}：看广告得时长的任务清单（{@code stages[].reward} 单位为秒），
//  *         当天那条即手机端「看广告领 VIP」的入口</li>
//  * </ul>
//  * </p>
//  * @Version 1.0.0
//  * @Date 2026/12/12
//  * @Created by SQ
//  */
// @Data
// @Accessors(chain = true)
// public class QishuiVipInfo implements Serializable {

//     private static final long serialVersionUID = 1L;

//     /**
//      * 是否已登录（未登录时只能读到活动配置，读不到个人领取进度）
//      */
//     private Boolean loggedIn;

//     // ---------------------------- 正式会员 ----------------------------

//     /**
//      * 当前账号是否是正式/SVIP 会员
//      */
//     private Boolean vip;

//     /**
//      * 会员到期日（yyyy-MM-dd，上游未返回时为空）
//      */
//     private String vipExpireDate;

//     // ---------------------------- 免费VIP（每日签到） ----------------------------

//     /**
//      * 免费VIP活动是否存在（{@code activity_free_vip} 有内容）
//      */
//     private Boolean freeVipActive;

//     /**
//      * 活动开始日期
//      */
//     private String freeVipStartDate;

//     /**
//      * 活动结束日期
//      */
//     private String freeVipEndDate;

//     /**
//      * 活动期内已领取次数
//      */
//     private Integer appliedCnt;

//     /**
//      * 最近一次领取日期（上游原样返回，通常为 yyyy-MM-dd）
//      */
//     private String latestApplyDate;

//     /**
//      * 今天对应的日历状态（{@code FreeVipApplyStatus}，见类注释）
//      */
//     private Integer todayStatus;

//     /**
//      * 今天状态的中文描述
//      */
//     private String todayStatusDesc;

//     /**
//      * 今天是否可领取
//      */
//     private Boolean todayClaimable;

//     /**
//      * 今天是否已领取
//      */
//     private Boolean todayClaimed;

//     /**
//      * 领取日历（每项含 date / status / content）
//      */
//     private List<Map<String, Object>> calendar;

//     // ---------------------------- 免费畅听（看广告） ----------------------------

//     /**
//      * 免费畅听到期时间（秒级时间戳，0 或空表示没有）
//      */
//     private Long playExpireAt;

//     /**
//      * 已完成的看广告任务数
//      */
//     private Integer rewardTasksFinished;

//     /**
//      * 每一档看广告任务可得的畅听时长（毫秒，-1 表示该档不存在）
//      */
//     private List<Long> rewardTasksTimeMs;

//     /**
//      * 看广告任务当前是否可用（上游 incentive.available）
//      */
//     private Boolean incentiveAvailable;

//     /**
//      * 看广告任务阶段明细（每项含 reward / isCompleted / rewards）
//      */
//     private List<Map<String, Object>> incentiveStages;

//     /**
//      * 今天这条激励任务可领的畅听时长（秒，取第一档；0 或空表示今天没有任务）
//      * <p>实测：手机端「看广告领 VIP」领的就是这一档，常见值为 3600（1 小时）。</p>
//      */
//     private Integer incentiveTodayRewardSeconds;

//     /**
//      * 今天的激励任务是否已经完成（{@code incentive.tasks[today].is_completed}）
//      */
//     private Boolean incentiveTodayCompleted;

//     // ---------------------------- 其他 ----------------------------

//     /**
//      * 最近一次操作结果提示（例如「领取成功」「今天已领取」）
//      */
//     private String message;

//     /**
//      * 本次调用是否真的领取成功
//      * <p>用于区分「本次领到了」与「今天早就领过了」，避免调用方日志误报。</p>
//      */
//     private Boolean justClaimed;

//     /**
//      * 上游原始响应（仅排查用，不含登录凭据）
//      */
//     private String raw;
// }
