-- 3.2.0 apple 插件配置项（MySQL）
-- 采用 INSERT ... SELECT ... FROM DUAL WHERE NOT EXISTS 幂等写法：
--   * 配置行已存在 -> 不修改，保留用户当前的值
--   * 配置行不存在 -> 按下面的默认值/下拉选项插入新行

-- 1. 是否开启 apple 插件
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT '是否开启apple插件', 'false', 'plug.apple.open', 'boolean', NULL, 1, '开启 Apple Music 插件（需配置 token 与 media-user-token）', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.open'
);

-- 2. storefront 地区代码（下拉，47 个常见 iTunes Store 地区）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'storefront代码', 'cn', 'plug.apple.storefront', 'select', '[{"label":"中国大陆","value":"cn"},{"label":"中国香港","value":"hk"},{"label":"中国台湾","value":"tw"},{"label":"美国","value":"us"},{"label":"加拿大","value":"ca"},{"label":"英国","value":"gb"},{"label":"爱尔兰","value":"ie"},{"label":"澳大利亚","value":"au"},{"label":"新西兰","value":"nz"},{"label":"日本","value":"jp"},{"label":"韩国","value":"kr"},{"label":"新加坡","value":"sg"},{"label":"马来西亚","value":"my"},{"label":"泰国","value":"th"},{"label":"印度尼西亚","value":"id"},{"label":"菲律宾","value":"ph"},{"label":"越南","value":"vn"},{"label":"印度","value":"in"},{"label":"德国","value":"de"},{"label":"法国","value":"fr"},{"label":"意大利","value":"it"},{"label":"西班牙","value":"es"},{"label":"荷兰","value":"nl"},{"label":"比利时","value":"be"},{"label":"瑞士","value":"ch"},{"label":"奥地利","value":"at"},{"label":"瑞典","value":"se"},{"label":"挪威","value":"no"},{"label":"丹麦","value":"dk"},{"label":"芬兰","value":"fi"},{"label":"波兰","value":"pl"},{"label":"葡萄牙","value":"pt"},{"label":"希腊","value":"gr"},{"label":"捷克","value":"cz"},{"label":"匈牙利","value":"hu"},{"label":"罗马尼亚","value":"ro"},{"label":"俄罗斯","value":"ru"},{"label":"土耳其","value":"tr"},{"label":"以色列","value":"il"},{"label":"阿联酋","value":"ae"},{"label":"沙特阿拉伯","value":"sa"},{"label":"南非","value":"za"},{"label":"巴西","value":"br"},{"label":"墨西哥","value":"mx"},{"label":"阿根廷","value":"ar"},{"label":"智利","value":"cl"},{"label":"哥伦比亚","value":"co"}]', 1, '由 ISO 3166 alpha-2 国家/地区代码指定的 iTunes Store 地区，默认中国大陆 cn；不在列表中的地区可先在数据库里改 config_options', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.storefront'
);

-- 3. Apple Music API token（Developer Token）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'Apple Music API token', '', 'plug.apple.token', 'password', NULL, 1, 'authorization 下的 token（Developer Token）', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.token'
);

-- 4. 媒体用户 token
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT '媒体用户token', '', 'plug.apple.mediausertoken', 'password', NULL, 1, '媒体用户 token（无需修改，登录后根据 cookie 自动解析生成）', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.mediausertoken'
);

-- 5. apple 请求头 origin 地址
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 请求头 origin 地址', 'https://music.apple.com', 'plug.apple.origin', 'input', NULL, 1, 'apple 请求头 origin 地址，留空默认 https://music.apple.com', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.origin'
);

-- 6. apple 搜索接口地址
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 搜索接口地址', 'https://api.music.apple.com', 'plug.apple.baseurl', 'input', NULL, 1, 'apple 搜索接口地址（Apple Music API），留空默认 https://api.music.apple.com', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.baseurl'
);

-- 7. wrapper-lite 服务地址
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'wrapper-lite 服务地址', 'http://wrapper-lite:12340', 'plug.apple.wrapperurl', 'input', NULL, 1, 'wrapper-lite 服务地址（音质/歌词/解密串流），留空时取环境变量 APPLE_WRAPPER_URL 或默认 http://127.0.0.1:12340', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.wrapperurl'
);

-- 8. wrapper-lite 访问 token（默认空，wrapper 无鉴权时不用填）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'wrapper-lite token', '', 'plug.apple.wrapper.token', 'password', NULL, 1, 'wrapper-lite 服务访问 token（服务有鉴权时才需要填），默认留空', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.wrapper.token'
);

-- 9. apple 账号（登录接口未传账号时使用）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 账号', '', 'plug.apple.username', 'input', NULL, 1, 'apple 账号（邮箱账号）', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.username'
);

-- 10. apple 密码（登录接口未传密码时使用）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 密码', '', 'plug.apple.password', 'password', NULL, 1, 'apple 密码', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.password'
);

-- 11. wrapper-lite 数据卷在 sqmusic 里的挂载路径
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'wrapper-lite 数据目录', '/wrapper-data', 'plug.apple.wrapperdata', 'input', NULL, 1, 'wrapper-lite 数据目录（需挂载到容器，含 kvs.sqlitedb / 2fa.txt / login.request），例如 /wrapper-data', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.wrapperdata'
);

-- 12. 数据卷在 wrapper-lite 容器内的路径
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'wrapper-lite 容器内数据路径', '/app/rootfs/data', 'plug.apple.wrapperdataincontainer', 'input', NULL, 1, '数据卷在 wrapper-lite 容器内的路径（拼登录命令用），默认 /app/rootfs/data', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.wrapperdataincontainer'
);

-- 13. apple 下载文件保留方式（下拉选项与 AppleKeepMode 枚举一致）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 下载文件保留方式', 'transcoded', 'plug.apple.download.keepmode', 'select', '[{"label":"保留原始文件+转码文件","value":"both"},{"label":"仅原始文件（不转码）","value":"original"},{"label":"仅转码文件（flac/mp3）","value":"transcoded"}]', 1, '默认「仅转码文件」；历史库中的 original 由启动时一次性迁移为 transcoded', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.download.keepmode'
);

-- 14. apple 下载转码目标格式（下拉选项与 AppleTranscodeMode 枚举一致）
INSERT INTO `sq_config` (`config_name`, `config_value`, `config_key`, `config_type`, `config_options`, `config_show`, `config_remark`, `config_null_check`, `config_disabled`)
SELECT 'apple 下载转码格式', 'auto', 'plug.apple.download.transcode', 'select', '[{"label":"自动（无损/多声道转 flac、有损转 mp3）","value":"auto"},{"label":"不转码（保留 m4a）","value":"none"},{"label":"转 flac","value":"flac"},{"label":"转 mp3","value":"mp3"}]', 1, '自动（无损转 flac、有损转 mp3）/ 不转码 / flac / mp3；保留方式为「仅原始文件（不转码）」时不生效', 1, 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `sq_config` WHERE `config_key` = 'plug.apple.download.transcode'
);
