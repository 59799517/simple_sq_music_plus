--  ========== 汽水音乐相关功能暂时屏蔽（登录无法实现），恢复时取消本文件注释即可 ==========
-- -- 3.2.3 汽水音乐（qishui）插件配置项（MySQL）
-- -- 采用 INSERT ... SELECT ... FROM DUAL WHERE NOT EXISTS 幂等写法：
-- --   * 配置行已存在 -> 不修改，保留用户当前的值（重复执行安全）
-- --   * 配置行不存在 -> 按下面的默认值/下拉选项插入新行
-- --
-- -- 说明：
-- --   1. 汽水插件的接口地址、请求头、设备标识等固定参数仍放在 application-qishui.yml，
-- --      这里只放「用户会在设置页调整」的配置项。
-- --   2. 登录态（sessionid / cookie / app.sessionid）由短信登录自动写入，设置页隐藏且禁止修改；
-- --      扫码登录已停用（Web 扫码 sessionid 无法用于 media_v2 下载）。
-- --   3. 免费VIP/看广告畅听奖励无法在服务端自动领取：必须在手机汽水音乐 App 内看完广告领取，
-- --      之后调用 /api/plug/qishui/refreshCookie 刷新登录态/会员信息，再调用 /api/plug/qishui/vipInfo 查看。
-- --      所以已移除「自动领取免费VIP」配置与定时任务（下方会清理历史遗留的 plug.qishui.sign.in.* 配置）。
-- --   4. 自动续期、下载通道模式、自动刷新登录信息等运行期配置全部走 sq_config，
-- --      不再写在 application-qishui.yml。

-- -- 1. 是否开启汽水音乐插件
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '是否开启汽水音乐插件', 'false', 'plug.qishui.open', 'boolean', NULL, 1, '开启后插件参与搜索与下载；未登录只能用免登录通道（标准/较高/极高音质）', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.open'
-- );

-- -- 2. 汽水音乐登录 sessionid（短信登录后自动写入）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐登录sessionid', '', 'plug.qishui.sessionid', 'input', NULL, 0, '短信登录后自动写入（与 App sessionid 同步），无需手动修改；刷新查看会员/VIP 状态请调用 /api/plug/qishui/refreshCookie 或 /api/plug/qishui/vipInfo', 0, 1
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.sessionid'
-- );

-- -- 3. 汽水音乐登录 Cookie（完整登录态，短信登录后自动写入）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐登录Cookie', '', 'plug.qishui.cookie', 'input', NULL, 0, '兼容保留，短信登录后自动写入；看广告领取 VIP 后调用 /api/plug/qishui/refreshCookie 刷新登录信息，再查看 /api/plug/qishui/vipInfo', 0, 1
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.cookie'
-- );

-- -- 4. 汽水音乐用户信息（登录后写入的用户资料）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐用户信息', '', 'plug.qishui.user.info', 'input', NULL, 1, '登录后自动写入，只读；查看登录状态用 /api/plug/qishui/getLoginStatus，查看 VIP/畅听奖励用 /api/plug/qishui/vipInfo。免费VIP需在手机汽水音乐 App 看广告领取，领取后先调 /api/plug/qishui/refreshCookie 刷新再查看', 0, 1
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.user.info'
-- );

-- -- 5. 扫码登录已停用：清理历史二维码临时配置
-- DELETE FROM `sq_config` WHERE `config_key` = 'plug.qishui.qrcode';

-- -- 6. 是否开启汽水音乐自动刷新登录信息
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '是否开启汽水音乐自动刷新登录信息', 'false', 'plug.qishui.auto.refresh.login', 'boolean', NULL, 1, '开启后用本地登录态定时刷新用户信息，失效时需重新短信登录；该刷新不会自动看广告/领取 VIP，免费VIP请在手机汽水音乐 App 看广告领取后手动调 /api/plug/qishui/refreshCookie 刷新并查看 /api/plug/qishui/vipInfo', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.auto.refresh.login'
-- );

-- -- 7. 是否开启汽水音乐自动下载我喜欢的音乐
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '是否开启汽水音乐自动下载我喜欢音乐内容', 'false', 'plug.qishui.sync.my.like.music', 'boolean', NULL, 1, '定时同步汽水「我喜欢」的歌单并下载，需登录', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.sync.my.like.music'
-- );

-- -- 8. 是否开启汽水音乐自动下载我收藏的歌单
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '是否开启汽水音乐自动下载我收藏的歌单内容', 'false', 'plug.qishui.sync.my.like.playlist', 'boolean', NULL, 1, '监听收藏歌单的变化并下载新增曲目，需登录', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.sync.my.like.playlist'
-- );

-- -- 9. 汽水音乐歌曲 tag 标签数据来源（下拉选项与其他插件保持一致）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐歌曲tag标签数据来源', 'auto', 'plug.qishui.tag.source', 'select', '[{"label":"当前插件","value":"auto"},{"label":"qq音乐（推荐）","value":"qq"},{"label":"网易云音乐","value":"netease"},{"label":"咪咕","value":"mg"},{"label":"酷我（不推荐 没有CD标识 全部歌按顺序排序）","value":"kw"},{"label":"酷狗（需要开启插件并且登录）","value":"kg"}]', 1, '写歌曲 tag 时用哪个插件的数据，默认跟随汽水自身', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.tag.source'
-- );

-- -- 10. 已移除「自动领取免费VIP」功能（看广告奖励无法纯服务端领取）：
-- --     清理历史版本写入的开关 / 重试间隔 / cron 配置
-- DELETE FROM `sq_config` WHERE `config_key` IN (
--     'plug.qishui.sign.in.enabled',
--     'plug.qishui.sign.in.retry.minutes',
--     'plug.qishui.sign.in.cron'
-- );

-- -- 11. App 端登录 sessionid（短信登录后自动写入，media_v2 与搜索共用）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐 App 端登录 sessionid', '', 'plug.qishui.app.sessionid', 'input', NULL, 0, '短信登录成功后自动写入，无需手动修改', 0, 1
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.app.sessionid'
-- );

-- -- 13. App sessionid 自动续期登录账号
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐 App 自动续期登录账号', '', 'plug.qishui.app.login.account', 'input', NULL, 1, 'sessionid 失效时用于自动密码登录续期（手机号/邮箱/账号）', 0, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.app.login.account'
-- );

-- -- 14. App sessionid 自动续期登录密码（混淆存储）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐 App 自动续期登录密码', '', 'plug.qishui.app.login.secret', 'password', NULL, 1, '混淆存储，通过 /api/plug/qishui/appLogin/autoRenew/config 配置', 0, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.app.login.secret'
-- );

-- -- 15. 是否开启 App sessionid 自动续期
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐 App sessionid 失效时自动续期', 'true', 'plug.qishui.app.session.auto.renew', 'boolean', NULL, 1, '开启后 media_v2 返回 1000006 时自动用账号密码重新登录并写回 sessionid', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.app.session.auto.renew'
-- );

-- -- 16. 自动续期失败冷却分钟数
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐 App 自动续期失败冷却（分钟）', '5', 'plug.qishui.app.renew.cooldown.minutes', 'number', NULL, 1, '续期失败后至少等待这么久再重试，避免触发上游风控', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.app.renew.cooldown.minutes'
-- );

-- -- 17. 下载通道模式（auto / android / pc）
-- INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
-- SELECT '汽水音乐下载通道模式', 'auto', 'plug.qishui.download.mode', 'select', '[{"label":"自动（media_v2 优先，回落 Web）","value":"auto"},{"label":"安卓通道（media_v2 完整链路，VIP/无损）","value":"android"},{"label":"PC 通道（media_v2 完整链路，无登录态回落 H5）","value":"pc"}]', 1, '切换下载取链通道，写库立即生效', 1, 0
-- FROM DUAL
-- WHERE NOT EXISTS (
--     SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.qishui.download.mode'
-- );
