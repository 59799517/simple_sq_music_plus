# 汽水音乐：搜索 → App 取链 → 下载 → 解密 全链路实测记录

> 日期：2026-12-15；口径修订：2026-12-18（以**当前能力**为准，早期需手机的过程只作历史记录）
>
> ## 当前能力（先看这里，别被下面的历史章节绕晕）
>
> - **App 端登录只支持短信验证码**：账号密码登录经真机实测对 aid=8478 恒返回
>   `error_code=16 该应用无权限`，App 未开放，相关代码已删除；也**没有自动续期**。
>   App 端 sessionid 由 `QishuiAppLoginClient` 纯 HTTP 请求登录获得，成功后写入
>   `plug.qishui.app.sessionid`。
> - **纯请求登录有风控限制**：`send_code`/`sms_login` 参数已按真机抓包对齐（见第十三节、
>   完整协议见 `QISHUI_LOGIN_PROTOCOL.md`），但上游 bd-ticket-guard 依赖 native 签名 +
>   badger 设备指纹，纯 Java 请求会被 `error_code=7` 拦截；真机 2026-12-18 发码成功
>   （`error_code=0`），但登录触发 `error_code=2080` 要求抖音 App 人脸实名。
> - 取链由 `QishuiMediaV2Client` 在 PC 上纯 Java 计算 `X-Gorgon / X-Khronos / X-SS-STUB`，
>   直接 `POST /luna/media_v2` 拿整曲；下载 + `QishuiSpadeDecryptor` + `QishuiAudioDecryptor`
>   全部脱机完成。只要音源返回 `lossless`，免费曲和 VIP 曲都能拿到真 FLAC；320k MP3 本地转码。
> - Web Cookie 只用于 `/luna/h5/search/*` 搜索与 H5 详情；**不能用 Web sessionid 调 `media_v2`**
>   （会返回 `1000006`）。两者用途不同，不要混。
> - 下文第一～九节是 2026-12-15 的**逆向与历史实现记录**，其中「必须 root 手机 / Frida hook /
>   深链播放 / 手机侧捕获」的描述**已经过时，不是运行前提**；root 手机 + Frida 现在只作为
>   算法溯源资料和极端兜底。当前实现见第十节（脱机取链）、第十三节（纯请求登录）；
>   完整登录协议与真机抓包见 `QISHUI_LOGIN_PROTOCOL.md`。第十五节（自动续期）已废止，
>   其依赖的账号密码登录不存在，请忽略。

> 历史环境（仅用于理解下文实验样本）：Redmi K30 Pro（lmi），Android 12，serial `XXX`，Magisk root；
> `com.luna.music` 22.0.0（version_code `100220030`，aid `8478`）；账号XXX（uid `XXX`）。
> 结论：取链/解密链路**已走通且脱机**；登录链路参数已按真机对齐，但受上游风控限制（见开头）。

---

## 一、全链路总览

| 步骤 | 通道 | 关键产物 |
| --- | --- | --- |
| 1. 搜索 | `POST https://api.qishui.com/luna/h5/search/track?device_platform=web`（Web 登录态 Cookie） | `result_groups[].data[].entity.track.id` |
| 2. 取链 | 手机端 App `POST https://beta-luna.douyin.com/luna/media_v2?...`（需 App 内请求上下文/签名头，外部重放返回 0 字节） | `track.player_info.video_model.video_list[]`：`main_url`、`video_meta`、`encrypt_info{encrypt,kid,spade_a,encryption_method}` |
| 3. 手机侧自动捕获 | Frida hook `TrackPlayable.getPlayerInfo()` / `PlayerInfo.getVideoModelString()` + 深链 `luna://luna.com/playing?track_id=<id>` | 完整 `video_model` JSON |
| 4. 下载 | 直链 `https://v5-*.douyinvod.com/.../video/tos/cn/...` | 加密的 MP4/M4A 密文 |
| 5. 解密 | `QishuiSpadeDecryptor.extractKey(spade_a)` → `QishuiAudioDecryptor.decryptFile(...)` | 裸 `.flac` 或回填后的 `.m4a` |

---

## 二、搜索接口（h5 通道）

**请求**

```http
POST /luna/h5/search/track?device_platform=web HTTP/1.1
Host: api.qishui.com
User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64)
Content-Type: application/json
Cookie: <qishui-session.txt 中的 Web 登录 Cookie（sessionid=XXX）>
```

```json
{"q":"晴天","cursor":"0","search_id":"","search_method":"track","from_search_id":"","search_scene":""}
```

**响应**：HTTP 200，约 110KB；曲目位于 `result_groups[].data[].entity.track`（含 `id/name/artists/duration/only_vip_playable...`）。

- 实测命中：《晴天》`7402972976926672911`、《倒带》`6696408449359562754`。
- **三个条件缺一不可**：必须 `POST`、query 必须带 `device_platform=web`、必须带登录 Cookie；否则分别 404 / `empty_search` / `1000016 登录状态已失效`。

---

## 三、App 取链（`/luna/media_v2`）

### 3.1 为什么早期外部重放失败（历史问题，现已解决）

用相同 URL + body、无论带 Web Cookie 还是 App Cookie、无论精简头还是全量头、甚至去掉 `bd-ticket-guard-*` 重放，均返回 **HTTP 200 + 0 字节**（`.tmp-luna/cap2/replay*.bin`）。这是**历史现象**：当时重放的是过期签名，且未带 App 端 sessionid。后来在第十节复刻了 `X-Gorgon`（0x8404）并从 App 拿到 sessionid，现在 PC 纯 Java 直接请求即可成功；下面这些头只是说明当年观察到 App 自带的风控上下文，不是现在必须手工拼的头。

### 3.2 请求（手机 App 实际发出）

```http
POST /luna/media_v2?device_platform=android&os=android&ssmix=a&_rticket=<ts>&cdid=XXX&channel=xiaomi_8478_64&aid=8478&app_name=luna&version_code=100220030&version_name=22.0.0&...&device_type=Redmi%20K30%20Pro&os_version=12&ac=wifi&device_id=XXX&iid=XXX&klink_egdi=... HTTP/1.1
Host: beta-luna.douyin.com
Content-Type: application/json; charset=UTF-8
Cookie: <App 登录 Cookie，含 sessionid=XXX>
```

请求体（深链单曲播放，115 字节）：

```json
{"media":[{"id":"6704970602068838402","type":"track"}],"scene":"load_guide_user_track_list","limited_free_scene":2}
```

### 3.3 响应关键结构

顶层即一个 `TrackPlayable` 风格对象（`.tmp-luna/cap2/gson_0.json` 样本，34KB）：

```
{
  "has_effectively_consumed": false,
  "limited_free_info": {...},
  "request_id": "...", "request_type": "...",
  "track": {
    "id": "6696408449359562754", "name": "倒带", "duration": 266147,
    "vid": "v10ad6g50000cji96gbc77u57fqoljgg",
    "only_vip_playable": true, "only_vip_download": true,
    "bit_rates": [...],
    "player_info": {
      "media_id": "...", "expire_at": ...,
      "url_player_info": "https://vod-luna.douyin.com/?Action=GetPlayInfo&...X-Amz-Signature=...",
      "video_model": "<JSON 字符串，需二次 JSON.parse>",
      "video_model_type": 1
    }
  }
}
```

`video_model` 解析后：

```
{
  "status": 0, "video_id": "v10ad6g50000cji96gbc77u57fqoljgg",
  "video_duration": 266.147, "url_expire": ..., "fallback_api": ...,
  "video_list": [
    {
      "main_url": "https://v5-ex-luna.douyinvod.com/<token>/<expire>/video/tos/cn/tos-cn-ve-2774/...?...",
      "backup_url": ["..."],
      "video_meta": {"quality":"lossless","vtype":"mp4","bitrate":997446,"codec_type":"flac","size":33183417,"real_bitrate":997446,"audio_sample_rate":"44100"},
      "encrypt_info": {"encrypt":true,"kid":"64e493526c39fc8169ecc53b005f9aca","spade_a":"krwc+2WMLtxXpSvuZKQo3VOTKulTuRroU5ID7lGnHfZQuxiSkg==","encryption_method":"cenc-aes-ctr"}
    }
  ]
}
```

### 3.4 《倒带》（VIP 曲）档位实测（7 档，全部 `encrypt=true`）

| quality | bitrate(bps) | size(bytes) | vtype/codec | kid | spade_a |
| --- | --- | --- | --- | --- | --- |
| highest | 260207 | 8,656,689 | m4a/aac | 64e493526c39fcda121d6f5a00ad076a | `rLwi92+MFvVduhT9aYYl+myzFc9atyfNW4Qn/W6BIfpygDqLiw==` |
| spatial | 324220 | 10,786,336 | m4a/aac | 64e493416c39fc53bf58ace10010ad6b | `o7wt+le0LPlhghvFUIoe91C7GMJijyzEVpQa2FSVBOhKrwKcnA==` |
| spatial | 321457 | 10,694,393 | m4a/aac | 同上 | 同上 |
| hi_res | 320905 | 10,676,478 | m4a/aac | 同上 | 同上 |
| lossless | 997446 | 33,183,417 | mp4/flac | 64e493526c39fc8169ecc53b005f9aca | `krwc+2WMLtxXpSvuZKQo3VOTKulTuRroU5ID7lGnHfZQuxiSkg==` |
| higher | 132185 | 4,397,600 | m4a/aac | 64e493526c39fc012c88ff0100329efa | `k7wd9Fe/GcVQuRrDYIsswmeKKMR4uTH2Tb8FxEy5MsNPjwe5uQ==` |
| medium | 68173 | 2,268,032 | m4a/aac | 64e493526c39fce5a842e02d00e3c2fa | `oLwu8lO0H/1XhhjPZbIpzFSALcpnhy77ULEA/nuwNuJ4njCfnw==` |

> 同一首歌各档 `kid/spade_a` 不同（部分 spatial/hi_res 共用）；`main_url` 每档独立签名且带过期时间，必须现取现用。

### 3.5 手机侧自动捕获（Frida，历史方案 / 非必需）

> 以下只在复现早期逆向过程或纯 Java 通道彻底不可用时才需要；当前默认路径无需手机、无需 Frida，见第十、十三节。

- 附加方式：`adb forward tcp:27042 tcp:27042` → Frida remote `127.0.0.1:27042` 附加进程「汽水音乐」（frida-server 进程 `fs-luna`）。
- 有效 hook（`src/test/resources/qishui/capture_tp.compiled.js`）：
  - `com.luna.common.arch.db.entity.PlayerInfo.getVideoModelString()` / `setVideoModelString(String)` — 直接取 `video_model` 原文；
  - `com.luna.common.arch.playable.TrackPlayable.getPlayerInfo()` — 同时取到 `trackId/name/mediaId/expireAt/urlPlayerInfo`，用于按目标曲目精确匹配。
- 触发：`adb shell am start -a android.intent.action.VIEW -d 'luna://luna.com/playing?track_id=<id>'`。
- 说明：单曲深链播放结果**只留在内存**，不会写 `recent_played_<uid>.db` 的 `cached_playable`（该表只记录推荐队列预取项）；这是当年采用 Frida hook 的原因。现在由 `XGorgon` 复刻签名后，实时取链走纯 Java 请求，不需要 hook。

---

## 四、下载

- 直链形态：`https://v5-ex-luna.douyinvod.com/<32hex>/<expireToken>/video/tos/cn/tos-cn-ve-2774/<fileId>/?a=8478&ch=0&cr=3&...`（约 450+ 字符）。
- 请求：普通 GET（`User-Agent: Mozilla/5.0 (Linux; Android 12)`），响应 `HTTP 200`，`content-type: audio/mp4` 或 `video/mp4`，无需再带 Cookie。
- `Range: bytes=0-1023` 探测返回 `206`，`content-range: bytes 0-1023/<video_meta.size>`，长度与 `video_meta.size` 一致。
- 实测下载耗时：33MB 无损约 3.5s；4.7MB spatial 约 1.8s。

---

## 五、加解密

### 5.1 字段口径

- `encrypt_info.encrypt = true`
- `encrypt_info.encryption_method = "cenc-aes-ctr"`（MP4 CENC，AES-128-CTR，逐样本）
- `encrypt_info.kid`：密钥标识（示例 `64e493526c39fc8169ecc53b005f9aca`）
- `encrypt_info.spade_a`：base64 的密钥包裹串，解出 32 位 hex 的 AES-128 密钥

### 5.2 `spade_a` → AES 密钥算法（`QishuiSpadeDecryptor.extractKey`）

1. `data = base64(spade_a)`（MIME 解码，忽略非法字符）
2. `paddingLength = (data[0] ^ data[1] ^ data[2]) - 48`
3. 取 `inner = data[1 .. len(data)-paddingLength)`
4. 内层还原（`decryptSpadeInner`）：
   - 前缀拼接 magic `[0xFA, 0x55]` 得 `buffer = magic || inner`
   - 对每个 `i`：`result[i] = ((inner[i] ^ buffer[i]) - bitCount(i) - 21) mod 255`
5. `skip = decodeBase36(result[0])`（'0'-'9'→0-9，'a'-'z'→10-35）
6. `end = 1 + (len(data) - paddingLength - 2) - skip`
7. 密钥 = `result[1 .. end)` 的 ASCII 字符串（32 位 hex）

**实例 1：《倒带》lossless**

| 步骤 | 值 |
| --- | --- |
| spade_a | `krwc+2WMLtxXpSvuZKQo3VOTKulTuRroU5ID7lGnHfZQuxiSkg==`（52 字符） |
| base64 解码（37 字节） | `92bc1cfb658c2edc57a52bee64a428dd53932ae953b91ae8539203ee51a71df650bb189292` |
| paddingLength | `(0x92^0xbc^0x1c)-48 = 2` |
| inner（34 字节） | 去掉首字节与尾部 2 字节 padding |
| 还原后 tmp[0] | `49`（字符 `'1'`）→ `skip=1` |
| end | `1 + (37-2-2) - 1 = 33` |
| **AES-128 key (hex)** | **`31ba49ace4734ab8bca9190c8d913837`** |

**实例 2：《晴天》spatial-324k**

| 步骤 | 值 |
| --- | --- |
| spade_a | `kLwe8E65CfdHjjryRr08w3OOC/J3ojzscKs6+kSEC82LisN4eA==` |
| base64 解码（37 字节） | `90bc1ef04eb909f7478e3af246bd3cc3738e0bf277a23cec70ab3afa44840bcd8b8ac37878` |
| paddingLength / skip | 2 / 1 |
| **AES-128 key (hex)** | **`5693076cfed8bf67aed9363029ef60f1`** |

**实例 3：《流沙》highest（早期样本）**

- spade_a `o7wt+lW1HPxRtB74UbAf4FWZLtNVry/kY6or5Xu0MM5/gTeHhw==` → key `b0a922528571681cd3ceb33707792a59`

### 5.3 MP4 密文 → 明文音频（`QishuiAudioDecryptor.decrypt`）

1. 解析 ISO BMFF Box：`moov → trak → mdia → minf → stbl`，读取 `stsz`（每样本字节数）与 `senc`（样本加密信息，含每样本 8/16 字节 IV）。
2. 遍历所有样本，按偏移定位密文，用 `AES/CTR/NoPadding` + 上述 16 字节 key + 样本 IV 解密（逐样本重置计数器）。
3. 输出分支：
   - `stsd` 中含 `dfLa`（FLAC-in-MP4）：提取裸 FLAC 流，输出 `.flac`；
   - 否则把解密后的样本原地回填 `mdat`，并将 `enca` 改回 `mp4a`，输出 `.m4a`。

**实例结果**

| 曲目 | 档位 | 密文字节 | 解密输出 | 样本数 | AES key |
| --- | --- | --- | --- | --- | --- |
| 倒带 | lossless (flac/mp4) | 33,183,417 | `.flac` 33,151,533 字节 | 2548 | `31ba49ace4734ab8bca9190c8d913837` |
| 晴天 | spatial 324k (aac/m4a) | 4,678,614 | `.m4a` | 4972 | `5693076cfed8bf67aed9363029ef60f1` |

### 5.4 ffprobe 校验

**《倒带》lossless 解密后 FLAC：**

```
codec_name=flac, sample_rate=44100, channels=2
format_name=flac
duration=266.146667
bit_rate=996489
```

另用 `ffmpeg -af volumedetect`：`mean_volume: -11.3 dB`、`max_volume: 0.0 dB`，为正常整曲音频（非静音/噪声）。

**《晴天》spatial 324k 解密后 M4A：**

```
codec_name=aac, sample_rate=44100, channels=2
format_name=mov,mp4,m4a,3gp,3g2,mj2
duration=115.402993
bit_rate=324332
```

---

## 六、端到端自动测试（一条命令跑完）

测试类：`src/test/java/com/sqmusicplus/v3/plug/qishui/QishuiEndToEndTest.java`
手机驱动：`src/test/resources/qishui/phone_capture.py` + `capture_tp.compiled.js`

```bash
cd /d/code/simple_sq_musuc_plus
java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiEndToEndTest 倒带
```

流程：h5 搜索 → 启动/附加 Frida → 深链播放 → 捕获 `video_model` → 选无损/最高档 → 下载 → 解密 → ffprobe → 写 `target/qs-e2e/e2e-report.json`（以及 `cipher_*` / `decoded_*` 产物）。

实测输出（2026-12-15）：

- `倒带`：lossless 33,183,417 字节 → `decoded_6696408449359562754_lossless.flac`，266.146667s / 996489bps。
- `晴天`：spatial-324k 4,678,614 字节 → `decoded_7402972976926672911_spatial.m4a`，115.403s / 324332bps。

---

## 七、相关代码与产物位置

| 文件 | 作用 |
| --- | --- |
| `src/main/java/.../util/QishuiSpadeDecryptor.java` | `spade_a` → hex key |
| `src/main/java/.../util/QishuiAudioDecryptor.java` | MP4 Box 解析 + CENC-AES-CTR 解密，输出 flac/m4a |
| `src/main/java/.../util/QishuiAppChainExtractor.java` | root 手机导出 `recent_played_<uid>.db`，SQLite 读 `cached_playable`（队列预取曲目） |
| `src/test/java/.../QishuiEndToEndTest.java` | 搜索→取链→下载→解密 端到端测试（本次新增） |
| `src/test/java/.../util/QishuiAppDecryptTest.java` | 单文件解密测试（输入密文 + spade_a + 输出路径） |
| `src/test/resources/qishui/phone_capture.py` | adb + Frida 自动取链驱动 |
| `src/test/resources/qishui/capture_tp.compiled.js` | Frida hook 脚本（PlayerInfo / TrackPlayable） |
| `target/qs-e2e/` | 端到端产物：密文、解密音频、e2e-report.json |
| `.tmp-luna/cap2/` | 早期抓包样本（gson_0.json、media_v2 URL/body、无损档下载等） |

---

## 八、踩过的坑与边界

1. **旧 PC/H5 通道只给试听**：VIP 曲走 `/luna/h5/track_v2` 返回的是副歌试听（`preview/audition_info`）；整曲与无损只有 App 通道的 `/luna/media_v2` 下发。
2. **`/luna/media_v2` 外部重放恒 0 字节（历史问题）**：当时是过期签名 + 缺 App sessionid；现已用 `XGorgon` 复刻签名 + 短信登录拿到 App sessionid 解决，PC 直接请求即可成功。
3. **单曲深链不落 `cached_playable`（历史问题）**：`cached_playable` 仅存队列预取内容；当年需用 Frida hook 实时取，现在走纯 Java `media_v2` 请求，不再依赖深链。
4. **adb 二进制导出被改字节**：`adb exec-out su -c cat` 在 Windows 下曾导致 md5 与手机端不一致，使 SQLite 报 `database disk image is malformed`；改为「设备内 `su -c cp` 到 `/sdcard` → `adb pull`」后 md5 一致、库可正常打开（`QishuiAppChainExtractor.pullFile` 已修）。
5. **`playableJson` 里 `video_model` 是嵌套 JSON 字符串**：解析时需二次 `JSON.parse`（`QishuiAppChainExtractor.findVideoList` 已修）。
6. **直链时效**：`main_url` 带签名 token/过期时间（`expire_at` / `url_expire`），拿到后需立即下载；过期需重新让 App 取链。
7. **档位可用性逐曲不同**：如《倒带》提供 lossless（flac/mp4，33MB）、《晴天》免费曲最高 spatial-324k（m4a）；选择逻辑应优先 lossless，否则取最高 bitrate。
8. **Frida 环境（仅历史兜底）**：需 `frida-server` 在手机运行且 `adb forward tcp:27042 tcp:27042`；Python 用 `/d/SDK/apkpj/frida/venv/Scripts/python.exe`（frida 17.18）。若 App 被 force-stop 需先拉起（驱动脚本会自动 `monkey` 启动）。当前默认实现不需要这些。
9. 手机原全局代理 `127.0.0.1:8080` 已清除（`settings put global http_proxy :0`），避免 App 联网失败。

---

## 九、VIP 整曲取链已集成到插件生产代码（2026-12-15，历史阶段）

> 本节描述的是「手机 App 取链兜底」阶段的实现，已被第十节（纯 Java 脱机取链）+ 第十三节（纯请求登录）取代。
> 代码 `QishuiAppCapture` 仅作为兜底保留，默认不启用。

### 结论（当时的状态）

- 免费曲（`only_vip_playable` 缺失/false）：`/luna/h5/track_v2`（Web Cookie + `device_platform=web`）就返回整曲明文 m4a，**PC 全流程可脱离手机**。
- VIP 专享曲（`only_vip_playable=true`）：h5 只给试听片段（《倒带》30.047s / 全曲 266s；《平凡之路》60.011s / 全曲 302s），整曲/无损只在 App 通道。
- 当时插件下载 VIP 曲走「手机 App 取链」兜底：`QishuiHander.getDownloadUrl` → h5 发现 `audition=true` → `QishuiAppCapture`（adb + Frida + 深链播放）拿完整 `video_model` → 选 lossless/highest → 下载 + 解密。**现在这条已降级为兜底**；默认走 `media_v2` 纯 Java 通道。
- 账号「XXX」当前有 `free_vip` 权益（`membership.is_membership=true`，到期 2026-12-16 07:32 左右），`commerce_info` 含「会员曲库，10首/天下载额度，畅听双端」。

### 新增/改动代码

| 文件 | 说明 |
| --- | --- |
| `src/main/java/.../util/QishuiAppCapture.java` | 手机取链：释放内置脚本、执行 `phone_capture.py`、解析 `video_list[]`、按档位挑流（lossless/medium/higher/highest）、成功缓存 5 分钟、失败负缓存 60 秒 |
| `src/main/java/.../hander/QishuiHander.java` | `buildVipDownloadUrl`：h5 结果 `audition=true` 或为空时调用 `buildAppCaptureDownloadUrl`；返回 `otherData` 含 `source=app_capture`、`encrypted=true`、`playAuth=spade_a`、`kid`、`quality`、`bitrate`、`size`、`audition=false`、`effectiveBrTypeId` |
| `src/main/java/.../config/QishuiConfig.java` + `application-qishui.yml` | 新增 `phoneCaptureEnabled` / `adbPath` / `adbSerial` / `fridaPython` / `phoneCaptureTimeoutSeconds`（默认已填本机 adb 与 frida venv 路径） |
| `src/main/resources/qishui/` | 主代码资源：`phone_capture.py`、`capture_tp.compiled.js`、`capture_tp.js`（运行时释放到 `<tmp>/qishui-phone-capture/`） |
| `src/test/java/.../QishuiVipDownloadTest.java` | 走生产入口 `QishuiHander.getDownloadUrl`（请求 `qishui_flac_2000`）的 VIP 端到端测试，报告写 `target/qs-vip/vip-report.json` |

### 复现

```bash
cd /d/code/simple_sq_musuc_plus
java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiVipDownloadTest 倒带
# 或
java -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiVipDownloadTest 平凡之路
```

历史前提（该复现命令仅用于复现旧方案）：手机已连接且 root、汽水 App 已登录、frida-server 正在运行（`fs-luna`，127.0.0.1:27042）；驱动会自动 `adb forward`，App 未运行时会自动 `monkey` 拉起。**当前默认复现请用 `QishuiOfflineFullFlowTest`，不需要手机。**

### 实测结果（2026-12-15，生产代码路径）

| 曲目 | trackId | h5 试听 | App 取链档位 | 密文 | 解密产物 | ffprobe |
| --- | --- | --- | --- | --- | --- | --- |
| 倒带（VIP） | `6696408449359562754` | 30.047s | lossless 997kbps / 32,405KB | 33,183,417 B | `decoded_6696408449359562754_lossless.flac` | 266.146667s / 996489bps / flac 44.1kHz 双声道 / 2548 samples |
| 平凡之路（VIP） | `7274551160596498486` | 60.011s | lossless 879kbps / 32,442KB | 33,221,023 B | `decoded_7274551160596498486_lossless.flac` | 302.119637s / 878709bps / flac 44.1kHz 双声道 / 2892 samples |

两首均满足：`source=app_capture`、`audition=false`、`encrypted=true`，解密后时长与整曲一致（误差 < 1s），远大于 h5 试听片段。产物在 `target/qs-vip/`。

### 注意

- 手机取链靠「深链触发 App 播放」，需要 App 在前台能响应深链；每次取链约 10~25 秒（超时 45 秒）。
- `main_url` 带签名有效期，捕获结果缓存 5 分钟；过期后重新取链即可。
- 没有手机/未装 frida 时：`phoneCaptureEnabled=true` 会在 1 次失败后负缓存 60 秒并回落 h5 试听（记 WARN），不影响免费曲。

---

## 十、Native 签名 `X-Gorgon`（0x8404）逆向还原与纯 Java 脱机取链（2026-12-15）

### 10.1 结论

- **已完全脱离手机**：VIP 曲目（《倒带》《平凡之路》等）现在由插件内**纯 Java** 计算 `X-Gorgon` / `X-Khronos` / `X-SS-STUB`，直接 `POST https://beta-luna.douyin.com/luna/media_v2` 拿回完整 `video_model`（含 `lossless` FLAC 档），下载 + 解密全流程在 PC 完成；不再需要 adb / Frida / 深链播放。
- 此前「外部重放恒 200 + 0 字节」的真正原因不是风控不可绕过，而是：
  1. 重放的是**过期签名**（`X-Gorgon` 内嵌秒级时间戳，`X-Khronos` 必须与其一致且新鲜）；
  2. `media_v2` 只认 **Android App 端 sessionid**（aid=8478）；用 Web/PC 扫码登录的 sessionid 会返回 `1000006 ERR_REQUEST_FORBIDDEN`，需在 `qishui.appSessionid` 配置 App 端 sessionid。**该 sessionid 由 `QishuiAppLoginClient` 纯请求短信验证码登录获得（受风控限制，见第十三节），或从已登录真机导出。**
- 只要 `appSessionid` 有效（sid_guard 约 60 天），纯 Java 即可脱机取链；失效后需重新走短信登录（无自动续期；账号密码登录不存在）。手机 Frida 取链只作为兜底路径。

### 10.2 `libmetasec_ml.so` 逆向证据

- 加密主体位于 `libmetasec_ml.so` 基址 `+0x2598f0`（Stalker 基本块追踪 `memcpy n=12 → memcpy n=52` 窗口内，KSA/PRGA 循环 256/20 次、handle 循环 26 次；`0x259974` 写常量 `0x6c47164a`，`0x259ac4` 处从 `x29-0x18` 读到 8 字节 key）。
- 真机 `key_dump`（Frida hook `base+0x259ac4`）拿到实际 key `4a 04 16 29 47 6c 05 40`，对应输出 `8404402904053d74120583a84588dd44f5ac7934c307fb479ae8`。
- 纯 Python 复现脚本：`.tmp-luna/gorgon_pure.py`；Java 实现：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/XGorgon.java`。两者对 12 组真机/抓包样本（表头 `40290405`、`c00d0405`、`000e0405`、`60b40405`、`c00c0405`、`c07c0001`）及看雪 TikTok 样本逐字节一致。

### 10.3 算法（26 字节，hex 编码后 52 字符）

```
raw26 = 84 04 H2 H3 H4 H5 || handle( PRGA_ksa( in20 ) )
in20  = MD5(query_string)[0:4]
      || (body 非空 ? MD5(body)[0:4] : 00 00 00 00)
      || 00 00 00 00
      || 00 05 0a 04            (本 App 22.0.0 版本常量；TikTok 为 00 05 00 05 字节序样本 20 05 00 05)
      || timestamp(秒, 大端 4B)
key8  = 4a H4 16 H3 47 6c H5 H2     (本 App 固定头 84 04 40 29 04 05 → key=4a041629476c0540)
KSA   : S=0..255; j=0; for i in 0..255 { j=(j+S[i]+key[i&7])&0xff; S[i]=S[j]; }   // 单边写回，非 swap
PRGA  : i=0; j=0; for each byte { i=(i+1)&0xff; j=(j+S[i])&0xff; t=S[j]; S[i]=t; out^=S[(t+t)&0xff]; }
handle: for i in 0..19 { x=nibbleSwap(b[i]); y=b[(i+1)%20]; c=x^y; d=rbit8(c); e=d^20; b[i]=~e; }  // 原位更新
```

- 头部 `H2/H3` 来自 native 侧指针/状态，但 key 由头部字节自洽推导，故纯 Java 可固定 `84 04 40 29 04 05`。
- 请求头：
  - `X-Gorgon`: 上述 52 位 hex
  - `X-Khronos`: 秒级时间戳（与签名内一致）
  - `X-SS-STUB`: `MD5(body).hex().toUpperCase()`（无 body 为空/不传）
- 实测 `media_v2` 最小可用 query：`device_platform=android&os=android&ssmix=a&_rticket=<ms>&aid=8478&app_name=luna&version_code=100220030&version_name=22.0.0&manifest_version_code=100220030&update_version_code=100220030`，body 为 `{"media":[{"id":"<trackId>","type":"track"}],"scene":"load_guide_user_track_list","limited_free_scene":2}`，Cookie 仅 `sessionid=<App sessionid>` 即可。

### 10.4 生产代码接入

| 文件 | 说明 |
| --- | --- |
| `src/main/java/.../util/XGorgon.java` | 纯 Java X-Gorgon / X-SS-STUB 实现（MD5 + 变种 RC4 + handle） |
| `src/main/java/.../util/QishuiMediaV2Client.java` | 纯 Java 请求 `POST /luna/media_v2`，解析 `player_info.video_model`（输出结构与 `QishuiAppCapture.captureTrack` 一致） |
| `src/main/java/.../hander/QishuiHander.java` | `buildVipDownloadUrl` 在 H5 只拿到试听时，先走 `buildOfflineMediaV2DownloadUrl`（`source=media_v2_offline`），失败才回退手机 `QishuiAppCapture`（`source=app_capture`） |
| `src/main/java/.../config/QishuiConfig.java` + `application-qishui.yml` | 新增 `qishui.appSessionid`（App 端 sessionid） |
| `src/main/java/.../base/enums/SetConfigEnum.java` | 新增 `PLUG_QISHUI_APP_SESSIONID`（DB 配置兜底） |
| `src/test/java/.../QishuiVipDownloadTest.java` | 允许 `source=media_v2_offline` 或 `app_capture` |

### 10.5 实测（纯 Java 脱机，禁用 adb）

```bash
java -Dadb.path=/nonexistent/adb -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiVipDownloadTest 平凡之路
```

| 曲目 | trackId | 取链耗时 | source | 档位 | 密文 | 解密产物 | ffprobe |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 倒带（VIP） | `6696408449359562754` | 929ms | `media_v2_offline` | lossless flac 997kbps | 33,183,417 B | `decoded_6696408449359562754_lossless.flac` | 266.146667s / 996489bps / flac 44.1kHz 双声道 / 2548 samples |
| 平凡之路（VIP） | `7274551160596498486` | 777ms | `media_v2_offline` | lossless flac 879kbps | 33,221,023 B | `decoded_7274551160596498486_lossless.flac` | 302.119637s / 878709bps / flac 44.1kHz 双声道 / 2892 samples |

- 两次均未触发 adb / Frida（`source=media_v2_offline`，adb 路径故意设为不存在仍成功）。
- App 端 sessionid 失效或未配置时：日志会提示 `1000006 ERR_REQUEST_FORBIDDEN`。**正确做法是走纯请求短信验证码登录（第十三节）**；汽水 App 未开放密码登录（`error_code=16`，已删除），也无自动续期。只有确实有 root 手机时可走历史兜底 `QishuiAppCapture`。

---

## 十一、纯 Java 脱机「搜索 → 下载」全流程自测（2026-12-15）

### 11.1 逆向产出与当前运行态的分工

- **反编译 APK / native 逆向**只用于**研究阶段**产出协议能力：`libmetasec_ml.so` 的 `X-Gorgon` 变种 RC4 算法、`media_v2` 请求体/query、`spade_a` → AES-128 密钥 → CENC-AES-CTR 解密（`XGorgon.java` / `QishuiMediaV2Client.java` / `QishuiAudioDecryptor.java`）。这些能力已经固化为纯 Java 代码，**运行时不再需要手机或 Frida**。
- **登录态获取方式（当前）**：Web Cookie 用于 `/luna/h5/search/*` 搜索；Android App 端 sessionid（`qishui.appSessionid`，aid=8478）用于 `media_v2`，由**纯请求短信验证码登录**获得（第十三节，完整协议见 `QISHUI_LOGIN_PROTOCOL.md`）。
- **手机真机 + Frida** 只作为算法溯源资料和极端兜底，日常不需要连接手机：搜索、取链、VIP 无损解密、落盘、写标签全部在 PC 完成。

### 11.2 本次补齐的健壮性改动

| 文件 | 改动 |
| --- | --- |
| `src/main/java/.../util/QishuiMediaV2Client.java` | 新增 `hasAppSessionid(config)`；`resolveAppSessionid` 优先级改为「系统属性 `qishui.app.sessionid` → 数据库配置 `PLUG_QISHUI_APP_SESSIONID` → yml `appSessionid`」，避免 yml 初始值覆盖运行期更新的 sessionid |
| `src/main/java/.../hander/QishuiHander.java` | `getDownloadUrl` 与 `dnonloadAndSaveToFile` 的「完整音源通道」判定从仅 `hasLogin()` 扩为「Web 登录态 或 App 端 sessionid」，即使 Web Cookie 缺失，只要 App sessionid 有效仍能脱机取到 VIP 整曲 |
| `src/test/java/.../QishuiOfflineFullFlowTest.java`（新增） | 免费曲 + VIP 曲「搜索 → 详情 → 取链 → 下载/解密 → ffprobe 校验」全流程自测 |

### 11.3 全流程自测（显式禁用手机）

测试启动时强制 `phoneCaptureEnabled=false`，并把 `adb` / `frida python` 路径指向不存在的 `Z:/__no_phone__/...`，同时命令行再传 `-Dadb.path=Z:/no-such/adb.exe -Dfrida.python=Z:/no-such/python.exe`，确保不会走任何手机通道。

```bash
java -Dadb.path=Z:/no-such/adb.exe -Dfrida.python=Z:/no-such/python.exe \
     -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiOfflineFullFlowTest [VIP关键词] [免费关键词]
```

报告：`target/qs-offline-flow/report.json`；音频：`target/qs-offline/`。

实测结果（两轮均 EXIT=0、全部通过）：

| 轮次 | 类型 | 关键词 | 命中 trackId | 取链通道/档位 | 落盘文件 | ffprobe 校验 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 免费曲 | 仙剑奇侠志 | `7659315262824351760` | H5 明文，m4a highest 257kbps，encrypted=false | `仙剑奇侠志(...) - 音频怪物&陈张太康&风华音纪.m4a`，6,415,316 B | aac / m4a，198.0s = 曲目 198.0s，44.1kHz 双声道 |
| 1 | VIP 曲 | 倒带 | `6696408449359562754` | `media_v2_offline`，lossless 997kbps，encrypted=true | `倒带 - 蔡依林.flac`，33,188,258 B | flac，266.147s = 曲目 266.147s，997kbps，44.1kHz 双声道 |
| 2 | 免费曲 | 晴天 | `7402972976926672911` | H5 明文，m4a highest 257kbps | `晴天 - 晴天.m4a`，3,743,955 B | aac / m4a，115.4s = 曲目 115.44s |
| 2 | VIP 曲 | 平凡之路 | `7274551160596498486` | `media_v2_offline`，lossless 879kbps，encrypted=true | `平凡之路 - 朴树.flac`，33,272,754 B | flac，302.12s = 曲目 302.12s，881kbps |

同时回归：
- `QishuiSelfTest`：31 项通过 / 0 失败；
- `QishuiDownloadSelfTest`：两档位下载自测全部通过。

### 11.4 限制与兜底

- 免费曲官方 H5 通道只下发明文 m4a/AAC（约 257kbps），没有 FLAC；无损 FLAC 仅来自 VIP / App 通道（`media_v2` 的 `lossless` 档）。
- App 端 sessionid / Web Cookie 过期后：搜索与 `media_v2` 会失败并给出明确日志。**App sessionid 重新用短信/密码登录获取（纯请求，不需要手机）；Web Cookie 失效才需要重新扫码。**未配置 App sessionid 时会提示配置 App 账号登录，而不是默认依赖手机 Frida（那只是可选兜底）。

---

## 十二、免费曲无损 FLAC 与 320 MP3 转码（2026-12-15）

### 12.1 结论

- **免费曲无损 FLAC：能，已解决（受上游曲库限制）**。配置 App 端 sessionid 后，免费曲与 VIP 曲统一优先走纯 Java `media_v2` 完整音源通道：上游若提供 `lossless` 档，免费曲同样直接拿无损 FLAC。
  - 实测免费曲《仙剑奇侠志》`7659315262824351760`：`media_v2` 返回 `lossless flac 1001kbps`，解密落盘 `24,826,579 B`，ffprobe `flac 198.0s / 1003094bps / 44.1kHz 双声道`。
  - 但**不是每首免费曲都有 lossless**：如《晴天》`7402972976926672911`，上游 `media_v2` 仅给 AAC 档（`spatial 324kbps m4a`、`highest 260kbps`、`higher 132kbps`、`medium 68kbps`），没有 `lossless`。这是版权方未提供无损源，不是通道限制，无法凭空生成；插件会自动降级为最高 AAC（m4a），不会写假 flac。
- **320kbps MP3：能，已实现本地转码**。官方 H5 与 `media_v2` 都只下发 AAC(m4a) / FLAC，**没有 MP3 码流**。新增档位 `qishui_mp3_320`（320 MP3）：取链时优先用无损 FLAC 作源（无 lossless 时取最高码率 AAC，如 `spatial 324k` / `highest 260k`），下载解密后在本地用 ffmpeg `libmp3lame -b:a 320k` 转出 CBR 320 MP3，再走原有标签/封面/歌词后处理。
  - 无损 FLAC → MP3 320k 是标准的高质量转码；**AAC 260k 源 → MP3 320k 只是满足 320 码率/格式兼容，不会凭空增加音质**。
  - 需要 ffmpeg 可用：`-Dffmpeg.path=D:/SDK/ffmpeg/bin/ffmpeg.exe` 或环境变量 `FFMPEG_PATH`（或系统 PATH 中的 `ffmpeg`）。

### 12.2 media_v2 实测档位（纯 Java 脱机）

| 曲目 | 类型 | video_list 档位 | 请求 FLAC 结果 |
| --- | --- | --- | --- |
| 仙剑奇侠志 `7659315262824351760` | 免费 | lossless flac 1001k / highest aac 260k / higher 132k / medium 68k | 直接拿 FLAC |
| 晴天 `7402972976926672911` | 免费 | spatial aac 324k / highest aac 260k / higher 132k / medium 68k | 无 lossless，降级 m4a highest 260k |
| 倒带 `6696408449359562754` | VIP | lossless flac 997k / highest 260k / higher 132k / medium 68k | 直接拿 FLAC |
| 平凡之路 `7274551160596498486` | VIP | lossless flac 879k / highest 260k / higher 132k / medium 68k | 直接拿 FLAC |

### 12.3 代码改动

| 文件 | 改动 |
| --- | --- |
| `PlugBrType.java` | 新增 `QISHUI_MP3_320`（id=`qishui_mp3_320`，type=mp3，320）；搜索结果档位列表包含该档，系统「下载格式=mp3」也会命中它 |
| `QishuiAppCapture.pickStream` | 请求 mp3 时优先选 `lossless`，没有则选最高码率档作为转码源 |
| `QishuiHander.buildVipDownloadUrl` | 配置 App 端 sessionid 后，**所有曲目（免费+VIP）统一优先 media_v2**，失败再回退 H5；手机取链仅作可选兜底 |
| `QishuiHander` | 新增 `isMp3Requested` / `transcodeToMp3` / `downloadPlainAndTranscode`；`downloadEncrypted` 对 mp3 请求先解密到临时 flac/m4a 再转码落盘 `.mp3`；明文 H5 音源请求 mp3 时也走转码落盘 |
| `QishuiOfflineFullFlowTest.java` | 免费曲也请求 FLAC 档；校验编码改为按落盘扩展名判断（.flac→flac / .m4a→aac / .mp3→mp3） |
| `QishuiMp3FormatTest.java`（新增） | VIP 曲 + 免费曲 320 MP3 转码脱机自测 |

### 12.4 实测（禁用手机，adb/frida 指向不存在路径）

```bash
java -Dffmpeg.path=D:/SDK/ffmpeg/bin/ffmpeg.exe -Dffprobe.path=D:/SDK/ffmpeg/bin/ffprobe.exe \
     -Dadb.path=Z:/__no_phone__/adb.exe -Dfrida.python=Z:/__no_phone__/python.exe \
     -cp "target/classes;target/test-classes;$(cat target/cp.txt)" \
     com.sqmusicplus.v3.plug.qishui.QishuiMp3FormatTest 倒带 晴天
```

| 曲目 | 请求档位 | 源（media_v2） | 落盘 | ffprobe |
| --- | --- | --- | --- | --- |
| 倒带（VIP） | `qishui_mp3_320` | lossless flac 997k | `倒带 - 蔡依林.mp3`，10,681,507 B | codec=mp3，321071bps，266.147s，44.1kHz 双声道 |
| 晴天（免费） | `qishui_mp3_320` | spatial aac 324k（无 lossless 选最高码率） | `晴天 - 晴天.mp3`，4,652,767 B | codec=mp3，322539bps，115.40s，44.1kHz 双声道 |

免费曲 FLAC 全流程回归（`QishuiOfflineFullFlowTest 倒带 仙剑奇侠志`）：
- 免费《仙剑奇侠志》：`source=media_v2_offline`，lossless 1001kbps → `.flac` 24,826,579 B，ffprobe flac 198.0s，通过；
- VIP《倒带》：lossless 997kbps → `.flac` 33,188,258 B，ffprobe flac 266.147s，通过。
- `QishuiSelfTest` 31 项通过 / 0 失败；`QishuiDownloadSelfTest` 通过（免费《仙剑》第二档现已实际落盘 FLAC 24,826,579 B）。

## 十三、App 端纯请求登录（root 真机 Frida 抓包校准，2026-12-17 / 12-18）

> 完整协议（设备指纹 → 发码 → 登录三环节的全部出入参、加密算法、公共参数、风控结论）
> 见独立文档 **`QISHUI_LOGIN_PROTOCOL.md`**。本节为摘要。

### 13.1 结论（2026-12-17 重大修正）

`media_v2` 只认 Android App 端 sessionid。**账号密码登录已确认不存在并已从代码删除**（`/passport/user/login/`、`/passport/mobile/login/` 对 aid=8478 恒返回 `error_code=16 该应用无权限`）。唯一可行路径是**短信验证码登录**。

本节参数不再是纯反编译推测，而是 **root 真机（Redmi K30 Pro / 汽水音乐 22.1.0，versionCode 100220030）Frida hook `NetworkAdapter.executePost` + `NetworkParams.putCommonParams` + `convertResponse` 抓到的真实请求**（原始数据见 `.workbuddy/memory/qishui-sms-capture-20261217.jsonl`）。此前 12-15 版用的 `mobile/type` XOR 加密、`type=24`、`unbind_exist=0`、`is_from_ies_account_saas` 等参数**全部是错的**，这就是"代码有问题、怎么搞都提示限流"的根因。

发码链路：官方 App 第一次点"获取验证码"能成功下发短信（界面显示"验证码已发送至 XXX"）；但短时间内连续多次发码后，**官方真机同样返回 `error_code=7`**（响应头 `bd-ticket-guard-key-sign-result: 3`、`bd-tt-error-code: 7`）。因此 `error_code=7` 是**手机号/IP 维度的上游风控（bd-ticket-guard）**，不是参数问题，也不是只有我们的纯请求才会遇到。

### 13.2 真机抓包：从点击到请求发出去的完整链路

点一次"获取验证码"，App 依次发两个 POST（均走 `https://beta-luna.douyin.com`，TTNet/Cronet 而非标准 OkHttp）：

**第 1 步（设备指纹预请求）：`POST /passport/dtrait/sinr/?<公共query>`**
- 业务 body（SDK 层构造）：
  - `badger_payload_data=<约 3KB 的密文>`（**设备指纹，由 bd-ticket-guard / badger native SDK 生成，无法纯请求伪造**）
  - `badger_scene=23`、`account_sdk_source=app`、`multi_login=1`、`passport_support_flow=<同下>`、`badger_signal=<毫秒时间戳>`
- 响应：`{"data":{"error_code":0,"description":"success"},"message":"success"}`

**第 2 步（发码）：`POST /passport/mobile/send_code/?passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1`**
- 业务 body（`NetworkAdapter.executePost` 抓到）：`mobile=XXX`（**明文带 +86，不 XOR！**）、`type=3731`（不是 24）、`unbind_exist=35`（不是 0）、`mix_mode=1`、`auto_read=0`、`account_sdk_source=app`、`passport_support_flow=luna_b_account,real_name_check,captcha,force_bind_mobile,up_sms,force_mobile_login,real_name_check,verify`、`is_from_iesaccountsaas=1`（注意是 iesaccountsaas）、`multi_login=1`
- 业务 headers：`x-tt-multi-sids: none`、`x-tt-passport-csrf-token: XXX`
- 公共参数（`NetworkParams.putCommonParams(map, true)` 注入 body）：`device_platform/os/ssmix/_rticket/cdid/channel/aid=8478/app_name=luna/version_code=100220030/version_name=22.0.0/manifest_version_code/update_version_code/resolution=1080*2356/dpi=440/device_type=Redmi K30 Pro/device_brand=Redmi/language=zh/os_api=31/os_version=12/ac=wifi/package=com.luna.music/charge=1/device_model/save_power=0/font_size=1.15/luna_apk_type=normal_apk/luna_first_launch_apk_type=normal_apk/output_device_type=Phone/diversion_channel_name=qsyy_and_cl_myy_dq_sd_lx/is_car_play=0/battery=0.75/network_speed=9152/volume=0.00/hybrid_version_code=100220030/brightness=0.55/tz_name=Asia/Shanghai/tz_offset=28800/need_personal_recommend=1/diversion_category_level_two=Xiaomi商店/is_teen_mode=0/diversion_category_level_one=厂商商店/android_device_type=default/iid/device_id/klink_egdi=XXX`
- 响应（成功）：`{"data":{"description":"success","error_code":0,"mobile_ticket":"...","retry_time":60},"message":"success"}`
- 响应（限流）：`{"data":{"captcha":"","desc_url":"","description":"访问太频繁，请稍后再试","error_code":7},"message":"error"}`；响应头含 `bd-ticket-guard-key-sign-result: 3`、`bd-ticket-guard-sign-res-static-sign: 1104`、`bd-ticket-guard-sign-res-static-ts-sign: 1103`、`bd-tt-error-code: 7`、`x-request-ip: XXX`

### 13.3 加密/签名经过了谁（逆向 + 抓包结论）

| 环节 | 由谁做 | 能否纯 Java 复刻 |
| --- | --- | --- |
| 业务参数 `mobile`/`type` | App 层 `SendSmsCodeParams.toMap`；真机 22.1.0 **明文**（旧版 XOR 已废弃） | 能，已按真机改为明文 +86 |
| 公共参数注入 | `NetworkParams.putCommonParams(map, true)`（Java 层） | 能，已补全字段 |
| `badger_payload_data`（设备指纹） | `bd-ticket-guard` / badger native SDK（so）生成约 3KB 密文 | **不能**，需真机设备环境 |
| `X-Gorgon`/`X-Khronos`/`X-SS-STUB` | TTNet native 层（metasec/Cronet）在发请求前加；账号 SDK 层 `executePost` 的 headers **只有 CSRF 头，无签名头** | 部分能：本类用纯 Java `XGorgon` 0x8404 近似复刻 |
| 风控判定 | 服务端 `bd-ticket-guard`，结合设备指纹 + IP + 号码频次，返回 `error_code=7` 与 `bd-ticket-guard-*` 响应头 | 无法绕过，只能等风控解除/换号/换网络 |

### 13.3.1 sms_login 抓包补充（2026-12-18，重大修正）

隔夜（12-18 09:14）真机 App 重新发码**成功**（`error_code=0` + `mobile_ticket`），
说明 7 确为随时间解除的上游风控。本次同时抓到了此前缺失的 **`sms_login` 登录请求**，
推翻了此前"登录也用明文"的假设：

- **请求 body（9 项）**：`code=XXX`、`mobile=XXX`、
  `mix_mode=1`、`account_sdk_source=app`、`passport_support_flow=...`、
  `is_from_iesaccountsaas=1`、`user_api_need_combine=0`、`multi_login=1`、`is_vcd_multi_account=0`。
- **加密算法**：`code`/`mobile` 都用 `encryptWithXor`（逐字节 XOR 0x05 + 小写 hex）：
  `XXX→XXX`、`XXX→XXX`。
  **发码用明文、登录用 XOR，两环节算法不同**——这是初版代码把 sms_login 写成明文的根因。
  已修正 `QishuiAppLoginClient.smsLogin()`（默认 XOR，新增真机 XOR 样本单测，离线 27 项通过）。
- **响应**：本次验证码正确，但返回 `error_code=2080`、`flow=face_check`
  "请前往抖音 APP 进行实名认证"，并下发 `d-ticket` / `passport_mfa_token` /
  `sms_code_key`。即新设备/首次注册被要求人脸实名，**拿不到 sessionid**。
- **纯 Java 仍被拦**：同一出口 IP（`XXX`，与真机相同）下，真机发码成功、
  纯 Java 请求仍 `error_code=7`，证明 native 签名 + badger 设备指纹是过风控的必要条件。

完整出入参/加密/风控表见 `QISHUI_LOGIN_PROTOCOL.md`。

### 13.4 接口用法（控制器端点）

均受 `plug.qishui.open` 开关控制：

| 端点 | 请求体 | 说明 |
| --- | --- | --- |
| `GET /api/plug/qishui/appLogin/status` | — | 返回 `appSessionidPresent`/`appSessionidMasked`/`source`/`webLoginValid` |
| `POST /api/plug/qishui/appLogin/sendCode` | `{"mobile":"138xxxxxxxx"}` | 发送登录短信（真机参数），返回 `retryTime` |
| `POST /api/plug/qishui/appLogin/sms` | `{"mobile":"138xxxxxxxx","code":"123456"}` | 短信验证码登录，成功自动写入 `plug.qishui.app.sessionid` |

（密码登录端点 `/qishui/appLogin/password` 与自动续期端点已删除。）

### 13.5 探测桩：定时重试直到发码成功

- `QishuiAppLoginTest`：离线 25 项全通过（xorHex、sessionid 解析、SDK 头、每部署设备身份、错误码提示、手机号校验）。
- `QishuiSendCodeProbe`（新增）：按真机参数调 `sendSmsCode`，退出码 0=成功 / 2=限流(7) / 1=其他失败。
- `script/qishui-sendcode-retry.sh`（新增）：每 180s 探测一次，最多 20 次，成功即停：`bash script/qishui-sendcode-retry.sh XXX 180 20`。
- 2026-12-17 14:28 实测（参数已按真机修正）：仍返回 `error_code=7`（此时官方真机也刚被限流），退出码 2，进入定时重试。

### 13.6 代码改动

| 文件 | 改动 |
| --- | --- |
| `QishuiAppLoginClient.java` | 按真机抓包重写：`SMS_TYPE_LOGIN=3731`、host 优先 `beta-luna.douyin.com`、发码业务参数（mobile `+86` 明文、type 3731、unbind_exist 35、account_sdk_source、passport_support_flow、is_from_iesaccountsaas、multi_login）、公共参数补全真机字段、header 加 `x-tt-multi-sids: none`、**删除 passwordLogin**、新增 `-Dqishui.login.legacyXor=true` 兼容回退 |
| `QishuiHander.java` | 删除 `appPasswordLogin` 及自动续期方法 |
| `PlugController.java` | 删除 `/qishui/appLogin/password` 与自动续期端点 |
| `QishuiMediaV2Client.java` | 移除自动续期调用，1000006 提示改为"重新走短信登录" |
| `QishuiConfig.java` / `SetConfigEnum.java` | 删除自动续期字段/方法/枚举 |
| `QishuiSessionAutoRenew.java` / `QishuiSessionAutoRenewTest.java` | 删除（基于密码登录，已不可用） |
| `QishuiAppLoginTest.java` | 删除密码登录用例 |
| `QishuiSendCodeProbe.java` / `script/qishui-sendcode-retry.sh`（新增） | 发码探测桩 + 定时重试脚本 |

## 十四、车机版 1.1.27 扫码登录研究（2026-12-15）

### 14.1 实测安装

桌面 `汽水音乐车机版_1.1.27.apk` 已安装到真机 `XXX`：

| 项 | 值 |
| --- | --- |
| 包名 | `com.luna.music.car` |
| 版本 | `1.1.27`（versionCode `101027`） |
| 入口 | `.app.framework.ui.MainActivity` |
| target/minSdk | 30 / 24 |

启动后点顶部「我的」即弹出「扫码登录汽水音乐」二维码，提示用**汽水音乐手机 App → 搜索 → 扫一扫**扫描。

### 14.2 二维码协议（与账号 SDK 扫码完全不同）

车机版不是 `/passport/mobile/get_qrcode/`，而是走**抖音开放平台 OAuth**。抓包 + 电脑纯 HTTP 重放结论：

| 步骤 | 接口 | 关键参数 |
| --- | --- | --- |
| 取码 | `GET https://open.douyin.com/oauth/get_qrcode/` | `aid=1128&client_key=XXX&scope=user_info,luna.openapi.platform.interaction,luna.openapi.platform.me_tab,luna.commerce.openapi_platform.vip_info&customize_params={"source":"pc_auth","not_skip_confirm":"true"}&source_from=native&device_platform=android&app_identity=XXX&timestamp=<ms>&signature=XXX` |
| 轮询 | `GET https://open.douyin.com/oauth/check_qrcode/` | 同上 + `token=<取码返回>`，`signature` 不变、只有 `timestamp` 变化 |

- `get_qrcode` 返回 `data.qrcode`（base64 PNG）、`data.token`、`data.qrcode_index_url`。
- 二维码内容示例：`aweme://authorizedy?client_key=XXX&...&scopes=user_info,luna.openapi.platform.interaction,luna.openapi.platform.me_tab,luna.commerce.openapi_platform.vip_info&source=pc_auth&token=..._lq`。
- 未扫码时 `check_qrcode` 返回 `{"data":{"error_code":0,"status":"new"},"message":"success"}`。
- **不需要车机 App 的签名头**，电脑直接 GET 即可，已用 `QishuiCarQrLoginTest` 实测通过。

### 14.3 车机版源码印证（classes3.dex 反编译）

- `com.luna.biz.profile.AuthorCodeRequestHelper`：`scopeList` 与抓包一致；`Authorization.Response.authCode` 非空即授权成功；`onQRCodeScanned()` 对应 `QrCodeStatus.Scanned`。
- `com.luna.biz.profile.AccessTicketRequestHelper`：拿 `authCode` 调 `POST https://open-client.douyin.com/passport/open/get_access_ticket/`，body `access_code=<authCode>`，并带 TicketGuard 头，换回 `access_ticket` 供 `luna.openapi.*` 使用。
- **scope 里没有播放/取链权限**，车机版这条线只做「用户信息 / me_tab / interaction / vip_info」。

### 14.4 能不能代替 App sessionid / media_v2？

**不能**：

1. 车机扫码最终产物是 OAuth `authCode` → TicketGuard `access_ticket`，不是 passport `sessionid`；
2. 授权 scope 不含媒体播放/下载；
3. 因此它不能用来调 `media_v2` 取 VIP 整曲，也不改变现有「短信/密码登录拿 App sessionid」方案。

用途定位：**纯请求的扫码登录通道**（无需安装车机 APK），适合需要开放平台登录态/会员信息的场景；下载仍走既有 `media_v2` + App sessionid。

### 14.5 新增代码与端点

| 文件 | 改动 |
| --- | --- |
| `QishuiCarQrLoginClient.java`（新增） | `createQr()` / `checkQr(token)` / `poll(token,timeout,interval)`；固定 client_key/signature 等参数；解析 authCode/accessToken/openId |
| `QishuiCarQrLoginTest.java`（新增） | 创建二维码 → 校验 PNG → 查状态 `new` |
| `PlugController.java` | `POST /qishui/appLogin/carQr/create`（返回 token + qrDataUrl + qrUrl）、`GET /qishui/appLogin/carQr/check?token=`、`POST /qishui/appLogin/carQr/poll` |

自测输出：`createQr token=XXX pngBase64Len=2136 qrUrl=aweme://authorizedy?...`、`qr png decode bytes=1600 isPng=true`、`checkQr status=new errorCode=0 authorized=false`，通过。

未完成的一步：`authCode` 回调需要真人用手机 App 扫二维码并确认，因此本轮未拿到成功态响应；生成/轮询/解析链路已验证，扫码后可直接用 `/poll` 观察结果。

补充探测：纯 HTTP `POST https://open-client.douyin.com/passport/open/get_access_ticket/`（`access_code=invalid_test_code`，无 TicketGuard 头）返回 `10002 参数错误`，说明进入了业务层；但真实 authCode 换 ticket 在车机版里依赖 TicketGuard 头，未在本项目中复刻，也不影响现有下载链路。

---

## 十五、App sessionid 自动续期（2026-12-15）—— ⚠️ 已废止，仅供参考

> **废弃说明（2026-12-17）**：本节依赖的「账号密码登录」经真机实测不存在
> （aid=8478 恒 `error_code=16`），`QishuiSessionAutoRenew` 类与相关端点/配置已全部删除。
> 下面内容保留仅为历史记录，**不要按此实现**。当前登录方案见第十三节 + `QISHUI_LOGIN_PROTOCOL.md`。

### 15.1 结论

短信/密码登录拿到的 App sessionid 有效期约 60 天，**日常不需要定时刷新 token**。但一旦失效，`media_v2` 会返回 `1000006 ERR_REQUEST_FORBIDDEN`。本轮补上自动续期：**在 `1000006` 发生时，用事先配置的账号密码走纯请求密码登录重新拿 sessionid，写回配置并当场重试取链**，全程无需手机/Frida。

需要区分三种"有效期"，只有第一种需要续期：

| 凭据 | 有效期 | 是否定时刷新 |
| --- | --- | --- |
| 登录 sessionid（aid=8478） | 约 60 天 | ❌ 失效才续期（本组件） |
| X-Gorgon / X-Khronos 签名 | 秒级 | ❌ 每次请求现算 |
| 音频直链 main_url | 短效（expire_at） | ❌ 过期重新取链，缓存仅 5 分钟 |

### 15.2 触发链路

```
下载 VIP/无损 → QishuiHander.buildOfflineMediaV2DownloadUrl
  → QishuiMediaV2Client.captureTrack(config, trackId)
  → POST /luna/media_v2（纯 Java X-Gorgon 签名）
  → status_code == 1000006
      → QishuiSessionAutoRenew.renewIfNeeded(config, reason)
          → 校验开关 / 凭据 / 冷却 / 并发锁
          → QishuiAppLoginClient.passwordLogin(config, account, password)
          → 成功：saveAppSessionid 写库（plug.qishui.app.sessionid）
      → 用新 sessionid 重试一次（allowRenew=false，杜绝递归）
```

关键实现：`QishuiMediaV2Client.captureTrack` 拆出 `captureTrackWithSession(config, trackId, appSessionid, allowRenew)`；`1000006` 分支续期成功后用新 sid 调 `allowRenew=false` 重试一次，避免死循环。

### 15.3 防风控与凭据安全

- **并发锁**：`AtomicBoolean renewing` 保证同一时刻只有一个续期请求。
- **失败冷却**：失败后默认 5 分钟（可配 `appRenewCooldownMinutes`）内不再重试，规避上游 `error_code=7 访问太频繁`。
- **凭据优先级**：系统属性 `qishui.app.account` / `qishui.app.password` → 数据库配置 → yml。DB 优先于 yml，配置页改的值立即生效。
- **密码不明文落库**：配置接口写入前用 `QishuiSessionAutoRenew.encodeSecret()`（逐字节 XOR 0x5A + Base64）混淆，读取时 `decodeSecret()` 还原；仅防明文肩窥，非强加密。状态接口只回传掩码账号与 sessionid 前 8 位。

### 15.4 接口

均受 `plug.qishui.open` 开关控制：

| 端点 | 请求体 | 说明 |
| --- | --- | --- |
| `POST /api/plug/qishui/appLogin/autoRenew/config` | `{"account":"138xxxxxxxx","password":"...","enabled":true}` | 配置账号密码；account/password 留空表示不改；enabled 省略=开启 |
| `GET /api/plug/qishui/appLogin/autoRenew/status` | — | 返回 enabled / credentialConfigured / accountMasked / cooldown / 最近结果（无明文密码） |
| `POST /api/plug/qishui/appLogin/autoRenew/renewNow` | — | 手动触发一次续期（忽略冷却），配置后立即验证用 |

也可用 yml 的 `qishui.appLoginAccount` / `appLoginPassword` / `appSessionAutoRenew` / `appRenewCooldownMinutes` 配置，但推荐走接口写库。

### 15.5 新增/改动代码

| 文件 | 改动 |
| --- | --- |
| `QishuiSessionAutoRenew.java`（新增） | 续期核心：`renewIfNeeded` / `renewNow` / `encodeSecret` / `decodeSecret` / `status`；并发锁 + 失败冷却 |
| `QishuiMediaV2Client.java` | `captureTrack` 拆出 `captureTrackWithSession`；`1000006` 时续期并重试一次 |
| `QishuiHander.java` | `configureAppAutoRenew` / `getAppAutoRenewStatus` / `renewAppSessionNow` |
| `PlugController.java` | 三个 `/qishui/appLogin/autoRenew/*` 端点 |
| `SetConfigEnum.java` | 新增 4 个配置项（账号/密码/开关/冷却） |
| `QishuiConfig.java` + `application-qishui.yml` | 新增对应字段与 yml 配置段 |
| `QishuiSessionAutoRenewTest.java`（新增） | 29 项离线用例：混淆往返（含中文）、账号掩码、开关、无凭据不发请求、配置兜底、状态 |

### 15.6 实测与未覆盖

- 离线自测 `QishuiSessionAutoRenewTest`：29 项通过；`QishuiSelfTest` 31 项、`QishuiAppLoginTest` 11 项回归通过。
- 真续期尚未实测：需要有效账号密码，且当前 IP 仍在 `error_code=7` 风控限流中。用户配置凭据后，用 `/renewNow` 验证：成功则 `appLogin/status` 显示新 sessionid，随后 `QishuiOfflineFullFlowTest` 可完全脱机跑通。
