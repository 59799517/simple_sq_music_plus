# 汽水音乐 Android 端逆向全过程 + 算法详解（X-Gorgon / spade_a / 登录加密 / 解密）

> 整理日期：2026-12-16
> 设备：Redmi K30 Pro（lmi，Android 12 / API 31，serial `XXX`，Magisk root）
> 目标 App：汽水音乐 `com.luna.music` 22.0.0（version_code `100220030`，aid `8478`）
> 本文覆盖：**APK/文件怎么找到的 → 静态/动态逆向怎么做的 → 每个 Frida 桩打在哪个类/哪个方法/哪个 native 偏移 → 现在的算法由哪个 class 实现 → 算法逐行详解与算例 → 验证方法与踩坑**。
> 配套文档：`QISHUI_APP_E2E.md`（端到端实测记录）、`QISHUI_SESSION.md`（Web 登录态）。
>
> **口径说明（2026-12-16 修订）：本文是逆向过程记录，不是运行前提。**
> - 文中 root 手机、Frida、深链 hook、DB 导出都是**研究阶段如何拿到算法**的过程说明；算法已固化成
>   `XGorgon.java` / `QishuiMediaV2Client.java` / `QishuiSpadeDecryptor.java` / `QishuiAudioDecryptor.java`。
> - **当前安卓模式不需要 root 手机、不需要插手机、不需要 Frida**：App sessionid 由
>   `QishuiAppLoginClient` 纯请求短信/密码登录获得（见第九节 9.4 与 `QISHUI_APP_E2E.md` 第十三节），
>   失效由 `QishuiSessionAutoRenew` 自动续期（第十五节）。
> - `QishuiAppCapture` / `QishuiAppChainExtractor` 只作为可选兜底保留，默认不启用。
> - 复现命令里 `-Dadb.path=Z:/...` 这类写法是用来**证明没走手机通道**，不是说明需要手机。

---

## 目录

1. [全局地图：哪些文件、哪些类、哪些桩](#一全局地图哪些文件哪些类哪些桩)
2. [第一阶段：文件从哪来（APK 获取与拆包）](#二第一阶段文件从哪来apk-获取与拆包)
3. [第二阶段：静态逆向（jadx 定位 Java 层入口）](#三第二阶段静态逆向jadx-定位-java-层入口)
4. [第三阶段：动态逆向（Frida 探针与签名 Oracle）](#四第三阶段动态逆向frida-探针与签名-oracle)
5. [第四阶段：Native 定位（libsscronet.so → libmetasec_ml.so）](#五第四阶段native-定位libsscronetso--libmetasecmlso)
6. [第五阶段：X-Gorgon 算法还原（逐行详解 + 算例）](#六第五阶段x-gorgon-算法还原逐行详解--算例)
7. [现在的算法都来自哪个 class](#七现在的算法都来自哪个-class)
8. [Frida 桩位总表（生产 + 逆向期）](#八frida-桩位总表生产--逆向期)
9. [关联算法详解：spade_a / CENC-AES-CTR / 登录 XOR / DB 取链](#九关联算法详解spade_a--cenc-aes-ctr--登录-xor--db-取链)
10. [验证体系与回归样本](#十验证体系与回归样本)
11. [踩过的坑与边界](#十一踩过的坑与边界)
12. [文件清单与复现命令](#十二文件清单与复现命令)

---

## 一、全局地图：哪些文件、哪些类、哪些桩

### 1.1 一条链路上的四个"文件来源"

| 来源 | 产物 | 用途 |
| --- | --- | --- |
| 手机上的 APK（`/data/app/.../base.apk`，拉到本地 `.tmp-luna/luna.apk` / `.tmp-luna/apkpull/base.apk`） | 21 个 dex（`classes.dex` ~ `classes21.dex`）+ `lib/arm64-v8a/*.so` | jadx 反编译看 Java 协议；IDA/Frida 看 native 签名 |
| 手机 App 运行期内存/数据库 | `video_model` JSON（`TrackPlayable.getPlayerInfo()` / `PlayerInfo.getVideoModelString()`）；`recent_played_<uid>.db` 的 `cached_playable` 表 | 取 VIP 整曲直链 `main_url` + `encrypt_info.spade_a` |
| 网络抓包 | `/luna/media_v2` 请求头/请求体/响应、h5 搜索响应、音频直链响应 | 还原请求格式、校验签名、做样本回归 |
| 真机 Frida 运行时 | `NetworkParams.tryAddSecurityFactor` 的签名结果（Oracle）、`libmetasec_ml.so` 内的 key/中间态/输出 | 验证纯 Java 复刻算法逐字节一致 |

### 1.2 现在生产代码里"算法"落在哪几个类

| 算法 | Java 类（`com.sqmusicplus.v3.plug.qishui.util`） | 关键方法 | 原始来源 |
| --- | --- | --- | --- |
| App 请求签名 `X-Gorgon`（0x8404） | **`XGorgon.java`** | `gorgon(query, ts, body)`、`gorgon(...header)`、`ssStub(body)`、`ksa`、`prgaXor`、`handle`、`md5`、`debugInput` | 逆向 `libmetasec_ml.so` 基址 `+0x2598f0` 主加密函数；key 读取点 `+0x259ac4` |
| `spade_a` → AES-128 密钥 | **`QishuiSpadeDecryptor.java`** | `extractKey(playAuth)`、`decryptSpadeInner`、`decodeBase36`、`bitCount`、`isHexKey`、`hexToBytes` | 移植自 musicdl 的 `SodaMusicClient` / `sodautils.SpadeDecryptor`，并用 qishui-api `audioDecryptor.js` 规则补齐；本机样本实测吻合 |
| MP4 密文 → 明文音频（CENC-AES-CTR） | **`QishuiAudioDecryptor.java`** | `decrypt`、`decryptFile`、`parseStsz`、`parseSenc`、`decryptCtr`、`scanForFlacMetadata`、`buildFlacFile`、`findBox` | 移植自 musicdl `sodautils.AudioDecryptor` + qishui-api 的 FLAC 识别 |
| App 端纯请求登录（短信/密码）参数加密 | **`QishuiAppLoginClient.java`** | `sendSmsCode`、`smsLogin`、`passwordLogin`、`saveAppSessionid`、`xorHex`、`extractSessionid` | 反编译 `classes21.dex` / `classes11.dex` 中 `StringUtils.encryptWithXor` 等 |
| App sessionid 自动续期 | **`QishuiSessionAutoRenew.java`** | `renewIfNeeded`、`renewNow`、`encodeSecret`/`decodeSecret`、`status` | 自研（复用 `QishuiAppLoginClient.passwordLogin`） |
| 手机侧取链（兜底） | **`QishuiAppCapture.java`** + `src/test/resources/qishui/phone_capture.py` + `capture_tp.compiled.js` | `captureTrack`、`parseStreams`、`pickStream`、`prepareScripts`、`extractResource` | Frida 动态 hook（hook 点见第八节） |
| root 手机导出 DB 取链 | **`QishuiAppChainExtractor.java`** | `pullDatabase`、`readStreams`、`parseVideoModel`、`findVideoList`、`pullFile` | 逆向 App 私有目录 `/data/data/com.luna.music/databases/recent_played_<uid>.db` |
| `media_v2` 请求客户端 | **`QishuiMediaV2Client.java`** | `captureTrack`、`captureTrackWithSession`、`resolveAppSessionid`、`buildQuery`、`buildBody`、`findTrack` | 抓包 + 反编译 + `XGorgon` 联调 |

> 注意：`XGorgon.java` 的**类注释**就是最简版算法说明，本文第六节是它的完整展开。
> 生产调用：`QishuiMediaV2Client.captureTrack(config, trackId)` → `buildQuery`/`buildBody` → `XGorgon.gorgon(query, ts, bodyBytes)` / `XGorgon.ssStub(bodyBytes)` → `OkHttpUtils` POST `https://beta-luna.douyin.com/luna/media_v2?<query>`。
> 上层入口：`QishuiHander.buildVipDownloadUrl` 在 H5 只拿到试听（`audition=true`）时，先走 `buildOfflineMediaV2DownloadUrl`（`source=media_v2_offline`），失败才回退 `QishuiAppCapture`（`source=app_capture`）。

---

## 二、第一阶段：文件从哪来（APK 获取与拆包）

### 2.1 逆向阶段的手机与 App 环境（历史条件，不是运行条件）

以下只是**当年做逆向实验时**的环境，用来说明算法是怎么得出的；当前运行和自测都不需要：

- 当时手机已 root（Magisk，`adb shell su -c id` 返回 `uid=0`）。
- App 是官方汽水音乐 22.0.0，包名 `com.luna.music`，登录账号「XXX」。
- 设备上当时装有 frida-server（进程名 `fs-luna`），监听默认 `27042`，本地通过 `adb forward tcp:27042 tcp:27042` 连接。
- Frida 客户端不是全局 Python，而是项目旁 venv：`/d/SDK/apkpj/frida/venv/Scripts/python.exe`（frida 17.x）。

### 2.2 怎么把 APK 拿出来

1. 手机端找 APK 路径：
   ```bash
   adb -s XXX shell pm path com.luna.music
   # 例：package:/data/app/~~xxxx/com.luna.music-xxxx/base.apk
   ```
2. `adb pull` 到本地，得到 `.tmp-luna/apkpull/base.apk`（也有一份 `.tmp-luna/luna.apk`，约 55MB）。
3. 拆包（unzip 后）：
   - `classes.dex`、`classes2.dex` …… 一直到 `classes21.dex`（App 方法数多，做了 multidex）。
   - `lib/arm64-v8a/` 下几十个 so：`libmetasec_ml.so`（3.6MB，签名核心）、`libsscronet.so`（6.1MB，网络栈/字符串线索）、`libnpth*.so`、`liblynx*.so`、`libEncryptor.so`、`libbdbadger.so`、`libbdsword.so` 等。
   - 顶层 `lib/` 是壳/加固相关，不需要。

对应本地目录：

```
.tmp-luna/
├── luna.apk                      # 完整 APK（55MB）
├── apkpull/base.apk              # 从手机 pull 出的 base.apk
├── rev/
│   ├── classes.dex … classes21.dex   # 直接解出来的 dex
│   ├── lib/arm64-v8a/*.so            # 解出来的 native 库
│   ├── jadx13.log / jadx14.log       # jadx 反编译日志
│   ├── src13/ src14/                 # 对应 dex 的 jadx 源码输出
│   └── s2one/ s14one/ s19one/        # 逐个 dex 单独反编译的源码（方便按 dex 检索）
├── jadx_out/                     # c8 / c11 / c17 / c21 等关键包的源码输出
├── jadx8.log / jadx11.log / jadx17.log / jadx21.log
├── car/                          # 车机版 APK（com.luna.music.car）逆向目录
├── frida-js/                     # 逆向期所有 Frida 脚本（见第八节）
└── cap*/ cap2/ cap3/ … cap31/    # 各轮抓包与内存样本
```

### 2.3 为什么是 `libmetasec_ml.so`

- Java 层最终把签名工作交给 `com.bytedance.frameworks.baselib.network.http.NetworkParams.tryAddSecurityFactor(...)`。
- 该类在 `classes*.dex` 里只是壳，真正实现通过 JNI 进入 native。
- 在 `libsscronet.so` 里能扫到 `x-gorgon`、`x-argus`、`x-ladon`、`x-khronos` 这些字符串，但 **0x8404 版本的加密主体在 `libmetasec_ml.so`**：用 Frida 在真机运行动态追踪时，最终在 `libmetasec_ml.so` 的代码区间内看到 256 次 KSA 循环、20 次 PRGA 循环、26 次 handle 循环，以及最终写出的 52 位 hex 字符串。

---

## 三、第二阶段：静态逆向（jadx 定位 Java 层入口）

### 3.1 基本命令与产物

对每个 dex 用 jadx 反编译（单 dex 模式避免内存过大）：

```bash
jadx -d .tmp-luna/rev/src13 .tmp-luna/rev/classes13.dex
# 其它 dex 类似；输出到 s2one / s14one / s19one / jadx_out/cXX
```

日志里能看到 `Processing ... classesXX.dex`，以及 `Decompiled classes` 数量（`jadx13.log` / `jadx14.log` 等）。分成逐个 dex 的好处是：**报错只影响单个 dex，而且可以直接对某个 dex 的源码目录 Grep**。

### 3.2 在源码里搜什么关键词

| 关键词 | 命中内容 | 得出什么 |
| --- | --- | --- |
| `x-gorgon` / `X-Gorgon` / `gorgon` | Java 层拼请求头的地方、`NetworkParams`、`TTAppSecurityManager` | 签名头的名字和注入点 |
| `tryAddSecurityFactor` | `com.bytedance.frameworks.baselib.network.http.NetworkParams` | **签名 Oracle 入口**（后面整个逆向都靠它） |
| `media_v2` | App 的播放取链逻辑（`TrackPlayable` / `PlayerInfo` 相关） | 请求 URL、query、body 结构 |
| `getVideoModelString` / `setVideoModelString` / `video_model` | `com.luna.common.arch.db.entity.PlayerInfo` | 响应里整曲信息落在哪个字段/对象 |
| `getPlayerInfo` | `com.luna.common.arch.playable.TrackPlayable` | 运行时取链对象，带 trackId/name |
| `encryptWithXor` / `passport_csrf_token` / `send_code` | `classes21`/`classes11` 的 passport 登录 SDK | App 端短信/密码登录协议 |
| `cached_playable` / `recent_played` | 本地播放数据库 DAO | DB 取链通道 |
| `get_qrcode` / `check_qrcode` | passport 扫码 SDK | 扫码接口（结论见 E2E 第十三/十四节） |

### 3.3 Java 层的关键结论（静态阶段得到）

1. **签名头由 native 生成**：`NetworkParams.tryAddSecurityFactor(String url, Map<String, List<String>> headers)` 返回一个 Map，里面就是 `X-Gorgon`、`X-Khronos`、`X-SS-STUB` 等安全头。Java 层看不到具体算法。
2. **播放取链接口**：`POST https://beta-luna.douyin.com/luna/media_v2?...`，响应里 `track.player_info.video_model` 是一个**嵌套 JSON 字符串**（需要二次 `JSON.parse`），解析后有 `video_list[]`，每项包含：
   - `main_url` / `backup_url`
   - `video_meta{quality, bitrate, size, vtype, codec_type, ...}`
   - `encrypt_info{encrypt, kid, spade_a, encryption_method:"cenc-aes-ctr"}`
3. **登录协议**（`classes21.dex` / `classes11.dex` 的 passport SDK）：
   - 参数用 `StringUtils.encryptWithXor`：UTF-8 字节逐字节 `^ 0x05` 再转小写 hex；
   - 公共参数必须放在**表单 body** 里（不放 body 返回 `2156 DID_EMPTY`）；
   - 首次请求返回 `Set-Cookie: passport_csrf_token=...`，后续同时带 Cookie `passport_csrf_token` 和请求头 `x-tt-passport-csrf-token`；
   - 登录成功从 `Set-Cookie: sessionid=...` 取 App 端会话。
4. **扫码结论**：App 被扫 `/passport/mobile/get_qrcode/` 返回 `1069 不能用该app扫码`；Pad/TV 扫码 `/passport/related_login/get_qrcode/` 返回 `16 该应用无权限`；只有 `/passport/web/get_qrcode/` 可用但给的是 Web sessionid（调 `media_v2` 会 `1000006`）。所以 App sessionid 走短信/密码纯请求登录最现实（见第九节）。

---

## 四、第三阶段：动态逆向（Frida 探针与签名 Oracle）

静态只能定位到"谁在签名"，算不出"怎么签名"。整个 X-Gorgon 的还原依靠下面这条"探针链"，所有脚本在 `.tmp-luna/frida-js/`，都是 `frida-compile` 编译成 `*.compiled.js` 后用 `python` 加载（`run_ctrace.py` / `frida_*.py` 等驱动）。

### 4.1 准备：让 App 跑起来并连上 Frida

```bash
adb -s XXX shell "su -c 'pidof com.luna.music'"
adb -s XXX forward tcp:27042 tcp:27042
# 驱动脚本里：
# dev = frida.get_device_manager().add_remote_device("127.0.0.1:27042")
# session = dev.attach(pid)
```

### 4.2 第一类探针：枚举类/方法/导出符号

| 脚本 | 做了什么 | 得到什么 |
| --- | --- | --- |
| `probe_classes.js` | `Java.enumerateLoadedClassesSync()` 按 `okhttp/Cronet/ttnet/NetworkClient/luna.data/luna.biz` 过滤 | 确认网络栈与数据类名（`com.ttnet...CronetUrlRequest`、`PlayerInfo`、`TrackPlayable`） |
| `probe.js` | 反射 `CronetUrlRequest` 等类的字段 | 定位请求构建器 |
| `probe_sec.js` | 正则搜 `security/gorgon/argus/ladon/metasec/NetworkParams/TTAppSecurityManager`，并 dump 方法签名 | 找到 `NetworkParams.tryAddSecurityFactor`、`TTAppSecurityManager` |
| `probe_exports.js` | 枚举 `libsscronet.so` / `libmetasec_ml.so` 的导出符号（按 `ssl/gorgon/sign/sec/http/header` 过滤） | 看哪些符号可 hook，确认核心逻辑不在导出符号里（所以只能靠偏移 + 调用追踪） |

### 4.3 第二类探针：字符串定位 + 交叉引用（`.so` 寻址）

| 脚本 | 关键点 | 结果 |
| --- | --- | --- |
| `find_str.js` | 取 `libsscronet.so` 的基址与可读段，扫 `'x-gorgon'`/`'x-argus'`/`'x-ladon'`/`'x-khronos'` 的 ASCII 字节 | 字符串地址如 `0x6efe884891`（x-gorgon）、`0x6efe87da85`（x-argus）、`0x6efe88489a`（x-ladon）、`0x6efe87ee92`（x-khronos） |
| `scan_xref.js` | 对这些字符串地址扫描 ARM64 `ADRP+ADD` / `ADRP+STR` 指令，找引用它们的代码页 | 定位网络栈里拼接/读取这些头名的代码 |
| `probe_prefix.py` / `probe_time.py` / `probe_input_layout.py` | 用 Oracle 消融：改变 URL query、ts、body、header，观察返回值变化 | 确定签名只依赖 URL（query）、body、时间戳，与 Cookie/UA 等头无关 |

### 4.4 第三类探针：签名 Oracle（最关键的"尺子"）

**`oracle.js` / `oracle_rpc.js` / `key_dump.js` 的 `rpc.exports.sign(url, headersJson)`**：

```js
var NP = Java.use('com.bytedance.frameworks.baselib.network.http.NetworkParams');
var HashMap = Java.use('java.util.HashMap');
var ArrayList = Java.use('java.util.ArrayList');
// headers 按 App 内部约定：key 小写，value 是 List<String>
var res = NP.tryAddSecurityFactor(url, map);
// 遍历 Map 打印所有安全头
```

- 作用：在真机上直接让 App 的 native 库对一个**任意指定的 URL/body/headers** 算一次签名，返回 `X-Gorgon`/`X-Khronos`/`X-SS-STUB`。
- 这是我们验证纯 Java 实现的**唯一权威尺子**：11 组不同表头、不同时间戳、有无 body 的样本，全部逐字节比对。
- 配套的 Python 消融脚本：`oracle_ablate.py`、`oracle_ablate2.py`、`oracle_ablate3.py`、`oracle_ablate4.py`、`oracle_replay.py`，用来回答：
  - 改 query 里的某个参数，签名的哪几位变了？（→ 绑定整个 query）
  - body 为空时签名怎么变？（→ 是否用 4 字节 0 占位）
  - 两次相同输入是否同一输出？（→ 无随机数，纯确定性；时间戳决定）
  - 时间戳只差 1 秒，输出怎么变？（→ 用于反推输入里的时间戳字节序）

### 4.5 第四类探针：进入 native 主算法

由 Oracle 触发签名（请求一次 App 内的任意接口，例如打开 App 播放一首歌），然后同时挂这些桩：

| 桩位（`libmetasec_ml.so` 基址偏移） | 脚本 | 作用 |
| --- | --- | --- |
| `base + 0x163c7c` | `stack_gorgon.js`、`gorgon_trace.js`、`trace_input.js`、`gorgon_seeds.js` | 高层入口。`onEnter` 检查 `args[0].toInt32() === 50331649`（即 `0x03000001`）才把 `active = true`，`onLeave` 复位。用来把后续 memcpy 日志限定在"这一次签名"里 |
| `base + 0x2598f0` | `key_dump.js`、`gorgon_trace.js`、`stalker_trace.js` | **加密主函数入口**。Stalker 追踪显示这里依次做 KSA（256 次循环）、PRGA（20 次）、handle（26 次） |
| `base + 0x259ac4` | `key_dump.js` | **读 key 的位置**：从 `x29 - 0x18` 读 8 字节（x29 为 fp），同时记录 `x21`、`x19`、`bufptr` |
| `libc.so` 的 `memcpy` | `trace_input.js`、`trace_input2.js`、`gorgon_trace.js`、`stack_gorgon.js` | 仅在 `active` 时记录 `returnAddress` 落在 `libmetasec_ml.so` 偏移 `0x1f0000~0x208000`（或 `0x1e0000~0x210000`）且 `n` 为 4/8/12/16/20/52 的调用：看到输入 20 字节拼装（MD5(query) 4B + MD5(body) 4B + 0 4B + `00 05 0a 04` + 时间戳 4B）和最终 `memcpy n=52` 写出 hex 字符串 |
| 线程 Stalker | `stalker_probe.js`、`stalker_trace.js`、`gorgon_trace.js`、`stack_scan.js`、`vm_calls.js` | `Stalker.follow(tid, {events:{call:true}, onReceive})`，把签名期间调用的模块内地址按顺序记下来；确定函数边界（调用点/返回点）和循环次数 |
| 内存扫描 | `memfind.js`、`memscan.js`、`inspect_in.js`、`inspect_in2.js` | 在签名完成后扫描进程内存，找 **256 字节的排列（S 盒，0~255 各出现一次）**，以及用逆 `handle` 公式解出中间 20 字节；反推 `handle` 变换 |

### 4.6 从探针输出到"算法成型"的过程（时间线）

1. **Oracle 消融**：确定 `X-Gorgon` 与 `X-Khronos` 成对、时间戳秒级、依赖 query 与 body、与 Cookie 无关。
2. **trace_input**：在 active 窗口内抓到 `memcpy n=12`（先写 MD5 前 4 字节 + 4 字节 MD5(body) + 4 字节 0）和 `n=20`（再加 `00 05 0a 04` + 4 字节时间戳）→ 反推出 **20 字节输入布局**。
3. **key_dump**：在 `base+0x259ac4` 看到实际读取的 8 字节 key = `4a 04 16 29 47 6c 05 40`；改表头（不同 `X-Gorgon` 第 3~6 字节）时 key 随之变化 → 归纳出 `key = {4a, H4, 16, H3, 47, 6c, H5, H2}`。
4. **Stalker + 内存扫描**：在 `+0x2598f0` 附近看到：
   - 先做 256 次循环：`j=(j+S[i]+key[i&7])&0xff; S[i]=S[j]`（单边写回，不是交换）→ **KSA 变种**；
   - 再做 20 次循环：`i=(i+1)&0xff; j=(j+S[i])&0xff; t=S[j]; S[i]=t; out^=S[(t+t)&0xff]` → **PRGA 变种**；
   - 最后对 20 字节做原位变换：`x=nibbleSwap(b[i]); y=b[(i+1)%20]; c=x^y; d=rbit8(c); e=d^20; b[i]=~e` → **handle**；
   - 内存里扫到排列 S 盒与逆变换后的 20 字节，与 `memscan.js` 中写好的逆函数 `gg(out, a)` 互相印证。
5. **写出 `gorgon_pure.py`**（纯 Python 复刻），对真机 11 组样本 + 看雪 TikTok 样本逐字节一致。
6. **写出 `XGorgon.java`**（纯 Java），用 `XGorgonCheck.java` 对同样的 11 组样本做回归，全部 `OK`。
7. **接入 `QishuiMediaV2Client`**：纯 Java 计算 `X-Gorgon` / `X-Khronos` / `X-SS-STUB` / `X-SS-REQ-TICKET`，直连 `POST /luna/media_v2`，脱机拿到 VIP 整曲 `video_model`。
8. **回归端到端**：`QishuiVipDownloadTest`、`QishuiOfflineFullFlowTest`、`QishuiMp3FormatTest` 在不插手机（adb/frida 指向不存在路径）的情况下通过，实测《倒带》《平凡之路》lossless FLAC 解密成功。

---

## 五、第四阶段：Native 定位（`libsscronet.so` → `libmetasec_ml.so`）

### 5.1 为什么先看 `libsscronet.so`

App 的 HTTP 栈是 Cronet（Chromium 网络栈）+ TTNet。`find_str.js` 在 `libsscronet.so` 里找到 `x-gorgon` 等字符串，说明这一层负责**组织并发送**带签名的请求，但它只是"使用签名"；继续用 `scan_xref.js` 扫 ADRP 交叉引用，发现它引用的签名生成函数跳到了另一个库。结合 `probe_exports.js` 看到的导出符号与 Frida 追踪的调用栈（`stack_gorgon.js` / `stack_scan.js` 输出里的返回地址），最终锁定到 **`libmetasec_ml.so`**。

### 5.2 `libmetasec_ml.so` 里的关键偏移（本 App 22.0.0 专用）

> 偏移随版本变化，换版本需要重新用字符串/Stalker 定位；以下是 22.0.0 实测值。

| 地址（基址 + 偏移） | 含义 | 怎么找到的 |
| --- | --- | --- |
| `+0x163c7c` | 高层签名分发入口；`args[0] == 50331649`（`0x03000001`）表示走 `X-Gorgon` 分支 | `call_sec.js` / `crypto_trace.js` 追踪调用参数，看到 `0x03000001` 判定值 |
| `+0x2598f0` | **主加密函数**：拼 20 字节输入 → KSA → PRGA → handle → 写 52 字符 hex | `stack_gorgon.js` 用 `memcpy n=52` 的 returnAddress 反推；Stalker 追踪 KSA/PRGA 循环 |
| `+0x259974` | 写入常量 `0x6c47164a`（key 里的 `4a 16 47 6c` 部分） | 反汇编/内存对比 |
| `+0x259ac4` | 从 `x29-0x18` 读出 8 字节 key（`key = 4a 04 16 29 47 6c 05 40` 对应表头 `84 04 40 29 04 05`） | `key_dump.js` 在这个地址 hook，打印 `x29-0x18` 的 8 字节 |

### 5.3 表头（raw header）是什么

`X-Gorgon` 最终 26 字节的**前 6 字节是原始头**：

```
84 04 H2 H3 H4 H5
```

- 本 App 实测常出现的组合：`84 04 40 29 04 05`、`84 04 c0 0d 04 05`、`84 04 00 0e 04 05`、`84 04 60 b4 04 05`、`84 04 c0 0c 04 05`、`84 04 c0 7c 00 01` 等。
- `H2~H5` 在 native 侧来自一些指针/状态（所以不同请求会有略微不同的 H 值），但 **key 是由 H2~H5 自洽推导出来的**，因此纯 Java 可以固定 `H = 40 29 04 05`，生成合法签名。
- 经验：服务端只校验**时间戳新鲜度**与**签名/载荷一致性**，并不要求某一次具体的 H 组合。实测固定 `84 04 40 29 04 05` + 正确 20 字节输入即可通过 `media_v2`。

---

## 六、第五阶段：X-Gorgon 算法还原（逐行详解 + 算例）

> 对应代码：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/XGorgon.java`
> Python 对照：`.tmp-luna/gorgon_pure.py`
> 该算法是 0x8404 版本（本 App 22.0.0 / TikTok 新版同系），输出 26 字节（52 位小写 hex）。

### 6.1 输入参数

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `query` | String | 请求 URL 的**原始 query 串**（不含前导 `?`，顺序/编码与真正发出的完全一致）。GET 请求也必须有这个值，可传空串 |
| `ts` | long（秒） | 秒级时间戳。**必须与请求头 `X-Khronos` 相等**，且是当前时间（服务端校验新鲜度） |
| `body` | byte[] | 请求体原始字节；GET 或无 body 传 `null` 或空数组 |
| `header`（重载） | int[6] | 默认 `HEADER = {0x84, 0x04, 0x40, 0x29, 0x04, 0x05}`；仅回归测试用其它表头 |

### 6.2 第一步：组装 20 字节签名输入 `inp[20]`

```
偏移   长度   内容
[0..3]  4B   MD5(query 的 UTF-8 字节)[0..3]        // 取 MD5 摘要的前 4 字节
[4..7]  4B   body 非空 ? MD5(body)[0..3] : 00 00 00 00
[8..11] 4B   00 00 00 00                            // 保留 / 全 0
[12..15]4B   00 05 0a 04                            // 本 App 22.0.0 版本常量
[16..19]4B   ts 的大端 uint32（>>>24, >>>16, >>>8, ts）
```

对应 Java 代码：

```java
byte[] md5q = md5((query == null ? "" : query).getBytes(UTF_8));
byte[] stub = (body == null || body.length == 0) ? new byte[16] : md5(body);
inp[0..3] = md5q[0..3];
if (body != null && body.length > 0) inp[4..7] = stub[0..3];   // 否则保持 0
inp[8..11] = 0;
inp[12]=0x00; inp[13]=0x05; inp[14]=0x0a; inp[15]=0x04;
inp[16]=(ts>>>24)&0xff; inp[17]=(ts>>>16)&0xff;
inp[18]=(ts>>>8)&0xff;  inp[19]=ts&0xff;
```

> 说明：`inp[12..15]` 在 TikTok 样本里可能是 `00 05 00 05` 或字节序变体；公众号/看雪文章里提到不同版本会换常量。本 App 22.0.0 实测固定 `00 05 0a 04`。

### 6.3 第二步：由表头推导 8 字节 key

设表头 6 字节为 `[0x84, 0x04, H2, H3, H4, H5]`（默认 H2=0x40, H3=0x29, H4=0x04, H5=0x05）：

```
key[0..7] = { 0x4a, H4, 0x16, H3, 0x47, 0x6c, H5, H2 }
```

默认表头 → `key = 4a 04 16 29 47 6c 05 40`。

- 对应 native：`+0x259ac4` 从 `x29-0x18` 读 8 字节；`+0x259974` 写常量 `0x6c47164a`（即 `4a 16 47 6c` 四个固定字节）。
- 对应 Java：`int[] key = {KEY_FIXED[0], h4, KEY_FIXED[1], h3, KEY_FIXED[2], KEY_FIXED[3], h5, h2};`
  其中 `KEY_FIXED = {0x4a, 0x16, 0x47, 0x6c}`。

### 6.4 第三步：变种 KSA（密钥调度）

标准 RC4 KSA 的循环体是 `swap(S[i], S[j])`，这里不是。逐行：

```java
int[] s = new int[256];
for (int i = 0; i < 256; i++) s[i] = i;
int j = 0;
for (int i = 0; i < 256; i++) {
    j = (j + s[i] + key[i & 7]) & 0xff;  // key 每 8 字节循环；j 模 256
    s[i] = s[j];                          // ★ 单边写回：不是 swap，s[j] 不变
}
```

要点：
- `key[i & 7]` 是 8 字节 key 的循环使用；
- **`s[i] = s[j]`**，没有 `s[j] = 旧s[i]`，所以最后 `s` 不再是一个简单置换（会有重复值），但 PRGA 正是按这个状态工作的，不能"修正"成标准 swap。

### 6.5 第四步：变种 PRGA（逐字节生成并异或）

```java
byte[] out = inp.clone();
int i = 0, j = 0;
for (int n = 0; n < out.length; n++) {        // 本算法只做 20 次（inp 长度）
    i = (i + 1) & 0xff;
    j = (j + s[i]) & 0xff;
    int t = s[j];
    s[i] = t;                                  // ★ 还是单边：把 s[j] 写给 s[i]
    out[n] ^= (byte) s[(t + t) & 0xff];        // ★ 取 2*t mod 256 位置的 S 值异或
}
```

要点：
- `s[i] = t`（`t = s[j]`），同样没有互换 `s[j]`；
- 异或下标是 `(t + t) & 0xff`，不是 `t`。

### 6.6 第五步：handle 混淆（20 字节原位串行更新）

```java
int n = data.length;                 // 20
byte[] b = data.clone();
for (int i = 0; i < n; i++) {
    int v = b[i] & 0xff;
    v = ((v >> 4) | (v << 4)) & 0xff;      // ① nibble swap：高 4 位与低 4 位互换
    int y = b[(i + 1) % n] & 0xff;         // ② 取下一个字节（i=19 时回绕到 b[0]）
    int c = v ^ y;                          // ③ 异或
    int d = Integer.reverse(c) >>> 24;      // ④ rbit8：8 位比特反转（c 只有低 8 位）
    int e = d ^ n;                          // ⑤ 异或长度 20（0x14）
    b[i] = (byte) (~e & 0xff);              // ⑥ 按位取反
}
```

**原位更新顺序**：`b[i]` 写回后，后续步骤读 `b[i]` 时拿到的就是新值；`y = b[(i+1)%20]` 在 `i=0..18` 时还是尚未处理的旧值，只有 `i=19` 时 `b[0]` 已被更新过。所以循环顺序不能换成"先算全部再写回"。

**逆变换**（`memscan.js` 里用来在内存中反推中间 20 字节）：

```
rev(n)  = ((n & 0x0f) << 4) | ((n >> 4) & 0x0f)      // nibble swap
rbit(n) = 8 位比特反转
前向：b[i] = 0xff ^ rbit(rev(a) ^ c) ^ 20   (a=旧 b[i], c=当前 b[(i+1)%20])
反推：y = gg(out, a) = rbit(out ^ 0xff ^ 20) ^ rev(a)
      // 从 out 反推下一个字节 y，逐字节恢复原 20 字节
```

### 6.7 第六步：拼最终 26 字节并编码

```
raw26 = [0x84, 0x04, H2, H3, H4, H5] || handle(out 20B)
X-Gorgon = lowerhex(raw26)      // 52 个十六进制字符
```

Java 输出拼装：

```java
StringBuilder sb = new StringBuilder(64);
sb.append("8404");
sb.append(String.format("%02x%02x%02x%02x", h2, h3, h4, h5));
for (byte b : y) sb.append(String.format("%02x", b & 0xff));
```

### 6.8 配套请求头

| 请求头 | 值 | 来源 |
| --- | --- | --- |
| `X-Gorgon` | 上面算出的 52 位小写 hex | `XGorgon.gorgon(query, ts, body)` |
| `X-Khronos` | 与 `gorgon` 里用的 `ts` **完全相同的秒级时间戳**字符串 | `String.valueOf(ts)` |
| `X-SS-STUB` | `MD5(body)` 的**大写** hex；无 body 为空/不传 | `XGorgon.ssStub(body)` |
| `X-SS-REQ-TICKET` | 毫秒时间戳字符串（`System.currentTimeMillis()`） | `nowMs` |
| `Cookie` | `sessionid=<App sessionid>;`（aid=8478，App 端登录态） | 配置 `qishui.appSessionid` / DB / 系统属性 |
| `User-Agent` | `okhttp/3.14.9` | 实测可用 |

`QishuiMediaV2Client.buildQuery(nowMs)` 的最小可用 query：

```
device_platform=android&os=android&ssmix=a&_rticket=<nowMs>&aid=8478&app_name=luna&version_code=100220030&version_name=22.0.0&manifest_version_code=100220030&update_version_code=100220030
```

`buildBody(trackId)`：

```json
{"media":[{"id":"<trackId>","type":"track"}],"scene":"load_guide_user_track_list","limited_free_scene":2}
```

> **注意**：`gorgon` 的 `query` 必须和真正 URL 里的 query 一字不差（包括参数顺序、值、编码）；`body` 必须和实际发送的字节完全一致（包括空格/字段顺序），否则服务端校验不过。`QishuiMediaV2Client` 是先拼好 query/body 字符串，再用**同一份字符串**去签名和发送，避免二次编码差异。

### 6.9 完整算例（带 body）

取：

```
query = device_platform=android&os=android&ssmix=a&_rticket=1797310822000&aid=8478&app_name=luna&version_code=100220030&version_name=22.0.0&manifest_version_code=100220030&update_version_code=100220030
ts    = 1797310822
body  = {"media":[{"id":"6696408449359562754","type":"track"}],"scene":"load_guide_user_track_list","limited_free_scene":2}
hdr   = 84 04 40 29 04 05
```

计算中间值：

```
MD5(query)          = fa66d0e5b180b89d64a404c8b65f94c2       → 取前 4 字节 fa 66 d0 e5
MD5(body)           = 4b062d0943dfa30f2c67869c7c1b2e4f       → 取前 4 字节 4b 06 2d 09
X-SS-STUB           = 4B062D0943DFA30F2C67869C7C1B2E4F       （大写 hex）
ts 大端 4B          = 6b 20 c9 66

inp[20]             = fa66d0e5 4b062d09 00000000 00050a04 6b20c966
                      = fa66d0e54b062d090000000000050a046b20c966
key[8]              = 4a 04 16 29 47 6c 05 40

after KSA+PRGA (20B)= 4a bc 0c 0d 96 cd 53 9b ef 92 dc b5 b9 d2 d6 79 a0 02 15 df
after handle  (20B)= f3 08 58 89 ce 1a 9e 81 dd 44 f5 ac 79 34 c3 07 fb 47 9a 9b

raw26               = 840440290405 f3085889ce1a9e81dd44f5ac7934c307fb479a9b
X-Gorgon            = 840440290405f3085889ce1a9e81dd44f5ac7934c307fb479a9b
X-Khronos           = 1797310822
X-SS-STUB           = 4B062D0943DFA30F2C67869C7C1B2E4F
```

### 6.10 无 body 算例（回归样本）

```
query = device_platform=android&os=android&ssmix=a&aid=8478&app_name=luna&version_code=100220030
ts    = 1797310822
body  = （空）
hdr   = 84 04 40 29 04 05

MD5(query)[0:4] = ac 70 8f 42
inp[20]         = ac708f42 00000000 00000000 00050a04 6b20c966
                  = ac708f42000000000000000000050a046b20c966
key[8]          = 4a 04 16 29 47 6c 05 40
X-Gorgon        = 8404402904053d74120583a84588dd44f5ac7934c307fb479ae8
```

> 这一条就是 `XGorgonCheck.java` 和 `gorgon_pure.py` 里的第 1 组真机样本，逐字节吻合。

### 6.11 改用其它表头的回归样本（节选）

`XGorgonCheck.java` / `gorgon_pure.py` 里保存的真机样本（同一 query，无 body）：

| ts | 表头 H2..H5 | 期望 X-Gorgon |
| --- | --- | --- |
| 1797310822 | `40290405` | `8404402904053d74120583a84588dd44f5ac7934c307fb479ae8` |
| 1797310424 | `c00d0405` | `8404c00d0405afb9221fb95b4017a1ddc3f294b3ee19503b6936` |
| 1797310425 | `000e0405` | `8404000e04050abb0b8ea4ab54a4749010faf00a75b878bdfc4c` |
| 1797310425 | `60b40405` | `840460b4040563416f52456732c8d5d476ee6f550e0f7b807c21` |
| 1797310427 | `60b40405` | `840460b4040563416f52456732c8d5d476ee6f550e0f7b803c25` |
| 1797310428 | `c00d0405` | `8404c00d0405afb9221fb95b4017a1ddc3f294b3ee19503b4934` |
| 1797310601 | `c00c0405` | `8404c00c04050d8eff487fb17af2f1ff3863cee95f2b016e3c9a` |
| 1797308886 | `c07c0001` | `8404c07c000121ad718c283910423541103a530056ae27daba2e` |

另有看雪 TikTok 样本（头部 `84 04 a0 48 00 00`，输入 `11fdbf1400000000000000002005000569baa7f5`，key 按公式推 `4a 00 16 48 47 6c 00 a0`）输出 `ee5058dbfb98bb0c48a807d688d9516d32e8dd0d`，也一致。

### 6.12 为什么"固定表头也能过"

- 服务端验签逻辑是：用同一套算法（按收到的 `X-Gorgon` 前 6 字节反推 key）重算 26 字节，比对后 20 字节；同时校验 `X-Khronos` 在允许时间窗内、以及 `MD5(body)` 与 `X-SS-STUB` 一致。
- 表头 H2~H5 在客户端只是参与 key 推导的公开数，**没有服务端登记的"必须值"**。所以固定 `84 04 40 29 04 05` 完全合法。
- 不能复用的原因只有一个：**时间戳过期**（`X-Gorgon` 内嵌 `ts`，`X-Khronos` 必须等于它且新鲜）。这正是之前"重放旧抓包头返回 200 + 0 字节"的根本原因，不是"算法算错了"。

---

## 七、现在的算法都来自哪个 class

> 用户最关心的一句：**现在 Java 项目里跑的算法是哪个类、跟 native 什么关系**。

### 7.1 `XGorgon` —— App 端请求签名（唯一一个从 native 完整还原的算法）

- 文件：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/XGorgon.java`
- 包名：`com.sqmusicplus.v3.plug.qishui.util`
- 方法与作用：
  | 方法 | 作用 |
  | --- | --- |
  | `public static String gorgon(String query, long ts, byte[] body)` | 生产用：固定表头 `84 04 40 29 04 05`，生成 52 位 hex |
  | `public static String gorgon(String query, long ts, byte[] body, int[] header)` | 回归/测试用：可传任意 6 字节表头 |
  | `public static String ssStub(byte[] body)` | 计算 `X-SS-STUB`（body 的 MD5 大写 hex） |
  | `private static int[] ksa(int[] key)` | 变种 KSA（256 循环，单边写回） |
  | `private static byte[] prgaXor(int[] s, byte[] data)` | 变种 PRGA（`i/j` 更新、`s[i]=t`、`s[(t+t)&0xff]` 异或） |
  | `private static byte[] handle(byte[] data)` | 20 字节原位混淆（nibbleSwap → xor next → rbit8 → xor 20 → not） |
  | `static byte[] md5(byte[] data)` | MD5 包装 |
  | `public static byte[] debugInput(String query, long ts, byte[] body)` | 测试/诊断：返回 20 字节中间输入 |
- 调用方（唯一生产调用）：`QishuiMediaV2Client.captureTrackWithSession(...)`
  ```java
  long nowMs = System.currentTimeMillis();
  long ts = nowMs / 1000L;
  String query = buildQuery(nowMs);
  String body = buildBody(tid);
  byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
  String gorgon = XGorgon.gorgon(query, ts, bodyBytes);
  String stub = XGorgon.ssStub(bodyBytes);
  headers.put("X-Gorgon", gorgon);
  headers.put("X-Khronos", String.valueOf(ts));
  headers.put("X-SS-STUB", stub);
  headers.put("X-SS-REQ-TICKET", String.valueOf(nowMs));
  ```
- 算法来源：**不是来自任何 Java class**。Java 层（`NetworkParams`）只是转发，算法在 `libmetasec_ml.so` 基址 `+0x2598f0` 的主函数里；`XGorgon.java` 是依据 Frida 探针（真机 key、memcpy 输入/输出、Stalker 循环、内存 S 盒）用纯 Java 重写的实现，逐字节对齐 11 组真机样本 + 看雪样本。
- 其它类/脚本的同源关系：
  - `.tmp-luna/gorgon_pure.py`：同样的算法 Python 版（含样本表）；
  - `.tmp-luna/XGorgonCheck.java`：独立回归 `main`，直接调 `XGorgon.gorgon` 比对 11 组样本；
  - `QishuiMediaV2Client` 是**协议封装**（拼 query/body + 调 `XGorgon` + 发请求 + 解析 `video_model`），不含加密算法本身。

### 7.2 `QishuiSpadeDecryptor` —— `spade_a` 解出 AES 密钥

- 文件：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiSpadeDecryptor.java`
- 来源：移植自 musicdl `SodaMusicClient` / `sodautils.SpadeDecryptor`，同时满足 qishui-api `audioDecryptor.js` 的 `extractKey` 规则；本机实测《倒带》`spade_a` → key `31ba49ace4734ab8bca9190c8d913837`，与解密结果一致。
- 方法：`extractKey(String playAuth)`、`decryptSpadeInner(byte[])`、`decodeBase36(byte)`、`bitCount(int)`、`isHexKey`、`hexToBytes`。
- 详细算法见第九节 9.1。

### 7.3 `QishuiAudioDecryptor` —— 密文 MP4 → 明文 FLAC/M4A

- 文件：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAudioDecryptor.java`
- 来源：移植自 musicdl `sodautils.AudioDecryptor`（原地回填 mdat + `enca→mp4a`），补充 qishui-api 的 FLAC-in-MP4 识别（`dfLa` → 裸 `.flac`）。
- 方法：`decrypt` / `decryptFile` / `findBox` / `parseStsz` / `parseSenc` / `decryptCtr` / `scanForFlacMetadata` / `buildFlacFile` / `replaceFirst` / `resolveOutputPath`。
- 详细算法见第九节 9.2。

### 7.4 `QishuiAppLoginClient` —— 登录参数 XOR 加密与纯请求登录

- 文件：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAppLoginClient.java`
- 来源：反编译 `classes21.dex` / `classes11.dex` 中 passport 登录 SDK 的 `StringUtils.encryptWithXor`、`send_code`、`sms_login`、`user/login` 等。
- 方法：`xorHex`、`sendSmsCode`、`smsLogin`、`passwordLogin`、`saveAppSessionid`、`extractSessionid`。
- 详细算法见第九节 9.3。

### 7.5 `QishuiMediaV2Client` —— `media_v2` 协议（签名算法的唯一生产调用点）

- 文件：`src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiMediaV2Client.java`
- 关键点：
  - `APP_AID = "8478"`、`APP_NAME = "luna"`、`APP_VERSION_CODE = "100220030"`、`APP_VERSION_NAME = "22.0.0"`；
  - `resolveAppSessionid(config)` 优先级：系统属性 `qishui.app.sessionid` → 数据库配置 `PLUG_QISHUI_APP_SESSIONID` → yml `qishui.appSessionid`；
  - `captureTrackWithSession(..., allowRenew)`：收到 `status_code == 1000006` 时调用 `QishuiSessionAutoRenew.renewIfNeeded` 续期并用新 sid 重试一次（`allowRenew=false` 防递归）；
  - 解析链路：根对象 `media[0].entity.track_wrapper.track`（也兼容其它嵌套）→ `player_info.video_model`（可能是字符串或对象）→ 二次 `parseObject` → `video_duration` 与 `video_list`。

### 7.6 其它工具类（非签名算法，但属于逆向产物）

| 类 | 文件 | 说明 |
| --- | --- | --- |
| `QishuiAppCapture` | `util/QishuiAppCapture.java` | 手机侧 Frida 取链驱动（释放脚本 → 跑 `phone_capture.py` → 解析 `video_model` → `parseStreams` / `pickStream` 选档）；成功缓存 5 分钟、失败负缓存 60 秒 |
| `QishuiAppChainExtractor` | `util/QishuiAppChainExtractor.java` | root 手机导出 `recent_played_<uid>.db`（含 `-wal`/`-shm`），SQLite 读 `cached_playable` 的 `playableJson`；`pullFile` 用「设备内 `su -c cp` 到 `/sdcard/.sqmusicplus_pull` → `adb pull`」（曾因 `adb exec-out su -c cat` 改字节导致 SQLite malformed 而改掉） |
| `QishuiSessionAutoRenew` | `util/QishuiSessionAutoRenew.java` | 自动续期（`AtomicBoolean` 锁 + 失败冷却 5 分钟 + 账号密码混淆存储 `0x5A` XOR + Base64） |
| `QishuiCarQrLoginClient` | `util/QishuiCarQrLoginClient.java` | 车机版抖音 OAuth 扫码（`open.douyin.com/oauth/get_qrcode` / `check_qrcode`，固定 `aid=1128`、`client_key=XXX`） |

---

## 八、Frida 桩位总表（生产 + 逆向期）

> "桩"分两类，**都不是当前默认运行路径**：
> 1. **历史兜底桩**（早期叫"生产桩"）：`src/test/resources/qishui/capture_tp.compiled.js`（源码 `.tmp-luna/frida-js/capture_tp.js`），由 `QishuiAppCapture` 在纯 Java 通道不可用时释放到 `<java.io.tmpdir>/qishui-phone-capture/`，配合 `phone_capture.py` 使用；需要 root 手机 + Frida，日常不用；
> 2. **逆向桩**：`.tmp-luna/frida-js/*.js`，只在逆向阶段用来定位算法/做 Oracle，不进生产。

### 8.1 历史兜底取链桩：`capture_tp.js`（Java 层，默认不启用）

Hook 目标全部是 App 运行期取链相关的 Java 类/方法：

| # | 目标类 | 方法 | 桩内做什么 | 产出字段 |
| --- | --- | --- | --- | --- |
| 1 | `com.luna.common.arch.db.entity.PlayerInfo` | `setVideoModelString(String s)` | 在调用原方法前判断 `s.length > 200 && s.indexOf('"video_list"') >= 0`，命中则 `send({phase:'setter', mediaId, vm})` | 兜底通道：拿到 `video_model` 原文 |
| 2 | `com.luna.common.arch.db.entity.PlayerInfo` | `getVideoModelString()` | 返回值里含 `"video_list"` 时 `send({phase:'getter', mediaId, expireAt, urlPlayerInfo, vm})` | 兜底通道：从实体读 `video_model` 及过期时间/播放信息 |
| 3 | `com.luna.common.arch.playable.TrackPlayable` | `getPlayerInfo()`（`overloads[0]`） | **主通道**。调用原方法拿到 `PlayerInfo r` 后，`r.getVideoModelString()` 含 `video_list` 时，再取 `this.getTrack().getId()` / `getName()`、`r.getMediaId()`、`r.getUrlPlayerInfo()`、`r.getExpireAt()`，`send({phase:'playable', trackId, name, mediaId, urlPlayerInfo, expireAt, vm})` | 带 `trackId`，可按目标曲目精确匹配 |
| 4 | — | 脚本末尾 | `send({phase:'ready'})` | 通知 Python 驱动桩已安装完，可以触发深链 |

**触发方式（关键）**：

```bash
adb -s <serial> shell am start -a android.intent.action.VIEW \
  -d 'luna://luna.com/playing?track_id=<trackId>'
```

App 响应深链、内部请求 `media_v2`、把结果转成 `PlayerInfo` 并交给 `TrackPlayable` 时，第 1/2/3 号桩就能截获完整的 `video_model` JSON。

**为什么当年用 hook（历史）**：单曲播放结果只在内存里，`recent_played_<uid>.db` 的 `cached_playable` 表只存推荐队列预取项，所以旧方案实时取链靠 Frida hook，DB 导出只对"进过队列预取"的曲目有效。**现在实时取链走纯 Java `media_v2`，不需要 hook。**

### 8.2 生产驱动：`phone_capture.py`（`src/test/resources/qishui/`）

1. `adb forward tcp:27042 tcp:27042`；
2. `adb shell su -c 'pidof com.luna.music'` 找 pid；找不到就 `monkey -p com.luna.music -c android.intent.category.LAUNCHER 1` 拉起再等 5 秒；
3. `frida.get_device_manager().add_remote_device("127.0.0.1:27042").attach(pid)`；
4. `session.create_script(capture_tp.compiled.js 内容)`，监听 `message`：`phase == "ready"` 置就绪；`vm` 含 `"video_list"` 的收集；`phase == "playable"` 且 `trackId == 目标` 的作为命中；
5. 就绪后发深链 `am start -a android.intent.action.VIEW -d 'luna://luna.com/playing?track_id=<id>'`；
6. 最多等 `TIMEOUT` 秒，命中则写 `<out_json>`：`{"trackId","name","mediaId","expireAt","urlPlayerInfo","videoModel"}`；`session.detach()`。

`QishuiAppCapture` 把输出解析为 `capture` 对象（`videoModel` 原始字符串、`videoDurationSec` 等），再用 `parseStreams` / `pickStream` 选档位。

### 8.3 逆向期桩：Java 层 Oracle（`.tmp-luna/frida-js/`）

| 脚本 | 桩/调用 | 用途 |
| --- | --- | --- |
| `oracle.js` | `Java.use('com.bytedance.frameworks.baselib.network.http.NetworkParams')` → `tryAddSecurityFactor(url, map)` | 对固定 URL/headers 打印安全头，判断哪些头由它生成 |
| `oracle_rpc.js` | 同上，封装成 `rpc.exports.sign(url, headersJson)` | 外部 Python 批量 oracle 调用（`oracle_ablate*.py`、`oracle_replay.py`） |
| `key_dump.js` | `NetworkParams` 准备 + native `Interceptor.attach(base+0x2598f0 / +0x259ac4)` | 打印实际 8 字节 key（`x29-0x18`）、`x21`、`x19`、buf | 
| `probe_classes.js` / `probe.js` / `probe_sec.js` / `probe_exports.js` | 枚举类、反射字段、模块导出符号 | 找到 `NetworkParams`、`TTAppSecurityManager`、类名与方法签名 |
| `probe_body.js` / `probe_body2.js` / `probe_handle.js` / `probe_parse.js` / `probe_tp.js` / `probe_track.js` | hook 各种 `PlayerInfo`/`TrackPlayable` 相关方法 | 确定 `media_v2` 响应如何转成 `PlayerInfo`，以及 `video_model` 字段去向 |

### 8.4 逆向期桩：Native 层（`libmetasec_ml.so` / `libsscronet.so` / `libc.so`）

| 脚本 | 目标 | 地址/方式 | 作用 |
| --- | --- | --- | --- |
| `find_str.js` | `libsscronet.so` 内存 | 扫描 ASCII `x-gorgon`/`x-argus`/`x-ladon`/`x-khronos` | 找到字符串地址（`0x6efe884891` 等） |
| `scan_xref.js` | `libsscronet.so` 可执行段 | 解析 ARM64 `ADRP+ADD` / `ADRP+STR` 指令，找引用这些字符串的代码 | 定位头信息处理代码 |
| `call_sec.js` / `crypto_trace.js` / `ctrace.js` | `libmetasec_ml.so` | `Interceptor.attach` 到 `+0x163c7c`，过滤 `args[0] == 50331649`（`0x03000001`） | 确认签名分支入口及调用参数 |
| `stack_gorgon.js` | `libmetasec_ml.so` + `libc.so` | `+0x163c7c` 门控；hook `libc.so` 的 `memcpy`，当 `n==52` 且数据以 `84 04` 开头时打印调用者 `returnAddress`、寄存器、栈 | 抓最终 26 字节输出的调用点（`+0x2598f0` 附近） |
| `gorgon_trace.js` | `libmetasec_ml.so` | 在 `+0x163c7c` 门控下 hook `memcpy`，用时间戳 4 字节识别签名开始，用 `n==52` 识别结束；线程 `Stalker.follow(tid, {events:{call:true}})` | 记录签名期间所有模块内 call 地址，划出函数边界 |
| `trace_input.js` / `trace_input2.js` | `libc.so memcpy` | `returnAddress` 落在 `0x1f0000~0x208000`，记录 `n` 和 buffer hex | 看到 12→20 字节输入拼装与 52 字节输出 |
| `gorgon_seeds.js` | `libc.so memcpy` | 记录 `n` 为 8/4/52/16/12 且返回地址在 `0x1e0000~0x210000` 的调用序列 | 找输入拼装的"种子"（MD5 前 4 字节、时间戳等） |
| `key_dump.js` | `libmetasec_ml.so +0x2598f0` / `+0x259ac4` | `+0x2598f0` 进函数置 `seen=false`；`+0x259ac4` 读 `x29-0x18` 的 8 字节及 `x21`、`x19`、buf | 拿到真机 key `4a041629476c0540` |
| `stalker_probe.js` / `stalker_trace.js` / `stack_scan.js` / `vm_calls.js` | 线程级 Stalker | `Stalker.follow(tid, {events:{call:true}, onReceive})` | 跟踪签名线程调用序列、定位循环（256/20/26 次） |
| `memfind.js` / `memscan.js` / `inspect_in.js` / `inspect_in2.js` | 进程内存 | 扫描 256 字节排列（KSA 后的 S 盒）；用 `invHandle` 反推 handle 前的 20 字节 | 验证 KSA/PRGA/handle 的中间态，反推 handle 公式 |
| `live_capture.js` / `capture_all.js` / `capture_http.js` / `capture_urls.js` / `capture_abort.js` | Java 网络层/Cronet | hook 请求构造与响应、记录 URL/headers/body | 抓 `/luna/media_v2` 的完整请求与响应、确认 URL/body 结构 |
| `probe_native.js` / `probe_parse.js` / `probe_p2.js` / `probe_acvr.js` / `probe_cr_methods.js` | 各类 | 探测 native 调用与解析流程 | 辅助定位 |

### 8.5 `memscan.js` 里的逆 handle（证明公式）

`memscan.js` 中已写入逆变换（用于在进程内存里反推 handle 之前的数据）：

```js
function rbit(n) { var r = 0; for (var i = 0; i < 8; i++) r = (r << 1) | ((n >> i) & 1); return r; }
function rev(n)  { return ((n & 0xf) << 4) | ((n >> 4) & 0xf); }
function ff(a, c) { return (0xff ^ rbit(rev(a) ^ c) ^ 20) & 0xff; }  // 前向：给定旧 a 与下一个 c → 新 b[i]
function gg(out, a) { return (rbit(out ^ 0xff ^ 20) ^ rev(a)) & 0xff; } // 逆向：给定新 out 与旧 a → 下一个 c
```

这与 `XGorgon.handle` 的六步逐行等价。

---

## 九、关联算法详解：spade_a / CENC-AES-CTR / 登录 XOR / DB 取链

> 取链成功后，下载到的是**加密的 MP4/M4A**；`media_v2` 的 `encrypt_info` 给了 `spade_a`。需要三步把它变成能播的 FLAC/M4A。

### 9.1 `spade_a` → AES-128 密钥（`QishuiSpadeDecryptor.extractKey`）

输入 `playAuth` 即 `encrypt_info.spade_a`（Base64 文本，例如 `krwc+2WMLtxXpSvuZKQo3VOTKulTuRroU5ID7lGnHfZQuxiSkg==`）。

```
1) data = Base64_MIME_decode(playAuth.trim())                 // 忽略非字母表字符
2) paddingLength = (data[0] ^ data[1] ^ data[2]) - 48
3) inner = data[1 .. len(data)-paddingLength)                 // 去掉首字节 + 尾部 padding
4) 对 inner 逐字节做内层还原：
      buffer = [0xFA, 0x55] || inner
      result[i] = ((inner[i] ^ buffer[i]) - bitCount(i) - 21) mod 255   // 负数时取 Math.floorMod(...,255)
   （注意 buffer 的下标 i 从 0 开始：result[0] 用的是 buffer[0]=0xFA；
     result[1] 用的是 buffer[1]=0x55；result[i>=2] 用的是 inner[i-2]，即整体错位 2 字节）
5) skip = decodeBase36(result[0])    // '0'-'9'→0-9, 'a'-'z'→10-35，其它→0xFF
6) end = 1 + (len(data) - paddingLength - 2) - skip
7) keyHex = new String(result[1 .. end), UTF-8)   // 32 位 hex = AES-128 key
```

实例（《倒带》lossless）：

| 步骤 | 值 |
| --- | --- |
| `spade_a` | `krwc+2WMLtxXpSvuZKQo3VOTKulTuRroU5ID7lGnHfZQuxiSkg==` |
| Base64 解码（37 字节） | `92bc1cfb658c2edc57a52bee64a428dd53932ae953b91ae8539203ee51a71df650bb189292` |
| `paddingLength` | `(0x92 ^ 0xbc ^ 0x1c) - 48 = 0x32 - 0x30 = 2` |
| `inner` | `bc1cfb...b18929`（去掉首字节 `92` 与尾 2 字节） |
| `result[0]` | `49`（`'1'`）→ `skip = 1` |
| `end` | `1 + (37 - 2 - 2) - 1 = 33` |
| **AES-128 key** | `31ba49ace4734ab8bca9190c8d913837` |

（《晴天》spatial-324k：`kLwe8E65CfdHjjryRr08w3OOC/J3ojzscKs6+kSEC82LisN4eA==` → key `5693076cfed8bf67aed9363029ef60f1`。）

### 9.2 MP4 密文 → 明文音频（`QishuiAudioDecryptor.decrypt`）

容器是 ISO BMFF（MP4）加密样本，加密方法是 `cenc-aes-ctr`（MP4 CENC，AES-128-CTR 逐样本）：

```
1) 找 moov：Box 解析（大端 4B size + 4B type；size==1 时后面 8B 为 64 位长度）
   moov → trak → mdia → minf → stbl
2) 在 stbl 里找 stsz：解析样本表
   - 固定样本大小字段非 0 → 全部同样大小
   - 否则读 sample_count 个 4 字节 size
3) 找 senc（优先 moov 内，其次 stbl 内）：解析每样本的 IV
   - flags = u32(sencData[0..3]) & 0x00FFFFFF
   - sampleCount = u32(sencData[4..7])
   - 每个样本读 8 字节 IV，补 8 字节 0 组成 16 字节 counters
   - 若 (flags & 0x02) != 0（subsample 加密）：跳过 2 字节 subSampleCount + 6*count 字节
4) 找 mdat：从 mdat 数据区（offset+8）开始，按 stsz 的每个样本 size 顺序切
   对每个有 IV 的样本：AES/CTR/NoPadding，用该样本 16 字节 counters 解密该样本；
   超出 senc 记录的样本按明文复制
5) 判断输出类型：
   - 在 stsd 中扫描 ASCII 'dFLa'（实际是 'dfLa'）：找到后取该 box 内容（去掉 4 字节 size 前缀），
     在前面加 'fLaC' 魔数 + 其余 metadata，再拼解密后的样本 → 写出 .flac
   - 否则（普通 AAC/M4A）：
       把解密后的样本原地回填到 mdat 数据区（要求长度与 mdat-8 完全一致）；
       在 stsd 里把首个 'enca' 改成 'mp4a'（等长替换，不动偏移）；
       写出 .m4a
```

实测：

| 曲目 | 档位 | 密文大小 | 输出 | 样本数 | key |
| --- | --- | --- | --- | --- | --- |
| 倒带 | lossless（flac/mp4） | 33,183,417 B | `.flac` 33,151,533 B | 2548 | `31ba49ace4734ab8bca9190c8d913837` |
| 晴天 | spatial 324k（aac/m4a） | 4,678,614 B | `.m4a` | 4972 | `5693076cfed8bf67aed9363029ef60f1` |

`ffprobe` 校验：倒带 flac `266.146667s / 996489bps / 44.1kHz / 2ch`；晴天 m4a `aac 115.402993s / 324332bps`；`ffmpeg -af volumedetect` 显示 `mean_volume: -11.3 dB`、`max_volume: 0.0 dB`，非静音/噪声。

### 9.3 App 端请求登录的参数 XOR（`QishuiAppLoginClient.xorHex`）

来自反编译 passport SDK 的 `StringUtils.encryptWithXor`：

```
原文 UTF-8 字节 → 每字节 ^ 0x05 → 转小写 hex 字符串（2 字符/字节）
例："13800138000" → 字节 31 33 38 30 30 31 33 38 30 30 30
                 → ^0x05 后 34 36 3d 35 35 34 36 3d 35 35 35
                 → "34363d353534363d353535"
```

参与加密的字段：`mobile`、`code`、`password`、`type`、`unbind_exist`、`email`、`account`、`username` 等；`mix_mode=1`、`captcha` 明文。公共参数必须放在表单 body（否则 `2156 DID_EMPTY`）；query 带 `passport-sdk-version=60651&request_from_account_sdk=1&is_from_ttaccountsdk=1`；CSRF：Cookie `passport_csrf_token` + 头 `x-tt-passport-csrf-token`。登录成功后从 `Set-Cookie: sessionid=<v>` 取 App 端 sessionid。

**SDK 请求头（2026-12-17 实测补齐，`QishuiAppLoginClient.signedHeaders`）**：`User-Agent: com.luna.music/100220030 (...)`（App 形态）+ `sdk-version: 2` + `X-Khronos`（秒）+ `X-SS-STUB`（body MD5 大写）+ `X-Gorgon`（0x8404，query+body）+ `X-SS-REQ-TICKET`（毫秒）；无需 `X-Argus`/`X-Ladon`。缺 `sdk-version` 时 App UA 返回 `14 请使用SDK接入`。

**上游限制（实测，勿再当“已可用”）**：
- `error_code=7 访问太频繁`：出口 IP/设备被风控限流（换号/换随机设备号/换 aid/换域名均无效），只能等风控解除或换出口网络；SDK 头齐全时也可能返回它。
- `error_code=16 该应用无权限`：`/passport/user/login/`、`/passport/mobile/login/` 对 aid=8478 恒返回 16，汽水音乐 App 端未开放密码登录，只能走短信验证码。
- `/service/2/device_register/` 纯请求返回 `{"device_id":0,"install_id":0}`，未能纯请求注册新设备。

### 9.4 DB 取链（`QishuiAppChainExtractor`）

- 目录：`/data/data/com.luna.music/databases/`；文件名 `recent_played_<uid>.db`（同时有占位 `recent_played_0.db`，取**名字最长的那个**），并拉取 `-wal`/`-shm`（最新写入在 WAL 里）。
- 导出方式：`su -c 'mkdir -p /sdcard/.sqmusicplus_pull && cp <src> <dst> && chmod 666 <dst>'` → `adb pull`（不能用 `adb exec-out su -c cat`，二进制会被改字节导致 SQLite `database disk image is malformed`）。
- 查询：`SELECT playableJson FROM cached_playable WHERE id = ?`。
- 解析：`playableJson` 里递归找 `video_list`（`video_model` 是**嵌套 JSON 字符串**，遇到以 `{`/`[` 开头且含 `video_list` 的字符串要二次 `parseObject`）；每项取 `main_url` / `video_meta{quality,bitrate,size}` / `encrypt_info{encrypt,kid,spade_a}`。
- 局限：只覆盖进过播放队列预取（`cached_playable`）的曲目；单曲播放不写这张表。

---

## 十、验证体系与回归样本

### 10.1 算法级

| 验证 | 命令/方式 | 结果 |
| --- | --- | --- |
| Python 纯复刻 vs 真机 11 组样本 + 看雪样本 | `cd .tmp-luna && python gorgon_pure.py` | 全部 `OK`，末行 `ALL OK` |
| Java 实现回归 | 编译运行 `.tmp-luna/XGorgonCheck.java`（调 `XGorgon.gorgon(query, ts, null, hdr)` 比对 11 组样本）；另 `QishuiSelfTest` | 全部 `OK / JAVA GORGON ALL OK` |
| Oracle 对比 | `oracle_ablate*.py` 调 `oracle_rpc.js` 的 `rpc.exports.sign`，与 `gorgon_pure.gorgon` 比对 | 输入布局、时间戳、body、表头关系全部吻合 |

### 10.2 接口级（纯 Java 脱机，禁用手机）

```bash
cd /d/code/simple_sq_musuc_plus
CP="target/classes;target/test-classes;$(cat target/cp.txt)"
# 端到端（搜索→取链→下载→解密→ffprobe）
java -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiEndToEndTest 倒带
# VIP 整曲下载（生产入口 QishuiHander.getDownloadUrl）
java -Dadb.path=Z:/__no_phone__/adb.exe -Dfrida.python=Z:/__no_phone__/python.exe \
     -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiVipDownloadTest 平凡之路
# 免费曲 + VIP 曲全流程
java -Dadb.path=Z:/__no_phone__/adb.exe -Dfrida.python=Z:/__no_phone__/python.exe \
     -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiOfflineFullFlowTest 倒带 仙剑奇侠志
# 320 MP3 转码
java -Dffmpeg.path=D:/SDK/ffmpeg/bin/ffmpeg.exe -Dffprobe.path=D:/SDK/ffmpeg/bin/ffprobe.exe \
     -Dadb.path=Z:/__no_phone__/adb.exe -Dfrida.python=Z:/__no_phone__/python.exe \
     -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiMp3FormatTest 倒带 晴天
```

关键实测结果（2026-12-15，全部 `source=media_v2_offline`，adb/frida 路径故意指向不存在）：

| 曲目 | 类型 | 档位 | 密文 | 产物 | ffprobe |
| --- | --- | --- | --- | --- | --- |
| 倒带 `6696408449359562754` | VIP | lossless 997k flac | 33,183,417 B | `.flac` 33,188,258 B | flac 266.147s / 997kbps |
| 平凡之路 `7274551160596498486` | VIP | lossless 879k flac | 33,221,023 B | `.flac` 33,272,754 B | flac 302.12s / 881kbps |
| 仙剑奇侠志 `7659315262824351760` | 免费 | lossless 1001k flac | — | `.flac` 24,826,579 B | flac 198.0s / 1003094bps |
| 晴天 `7402972976926672911` | 免费 | 无 lossless → spatial 324k aac | 4,678,614 B | `.m4a` | aac 115.4s / 324kbps |

### 10.3 其它回归

- `QishuiSelfTest`：31 项通过；
- `QishuiAppLoginTest`：11 项（xorHex、sessionid Cookie 解析、参数校验）；
- `QishuiSessionAutoRenewTest`：29 项（混淆往返、掩码、开关、冷却）；
- `QishuiDownloadSelfTest`、`QishuiMp3FormatTest`、`QishuiCarQrLoginTest` 均通过。

---

## 十一、踩过的坑与边界

1. **静态头/旧抓包重放必然失败**：`X-Gorgon` 内嵌秒级时间戳，`X-Khronos` 必须一致且新鲜；重放旧头 `media_v2` 返回 `200 + 0 字节`。这不是"动态签名算错了"，是过期。
2. **`media_v2` 只认 App 端 sessionid**：Web/PC 扫码登录拿到的 sessionid 调 `media_v2` 返回 `1000006 ERR_REQUEST_FORBIDDEN`；必须是 aid=8478 的 App 登录态（`qishui.appSessionid`）。
3. **query/body 必须与签名时完全一致**：`QishuiMediaV2Client` 用同一份字符串签名和发送；如果 OkHttp 重新编码或字段顺序变化，服务端校验不过。
4. **`video_model` 是嵌套 JSON 字符串**：需要二次解析；`QishuiAppChainExtractor.findVideoList` / `QishuiMediaV2Client` 都已处理（字符串还是对象两种形态都兼容）。
5. **`s[i] = s[j]` 不是 swap**：KSA 与 PRGA 都是单边写回，照标准 RC4 写会全错；`handle` 是原位串行更新，`i=19` 时读的是已更新的 `b[0]`。
6. **偏移随版本变**：`+0x2598f0` 等是本 App 22.0.0（`libmetasec_ml.so`）的偏移；升级 App 后需要重新用 `find_str.js` + memcpy/Stalker 定位。
7. **表头 H2~H5 可固定**：key 由表头自洽推导，服务端不要求特定 H 值；固定 `84 04 40 29 04 05` 实测可用。
8. **单曲深链不写 `cached_playable`（历史坑）**：旧方案实时取链必须 Frida hook（`capture_tp.js`），DB 导出只覆盖队列预取曲目；当前已改为纯 Java `media_v2`，无需 hook。
9. **adb 二进制导出坑**：`adb exec-out su -c cat` 在 Windows 下会改字节 → 改「设备内 `su -c cp` 到 `/sdcard` → `adb pull` → 删除暂存」。
10. **`spade_a` 解 KEY 的错位**：内层还原里 `buffer = magic(FA 55) || inner`，`result[i]` 用 `buffer[i]` 异或（对 `i>=2` 实际是 `inner[i-2]`），不是 `[0xFA,0x55][i]` 循环；`paddingLength = data[0]^data[1]^data[2]-48`，`end` 公式严格按 `1 + (len(data)-paddingLength-2) - skip`。
11. **FLAC 判定**：`stsd` 里出现 `dfLa`（不是 `fLaC`）才是 FLAC-in-MP4，输出裸 `.flac`；否则回填 mdat + `enca→mp4a` 输出 `.m4a`，且长度必须与 `mdat.size-8` 完全一致。
12. **每日 VIP/签到是另一条独立通道**：`commerce_info.incentive.tasks[]` 需要看激励视频广告，凭证 `transaction_id` 由广告 SDK 回调下发，纯服务端无法伪造；`activity_free_vip` 老活动已结束（`apply_status=13`）。与取链/签名无关。
13. **`X-SS-STUB` 大小写**：大写 hex（`String.format("%02X")`）；无 body 时不传/空。
14. **Frida 环境依赖（仅历史兜底）**：root + frida-server（`fs-luna`）+ `adb forward tcp:27042 tcp:27042` + 装了 frida 的 Python（`/d/SDK/apkpj/frida/venv/Scripts/python.exe`）；手机全局代理要清掉（曾设 `127.0.0.1:8080` 导致 App 联网失败）。**当前下载链路不需要这些，只有复现旧方案/算法溯源时才用。**
15. **PC 客户端是另一套**：官方 PC 客户端是定制 Electron + native `.node`，有独立的签名/接口，与 Android App 的 `libmetasec_ml.so` 签名不通用；`/luna/pc/*` 恒 0 字节的结论只针对无 PC 客户端的裸请求。

---

## 十二、文件清单与复现命令

### 12.1 关键产物路径

| 路径 | 内容 |
| --- | --- |
| `.tmp-luna/luna.apk`、`.tmp-luna/apkpull/base.apk` | 原始 APK |
| `.tmp-luna/rev/classes*.dex`、`.tmp-luna/rev/lib/arm64-v8a/*.so` | 拆出的 dex 与 native 库 |
| `.tmp-luna/rev/src13`、`src14`、`s2one`、`s14one`、`s19one`、`.tmp-luna/jadx_out/c*` | jadx 反编译源码 |
| `.tmp-luna/frida-js/*.js`、`*.compiled.js` | 全部逆向期 Frida 脚本与编译产物 |
| `.tmp-luna/gorgon_pure.py` | X-Gorgon 纯 Python 参照实现 + 12 组样本 |
| `.tmp-luna/XGorgonCheck.java` | Java 实现独立回归 |
| `.tmp-luna/rev/lib/arm64-v8a/libmetasec_ml.so` | 签名核心库（3.66MB） |
| `.tmp-luna/cap2/` 等 | 抓包/响应样本 |
| `src/test/resources/qishui/phone_capture.py`、`capture_tp.compiled.js` | 历史兜底手机取链脚本（`QishuiAppCapture` 运行时释放到 `<tmp>/qishui-phone-capture/`），默认不启用 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/XGorgon.java` | 生产 X-Gorgon 实现 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiMediaV2Client.java` | 生产 `media_v2` 客户端 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiSpadeDecryptor.java` | `spade_a` → key |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAudioDecryptor.java` | CENC-AES-CTR 解密 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAppLoginClient.java` | 登录 XOR / 纯请求登录 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiSessionAutoRenew.java` | 自动续期 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAppCapture.java` | 手机取链驱动 |
| `src/main/java/com/sqmusicplus/v3/plug/qishui/util/QishuiAppChainExtractor.java` | DB 取链 |
| `QISHUI_APP_E2E.md` | 端到端实测记录（第一~十五节） |
| `QISHUI_ANDROID_REVERSE_AND_ALGORITHM.md` | 本文 |

### 12.2 复现命令备忘

```bash
# 1) 编译/运行 Java 回归（示例）
cd /d/code/simple_sq_musuc_plus
CP="target/classes;target/test-classes;$(cat target/cp.txt)"
/d/SDK/JDK/21/bin/java -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiSelfTest

# 2) Python 算法回归
cd .tmp-luna
python gorgon_pure.py

# 3) 历史兜底：手机取链（仅复现旧方案时需要 root 手机 + frida-server；当前默认不用）
/d/SDK/apkpj/frida/venv/Scripts/python.exe \
  ../src/test/resources/qishui/phone_capture.py \
  adb XXX <trackId> out.json 45

# 4) 当前默认：纯 Java 脱机整曲下载（短信登录拿 sessionid，不需要手机；下面的 -D 路径是显式禁用旧通道）
/d/SDK/JDK/21/bin/java \
  -Dffmpeg.path=D:/SDK/ffmpeg/bin/ffmpeg.exe \
  -Dffprobe.path=D:/SDK/ffmpeg/bin/ffprobe.exe \
  -Dadb.path=Z:/__no_phone__/adb.exe -Dfrida.python=Z:/__no_phone__/python.exe \
  -cp "$CP" com.sqmusicplus.v3.plug.qishui.QishuiOfflineFullFlowTest 倒带 仙剑奇侠志
```

---

### 附：一句话总结

> **文件**：APK（55MB）→ 拆 21 个 dex + `lib/arm64-v8a/*.so` → jadx 找 `NetworkParams.tryAddSecurityFactor` 入口。
> **逆向**：真机 Frida 用 `tryAddSecurityFactor` 当 Oracle → 在 `libmetasec_ml.so` 的 `+0x163c7c` 设门控、hook `libc memcpy` 抓输入 20B / 输出 52 hex、在 `+0x259ac4` dump 8 字节 key、Stalker 数出 KSA 256 次 / PRGA 20 次 / handle 26 次、内存扫描拿到 S 盒与逆 handle。
> **算法**：`MD5(query)[:4] + MD5(body)[:4] + 0000 + 00050a04 + ts(4B BE)` 共 20 字节 → 变种 KSA（`s[i]=s[j]`）→ 变种 PRGA（`s[(t+t)&0xff]`）→ handle（nibbleSwap/xor next/rbit8/xor 20/not，原位更新）→ 前拼 `84 04 40 29 04 05` 得 26B（52 hex）。
> **落点**：`com.sqmusicplus.v3.plug.qishui.util.XGorgon`（生产实现）；`QishuiMediaV2Client` 是调用方。
> **当前运行**：App sessionid 由 `QishuiAppLoginClient` 纯请求短信/密码登录获得，`QishuiSessionAutoRenew` 自动续期；整条链路不依赖 root 手机 / Frida / 扫码。
> **兜底与溯源**：历史 Frida 桩在 `src/test/resources/qishui/capture_tp.compiled.js`（hook `PlayerInfo.set/getVideoModelString`、`TrackPlayable.getPlayerInfo`），驱动 `phone_capture.py`；逆向期桩全在 `.tmp-luna/frida-js/`，默认不启用。
