
[check_update.sh](check_update.sh)脚本使用说明


如果用[docker-compose.yml](../docker-compose-test.yml)执行的则啥都不用改直接运行即可


如果改了配置文件则需要修改docker-compose.yml文件

### 数据库配置
- DB_IP="mysql" 数据库地址可以写服务名称
- DB_PORT="3306" 数据库端口（内部端口）
- DB_NAME="sqmusicv3" 数据库名称
- DB_USERNAME="root" 数据库用户名
- DB_PASSWORD="sqmusicv3password" 数据库密码

### 音乐目录配置
- MUSIC_DIR_HOST="$(pwd)/../music"  映射本地的路径
- MUSIC_DIR_CONTAINER="/music" 容器内部路径

###  容器名称配置
CONTAINER_MYSQL="sqmusic_mysql"  
CONTAINER_WEB="sqmusic_web"
CONTAINER_MAIN="sqmusic_main"

###  全局的网关名称 
NETWORK_NAME="simple_sq_music_plus_sq-app-network"

---

## apple-download-test.sh

Apple Music 下载 / 解密联调脚本，在 NAS 或本机跑，验证「拿到链接 → 下载 → 解密 → 能播」整条链路。

```bash
chmod +x apple-download-test.sh
./apple-download-test.sh -h http://192.168.31.70:8099 -u admin -p 密码 -i 536115195 -q alac
```

- `-h` 主服务地址（默认 `http://127.0.0.1:8099`，注意是主服务的 8099，不是 wrapper 的 12340）
- `-u/-p/-d` 登录用户名/密码/设备名，等价于 `POST /api/config/login`；也可以 `--token` 直接给已有 token
- `-i` 歌曲 id（Apple Music 链接里 `?i=` 后面那串，必填）
- `-q` 音质：`alac`（无损 ≤24bit/48kHz）/ `alac-hires`（高解析 ≤24bit/192kHz）/ `aac`(256) / `aac-legacy`(128) / `aac-he`(64) / `ac3` / `atmos` …，也可以填 `apple_alac_2000` 这种 id
- `-o` 输出目录（默认 `./apple-download-test`）
- `-k` 只取密钥不下载

产物：`plan.json`（/stream/plan 原始返回，含分片、密钥、ffmpeg 命令）、`*_enc.m4a`（加密原文件）、`*.m4a`（解密后）。
本地没有 ffmpeg 时自动改用 `/stream/decrypted`，由服务端解好再下发。

只取参数不下载时可以直接 curl：

```bash
curl -H "sqmusic: <token>" "http://192.168.31.70:8099/api/plug/apple/stream/plan?adamId=536115195&quality=alac&baseUrl=http://192.168.31.70:8099"
```

接口清单：

| 接口 | 作用 |
| --- | --- |
| `GET /api/plug/apple/stream/plan` | 返回音频流清单、init 段、分片列表、skd:// 密钥引用、contentKey（base64）+ hex 密钥、现成 ffmpeg 命令、本服务下载地址 |
| `GET /api/plug/apple/stream/encrypted` | 服务端拼好 init+分片，直接下发加密 m4a |
| `GET /api/plug/apple/stream/decrypted` | 服务端下完顺手 ffmpeg 解密，直接下发明文 m4a |
| `GET /api/plug/apple/stream/key` | 只取密钥：aac 给 32 位 hex；alac 给模板说明（没有 hex） |
| `GET /api/plug/apple/stream/template` | **alac 专用**：导出 FairPlay 模板 json（`ctx`/`state`/寄存器），本地解密用 |
| `GET /api/plug/apple/stream/verify` | 密钥自检：服务端解几百帧看分布，直接判这把 key 能不能用 |

### 标准调用顺序（Postman / curl 通用）

```bash
BASE=http://192.168.31.70:8099

# 0. 前置：wrapper 活着吗（regions 有内容 = 已登录）
curl -H "sqmusic: <token>" "$BASE/api/plug/apple/status"

# 1. 登录 → 记下返回的 data.tokenValue（字段名就叫 tokenValue）
curl -s -X POST "$BASE/api/config/login" -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"***","device":"postman"}'

# 2. （可选）搜歌拿 id；已知 adamId 可跳过
curl -H "sqmusic: $TOKEN" "$BASE/api/music/searchSong?plugName=apple&keyword=七里香&pageIndex=1&pageSize=3"

# 3. 取计划：这一步是总开关，先看它
curl -H "sqmusic: $TOKEN" "$BASE/api/plug/apple/stream/plan?adamId=536115195&quality=alac"

# 4a. 想本地自己解密：先下原始加密文件（Postman 用 Send and Download）
curl -H "sqmusic: $TOKEN" "$BASE/api/plug/apple/stream/encrypted?adamId=536115195&quality=alac" -o enc.m4a

# 4a-1. 看 keyMethod 决定用哪把刀：
#   ISO-23001-7（cenc，AAC 才有）→ ffmpeg -decryption_key <hex>
ffmpeg -decryption_key <key.data.decryptionKey> -i enc.m4a -c copy out.m4a
#   SAMPLE-AES（cbcs，alac/atmos 走这条）→ 没有 hex 密钥，必须用模板解，见下一节

# 4b. 只想要成品：直接下明文（服务端已内置模板解密，alac 也能出）
curl -H "sqmusic: $TOKEN" "$BASE/api/plug/apple/stream/decrypted?adamId=536115195&quality=alac" -o out.m4a

# 5. 验证：时长和编码器对得上就成功
ffprobe -v error -show_entries format=duration:stream=codec_name -of default=noprint_wrappers=1 out.m4a
```

### alac 本地解密：为什么没有 hex 密钥，怎么解

`/key` 对 alac 返回的 `contentKey` 是 **468 字节左右的上下文数据**，不是 16 字节密钥——真正的 AES 密钥由
FairPlay 引擎（`temari` 那套轮函数）从 `ctx` 表里**现算**，全程不以明文出现。所以：

- `ffmpeg -decryption_key` 用在这条流上，退出码 0、时长正常，但解出来是**纯噪声**
- `mp4decrypt`、Bento4 也一样，因为没有密钥可传
- 判断依据看 `/plan` 的 `keyMethod`：`SAMPLE-AES` 就是这条；`ISO-23001-7` 才是有 hex 的那条

本地解要「加密文件 + 模板 json」两样东西，用项目自带的命令行解：

```bash
# 1. 下原始加密文件
curl -H "sqmusic: $TOKEN" "$BASE/api/plug/apple/stream/encrypted?adamId=536115195&quality=alac" -o 536115195_alac_enc.m4a

# 2. 导出模板（服务端从 wrapper /key 原样取，ctx+state+rcx+rax）
curl -H "sqmusic: $TOKEN" "$BASE/api/plug/apple/stream/template?adamId=536115195" -o 536115195_template.json

# 3. 本地解（在项目根目录，target/cp.txt 由 mvn dependency:build-classpath 生成过）
#    PowerShell：
$cp = "target/classes;" + (Get-Content target/cp.txt -Raw)
java -cp $cp com.sqmusicplus.v3.plug.apple.utils.AppleFairplayCli `
     536115195_alac_enc.m4a 536115195_template.json 536115195_alac.m4a

# 4. 校验
ffprobe -v error -show_entries stream=codec_name,sample_rate,channels -of default=noprint_wrappers=1 536115195_alac.m4a
```

解密时每个 fragment 会删掉 `senc`/`saiz`/`saio` 并修正 `trun.data_offset`，输出的就是能直接播的 fMP4。

### 第 3 步 `/plan` 返回怎么看（决策树）

| 看什么 | 正常 | 异常 |
| --- | --- | --- |
| `playlistSource` | `/m3u8` | `/webplayback` = wrapper `/m3u8` 没返回清单地址，去 wrapper 日志查登录态/会话；这种清单分片是相对路径，下载会报「清单没有基准 URL」 |
| `codec` | 你要的档位（alac…） | null 或不是目标 = 清单里没这一档，看 `notes`；单档清单切不了音质 |
| `alacSampleRate` | 44100/48000/96000/192000… | 缺失 = init 段里没有 alac magic cookie；`>48000` 就是高解析无损 |
| `decryptionKey` | 32 位 hex | null = 密钥没拿到，看 `notes`；`data:` 内嵌密钥会自动解出并写 note |
| `keyIsKid` | `false`（或不出现） | `true` = 拿到的「密钥」其实是 init 里 `tenc` 的 KID，**不是内容密钥**，解出来只会是噪声，换 mp4decrypt/Bento4 也一样 |
| `totalBytes` | >0 | -1 = 分片没 BYTERANGE，下完才知道大小 |
| `segments[].url` | 完整 https 地址 | 相对路径 = 报错里会写明原因 |

`/encrypted` 下完先对文件大小 == 响应头 `X-Apple-Total-Bytes`，再解密。

### 解密出来是噪声 / ffmpeg 报 aac bitstream error

先看 `/plan` 的 `keyIsKid`。为 `true` 表示密钥错了（拿到的是 KID），**不是 ffmpeg 的问题**：

- 实测证据：init 里 `tenc` 是 `scheme=cenc, per_sample_IV_size=8, KID=000000001ff477fb001d240b9372657a`，
  而 `/plan` 的 `decryptionKey` 与 KID 完全相同；
- 用 Java 按 CENC 规范逐样本解（8 字节 IV + subsample 信息），与 `ffmpeg -decryption_key` 的输出
  **逐字节一致（12802 个样本 0 字节差异）**，说明 ffmpeg 解得的字节没问题；
- 但这 12802 帧的首字节高 3 bit 八个取值各约 12.5%（完全均匀）——正常 AAC 帧首元素只会是
  `CPE(001)`/`SCE(000)`，占比应 >99%，所以数据本身是随机噪声。

`ffmpeg` 的 `Sample rate index (7) in PCE`、`aac bitstream error` 都是「把噪声当 AAC 解析」的副产物，
退出码仍然是 0，别拿它当成功的依据。要拿真密钥必须走 wrapper `/m3u8`（`skd://` 每曲密钥 + FairPlay），
`/webplayback` 的 `data:` 内嵌密钥在这条路径会退化成 KID。

四个接口都要登录：`POST /api/config/login` 拿 token，请求头带 `sqmusic: <token>`（也认 `Authorization: Bearer <token>`）。
注意登录返回的字段是 `data.tokenValue`（不是 `token`），`data.tokenName` 才是请求头名（固定 `sqmusic`）。

---

## apple-single.postman_collection.json

不想用脚本的话，直接把 `apple-single.postman_collection.json` 导入 Postman（Import → File），里面有 7 个请求：

| 序号 | 请求 | 说明 |
| --- | --- | --- |
| 1 | `POST /api/config/login` | 自动把 `data.tokenValue` 存进集合变量 `token` |
| 2 | `GET /api/music/searchSong` | 搜单曲，自动把第一条的 `id` 存进变量 `adamId` |
| 3 | `GET /api/plug/apple/stream/plan` | 看 `codec` / `keyMethod` / `notes`，先确认档位和加密方式 |
| 4 | `GET /api/plug/apple/stream/key` | 只取密钥：aac 给 32 位 hex；alac 会告诉你没有 hex、要走模板 |
| 5 | `GET /api/plug/apple/stream/encrypted` | **Send and Download** 存 `enc.m4a`，本地自己解 |
| 6 | `GET /api/plug/apple/stream/template` | **Send and Download** 存模板 json，alac 本地解密必需 |
| 7 | `GET /api/plug/apple/stream/decrypted` | **Send and Download** 直接得明文，不用本地解码 |

导入后只需改集合变量：`baseUrl`、`username`、`password`、`keyword`（换歌就改这个）、`quality`。

单曲就是「一个 adamId 发一次」，没有批量接口；多首要循环。`adamId` 也能直接从 Apple Music 链接取：
`https://music.apple.com/cn/album/xxx/1440857781?i=536115195` → 取 `?i=` 后的 `536115195`，
路径里的 `1440857781` 是专辑 id，拿去下歌会失败。

## 应用内下载（下载任务里走 apple）

下载任务里的 apple **不再走"取一条 URL 再 HTTP 下回来"**，而是覆盖 `dnonloadAndSaveToFile`：
解析清单 → 解密（cbcs 用 FairPlay 模板、cenc 用 ffmpeg）→ 校验 → 重封装成标准 m4a → 按配置转码 → 交给基类写标签/封面/歌词。

相关配置（设置页 → 插件 → apple，首次启动自动建行）：

| 配置 | 取值 | 说明 |
| --- | --- | --- |
| `plug.apple.download.keepmode` | `original`（默认）/ `both` / `transcoded` | 仅原始 / 原始+转码 / 仅转码 |
| `plug.apple.download.transcode` | `auto`（默认）/ `none` / `flac` / `mp3` | auto = 无损转 flac、有损转 mp3、ac3/atmos 保持 m4a |

说明：

- **默认行为不变**：`keepmode=original` 时不转码，落盘就是 m4a（`iso5` 分片会被重封装成标准 m4a，`-c copy` 不动音频数据）。
- 转码用 **JavaCV 自带 ffmpeg**（`Loader.load` 出来的可执行文件），容器里没装 ffmpeg 也能跑；不走 `TranscodingUtils`，因为它固定 2 声道/44.1kHz，会把 24bit/48kHz 的 ALAC 重采样。
- `both` 时标签只写在转码文件上，原始 m4a 是未打标签的裸文件；`transcoded` 时原始 m4a 会删掉，所以"存在不下载"的判断下次会落空、会重新下。
- 下载前会校验：清单来源（`/m3u8` 才放行）、编码器没降级（请求 alac 拿到 aac 直接报错）、密钥不是 KID；下载后校验 `ftyp/moov/stsd`（alac/mp4a）、无残留 `enca`、时长与 Apple `durationInMillis` 差不超过 3 秒。
- 校验失败会抛明确原因（例如"时长对不上：文件 297000ms，Apple 元数据 120000ms"），任务状态记为失败，不会把半首歌当成功。

## 下载日志怎么读（排查用）

每一首 apple 下载都会打一个 **时间线标记** `[apple-dl#<adamId后4位>-<随机4位>]`，
取链、解密、校验、转码、落盘、打标签全部带同一个标记。排查时先按标记过滤：

```bash
# 某一次下载的完整时间线
docker logs sqmusic_main 2>&1 | grep 'apple-dl#5195-' | less

# 只看所有失败
docker logs sqmusic_main 2>&1 | grep -E '\[apple-dl#[^]]*\]' | grep -E 'ERROR|WARN|失败'

# 只看"取链"这一段（wrapper → 清单 → 密钥）
docker logs sqmusic_main 2>&1 | grep -E 'wrapper 请求|wrapper 响应|主清单|媒体清单|密钥[|主密钥|清单提示'
```

一次正常的下载大致长这样（关键行，实际更长）：

```
[apple-dl#5195-3f2a] ================ apple 下载任务开始 ================
[apple-dl#5195-3f2a] 歌曲：adamId=536115195，名称=xxx，歌手=xxx，专辑=xxx
[apple-dl#5195-3f2a] 配置：keepmode=both（BOTH），transcode=auto（AUTO），存在不下载=false
[apple-dl#5195-3f2a] 凭证：mediaUserToken=len1234/b64/other/sha1:a1b2c3d4，wrapper=http://127.0.0.1:12340
[apple-dl#5195-3f2a] ---- 准备落盘路径与元数据 ----
[apple-dl#5195-3f2a] 目标文件：/music/xxx/xxx.m4a（已存在=false，0 字节）
[apple-dl#5195-3f2a] ---- 解析播放清单 ----
[apple-dl#5195-3f2a] wrapper 响应：/m3u8?adamId=536115195，httpCode=200，耗时 3210ms，142 字符，data 字段=[m3u8]
[apple-dl#5195-3f2a] 主清单文本：<m3u8 前 260 字符>
[apple-dl#5195-3f2a] 选中变体：codec=alac，bandwidth=1000000，清单=https://...
[apple-dl#5195-3f2a] 媒体清单解析：分片 20 个，init=https://...，keyMethod=SAMPLE-AES，keyUri=skd://...
[apple-dl#5195-3f2a] 开始换取密钥：共 2 把（.../s1/e1→1 片；.../c6→19 片），主密钥 uri=.../c6
[apple-dl#5195-3f2a] 密钥[wrapper]：覆盖 19 片，uri=.../c6，耗时 180ms，payload 字段=[contentKey, ctx, state, ...]，contentKey=len604/b64/other/sha1:xxxx，ctx 长度=40020
[apple-dl#5195-3f2a] 主密钥确定：覆盖 19 片，prefetch=false，模板可用=true，...
[apple-dl#5195-3f2a] 加密头：scheme=cbcs，perSampleIvSize=0，constantIvSize=16，crypt=0/skip=0...
[apple-dl#5195-3f2a] 密钥自检：encryptionChecked=true，keyIsKid=false
[apple-dl#5195-3f2a] ---- 拉流解密 ----
[apple-dl#5195-3f2a] 解密方式：FairPlay 模板（cbcs），20 个分片，逐片 moof 重建
[apple-dl#5195-3f2a] init 段：1000 字节（offset=0，length=1000），清洗后 1000 字节，耗时 40ms
[apple-dl#5195-3f2a]   解密进度 5/20（25%），已写 8000000 字节（7MB）
[apple-dl#5195-3f2a] FairPlay 解密完成：20 个分片，36226314 字节（清单预估 36226314，差 0）
[apple-dl#5195-3f2a] ---- 解密结果校验 ----
[apple-dl#5195-3f2a] 文件校验通过：apple_dl_536115195_xxx.m4a，36226314 字节（34MB），sampleEntry=alac，时长 297200ms，分片结构=是（moof/mvex）
[apple-dl#5195-3f2a] ---- 重封装为标准 m4a ----
[apple-dl#5195-3f2a] 重封装完成：xxx_std.m4a，36223979 字节（原 36226314 字节），耗时 2600ms
[apple-dl#5195-3f2a] ---- 落盘与转码 ----
[apple-dl#5195-3f2a] 落盘决策：keepMode=BOTH，transcodeMode=AUTO，codec=alac，档位码率=2000kbps → 容器 .flac
[apple-dl#5195-3f2a] 执行 ffmpeg：.../ffmpeg.exe -hide_banner -loglevel error -y -i ... -map 0:a:0 -map_metadata -1 -c:a flac -compression_level 5 ...
[apple-dl#5195-3f2a] 转 FLAC 完成：xxx.flac，35917211 字节（源 36223979 字节），耗时 1200ms
[apple-dl#5195-3f2a] ---- 写标签/封面/歌词 ----
[apple-dl#5195-3f2a] ======== 下载链路结束：成功，总耗时 18430ms（准备 12ms，解析播放清单 4100ms，...）========
```

### 按症状找日志

| 症状 | 先看哪几行 |
| --- | --- |
| 一直卡住没进展 | `---- ` 阶段行，最后一条就是卡住的位置；配合 `等待解密许可` 看是否在排队 |
| 报"清单 URL 拉不下来" | `wrapper 响应` 的 httpCode/耗时、`主清单文本`；多半是 wrapper 未登录或签名过期 |
| 报"请求无损但清单给的是 aac" | `清单来源确定：/webplayback` + `已回落 /webplayback`，说明 `/m3u8` 没通 |
| 报"拿到的不是内容密钥/KID" | `密钥[wrapper]` 的 `decryptionKey=len32/hex/sha1:...`、`加密头 KID=...（与主密钥相同=true）` |
| 解出来是噪声/无人声 | `密钥自检`、`加密头 scheme=`；`scheme=cbcs` 却按 cenc 解必错 |
| 时长只有十几秒 / 只有开头有声 | `媒体清单解析：分片 N 个` 是否比预期少、`解密进度` 是否停在某个 N/20 |
| 播放器仍认加密 | `文件校验通过 ... sampleEntry=`，是 `enca` 就说明 `sinf` 没清干净 |
| 转码后没文件/退回 m4a | `转码 xx 失败` 那条 warn 后面的异常；`执行 ffmpeg` 命令可手动原样复现 |
| 落盘路径不对 | `目标文件：`、`目标路径：`、`落盘完成：` 三行；注意 `目录已存在=false` 是正常的（会自动建） |

### 更细的日志

`application.yml` 里把 apple 包调到 debug，重启后重跑一次同一个下载：

```yaml
logging:
  level:
    com.sqmusicplus.v3.plug.apple: debug
```

debug 会额外输出：每个分片的 `range`/HTTP 码/字节数/耗时、box 解析结果（首 box、moov、stsd、timescale、时长）、
ffmpeg 的完整输出与耗时、密钥 URI 与模板缓存命中情况。默认 info 下这些都不打，避免刷屏。
