# 汽水音乐 · 双下载通道模式（Android / PC 可切换）

> 更新日期：2026-12-16（15:15 重大更新）
> 目的：把汽水音乐的取链下载做成**可切换的两种使用模式**——android 与 pc，
> 两者现共用同一套纯 Java `media_v2` 完整链路，由配置项切换。
>
> **当前权威口径**：经 2026-12-16 实测，PC 客户端与安卓 App 走的是**同一个 `/luna/media_v2` 取链接口**
> （PC 播放缓存里的 `video_model` 与 App 返回的 `video_model` 结构完全一致：`video_list` / `spade_a` /
> `kid` / `dy_q` 签名）。差别只在签名头与登录态：客户端用 native 动态签名头 + PC 扫码 sessionid
> （实测该 sessionid 调 media_v2 返回 `1000006` 被拒），而本项目用纯 Java `X-Gorgon` + Android App
> sessionid（短信登录，纯请求）即可拿到同一完整档位，含 lossless FLAC。**因此 android / pc / auto
> 三个模式现在共用同一套纯 Java 内核，客户端完全不用打开。**
> App sessionid 由 `QishuiAppLoginClient` 纯请求短信/密码登录获得，失效自动续期。
> **不需要 root 手机、不需要插手机、不需要 Frida、不需要扫码、不需要打开 PC 客户端。**

---

## 一、为什么两条路能共用一套内核

2026-12-16 的抓包与缓存逆向给出了决定性证据：

| 事实 | 证据 |
|---|---|
| PC 客户端取链接口与安卓相同 | 客户端 `LunaCacheV2/entries.db` 里的 `video_model` 含 `video_list` / `encrypt_info{spade_a,kid,encryption_method}` / `video_meta{quality,bitrate}` / `dy_q` 签名 URL，与 App media_v2 返回完全同构 |
| PC 扫码态不能直接用于该接口 | 从 `Network/Cookies` 提取 `sessionid=XXX`，直接调 media_v2 返回 `status_code=1000006`；而 yml 里短信登录的 App sessionid `XXX` 返回 `status_code=0` 并含 lossless 档 |
| 纯 Java 内核已覆盖 PC 客户端能下的全部内容 | `QishuiOfflineFullFlowTest` 在客户端全程关闭下，pc / android 两模式均实测：搜索→取链→下载→解密→ffprobe 全通过，免费曲与 VIP 曲都出真 FLAC |

原生 PC 客户端的动态签名仍在 native `main.node` / `metasecml.dll` 内、静态链接 BoringSSL 且符号被剥离，
Frida attach 全进程仅能抓到遥测请求（`/monitor/collect/**`），复刻成本极高且无必要——因为同一份完整档位
已能用纯 Java App 通道拿到。以下两种模式据此统一。

| 模式 | 接口 | 凭证 | 能力 | 依赖 |
|---|---|---|---|---|
| **android** | `POST /luna/media_v2` | App 端 sessionid（aid=8478） | VIP 整曲 / 无损 FLAC / 320k，全曲库 | 纯请求短信/密码登录；无手机依赖 |
| **pc** | 优先同上 `media_v2`，无 App sessionid 时回落 `/luna/h5/**` | 同上；兜底用 Web Cookie | 同上（可下无损）；兜底仅免费曲 | 客户端不用开；无手机依赖 |

---

## 二、三种模式

模式定义见 `QishuiDownloadMode`：

| 值 | 别名 | 说明 |
|---|---|---|
| `auto` | `default` | **默认**。先试 media_v2 完整曲库，失败回落 H5 免费音源 |
| `android` | `app` | media_v2 + `X-Gorgon` + App sessionid（短信/密码登录获得），可下 VIP 整曲 / 无损 FLAC |
| `pc` | — | 优先与 android 相同的 media_v2 完整链路（可下无损）；仅当未配置 App sessionid 时才回落 H5 Web Cookie 免费音源。**不再是旧版"H5/Web 模式"** |

---

## 三、切换方式

### 3.1 运行时切换（推荐，写库立即生效）

```bash
# 查询当前模式与各通道就绪状态
GET  /api/plug/qishui/downloadMode

# 切换到 PC/Web 通道
POST /api/plug/qishui/downloadMode
Content-Type: application/json
{"mode":"pc"}

# 切换到 Android App 通道
{"mode":"android"}

# 恢复自动
{"mode":"auto"}
```

查询返回示例：

```json
{
  "mode": "pc",
  "describe": "PC 通道（media_v2 完整链路，可无损；无 App 登录态时回落 H5）",
  "appSessionReady": true,
  "loginMode": "sms",
  "webLoginReady": true,
  "available": { "auto": {...}, "android": {...}, "pc": {...} }
}
```

### 3.2 配置页 / 数据库

设置项 key：`plug.qishui.download.mode`（`SetConfigEnum.PLUG_QISHUI_DOWNLOAD_MODE`）。
数据库值优先于 yml。

### 3.3 静态配置（yml）

`application-qishui.yml`：

```yaml
qishui:
  downloadMode: auto   # auto / android / pc
```

---

## 四、取链分发逻辑（核心改动）

入口 `QishuiHander.getDownloadUrl(DownloadInfo)` 现按模式分发：

```
getDownloadUrl
 ├─ mode=android → getDownloadUrlAndroid
 │    └─ buildVipDownloadUrl → media_v2(纯Java X-Gorgon) → 可下 VIP/无损
 ├─ mode=pc → getDownloadUrlPc（2026-12-16 起与安卓同内核）
 │    ├─ 有 App sessionid → buildVipDownloadUrl → media_v2（可下无损）
 │    └─ 无 App sessionid → buildH5DownloadUrl → /luna/h5/track_v2 免费曲兜底
 └─ mode=auto → getDownloadUrlAuto
      ├─ 有登录态/App session → buildVipDownloadUrl → media_v2
      └─ 失败 → getDownloadUrlPc（回落 H5 免费音源）
```

关键设计：
- **三种模式共用 media_v2 内核**：pc 模式不再走旧版"H5 为主"，有 App sessionid 时与 android 完全一致地取无损整曲；客户端无需打开。
- 所有结果统一经 `applyEffectiveBrType` 修正档位，避免「假 flac / 假 320」；试听统一用 `otherData.audition` 标记。
- App media_v2 结果标记 `source=media_v2_offline`、Web 兜底为 `web_h5`、手机取链（历史兜底）为 `app_capture`，便于排查走了哪条路。

### 4.1 模式端到端实测（客户端全程关闭，2026-12-16 15:15）

```
# pc 模式
java ... QishuiOfflineFullFlowTest 倒带 平凡之路 pc
  → [getDownloadUrlPc,648] 汽水音乐[pc]使用 media_v2 完整音源（与安卓同内核）
  → 免费曲（平凡之路）lossless 1486kbps → 真 FLAC 301.877s ✓
  → VIP 曲（倒带）lossless 997kbps → 真 FLAC 266.147s ✓
  → 脱机全流程自测全部通过

# android 模式（回归，无退化）
java ... QishuiOfflineFullFlowTest 倒带 平凡之路 android
  → [getDownloadUrlAndroid,622] 汽水音乐[android]使用 App 完整音源
  → 免费曲/VIP 曲均全流程通过
```

日志：`.tmp-luna/offline_fullflow_pc.log`、`.tmp-luna/offline_fullflow_android.log`。

---

## 五、涉及文件

新增：
- `src/main/java/com/sqmusicplus/v3/plug/qishui/enums/QishuiDownloadMode.java` —— 模式枚举与解析
- `src/test/java/com/sqmusicplus/v3/plug/qishui/QishuiDownloadModeTest.java` —— 24 项纯逻辑自测
- `src/test/java/com/sqmusicplus/v3/plug/qishui/QishuiPcModeProbe.java` —— PC 模式真实取链探针

修改：
- `QishuiConfig` —— `downloadMode` 字段 + `downloadMode()`（DB 优先解析）
- `SetConfigEnum` —— `PLUG_QISHUI_DOWNLOAD_MODE`
- `QishuiHander` —— `getDownloadUrl` 按模式分发 + 3 个通道方法 + `getDownloadModeStatus` / `setDownloadMode`；
  Web 结果补 `source=web_h5`
- `PlugController` —— `GET/POST /api/plug/qishui/downloadMode`
- `application-qishui.yml` —— `downloadMode: auto`

---

## 六、验证结果

### 6.1 纯逻辑自测（不依赖网络）

```
java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiDownloadModeTest
```

结果：**通过 24 / 失败 0**。覆盖模式解析（含别名/大小写/非法值）、DB 优先于 yml、状态输出结构、
android 模式缺凭证时短路报错且不发网络请求。

### 6.2 PC 模式真实取链探针

```
java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiPcModeProbe [免费曲关键词]
```

实测（关键词「仙剑奇侠志」）：

```
当前生效模式=pc，Web 登录=true
命中曲目：id=7659315262824351760 name=仙剑奇侠志(《仙剑奇侠传》31周年主题曲)
汽水音乐[pc]使用 Web 音源 ... quality=highest，audition=false
PC 通道取链成功：source=web_h5 audition=false quality=highest
URL 前缀=https://v5-se-ex-mc-luna.douyinvod.com/...
```

即 PC 模式确实通过 `/luna/h5/search/track` + Web 通道拿到**整曲**（非试听）、最高档音源，全程无手机 / Frida / App sessionid。

---

## 七、附录：PC 客户端抓包尝试记录

- 安装包：`D:\Temp\SodaMusic-v2.1.0-win32_x64.exe`（官方 NSIS，96MB）
- 安装目录：`D:\Temp\SodaMusic\Soda Music\2.1.0\`（便于后续删除）
- asar 解包：`D:\Temp\asar_extract\{main,app,login,captcha}`（自写 `extract.py`）
- 抓包脚本：`D:\Temp\pc_rev\capture.py`，日志 `mitm*.out`
- 关键判断：
  - `main-80a97f22.js` 里出现 AWS SigV4 实现（`signatureCache` / `HMAC-SHA256` / `X-Date` / `X-Content-Sha256`），
    但无 `X-Helios` / `X-Medusa` / `media_v2` 明文——签名主体在 native；
  - `resources/app.asar.unpacked/` 下有 `main.node`、`entry.node`、`device.node`、`metasecml.dll`；
  - `aid=386088`、`device_platform=pc`（`shell_config.json`）；
- 数据目录：曾备份 `AppData\Roaming\SodaMusic.bak.*` 并恢复，仍无法稳定启动到登录界面，故未能触发扫码登录。
  用户此前要求「需要扫码登录请提示」——本次因客户端起不来未到扫码环节，未打扰用户扫码。
