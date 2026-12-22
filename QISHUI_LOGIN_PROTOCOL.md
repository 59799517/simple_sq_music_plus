# 汽水音乐 App 登录协议 · 真机抓包全解

> 数据来源：root 真机 Redmi K30 Pro / 汽水音乐 22.1.0（versionCode 100220030），
> Frida hook `com.ss.android.account.adapter.NetworkAdapter.executePost`、
> `NetworkParams.putCommonParams`、`convertResponse`、`encryptWithXor` 的真实请求/响应。
> 抓包日期 2026-12-17 / 12-18。原始 jsonl：
> `.workbuddy/memory/qishui-sms-capture-20261217.jsonl`、
> `%TEMP%/login_capture_1218.jsonl`。
>
> 本文只描述**短信验证码登录**；账号密码登录经实测对 aid=8478 恒返回
> `error_code=16 该应用无权限`，App 未开放，已从代码删除。

---

## 0. 一句话总览

```
① /passport/dtrait/sinr/     设备指纹上报（native so 生成 badger 密文）
② /passport/mobile/send_code/  发短信验证码（手机号明文 +86）
③ /passport/mobile/sms_login/  验证码登录（手机号/验证码 XOR 加密）
```

- 域名：`https://beta-luna.douyin.com`（不是 `api.qishui.com`，也不是 `/luna/pc/*`）
- Query（三个接口共用）：`passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1`
- 请求方法：POST，`application/x-www-form-urlencoded`
- 公共参数由 `NetworkParams.putCommonParams` 注入 body（54 项，见第 5 节）
- 网络层签名：X-Gorgon / X-Khronos / X-SS-STUB / X-SS-REQ-TICKET（见第 6 节）
- 上游风控：bd-ticket-guard（`bd-ticket-guard-key-sign-result: 3`），**纯 HTTP 请求过不了**，
  只有真机 native 签名 + 设备指纹能过（见第 7 节结论）。

---

## 1. 第 0 步：设备指纹上报 `/passport/dtrait/sinr/`

发码前 App 会先打这个接口，用 native so 生成的设备指纹做风控预处理。

**URL**
```
https://beta-luna.douyin.com/passport/dtrait/sinr/?passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1
```

**请求 body（关键字段）**

| 字段 | 值/示例 | 说明 |
|---|---|---|
| `badger_payload_data` | 2748 字符 Base64 密文 | **native so 生成的设备指纹**，纯 Java 无法伪造 |
| `badger_scene` | `23` | 场景号 |
| `badger_signal` | `1797488362602` | 毫秒时间戳 |
| `account_sdk_source` | `app` | 固定 |
| `multi_login` | `1` | 固定 |
| `passport_support_flow` | `luna_b_account,real_name_check,...` | 见第 5 节 |

**响应**
```json
{"data":{"error_code":0,"description":"success"},"message":"success"}
```

> 这是纯请求登录方案最大的拦路虎：`badger_payload_data` 由
> `libmetasec_ml.so` / bd-ticket-guard 在设备侧生成，抓到的是密文，无法离线复刻。

---

## 2. 第 1 步：发短信验证码 `/passport/mobile/send_code/`

**URL**
```
https://beta-luna.douyin.com/passport/mobile/send_code/?passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1
```

**业务 body（`executePost` 抓到，9 项）**

| 字段 | 值/示例 | 说明 |
|---|---|---|
| `mobile` | `XXX` | **明文，带 +86，不加密**（旧版 XOR 是错的） |
| `type` | `3731` | 登录发码场景（旧版 24 是错的） |
| `unbind_exist` | `35` | 固定（旧版 0 是错的） |
| `mix_mode` | `1` | 固定 |
| `auto_read` | `0` | 固定 |
| `account_sdk_source` | `app` | 固定 |
| `passport_support_flow` | `luna_b_account,real_name_check,captcha,force_bind_mobile,up_sms,force_mobile_login,real_name_check,verify` | 固定 |
| `is_from_iesaccountsaas` | `1` | 注意拼写：iesaccount**saas** |
| `multi_login` | `1` | 固定 |

**成功响应（2026-12-18 真机实测）**
```json
{
  "data": {
    "log_id": "XXX",
    "mobile": "XXX",
    "mobile_ticket": "XXX",
    "retry_time": 60
  },
  "message": "success"
}
```
- `retry_time`：重发最短间隔秒数（实测 60）
- `mobile_ticket`：发码凭据，本次抓包 `sms_login` **未携带**它（见下）

**限流响应**（真机连续发码 / 纯 Java 请求都会遇到）
```json
{"data":{"captcha":"","desc_url":"","description":"访问太频繁，请稍后再试","error_code":7},"message":"error"}
```
响应头：`bd-ticket-guard-key-sign-result: 3`、`bd-tt-error-code: 7`。

**Set-Cookie（成功时）**：`store-region=cn-sn`、`store-region-src=did`（`qishui.com` 域）。

---

## 3. 第 2 步：验证码登录 `/passport/mobile/sms_login/`（本次新抓到）

**URL**
```
https://beta-luna.douyin.com/passport/mobile/sms_login/?passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1
```

**业务 body（`executePost` 抓到，9 项）**

| 字段 | 抓包值 | 明文还原 | 说明 |
|---|---|---|---|
| `code` | `XXX` | `XXX` | **XOR(0x05)+hex**（见第 4 节） |
| `mobile` | `XXX` | `XXX` | **XOR(0x05)+hex**，含 +86 |
| `mix_mode` | `1` | — | 标记 mobile/code 为加密态 |
| `account_sdk_source` | `app` | — | 固定 |
| `passport_support_flow` | 同上 | — | 固定 |
| `is_from_iesaccountsaas` | `1` | — | 固定 |
| `user_api_need_combine` | `0` | — | 固定 |
| `multi_login` | `1` | — | 固定 |
| `is_vcd_multi_account` | `0` | — | 固定 |

> ⚠️ 关键差异：**发码用明文，登录用 XOR**。二者加密算法不同，
> 这是 2026-12-17 初版代码把 sms_login 也写成明文的原因（已修复）。
> 登录 body **没有** `type` / `unbind_exist` / `auto_read` / `mobile_ticket`。

**响应（本次真机实测，验证码正确但触发实名风控）**
```json
{
  "data": {
    "auth_ticket": "XXX",
    "captcha": "", "desc_url": "",
    "description": "为保障你的账号安全，请前往抖音APP进行实名认证",
    "error_code": 2080,
    "flow": "face_check",
    "identity_ticket": "XXX",
    "mobile_ticket": "XXX",
    "scene": "douyin_security_face_auth_passport_register",
    "sec_uid": "",
    "sms_code_key": "XXX"
  },
  "message": "error"
}
```
响应头：`bd-tt-error-code: 2080`、`d-ticket`、`d-ticket-sec-uid`、
`Set-Cookie: passport_mfa_token=...`、`d_ticket=...`（均 `qishui.com` 域，有效期 60 天）。

- `error_code=2080` + `flow=face_check`：验证码校验**已通过**，但新设备/首次注册被要求
  去抖音 App 人脸实名认证，**拿不到 sessionid**。
- `sms_code_key`：验证码校验关联的 key，随后 `encryptWithXor` 被用来加密它
  （抓到 `plain=XXX → cipher=XXX`），用于后续 MFA/实名流程。
- `d-ticket` / `passport_mfa_token`：MFA 流程凭据，本次未继续走（需人脸，无法服务端完成）。

**成功登录时应返回**：`message=success`、`data.sessionid` 或 `Set-Cookie: sessionid=...`
（这才是 `media_v2` 唯一认可的 App 端凭证）。

---

## 4. 加密算法：`encryptWithXor`

Java 层 hook `com.bytedance.common.utility.StringUtils.encryptWithXor` 抓到明文→密文映射。

**算法**：UTF-8 字节逐字节 `XOR 0x05`，再转**小写十六进制**字符串（每字节 2 位 hex）。

```
encryptWithXor(s) = hexLower( byte_i XOR 0x05 for each byte_i of UTF8(s) )
```

**真机抓包验证样例**

| 明文 | 密文（XOR 0x05 + hex） |
|---|---|
| `XXX` | `XXX` |
| `XXX` | `XXX` |
| `123456` | `343736313033` |
| `sms_code_key=XXX` | `XXX` |

代码位置：`QishuiAppLoginClient.xorHex(String)`。
当前 `smsLogin()` 默认走 XOR，`-Dqishui.login.plainSmsLogin=true` 可回退明文。

---

## 5. 公共参数（54 项，`NetworkParams.putCommonParams` 注入 body）

三个接口共用一套公共参数，业务参数排在最前，公共参数随后。完整抓包值：

```
device_platform=android          os=android                    ssmix=a
_rticket=<毫秒时间戳>             cdid=XXX          channel=xiaomi_8478_64
aid=8478                         app_name=luna                  version_code=100220030
version_name=22.0.0              manifest_version_code=100220030  update_version_code=100220030
resolution=1080*2356             dpi=440                        device_type=Redmi K30 Pro
device_brand=Redmi               language=zh                    os_api=31
os_version=12                    ac=wifi                        package=com.luna.music
charge=1                         device_model=Redmi K30 Pro     save_power=0
font_size=1.15                   luna_apk_type=normal_apk       luna_first_launch_apk_type=normal_apk
output_device_type=Phone         diversion_channel_name=qsyy_and_cl_myy_dq_sd_lx
is_car_play=0                    battery=1.00                   network_speed=8888
volume=0.00                      hybrid_version_code=100220030  brightness=0.55
tz_name=Asia/Shanghai            tz_offset=28800                need_personal_recommend=1
diversion_category_level_two=Xiaomi%E5%95%86%E5%BA%97            is_teen_mode=0
diversion_category_level_one=%E5%8E%82%E5%95%86%E5%95%86%E5%BA%97 android_device_type=default
iid=XXX             device_id=XXX     klink_egdi=XXX
```

代码位置：`QishuiAppLoginClient.commonFormParams()`。
其中 `cdid/iid/device_id/klink_egdi` 是设备身份，纯 Java 版本按部署派生稳定随机值
（可用 `-Dqishui.deviceId` / `-Dqishui.iid` / `-Dqishui.cdid` / `-Dqishui.klinkEgdi` 覆盖），
但与真机 native 指纹不是一回事，过不了 bd-ticket-guard。

---

## 6. 网络层签名（TTNet / Cronet native 生成）

真机账号 SDK 走 **TTNet/Cronet**（不是 OkHttp），请求头由 native 层加签：

| Header | 生成方式 | 代码复刻 |
|---|---|---|
| `X-Gorgon` | `0x8404` 开头，基于 url+时间戳+body 的 native 签名 | `XGorgon.gorgon()`（libmetasec_ml.so base+0x2598f0 纯 Java 复刻） |
| `X-Khronos` | 秒级 Unix 时间戳 | 同 |
| `X-SS-STUB` | body 的 MD5，32 位**大写** hex | `XGorgon.ssStub()` |
| `X-SS-REQ-TICKET` | 毫秒时间戳 | 同 |
| `sdk-version` | `2` | 固定 |
| `User-Agent` | `com.luna.music/100220030 (Linux; U; Android 12; ... Cronet/TTNetVersion:...)` | 固定 |
| `x-tt-multi-sids` | `none` | 固定 |
| `x-tt-passport-csrf-token` | 首次响应 `Set-Cookie: passport_csrf_token` 回传 | 客户端维护 |

代码位置：`QishuiAppLoginClient.signedHeaders()`。

---

## 7. 上游风控：为什么纯请求不行

| 现象 | 证据 | 结论 |
|---|---|---|
| 手机号/IP 限流 | `error_code=7`、`bd-ticket-guard-key-sign-result: 3`；官方真机连续发码也中招 | 手机号/IP 维度风控，等解除/换号/换网络 |
| 纯 Java 发码恒 7，真机同网络同号码成功 | 2026-12-18 同出口 IP `XXX`：真机 `error_code=0`，纯 Java `error_code=7` | **native 签名 + badger 设备指纹是过风控的必要条件**，纯 Java 近似复刻过不了 |
| 真机登录返回 2080 | `flow=face_check`，要求抖音 App 人脸实名 | 新设备/首次注册被要求实名，服务端无法完成 |
| 出口 IP 一致性 | `curl myip.ipip.net` 与真机抓包 `x-request-ip` 均为 `XXX` | 本机与手机共用公网出口，换设备无效，需换网络出口 |

**当前实现状态**
- `QishuiAppLoginClient.sendSmsCode()`：参数已按真机对齐（明文 +86 / type=3731 / 全套公共参数）。
- `QishuiAppLoginClient.smsLogin()`：2026-12-18 修正为 XOR 加密 + 补 `user_api_need_combine`/
  `is_vcd_multi_account`，离线单测 27 项通过（含真机 XOR 样本断言）。
- **端到端仍是开放问题**：纯 Java 请求过不了 bd-ticket-guard（7）；真机虽能发码，但登录卡在
  2080 人脸实名。要拿到可用 App sessionid，需在**已实名的账号 + 真机 native 环境**下完成登录，
  或从真机导出已登录态 sessionid。

---

## 8. 真机触发登录的操作路径（UI）

1. 启动 App，登录页点「手机号登录」（`com.luna.music:id/c9d`）
2. 输入手机号，点「获取短信验证码」（`id` 见 uiautomator dump）
3. 弹「用户登录指引协议」→ 点「同意并登录」（否则不发码）
4. `send_code` 成功 → 短信到手机 → 输入 4 段验证码
5. `sms_login` 请求 → 成功拿 sessionid / 或 2080 实名风控

抓包时先挂 hook（`login_hook3.compiled.js`，hook `executePost`/`convertResponse`/
`encryptWithXor`/`putCommonParams`），再走上面 UI 流程。

---

---

## 9. 设备指纹（badger_payload_data）真相 —— 2026-12-21 决定性发现

> **推翻此前判断**：之前一直以为 `badger_payload_data` 是客户端 native so 加密生成的设备指纹，
> 试图逆向 `libbdsword.so` 白盒加密 / `libbdbadger.so` 混淆函数。今天用 Frida hook 证明：
> **它是服务端下发、客户端缓存回传的 token，客户端根本不"算"它。**

### 9.1 决定性证据（Frida 实测，2026-12-21）

清空 `dtrait_sp.xml` 的 `d_data`/`dtrait_token` 后强制首次采集，hook 结果：

```
[compare] REPORT_A  len=2536 head=XXX
[compare] REQ_PAYLOAD len=2536 head=XXX
[compare] same=true          ← sinr 请求上传的 payload == 上一次 sinr 响应下发的 BadgerReport.a
```

- `badger_payload_data` 来自 `BadgerReport.a`（sinr **响应**字段），客户端原样缓存回传。
- 生成点调用栈：`com.bytedance.badger.network.i.b(Unknown Source:154)` 内 `kotlin.mapOf` 组装表单。
- 每次 payload 长度/内容都不同（2548 / 2676 / 2536…），是**服务端动态下发**，不是本地固定算法产物。
- 客户端缓存位置：`shared_prefs/dtrait_sp.xml` 的 `d_data`（本地采集数据，1300 字节，头 `ac 00 14 00`）
  和 `dtrait_token`（`v0_` 前缀）。sinr 响应后写回。

### 9.2 sinr 请求/响应结构（hook executePost + BadgerReport 实测）

**请求表单**（`POST /passport/dtrait/sinr/`，`badger_scene=23`）：
```
badger_payload_data = <上次响应下发的 token，base64，约 2500-2700 字符>
badger_scene = 23
account_sdk_source = app
multi_login = 1
passport_support_flow = luna_b_account,...
badger_signal = <毫秒时间戳>
```

**响应对象** `com.bytedance.badger.data.BadgerReport`：
| 字段 | 值 | 含义 |
|---|---|---|
| `a` | 2500+ 字符 base64 | **新的 badger payload token**（下次请求带上） |
| `b` | 0 | 结果码 |
| `c` | true | 成功标志 |
| `d` | 2030260 | 耗时/序号 |
| `e` | "success" | 状态 |

### 9.3 关键 native/Java 符号（Frida RegisterNatives + 调用栈实证）

| 类/方法 | 作用 |
|---|---|
| `com.bytedance.badger.network.i.b(BadgerReport, f, boolean, Function6)` | 组装 sinr 表单，put `badger_payload_data` |
| `com.bytedance.badger.network.i.c/d/e/g/i/j` | 采集调度链（`periodic_first` = 首次采集） |
| `com.bytedance.badger.module.CMCollector.collectP2AndP3(ctx, "23")` | 补充采集，返回 `["E:5","E:12"]`（本环境采集受限的错误码，非指纹明文） |
| `com.bytedance.security.Sword.Sword.clientPacked([B,I)` / `WBCKPacked` | `libbdsword.so` 白盒加密（GetCryptoMethod=20）；**主动调用返回 null，需 native 初始化**；与 payload 生成无直接关系 |
| `libbdbadger.so+0x9aa18 a([B,Object):[B` | ollvm 控制流混淆壳函数，静态不可读 |

**so 静态特征**：`libbdbadger.so`(3.1MB) 无标准 AES/MD5 常量表；`libbdsword.so` 有 AES-InvSbox
（白盒表）；payload 熵 7.85-7.91、无 ECB 重复块 → 服务端强加密。

### 9.4 对"纯 Java 路线"的真正意义

- ❌ **错误方向（已证伪）**：逆向 `libbdbadger.so`/`libbdsword.so` 在客户端本地生成 payload。
  payload 是服务端产物，客户端只缓存回传，本地根本没有"加密算法"可复刻。
- ✅ **正确方向**：复刻协议状态机 —— ① 首次发一次"裸" sinr（或带初始 token）拿到服务端下发的
  `BadgerReport.a`；② 缓存该 token；③ 后续 sinr/send_code 原样带上。这才是纯 Java 可实现的。
- **仍未解**：首次"裸" sinr 需要什么最小入参才能换回合法 token（`d_data` 本地采集数据如何构造）；
  以及能否跳过 sinr 直接复用一次抓包 token 通过 send_code 风控。**这两点是下一步的真正目标**。

### 9.6 token 重放实测（2026-12-21）—— 找到真正的拦路点 `get_root_k_fail`

用真机抓到的完整 payload token（2704 字符）跑纯 Java `QishuiTokenReplayProbe`：
```
[sinr]   success=false code=-1 msg=get_root_k_fail     ← 关键！服务端要求 root key
[send_code] errorCode=7 访问太频繁                        ← 带 token 仍过不了
结论：token 单独不够，还缺一个 root key（k）
```

- `get_root_k_fail` 是决定性线索：sinr 请求除了 `badger_payload_data`，还需要一个服务端/SDK 派发的
  **root key**（疑似 `dtrait_sp.xml` 里的 `dtrait_token`，`v0_` 前缀那串；本轮被清空后未恢复）。
- root key 同样是服务端下发、设备绑定的，纯 Java 无原生环境无法合法取得 → 这是纯 Java 过风控的
  **真正硬门槛**，比 payload 本身更根本。
- `QishuiTokenReplayProbe`（src/test/java）已落盘，可复用于后续验证。
- 判断：**纯 Java 端到端发码/登录在当前风控体系下不可行**，除非能拿到合法的 root key 与设备身份
  完整绑定关系（等价于复刻整套 native 设备身份体系，成本高）。务实路径仍是真机 native 环境一次性
  完成登录并导出 sessionid。

### 9.5 本次实验踩坑记录（避免重复）

- Frida 里进程名是中文「汽水音乐」，`attach('com.luna.music')` 找不到，须 `enumerate_processes()` 按中文名匹配或按 pid。
- 反复 attach（App 已运行）抓不到采集：sinr 采集在**启动早期**，必须 `spawn` + hook + `resume`。
- UI 触发坐标（屏幕 1080×2400，截图 ViewImage 显示为 540×1200，**坐标要 ×2**）：
  登录VIP横幅 (360,1200) → 手机号登录 (540,2156) → 输入框聚焦 → `input text` → 勾协议 (110,880) → 获取验证码 (540,1080)。
- 用真号 `XXX` 反复发码会触发风控/封号，测试改用随机号（如 `XXX`）。
- uiautomator 在播放页动画下 `could not get idle state`，改用截图 + 固定坐标点击。
- 测试手机号 `XXX` 已多次发码，后续勿再用；Frida 工具链在 `%TEMP%/frida_build`
  （node_modules 曾被清空，用 `npm install frida-compile@19.1.0 frida-java-bridge@7.1.0` 恢复）。

---

## 10. root key 链路逆向（2026-12-21 下午）—— `get_root_k_fail` 真相

> 目标：攻克纯 Java 的 `get_root_k_fail`。手段：APK 全量反编译（JADX）+ Frida
> 动态 hook + 替换 payload 对照实验。**结论：`get_root_k_fail` 不是 payload token 的问题，
> 而是请求签名头绑定的设备身份与 payload 内 root key 不匹配。纯 Java 无法绕过。**

### 10.1 反编译拿到的完整算法（classes18 / classes4）

**A. `x-tt-device-dtrait` 头构造（`com.bytedance.bdinstall.dtrait`，可纯 Java 复刻）**

```
DTraitFactorHandlerImpl.x(riskType):
  basicDTrait = native getMMMapResult(factorMap, dtrait_version, 0, riskType)  // this.j / this.k
  r(b) = b + "_" + BIG_ENDIAN(uint64(currentTimeMillis/1000))
  result = dtrait_pk_version + "_" + Utils.e(r(basicDTrait), publicKey)

Utils.e(b, pkBase64):
  pub = RSAUtils.e(base64Decode(pkBase64))          // PKCS#1 → X509
  cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
  cipher.init(ENCRYPT_MODE, pub)
  return Base64(cipher.doFinal(b), NO_WRAP)         // flag=2
```
- `dtrait_pk1`=HK（dtraitHK）、`dtrait_pk2`=LK（dtraitLK），均为 **RSA-1024 公钥 PEM**（服务端下发）。
- `dtrait_token` = `v0_` + 144 字节 payload；`d_data` = 1300 字节 native 采集密文（头 `ac 00 14 00`）。
- `DTraitInfo.a()` 把 HK/LK/token/version 写回 `dtrait_sp.xml` 的 `dtrait_pk1/pk2/token/...`。
- 这台机提供 `x-tt-device-dtrait` + `x-tt-device-dtrait-token` 两个 header 给普通请求。

**B. 华为 RootKeyUtil（classes4，纯 PBKDF2，可复刻）**
```
BaseKeyUtil.h(m1,m2,m3,salt,iter=10000,exportLen=16,sha256):
  chars[i] = (byte(m1hex[i]) ^ byte(m2hex[i]) ^ byte(m3hex[i]))   as char
  key = PBKDF2(chars, salt, 10000, 128bit, HMAC-SHA256)
```
- 三段 hex 材料 XOR 作密码，salt 作盐。材料来自 TEE/系统属性，**纯 Java 拿不到合法材料**。

### 10.2 badger `badger_payload_data` 真相（修正 §9 的部分结论）

Frida hook `RequestBundle` 构造 + `ResponseBundle` 构造实测（清 `dtrait_sp.xml` 强制首次采集）：

```
SINR_URL  https://beta-luna.douyin.com/passport/dtrait/sinr/
SINR_HDR_COUNT  0                       ← badger 层不带任何业务 header
SINR_FIELD  badger_payload_data = <2752 字符密文>   ← native 现场生成
SINR_FIELD  badger_signal      = <毫秒时间戳>
SINR_FIELD  badger_scene       = 23
RESP  {"data":{"error_code":0,"description":"success"},"message":"success"}
BADGER_REPORT  code=0 full=true msg=success payloadLen=2752
```
- **首次 payload 是 native 现场生成的**（不是纯服务端 token 回传）：调用链
  `BadgerCore.getBadgerReport → v.c.b(cVar,1373956659,new i(genChallenge(...),req),2) → v.e.e(...) → payload`。
- `genChallenge(key,ts)` = `UInt.toString(v.e.c(v.c.b(v.c.a,913300809,new g((key+ts).UTF8),2),0,0,3))`
  —— native 白盒哈希（libbdsword.so）。实测 `genChallenge(403841573,1797837216923)=3771474399`。
- 首次成功采集后，服务端下发 token 缓存进 `d_data`，**后续 sinr 回传该 token**（§9 的 same=true 结论对后续请求成立）。
- sinr 的 X-Gorgon/X-Khronos 等签名头**在 native/Cronet 层注入**（hook Java addHeader 抓不到），
  `requestHeaderTag = null`（本环境开关关闭）。

### 10.3 决定性对照实验 —— 锁定 `get_root_k_fail` 根因

用真机刚生成的 payload token（2740 字符）做两组对照：

| 实验 | 请求环境 | payload | 服务端响应 |
|---|---|---|---|
| 1 | **纯 Java** `QishuiTokenReplayProbe` | 真机 token | `get_root_k_fail` + 发码 `error_code=7` |
| 2 | **真机 native**（hook 把现场 payload 替换成 stale token） | 同一 stale token | `error_code=-3 invalid_input` |

- 关键解读：**同一份 token**，在真机 native 签名环境下服务端能走到 payload 解析层（返回 -3，说明已解密、只是内容过期/无效）；
  在纯 Java 签名环境下服务端在更早的 root key 校验层就拒绝（`get_root_k_fail`）。
- ⇒ `get_root_k_fail` 校验的是**请求签名头携带的设备身份**与 payload 内 root key 的绑定关系，
  **不是 token 文本本身**。换 token、换手机号都无效。

### 10.4 最终结论（纯 Java 边界）

- ❌ **纯 Java 端到端发码/登录不可行**，硬门槛是**签名头的设备身份绑定**：
  X-Gorgon 由 native（libmetasec_ml.so）生成，其输入包含 TEE/系统属性派生的 root key，
  纯 Java 的 0x8404 复刻无法产生与 payload root key 匹配的签名身份。
- 已证伪的方向：换 token、伪造 IMEI/AndroidID/传感器/应用列表、复刻 RSA/PBKDF2 算法、
  静态注入 X-Gorgon/X-Medusa。这些都不改变服务端对签名身份的校验结果。
- ✅ **务实路径**：真机 native 环境一次性完成登录（发码+验证码）导出 App sessionid，
  插件用 sessionid 走 media_v2（见 QISHUI_APP_E2E.md）。
- 复用产物：`src/test/java/.../QishuiTokenReplayProbe.java`（对照实验）、
  `%TEMP%/frida_build/{dump_payload,sinr_body,sinr_full,swap_and_resp,cronet_hdr}.js`（本轮 hook）。

---

*文档生成：2026-12-18；设备指纹真相章节：2026-12-21；root key 链路逆向：2026-12-21 下午。*
