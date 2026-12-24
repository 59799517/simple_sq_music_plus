# Simple SQ Music Plus

## 项目简介

Simple SQ Music Plus 是一个功能强大的音乐下载和管理工具，支持多个音乐平台的资源获取和管理。

### 主要特性

- 🎵 **多平台支持**：支持 QQ音乐、酷狗、网易云等多个音乐平台
- 📥 **高速下载**：高效的音乐下载引擎
- 🗂️ **智能管理**：自动整理和分类音乐文件
- 🔧 **易于部署**：支持 Docker 部署，开箱即用
- 🌐 **Web 界面**：提供友好的 Web 管理界面



### 快速开始

#### 环境要求

- Docker
- Docker Compose

#### Docker Compose 部署

##### x86_64 / AMD64 架构（大多数 PC 和服务器）

创建 `../../../../docker-compose.yml` 文件：

```yaml
version: '3.8'

services:
  sqmusic_main:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/simple_sq_music_plus:latest
    container_name: sqmusic_main
    environment:
      - DB_IP=mysql
      - DB_PORT=3306
      - DB_NAME=sqmusicv3
      - DB_USERNAME=root
      - DB_PASSWORD=sqmusicv3password
      - APPLE_WRAPPER_URL=http://wrapper-lite:12340
      - APPLE_WRAPPER_DATA_DIR=/wrapper-data
      - TZ=${TZ:-Asia/Shanghai}
    volumes:
      - ./music:/music
      # wrapper-lite 登录态卷（2fa.txt / kvs.sqlitedb），与 wrapper-lite 服务的 ./wrapper-data 是同一个目录
      - ./wrapper-data:/wrapper-data
    depends_on:
      mysql:
        condition: service_healthy
    networks:
      - sq-app-network
    expose:
      - "8099"
    restart: always

  sqmusic_web:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/simple_sq_music_plus_web:latest
    container_name: sqmusic_web
    ports:
      - "8096:80"
    networks:
      - sq-app-network
    depends_on:
      - sqmusic_main
    restart: always

  mysql:
    image: mysql:5.7
    container_name: sqmusic_mysql
    environment:
      MYSQL_ROOT_PASSWORD: sqmusicv3password
      MYSQL_DATABASE: sqmusicv3
      # 允许 root 从任意主机连接（sqmusic_main 等容器走的是容器 IP）
      MYSQL_ROOT_HOST: "%"
    volumes:
      - ./mysql_data:/var/lib/mysql
    ports:
      - "3306:3306"
    networks:
      - sq-app-network
    healthcheck:
      # 走 TCP（127.0.0.1）而不是 socket：初始化阶段的临时 mysqld 只监听 socket
      test: ["CMD-SHELL", "mysqladmin ping -h 127.0.0.1 -uroot -p\"$$MYSQL_ROOT_PASSWORD\" --silent"]
      interval: 10s
      timeout: 5s
      retries: 5
    restart: always
  kugoumusicapi:
    image: ${KUGOU_IMAGE:-registry.cn-hangzhou.aliyuncs.com/sqdockler/kugoumusicapi:v1.6.2}
    container_name: sqmusic_kugou_api
    ports:
      - "3000:3000"
    networks:
      - sq-app-network
    restart: unless-stopped
    environment:
      PLATFORM: lite

  neteasecloudmusicapi:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/netease_cloud_music_api:v4.32.0
    container_name: sqmusic_netease_api
    ports:
      - "3001:3000"
    networks:
      - sq-app-network
    restart: unless-stopped

  wrapper-lite:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/wrapper-lite:v2612120
    container_name: wrapper-lite
    entrypoint:
      - /bin/sh
      - -c
      - |
        DATA=/app/rootfs/data
        STATE="$$DATA/login.state"
        KVS="$$DATA/mpl_db/kvs.sqlitedb"
        RELOAD="$$DATA/service.reload"
        echo "[wrapper] supervisor 已启动（数据卷 $$DATA）"
        [ -f "$$KVS" ] || echo "[wrapper] 卷里没有登录态：调 /api/plug/apple/login 提交账号密码，再在前端输入验证码"

        # 登录监听：卷里出现 login.request 就地执行 wrapper-login.sh
        (
          while :; do
            if [ -s "$$DATA/login.request" ] && [ -f "$$DATA/wrapper-login.sh" ]; then
              tr -d '\r' < "$$DATA/wrapper-login.sh" > "$$DATA/.wrapper-login.sh.lf" 2>/dev/null \
                && mv -f "$$DATA/.wrapper-login.sh.lf" "$$DATA/wrapper-login.sh"
              sh "$$DATA/wrapper-login.sh"
              RC=$$?
              if [ "$$RC" -ne 0 ] && [ -s "$$DATA/login.request" ]; then
                mv -f "$$DATA/login.request" "$$DATA/login.request.failed" 2>/dev/null
                printf 'failed:script-%s\n' "$$RC" > "$$DATA/login.state"
                echo "[wrapper] 登录脚本执行失败（退出码 $$RC），详见 $$DATA/login.log"
              fi
            fi
            sleep 3
          done
        ) &

        # 关键：服务必须作为子进程跑，PID 1 留给下面的 supervisor。
        # 原来 exec 服务 → 服务就是 PID 1 → 容器内核会忽略未注册 handler 的 SIGTERM/SIGKILL，
        # 所以登录脚本里的 kill -KILL 1 从来没生效，新 token 要手动重启容器才加载。
        start_service() {
          (
            if [ -x /app/entrypoint.sh ]; then exec /app/entrypoint.sh; fi
            if [ -x ./entrypoint.sh ]; then exec ./entrypoint.sh; fi
            exec ./wrapper-lite-rootless --base-dir "$$DATA" --host 0.0.0.0 --port 12340
          ) &
          SVC_PID=$$!
          echo "[wrapper] 服务已启动 pid=$$SVC_PID"
        }

        stop_service() {
          [ -n "$$SVC_PID" ] || return 0
          kill -TERM "$$SVC_PID" 2>/dev/null || true
          sleep 2
          kill -KILL "$$SVC_PID" 2>/dev/null || true
          # 官方 entrypoint 可能又 fork 出服务本体，按进程名补一刀（不能用 -f，会匹配到本脚本自己）
          if command -v pkill >/dev/null 2>&1; then pkill wrapper-lite 2>/dev/null || true; fi
          wait "$$SVC_PID" 2>/dev/null || true
        }

        reload_service() {
          echo "[wrapper] 检测到新登录态，重启服务以加载新 token"
          rm -f "$$RELOAD"
          stop_service
          start_service
          LAST_STATE=$$(cat "$$STATE" 2>/dev/null || echo none)
          LAST_INODE=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
          echo "[wrapper] 服务已用新 token 重新启动"
        }

        # 登录脚本成功时会 kill -TERM 1；PID 1 现在是注册了 handler 的 supervisor，能收到信号。
        trap 'RELOAD_FLAG=1' TERM

        rm -f "$$RELOAD"
        LAST_STATE=$$(cat "$$STATE" 2>/dev/null || echo none)
        LAST_INODE=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
        start_service

        # 三重触发：①登录脚本的 TERM 信号 ②脚本写的 service.reload 标记 ③login.state 变成 ok 或 kvs 换库（兼容旧脚本）
        while :; do
          if [ "$${RELOAD_FLAG:-0}" = 1 ]; then
            RELOAD_FLAG=0
            reload_service
          else
            STATE_NOW=$$(cat "$$STATE" 2>/dev/null || echo none)
            INODE_NOW=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
            if [ -f "$$RELOAD" ]; then
              reload_service
            elif [ "$$STATE_NOW" = ok ] && { [ "$$LAST_STATE" != ok ] || [ "$$INODE_NOW" != "$$LAST_INODE" ]; }; then
              reload_service
            else
              LAST_STATE="$$STATE_NOW"
              LAST_INODE="$$INODE_NOW"
            fi
          fi
          # 服务异常退出也自动拉起
          if ! kill -0 "$$SVC_PID" 2>/dev/null; then
            echo "[wrapper] 服务进程意外退出，自动拉起"
            start_service
          fi
          sleep 2
        done
      - --
    environment:
      USERNAME: ${APPLE_USERNAME:-sqmusic}
      PASSWORD: ${APPLE_PASSWORD:-sqmusic}
    restart: unless-stopped
    privileged: true
    security_opt:
      - seccomp:unconfined
    volumes:
      # 必须和 sqmusic_main 的 ./wrapper-data 是同一个宿主目录
      - ./wrapper-data:/app/rootfs/data
    expose:
      - "12340"
    networks:
      - sq-app-network

networks:
  sq-app-network:
    name: sq-app-network
    driver: bridge

```

启动服务：

```bash
docker-compose up -d
```

##### ARM 架构（树莓派、Apple Silicon Mac、ARM 服务器等）

创建 `docker-compose-arm.yml` 文件：

```yaml
version: '3.8'

# ARM 版：除 mysql 外与 docker-compose.yml 保持一致。
# ARM 无法直接跑官方 mysql:5.7（只有 amd64 镜像），所以 mysql 继续用 arm 版；
# 另外 kugoumusicapi 的阿里云镜像目前是单架构（amd64）构建的，ARM 上改为本地源码构建。

services:
  sqmusic_main:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/simple_sq_music_plus:latest-arm64
    container_name: sqmusic_main
    environment:
      - DB_IP=mysql
      - DB_PORT=3306
      - DB_NAME=sqmusicv3
      - DB_USERNAME=root
      - DB_PASSWORD=sqmusicv3password
      - APPLE_WRAPPER_URL=http://wrapper-lite:12340
      - APPLE_WRAPPER_DATA_DIR=/wrapper-data
      - TZ=${TZ:-Asia/Shanghai}
    volumes:
      - ./music:/music
      # wrapper-lite 登录态卷（2fa.txt / kvs.sqlitedb），与 wrapper-lite 服务的 ./wrapper-data 是同一个目录
      - ./wrapper-data:/wrapper-data
    depends_on:
      mysql:
        condition: service_healthy
    networks:
      - sq-app-network
    expose:
      - "8099"
    restart: always

  sqmusic_web:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/simple_sq_music_plus_web:latest-arm64
    container_name: sqmusic_web
    ports:
      - "8096:80"
    networks:
      - sq-app-network
    depends_on:
      - sqmusic_main
    restart: always

  mysql:
    image: pistar/mysql-arm:hf-5.7.25
    container_name: sqmusic_mysql
    environment:
      MYSQL_ROOT_PASSWORD: sqmusicv3password
      MYSQL_DATABASE: sqmusicv3
      # 允许 root 从任意主机连接（sqmusic_main 等容器走的是容器 IP）
      MYSQL_ROOT_HOST: "%"
    volumes:
      - ./mysql_data:/var/lib/mysql
    ports:
      - "3306:3306"
    networks:
      - sq-app-network
    healthcheck:
      test: ["CMD", "mysqladmin", "ping", "-h", "localhost"]
      interval: 10s
      timeout: 5s
      retries: 5
    restart: always

  kugoumusicapi:
    # 阿里云 kugoumusicapi 镜像目前只有 amd64，ARM 上直接源码构建（Node 项目，跨架构无二进制依赖）
    build:
      context: https://github.com/MakcRe/KuGouMusicApi.git
    container_name: sqmusic_kugou_api
    ports:
      - "3000:3000"
    networks:
      - sq-app-network
    restart: unless-stopped
    environment:
      PLATFORM: lite

  neteasecloudmusicapi:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/netease_cloud_music_api:v4.32.0
    container_name: sqmusic_netease_api
    ports:
      - "3001:3000"
    networks:
      - sq-app-network
    restart: unless-stopped

  # wrapper-lite（Apple 音乐插件依赖）：镜像与 docker-compose.yml 相同，但上游只有 amd64 镜像，
  # 所以这里用 profiles 门控 —— 默认 `docker compose up -d` 不会拉取/启动它，不影响其余服务可用性；
  # ARM 用户需要 Apple 音乐插件时用 `docker compose -f docker-compose-arm.yml --profile apple up -d` 启用
  # （Docker Desktop / 带 binfmt qemu 的 ARM Linux 会自动模拟运行 amd64 镜像）。
  wrapper-lite:
    image: registry.cn-hangzhou.aliyuncs.com/sqdockler/wrapper-lite:v2612120
    container_name: wrapper-lite
    profiles: ["apple"]
    entrypoint:
      - /bin/sh
      - -c
      - |
        DATA=/app/rootfs/data
        STATE="$$DATA/login.state"
        KVS="$$DATA/mpl_db/kvs.sqlitedb"
        RELOAD="$$DATA/service.reload"
        echo "[wrapper] supervisor 已启动（数据卷 $$DATA）"
        [ -f "$$KVS" ] || echo "[wrapper] 卷里没有登录态：调 /api/plug/apple/login 提交账号密码，再在前端输入验证码"

        # 登录监听：卷里出现 login.request 就地执行 wrapper-login.sh
        (
          while :; do
            if [ -s "$$DATA/login.request" ] && [ -f "$$DATA/wrapper-login.sh" ]; then
              tr -d '\r' < "$$DATA/wrapper-login.sh" > "$$DATA/.wrapper-login.sh.lf" 2>/dev/null \
                && mv -f "$$DATA/.wrapper-login.sh.lf" "$$DATA/wrapper-login.sh"
              sh "$$DATA/wrapper-login.sh"
              RC=$$?
              if [ "$$RC" -ne 0 ] && [ -s "$$DATA/login.request" ]; then
                mv -f "$$DATA/login.request" "$$DATA/login.request.failed" 2>/dev/null
                printf 'failed:script-%s\n' "$$RC" > "$$DATA/login.state"
                echo "[wrapper] 登录脚本执行失败（退出码 $$RC），详见 $$DATA/login.log"
              fi
            fi
            sleep 3
          done
        ) &

        # 关键：服务必须作为子进程跑，PID 1 留给下面的 supervisor。
        # 原来 exec 服务 → 服务就是 PID 1 → 容器内核会忽略未注册 handler 的 SIGTERM/SIGKILL，
        # 所以登录脚本里的 kill -KILL 1 从来没生效，新 token 要手动重启容器才加载。
        start_service() {
          (
            if [ -x /app/entrypoint.sh ]; then exec /app/entrypoint.sh; fi
            if [ -x ./entrypoint.sh ]; then exec ./entrypoint.sh; fi
            exec ./wrapper-lite-rootless --base-dir "$$DATA" --host 0.0.0.0 --port 12340
          ) &
          SVC_PID=$$!
          echo "[wrapper] 服务已启动 pid=$$SVC_PID"
        }

        stop_service() {
          [ -n "$$SVC_PID" ] || return 0
          kill -TERM "$$SVC_PID" 2>/dev/null || true
          sleep 2
          kill -KILL "$$SVC_PID" 2>/dev/null || true
          # 官方 entrypoint 可能又 fork 出服务本体，按进程名补一刀（不能用 -f，会匹配到本脚本自己）
          if command -v pkill >/dev/null 2>&1; then pkill wrapper-lite 2>/dev/null || true; fi
          wait "$$SVC_PID" 2>/dev/null || true
        }

        reload_service() {
          echo "[wrapper] 检测到新登录态，重启服务以加载新 token"
          rm -f "$$RELOAD"
          stop_service
          start_service
          LAST_STATE=$$(cat "$$STATE" 2>/dev/null || echo none)
          LAST_INODE=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
          echo "[wrapper] 服务已用新 token 重新启动"
        }

        # 登录脚本成功时会 kill -TERM 1；PID 1 现在是注册了 handler 的 supervisor，能收到信号。
        trap 'RELOAD_FLAG=1' TERM

        rm -f "$$RELOAD"
        LAST_STATE=$$(cat "$$STATE" 2>/dev/null || echo none)
        LAST_INODE=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
        start_service

        # 三重触发：①登录脚本的 TERM 信号 ②脚本写的 service.reload 标记 ③login.state 变成 ok 或 kvs 换库（兼容旧脚本）
        while :; do
          if [ "$${RELOAD_FLAG:-0}" = 1 ]; then
            RELOAD_FLAG=0
            reload_service
          else
            STATE_NOW=$$(cat "$$STATE" 2>/dev/null || echo none)
            INODE_NOW=$$(stat -c %i "$$KVS" 2>/dev/null || echo none)
            if [ -f "$$RELOAD" ]; then
              reload_service
            elif [ "$$STATE_NOW" = ok ] && { [ "$$LAST_STATE" != ok ] || [ "$$INODE_NOW" != "$$LAST_INODE" ]; }; then
              reload_service
            else
              LAST_STATE="$$STATE_NOW"
              LAST_INODE="$$INODE_NOW"
            fi
          fi
          # 服务异常退出也自动拉起
          if ! kill -0 "$$SVC_PID" 2>/dev/null; then
            echo "[wrapper] 服务进程意外退出，自动拉起"
            start_service
          fi
          sleep 2
        done
      - --
    environment:
      USERNAME: ${APPLE_USERNAME:-sqmusic}
      PASSWORD: ${APPLE_PASSWORD:-sqmusic}
    restart: unless-stopped
    privileged: true
    security_opt:
      - seccomp:unconfined
    volumes:
      # 必须和 sqmusic_main 的 ./wrapper-data 是同一个宿主目录
      - ./wrapper-data:/app/rootfs/data
    expose:
      - "12340"
    networks:
      - sq-app-network

networks:
  sq-app-network:
    name: sq-app-network
    driver: bridge

```

启动服务：

```bash
docker-compose -f docker-compose-arm.yml up -d
```

##### 验证部署

```bash
# x86 架构查看容器状态
docker-compose ps

# ARM 架构查看容器状态
docker-compose -f docker-compose-arm.yml ps
```

##### 常用管理命令

**x86 架构：**

```bash
# 停止服务
docker-compose down

# 查看日志
docker-compose logs -f

# 重启服务
docker-compose restart
```

**ARM 架构：**

```bash
# 停止服务
docker-compose -f docker-compose-arm.yml down

# 查看日志
docker-compose -f docker-compose-arm.yml logs -f

# 重启服务
docker-compose -f docker-compose-arm.yml restart
```

### 技术栈

- **后端框架**：Spring Boot
- **数据库**：MySQL 
- **构建工具**：Maven
- **容器化**：Docker





### 接口文档模块

系统提供丰富的 RESTful API 接口,主要包含以下模块:

#### 接口通用说明

- **在线文档地址**：服务内置 Docsify 文档页面，启动后访问 `http://<IP>:<端口>/api/doc/`（静态资源映射 `classpath:/docs/`）。
- **统一响应结构**：`{ "code": 200, "msg": "操作成功", "data": ... }`，`code=200` 表示成功，业务/系统异常一般返回 `code=500`；未认证由安全过滤器直接返回 HTTP 401，无权限返回 403。
- **鉴权方式**：先调用 `POST /api/config/login` 获取 `data.tokenValue`，后续请求在请求头携带 `sqmusic: <token>`（同时兼容 `Authorization: Bearer <token>`；MCP 的 `/mcp` 只认 `sqmusic` 头）。
- **可匿名访问的接口**：`/api/config/login`、`/api/config/isLogin`、`/api/config/getCurrentNetwork`、`/api/config/getOption`、`/api/config/getPlugBrTypeList`、`/mcp`、静态资源；其余 `/api/**` 接口（含 Apple 联调解密接口）都需要登录。
- **插件标识 `plugName`**：`kw`(酷我)、`mg`(咪咕)、`netease`(网易云音乐)、`qqvip`(QQ音乐VIP，QQ 音乐请用此项)、`kg`(酷狗概念版)、`tidal`、`qobuz`、`apple`(Apple Music)。`/api/config/getOption` 只返回已启用插件；当前启动流程会在对应开关打开时注册 `kw`/`netease`/`qqvip`/`mg`/`kg`/`tidal` 等选项（`qq` 独立选项与 `free` 免费下载已在启动流程中注释停用，`qobuz` 的 Hander 存在但未注册选项）。
- **音质参数**：JSON 请求体中的 `brType` / `brTypes` 为 `PlugBrType` 枚举名（如 `KW_FLAC_2000`、`APPLE_ALAC_2000`）；音质 id（如 `kw_flac_2000`）用于 `downloadBrType`、`advancedTask.downloadBrType` 等字符串字段。完整清单见「9. 音质类型模块」。
- **弃用接口**：第 6 章解析模块接口已标记 `@Deprecated`，当前仍可用，建议优先使用第 3 章下载模块中的替代接口。

---

#### 1. 系统设置模块 (ConfigController)

##### 1.1 用户登录
**接口地址**: `/api/config/login`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 否  
**接口描述**: 用户登录获取Token

**请求参数**:
```json
{
    "username": "admin",
    "password": "admin",
    "device": "web"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| username | string | 是 | 用户名 |
| password | string | 是 | 密码 |
| device | string | 是 | 登录设备类型(如:web、app) |

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "tokenName": "sqmusic",
        "tokenValue": "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9....",
        "isLogin": true,
        "loginId": 9527,
        "loginType": "login",
        "tokenTimeout": 604800,
        "sessionTimeout": 604800,
        "loginDevice": "web"
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| tokenName | string | Token名称(固定为 sqmusic,即后续请求的请求头名) |
| tokenValue | string | Token值(JWT格式,用于后续请求认证) |
| isLogin | boolean | 是否已登录(登录成功固定为 true) |
| loginId | integer | 登录ID(当前实现固定为 9527) |
| loginType | string | 登录类型(固定为 login) |
| tokenTimeout | integer | Token过期时间(秒,取自 `jwt.expiration`,默认 604800 即 7 天) |
| sessionTimeout | integer | Session过期时间(秒,当前与 tokenTimeout 相同) |
| loginDevice | string | 登录设备类型(如 web/app) |

**注意事项**:
- `device` 不能为空，为空返回「请填写登录设备类型」
- 用户名/密码取自配置表 `system.login.account` / `system.login.password`（默认 admin/admin，首次登录后请修改）
- 登录成功后的返回字段是 `data.tokenValue`，不是 `data.token`
- 响应不包含旧版文档中的 `tokenSessionTimeout` / `tokenActivityTimeout` / `tag` 字段

---

##### 1.2 用户登出
**接口地址**: `/api/config/logout`  
**请求方式**: POST  
**是否需要登录**: 是  
**接口描述**: 用户登出，将当前请求携带的 Token 加入黑名单使其立即失效（前端同时清除本地 Token）

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**注意事项**:
- 只拉黑当前请求携带的 Token，不影响其它设备已签发的 Token
- 修改登录账号或密码时，系统会自动调用踢人/登出逻辑

---

##### 1.3 检查登录状态
**接口地址**: `/api/config/isLogin`  
**请求方式**: GET/POST（`@RequestMapping` 不限请求方法）  
**是否需要登录**: 否  
**接口描述**: 检查当前用户是否已登录

**响应参数**:

已登录：
```json
{
    "code": 200,
    "msg": "登录有效",
    "data": true
}
```

未登录/Token 已过期：
```json
{
    "code": 500,
    "msg": "过期",
    "data": false
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | boolean | true=已登录, false=未登录或过期 |

---

##### 1.4 获取全部配置
**接口地址**: `/api/config/getConfigList`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取系统所有配置项列表

**请求参数**: 无

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": [
        {
            "configId": 18,
            "configName": "QQ音乐cookie",
            "configValue": "",
            "configKey": "plug.qqvip.cookie",
            "configType": "input",
            "configOptions": null,
            "configShow": 0,
            "configRemark": "看看就行尽量别改",
            "configNullCheck": 1,
            "configDisabled": 1
        },
        {
            "configId": 26,
            "configName": "开启酷狗插件",
            "configValue": "false",
            "configKey": "plug.kg.open",
            "configType": "boolean",
            "configOptions": null,
            "configShow": 1,
            "configRemark": "开启酷狗插件",
            "configNullCheck": 1,
            "configDisabled": 0
        },
        {
            "configId": 4,
            "configName": "同时下载的数量",
            "configValue": "9",
            "configKey": "system.download.num",
            "configType": "number",
            "configOptions": null,
            "configShow": 1,
            "configRemark": "允许同时下载歌的数量（最小是1）越大消耗的资源越多也有可能碰到封IP",
            "configNullCheck": 1,
            "configDisabled": 0
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| configId | integer | 配置ID |
| configName | string | 配置名称 |
| configValue | string | 配置值 |
| configKey | string | 配置键(唯一标识) |
| configType | string | 配置类型(input/password/number/boolean/select/path) |
| configOptions | string/null | 配置选项(select类型时使用,JSON数组字符串,其他类型为null) |
| configShow | integer | 是否显示(1=显示, 0=隐藏) |
| configRemark | string | 配置备注说明 |
| configNullCheck | integer | 是否允许为空(1=不允许, 0=允许) |
| configDisabled | integer | 是否禁用(1=禁用, 0=启用) |

**配置类型说明**:
- **input**: 普通文本输入框
- **password**: 密码输入框(前端会隐藏显示)
- **number**: 数字输入框
- **boolean**: 布尔值开关(true/false)
- **select**: 下拉选择框(需要从configOptions解析选项)
- **path**: 路径选择框

**注意事项**:
- configOptions 字段仅在 configType 为 "select" 时有值,为 JSON 数组字符串格式
- configDisabled 为 1 的配置项不允许修改
- configShow 为 0 的配置项在前端界面中隐藏,但仍可通过API访问

---

##### 1.5 修改配置
**接口地址**: `/api/config/updateConfig`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 修改系统配置项

**请求参数**:
```json
{
    "configKey": "system.download.num",
    "configValue": 9
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| configKey | string | 是 | 配置键(如:system.download.num) |
| configValue | any | 是 | 新的配置值(可以是字符串、数字、布尔值等) |

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200
}
```

**注意事项**:
- 禁用的配置项不允许修改
- 不允许为空的配置项必须提供非空值
- 不同配置类型有不同的校验规则:
  - number: 必须为数字
  - boolean: 必须为true或false
  - select: 必须在选项范围内
  - input/password/path: 字符串类型
- configValue 的类型应与配置项定义的类型一致

---

##### 1.6 获取当前网络使用情况
**接口地址**: `/api/config/getCurrentNetwork`  
**请求方式**: GET  
**是否需要登录**: 否  
**接口描述**: 获取当前系统的网络使用情况(上传/下载速度等)

**请求参数**: 无

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "uploadSpeed": 0.0,
        "downloadSpeed": 9.738001932701496E-46,
        "totalSpeed": 9.738001932701496E-46,
        "uploadSpeedFormatted": "0.00 B/s",
        "downloadSpeedFormatted": "0.00 B/s",
        "totalSpeedFormatted": "0.00 B/s",
        "timestamp": 1775810503123
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| uploadSpeed | number | 当前上传速度(bytes/s) |
| downloadSpeed | number | 当前下载速度(bytes/s) |
| totalSpeed | number | 总速度(bytes/s) |
| uploadSpeedFormatted | string | 格式化后的上传速度(如:"0.00 B/s") |
| downloadSpeedFormatted | string | 格式化后的下载速度(如:"0.00 B/s") |
| totalSpeedFormatted | string | 格式化后的总速度(如:"0.00 B/s") |
| timestamp | long | 时间戳(毫秒) |

---

##### 1.7 获取插件选项
**接口地址**: `/api/config/getOption`  
**请求方式**: GET  
**是否需要登录**: 否  
**接口描述**: 获取已启用的音乐平台插件选项列表

**请求参数**: 无

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": [
        {
            "label": "某我",
            "value": "kw"
        },
        {
            "label": "猪厂",
            "value": "netease"
        },
        {
            "label": "鹅厂(不要太过频繁否则无法下载)",
            "value": "qq"
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| label | string | 插件显示名称(可能包含提示信息) |
| value | string | 插件标识符(kw/netease/qq/kg/mg/apple等) |

**注意事项**:
- 只返回已启用的插件
- label 字段可能包含使用提示或警告信息
- value 字段用于其他接口的 plugName 参数

---

##### 1.8 获取版本信息
**接口地址**: `/api/config/version`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取当前系统版本号

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "3.2.3"
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 系统版本号(取自 `application.yml` 的 `version`) |

**注意事项**:
- 当前实现中该路径不在匿名白名单内（`SecurityConfig` 白名单登记的是 `/api/version`），调用时需要携带 Token；如需公开访问，可在 `ConfigController#getVersion` 上补 `@RequireLogin(false)`

---

##### 1.9 导入V2.x版本歌单配置
**接口地址**: `/api/config/importSongList`  
**请求方式**: POST  
**Content-Type**: multipart/form-data  
**是否需要登录**: 是  
**接口描述**: 从V2.x版本导入歌单配置(JSON文件)

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| file | file | 是 | JSON格式的配置文件 |

**文件格式要求**:
- 文件内容应为 JSON 数组格式（服务端直接读取文件内容解析，不校验文件后缀，但建议使用 `.json`）
- 支持三种导入类型:
  1. `playList`（或省略/空 `importType`）: 歌单导入，字段 `songlistname`、`plugTpye`（原字段拼写如此）、`songlistid`、`songlistids`（歌曲ID数组）
  2. `likeAlubids`（原字段拼写如此）: 喜欢的专辑导入，字段 `alubids`（专辑ID数组）
  3. `likeArtistids`（原字段拼写如此）: 喜欢的歌手导入，字段 `artistids`（歌手ID数组）

**响应参数**:
```json
{
    "code": 200,
    "msg": "导入成功"
}
```

**注意事项**:
- 系统会自动去重,已存在的歌曲/专辑/歌手不会重复导入
- 批量插入时采用每300条分割的方式提高性能
- 导入失败时会逐条尝试,忽略错误继续处理

---

##### 1.10 获取全部支持的插件音质列表
**接口地址**: `/api/config/getPlugBrTypeList`  
**请求方式**: GET  
**是否需要登录**: 否  
**接口描述**: 获取系统全部支持的插件音质类型列表

**请求参数**: 无

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": [
        {
            "value": "2000kflac",
            "type": "flac",
            "bit": 2000,
            "plugName": "kw",
            "springName": "nKwSearchHander",
            "id": "kw_flac_2000"
        },
        {
            "value": "320kmp3",
            "type": "mp3",
            "bit": 320,
            "plugName": "kw",
            "springName": "nKwSearchHander",
            "id": "kw_mp3_320"
        },
        {
            "value": "standard",
            "type": "mp3",
            "bit": 128,
            "plugName": "netease",
            "springName": "neteaseHander",
            "id": "netease_mp3_128"
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| value | string | 音质原始标识值(如:"2000kflac"、"320kmp3"、"aac-he") |
| type | string | 音频文件格式(当前仅 mp3、flac、ape、m4a 四种；历史文档中的 aac/ogg/wav 已不存在) |
| bit | integer | 音质档位值(如:128、320、2000、2800、6000) |
| plugName | string | 所属插件标识(如:kw、mg、netease、qqvip、kg、apple、tidal、qobuz、free) |
| springName | string | 对应的Spring Bean名称(如:nKwSearchHander) |
| id | string | 音质唯一标识ID(如:kw_flac_2000、netease_mp3_128) |

**注意事项**:
- 返回的是系统支持的全部音质类型,不区分插件是否已启用
- `id` 用于 `downloadBrType`、`advancedTask.downloadBrType`、`quality`（Apple 流媒体接口）等**字符串**参数；JSON 请求体里的 `brType` / `brTypes` 字段类型是 `PlugBrType` 枚举，需传**枚举名**（如 `KW_FLAC_2000`、`APPLE_ALAC_2000`）
- 同一插件可能支持多种音质,通过 bit 值区分

---

#### 2. 音乐搜索模块 (MusicController)

##### 2.1 搜索提示词
**接口地址**: `/api/music/searchTips`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据关键字获取搜索建议/提示词

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| keyword | string | 是 | 搜索关键字 |
| _t | long | 否 | 时间戳(用于防止缓存) |

**请求示例**: `/api/music/searchTips?plugName=kw&keyword=jay&_t=1775810618952`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": [
        "Jay",
        "Jay Ludovico Einaudi",
        "jay chou",
        "jay of love",
        "JAYZ",
        "Jay Sean",
        "JAYWALK",
        "Jay伴同行26年",
        "Jay Park",
        "Jaymes Young"
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | array | 搜索建议列表(string数组) |

---

##### 2.2 搜索单曲
**接口地址**: `/api/music/searchSong`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据关键字搜索歌曲

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| keyword | string | 是 | 搜索关键字 |
| pageSize | integer | 否 | 每页数量(默认10) |
| pageIndex | integer | 否 | 页码(默认1) |

**请求示例**: `/api/music/searchSong?plugName=kw&keyword=jay&pageSize=10&pageIndex=1`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "searchKeyWork": "jay",
        "searchIndex": 1,
        "searchSize": 10,
        "searchTotal": 3600,
        "records": [
            {
                "id": "550531860",
                "name": "那天下雨了",
                "artistName": ["周杰伦"],
                "artistids": ["336"],
                "pic": "https://img3.kuwo.cn/star/albumcover/500/s4s86/95/3059703046.jpg",
                "albumName": "太阳之子",
                "albumid": "87758985",
                "lyric": null,
                "lyricId": null,
                "plugName": "kw",
                "duration": "223000",
                "brTypes": ["KW_FLAC_2000", "KW_MP3_320", "KW_MP3_128"],
                "dataInfo": {
                    "ARTIST": "周杰伦",
                    "ALBUM": "太阳之子",
                    "DURATION": "223"
                }
            }
        ]
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| searchKeyWork | string | 搜索关键字 |
| searchIndex | integer | 当前页码 |
| searchSize | integer | 每页数量 |
| searchTotal | integer | 总记录数 |
| plugName | string | 搜索插件名称(PlugSearchResult 顶层字段,可能为 null) |
| records | array | 歌曲列表 |
| records[].id | string | 歌曲ID |
| records[].name | string | 歌曲名称 |
| records[].artistName | array | 歌手名称列表 |
| records[].artistids | array | 歌手ID列表 |
| records[].pic | string | 封面图片URL |
| records[].albumName | string | 专辑名称 |
| records[].albumid | string | 专辑ID |
| records[].lyric | string | 歌词内容(可能为null) |
| records[].lyricId | string | 歌词ID(可能为null) |
| records[].plugName | string | 插件名称 |
| records[].duration | string | 歌曲时长(毫秒,字符串类型) |
| records[].brTypes | array | 可用音质列表(如:KW_FLAC_2000) |
| records[].dataInfo | object | 扩展信息对象(包含详细元数据) |

---

##### 2.3 获取单曲信息(根据ID)
**接口地址**: `/api/music/SongInfoById`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据歌曲ID获取详细信息

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称 |
| id | string | 是 | 歌曲ID |

**响应参数**（`data` 为 `Music` 实体）:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "id": "001234567890",
        "musicName": "歌曲名称",
        "musicArtists": ["歌手名"],
        "musicAlbum": "专辑名称",
        "musicLyric": "歌词内容",
        "musicPath": null,
        "musicImage": "https://...",
        "musicTime": null,
        "musicDescribe": null,
        "musicType": null,
        "musicCodeType": null,
        "musicLyricTrans": null,
        "musicSourimageUrl": null,
        "musicFormat": "flac",
        "musicDuration": 240000,
        "albumId": "album456",
        "artistsIds": ["artist123"],
        "sha1": null,
        "searchMusicId": null,
        "cd": 1,
        "track": 1,
        "tags": null,
        "dataInfo": {},
        "plugName": "qqvip",
        "album": null,
        "artists": null,
        "bit": 2000,
        "playUrl": null,
        "bits": ["QQVIP_Flac_2000"]
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | string | 歌曲ID |
| musicName | string | 歌曲名称 |
| musicArtists | array | 歌手名称列表 |
| musicAlbum | string | 专辑名称 |
| musicLyric | string | 歌词内容 |
| musicImage | string | 封面图片URL |
| musicFormat | string | 音频格式(如 flac/mp3/m4a) |
| musicDuration | integer | 歌曲时长(毫秒) |
| albumId | string | 专辑ID |
| artistsIds | array | 歌手ID列表 |
| dataInfo | object | 扩展元数据(插件原始附加信息) |
| plugName | string | 插件标识 |
| album | object | 专辑对象(可能为 null) |
| artists | array | 歌手对象列表(可能为 null) |
| bit | integer | 码率(kbps) |
| playUrl | string | 播放地址(可能为 null) |
| bits | array | 可用音质档位列表(PlugBrType 枚举名) |

**注意事项**:
- 返回的是内部统一的 `Music` 实体，不是搜索接口的 `PlugSearchMusicResult` 结构；不同插件填充的字段略有差异
- 未赋值的字段（如 `musicPath`、`cd`、`sha1` 等）会以 null 返回
- `name` / `artistName` / `duration` / `pic` 等是搜索结果的字段名，本接口不返回这些字段

---

##### 2.4 搜索歌手
**接口地址**: `/api/music/searchArtist`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据关键字搜索歌手

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| keyword | string | 是 | 搜索关键字 |
| pageSize | integer | 否 | 每页数量(默认10) |
| pageIndex | integer | 否 | 页码(默认1) |

**请求示例**: `/api/music/searchArtist?plugName=kw&keyword=jay&pageSize=10&pageIndex=1`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "searchKeyWork": "jay",
        "searchIndex": 1,
        "searchSize": 10,
        "searchTotal": 45,
        "records": [
            {
                "artistName": "周杰伦",
                "artistid": "336",
                "plugName": "kw",
                "pic": "https://img1.kuwo.cn/star/starheads/240/s4s56/58/291211030.jpg",
                "total": "45",
                "dataInfo": {
                    "ARTIST": "周杰伦",
                    "ALBUMNUM": "45",
                    "SONGNUM": "2115"
                }
            }
        ]
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| searchKeyWork | string | 搜索关键字 |
| searchIndex | integer | 当前页码 |
| searchSize | integer | 每页数量 |
| searchTotal | integer | 总记录数 |
| records | array | 歌手列表 |
| records[].artistName | string | 歌手名称 |
| records[].artistid | string | 歌手ID |
| records[].plugName | string | 插件名称 |
| records[].pic | string | 头像URL |
| records[].total | string | 作品总数(字符串类型) |
| records[].dataInfo | object | 扩展信息对象(包含详细元数据) |
| records[].dataInfo.ARTIST | string | 歌手名称 |
| records[].dataInfo.ALBUMNUM | string | 专辑数量 |
| records[].dataInfo.SONGNUM | string | 歌曲数量 |

---

##### 2.5 根据歌手ID查询歌手全部专辑
**接口地址**: `/api/music/artistAlbumById`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据歌手ID获取歌手信息及全部专辑

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(kw/qq/kg/netease/mg等) |
| id | string | 是 | 歌手ID |

**请求示例**: `/api/music/artistAlbumById?id=336&plugName=kw`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "id": "336",
        "musicArtistsName": "周杰伦",
        "musicArtistsSex": null,
        "musicArtistsPhoto": "https://star.kuwo.cn/star/starheads/500/s4s56/58/291211030.jpg",
        "musicArtistsDescribe": "周杰伦(Jay Chou),1979年1月18日出生于台湾省新北市..."
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | string | 歌手ID |
| musicArtistsName | string | 歌手名称 |
| musicArtistsSex | string/null | 歌手性别(可能为null) |
| musicArtistsPhoto | string | 歌手头像URL |
| musicArtistsDescribe | string | 歌手详细描述(包含基本资料、从艺历程、荣誉记录等,HTML格式) |
| musicArtistsAlias | string | 歌手别名(可能为 null) |
| dataInfo | object | 扩展元数据(可能为 null) |
| albums | array | 该歌手的专辑列表(本接口由 getAlbumsByArtist 填充,字段同 2.7 的 Album) |

**注意事项**:
- musicArtistsDescribe 字段包含完整的歌手介绍,内容非常详细,包含HTML标签
- 描述内容包括:基本资料、从艺历程、荣誉记录等完整信息
- musicArtistsSex 字段可能为 null
- `albums` 为本接口额外填充的专辑列表；仅调用 `queryArtistById` 时可能为空

---

##### 2.6 搜索专辑
**接口地址**: `/api/music/searchAlbum`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据关键字搜索专辑

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| keyword | string | 是 | 搜索关键字 |
| pageSize | integer | 否 | 每页数量(默认10) |
| pageIndex | integer | 否 | 页码(默认1) |

**请求示例**: `/api/music/searchAlbum?plugName=kw&keyword=jay&pageSize=10&pageIndex=1`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "searchKeyWork": "jay",
        "searchIndex": 1,
        "searchSize": 10,
        "searchTotal": 7910,
        "records": [
            {
                "artistName": "周杰伦",
                "artistid": "336",
                "pic": "https://img3.kuwo.cn/star/albumcover/120/s4s32/71/2716993423.jpg",
                "total": null,
                "albumName": "Jay",
                "albumid": "1286",
                "plugName": "kw",
                "dataInfo": {
                    "artist": "周杰伦",
                    "pub": "2000-11-07",
                    "musiccnt": "10",
                    "company": "杰威尔音乐有限公司"
                }
            }
        ]
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| searchKeyWork | string | 搜索关键字 |
| searchIndex | integer | 当前页码 |
| searchSize | integer | 每页数量 |
| searchTotal | integer | 总记录数 |
| records | array | 专辑列表 |
| records[].artistName | string | 歌手名称 |
| records[].artistid | string | 歌手ID |
| records[].pic | string | 封面图片URL |
| records[].total | integer | 歌曲总数(可能为null) |
| records[].albumName | string | 专辑名称 |
| records[].albumid | string | 专辑ID |
| records[].plugName | string | 插件名称 |
| records[].dataInfo | object | 扩展信息对象(包含详细元数据) |
| records[].dataInfo.artist | string | 歌手名称 |
| records[].dataInfo.pub | string | 发行日期 |
| records[].dataInfo.musiccnt | string | 歌曲数量 |
| records[].dataInfo.company | string | 唱片公司 |

---

##### 2.7 获取专辑信息(根据ID)
**接口地址**: `/api/music/albumInfoById`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 根据专辑ID获取专辑详细信息

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称(kw/qq/kg/netease/mg等) |
| id | string | 是 | 专辑ID |

**请求示例**: `/api/music/albumInfoById?id=87758985&plugName=kw`

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "albumId": "87758985",
        "albumName": "太阳之子",
        "albumTime": "2026-03-25",
        "albumDescribe": "万众期盼！雨过天晴\n太阳之子以音乐能量的光芒照耀全球！...",
        "albumArtist": "周杰伦",
        "albumArtistId": "336",
        "albumImg": "http://img2.sycdn.kuwo.cn/star/albumcover/500/s4s86/95/3059703046.jpg",
        "dataInfo": {
            "aartist": "Jay Chou",
            "artist": "周杰伦",
            "artistid": "336",
            "company": "杰威尔音乐有限公司",
            "id": "87758985"
        }
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| albumId | string | 专辑ID |
| albumName | string | 专辑名称 |
| albumTime | string | 专辑发行时间 |
| albumDescribe | string | 专辑详细描述(包含专辑介绍、曲目介绍等,内容非常详细) |
| albumArtist | string | 歌手名称 |
| albumArtistId | string | 歌手ID |
| albumImg | string | 专辑封面图片URL |
| dataInfo | object | 扩展信息对象(包含详细的元数据) |
| musics | array | 专辑下的歌曲列表(可能为 null/空,取决于插件是否填充) |
| dataInfo.aartist | string | 歌手英文名 |
| dataInfo.artist | string | 歌手名称 |
| dataInfo.artistid | string | 歌手ID |
| dataInfo.company | string | 唱片公司 |
| dataInfo.id | string | 专辑ID |
| dataInfo.img | string | 专辑封面URL |
| dataInfo.hts_img | string | 高清封面URL |
| dataInfo.artistpic | string | 歌手头像URL |

**注意事项**:
- `albumDescribe` 字段包含完整的专辑介绍和所有曲目的详细介绍,内容非常长
- 描述内容包括:专辑概念、创作背景、实体专辑装帧说明、每首歌曲的详细介绍(词曲编制作人、歌词片段、创作理念等)
- `dataInfo` 对象包含丰富的元数据,具体字段因平台而异

---

##### 2.8 获取歌词
**接口地址**: `/api/music/getLyric`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据歌曲ID获取歌词

**请求参数**:
```json
{
    "plugName": "qqvip",
    "id": "001234567890"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称（当前 QQ 音乐对应 `qqvip`） |
| id | string | 是 | 歌曲ID |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": "[00:00.00]歌词第一行\n[00:05.00]歌词第二行"
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 歌词内容(带时间戳的LRC格式) |

---

##### 2.9 获取下载链接(播放链接)
**接口地址**: `/api/music/getDownloadUrl`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 获取歌曲的下载/播放链接

**请求参数**（`PlugDownloadSongParam`，继承自 `PlugSearchMusicResult`）:
```json
{
    "plugName": "qqvip",
    "id": "001234567890",
    "brType": "QQVIP_Flac_2000",
    "brTypes": ["QQVIP_MP3_320", "QQVIP_Flac_2000"]
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称 |
| id | string | 是 | 歌曲ID |
| brType | string | 是 | 目标音质(PlugBrType 枚举名，如 `QQVIP_Flac_2000`) |
| brTypes | array | 否 | 可用音质列表(枚举名数组，会写入 `music.bits`) |
| downloadFormat | string | 否 | 兼容字段，本接口未使用 |

**响应参数**（`DownloadUrlResult`）:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "url": "https://dl.stream.qqmusic.qq.com/...",
        "errorMsg": null,
        "plugBrTypeId": "qqvip_flac_2000",
        "bit": "2000",
        "otherData": {
            "ekey": "..."
        }
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| url | string | 下载/播放链接 |
| errorMsg | string | 获取失败时的错误信息(成功为 null) |
| plugBrTypeId | string | 实际使用的音质档位 id(如 `qqvip_flac_2000`) |
| bit | string | 码率(字符串类型,如 `"2000"`) |
| otherData | object | 平台附加参数(如 QQ 的 ekey/vkey 等，可能为 null) |

**注意事项**:
- `brType` 为 null 时抛出「未知的音频质量」；歌曲无可用音质时抛出「该歌曲无可用音质」
- 需要选择正确的音质类型,不同平台支持的音质不同
- 链接可能有有效期限制,请及时使用
- 部分高音质可能需要VIP权限
- 具体音质类型请参考「9. 音质类型模块」

---

##### 2.10 Apple 歌曲音质探测
**接口地址**: `/api/plug/apple/stream/qualities`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 查一首歌在 Apple 清单里**实际存在**的音频流，以及各自的编码器、采样率、位深、声道。（本接口属于 `AppleStreamController`，其余 `/api/plug/apple/stream/**` 联调接口见第 12 章）

与搜索结果的 `brTypes` 的区别：`brTypes` 是把清单映射成档位（够 UI 选），alac 两档同名、AAC 三档只看编码器名；本接口会拉每条流的 `EXT-X-MAP` init 头部，读 alac magic cookie 和 AAC 的 esds/AudioSpecificConfig，所以能给出 `24bit/96kHz` 这种确切值。每首歌约 2×N 次 CDN 请求（N=音频流数，一般 3~5），只适合详情页/排障，不要放进搜索列表。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "adamId": "535739349",
        "playlistSource": "/m3u8",
        "masterUrl": "https://aod-ssl.itunes.apple.com/.../mzaf_xxx.m3u8",
        "brTypes": ["apple_aac_he_64", "apple_aac_128", "apple_aac_256", "apple_alac_hires_6000"],
        "qualities": [
            {
                "qualityId": "apple_alac_hires_6000",
                "quality": "alac-hires",
                "bit": 6000,
                "codec": "alac",
                "codecHint": "alac",
                "bandwidth": 6000000,
                "sampleRate": 96000,
                "bitDepth": 24,
                "channels": 2,
                "lossless": true,
                "sbr": false,
                "baseSampleRate": null,
                "mediaPlaylistUrl": "https://.../a.m3u8",
                "initUrl": "https://.../init.mp4",
                "note": null
            }
        ],
        "summary": {
            "maxQualityId": "apple_alac_hires_6000",
            "maxSampleRate": 96000,
            "maxBitDepth": 24,
            "lossless": true,
            "hiRes": true,
            "atmos": false,
            "display": "高解析无损 24bit/96kHz"
        },
        "notes": []
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| brTypes | array | 支持的档位 id，和搜索接口同一套值 |
| qualities[].codec | string | 编码器：alac/aac/aac-he/atmos，来自 init 段，最准 |
| qualities[].codecHint | string | 清单 AUDIO/CODECS 给的线索，init 读不到时兜底 |
| qualities[].bandwidth | long | 清单 BANDWIDTH（bit/s）；全景声取 dec3 里的 data_rate |
| qualities[].sampleRate | integer | 采样率 Hz；HE-AAC 已按 SBR 翻倍，全景声给不出（写在码流里） |
| qualities[].baseSampleRate | integer | HE-AAC 的核心采样率 |
| qualities[].bitDepth | integer | 位深，只有 alac 有 |
| qualities[].channels | integer | 声道数 |
| summary.display | string | 给前端直接显示的一句话 |

**注意事项**:
- 结果按 adamId 缓存 10 分钟
- alac 的 `sampleRate > 48000` 才算高解析无损（`apple_alac_hires_6000`），否则是普通无损
- 全景声（E-AC-3）的采样率在码流里，接口只给码率和声道，`note` 里会写明

---

##### 2.11 Apple 下载落盘格式（m4a / flac / mp3）
**目的**: apple 下回来的原始容器永远是 m4a（ALAC 或 AAC），想要 flac/mp3 由下载流程转码。两块配置决定结果：

| 配置 key | 默认 | 说明 |
| --- | --- | --- |
| `plug.apple.download.keepmode` | `transcoded` | `both` 原始+转码都留；`original` 不转码只留 m4a；`transcoded` 只留转码产物（枚举 `AppleKeepMode`：`BOTH`/`ORIGINAL`/`TRANSCODED`） |
| `plug.apple.download.transcode` | `auto` | `auto` 按源编码器选；`none` 不转码；`flac` / `mp3` 强制（枚举 `AppleTranscodeMode`：`AUTO`/`NONE`/`FLAC`/`MP3`） |

> 配置值解析大小写不敏感且去首尾空格；空值或未知值：`keepmode` 回落 `transcoded`、`transcode` 回落 `auto`。

`keepmode=original` 或 `transcode=none` 时一律落 m4a；其余情况按 `transcode` 决定：

| 源编码器 | auto | flac | mp3 |
| --- | --- | --- | --- |
| alac（无损 / 高解析） | flac | flac | mp3（320k） |
| aac 系（HE-AAC 64 / AAC 128 / 256 / 空间音频下混） | mp3 | flac（"假无损"，只换兼容性） | mp3 |
| ac3 / atmos（多声道） | flac（5.1/7.1 保留，Atmos 对象层会丢） | flac | mp3（强制降 2 声道） |

**「已存在不下载」怎么判**（`system.file.exist.not.download=true` 时生效）:
- 按**配置算出来的最终格式**判，不是只看 `.m4a`。配置要 flac 时，目录里那份历史 m4a 不算"已下载"
- 文件本身要能被认成正常音频：m4a 走 box 解析（必须有 moov、stsd 不能是 `enca`），flac 看 `fLaC` 魔数，mp3 看 `ID3` / 帧同步；只是存在但结构坏了会重新下

**已经有 m4a、后来才改成 flac/mp3**: 下载流程会直接用本地 ffmpeg 换壳（`ALAC→FLAC` 无损、`AAC→MP3` 320k），不再重新拉分片解密；编码器从 m4a 的 `stsd` 反推。原 m4a 会保留，不做删除。

**历史配置迁移**: 旧版本 `keepmode` 默认是 `original`（等于不转码），新默认改为 `transcoded`。库里值为 `original` 且没有迁移标记（`plug.apple.download.format.migrated`）时，启动会一次性改成 `transcoded` 并打日志；想让某台机器继续出 m4a，改设置页「仅原始文件（不转码）」即可，之后不会再被迁移覆盖。

**注意事项**:
- 转码失败不会让整单失败，会退回 m4a 并 `warn` 日志（日志里有 ffmpeg 退出码与命令）
- flac/mp3 由 ffmpeg 生成，标签与封面仍由框架统一写（`Mp3FileWriter` / `FlacFileWriter`）
- mp3 是有损目标：有损源（AAC）转 mp3 属于二次编码，介意就用 `auto` 的 alac→flac 那条，或 `keepmode=original`

---

#### 3. 下载模块 (DownloadServiceController)

##### 3.1 下载单曲
**接口地址**: `/api/download/downloadSong`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 将单曲添加到下载队列

**请求参数**:
```json
{
    "id": "550531860",
    "name": "那天下雨了",
    "artistName": ["周杰伦"],
    "artistids": ["336"],
    "pic": "https://img3.kuwo.cn/star/albumcover/500/s4s86/95/3059703046.jpg",
    "albumName": "太阳之子",
    "albumid": "87758985",
    "lyric": null,
    "lyricId": null,
    "plugName": "kw",
    "duration": "223000",
    "brTypes": ["KW_FLAC_2000", "KW_MP3_320", "KW_MP3_128"],
    "brType": "KW_FLAC_2000",
    "downloadFormat": "flac",
    "dataInfo": {
        "ARTIST": "周杰伦",
        "ALBUM": "太阳之子",
        "DURATION": "223"
    }
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| id | string | 是 | 歌曲ID |
| name | string | 否 | 歌曲名称 |
| artistName | array | 否 | 歌手名称列表 |
| artistids | array | 否 | 歌手ID列表 |
| pic | string | 否 | 封面图片URL |
| albumName | string | 否 | 专辑名称 |
| albumid | string | 否 | 专辑ID |
| lyric | string | 否 | 歌词内容(可能为null) |
| lyricId | string | 否 | 歌词ID(可能为null) |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| duration | string | 否 | 歌曲时长(毫秒,字符串类型) |
| brTypes | array | 否 | 可用音质列表(PlugBrType 枚举名) |
| brType | string | 否 | 指定音质(PlugBrType 枚举名) |
| downloadFormat | string | 否 | 期望的下载格式(mp3/flac/ape/m4a/wav/auto),按 brTypes 中该格式最高音质选取 |
| dataInfo | object | 否 | 扩展信息对象 |

**响应参数**:
```json
{
    "msg": "下载成功",
    "code": 200,
    "data": {
        "id": 797,
        "downloadGid": "550531860",
        "downloadTime": "2026-04-10 17:01:30",
        "downloadFile": "那天下雨了 - 周杰伦",
        "downloadMusicId": "550531860",
        "downloadPlugName": "kw",
        "downloadBrType": "kw_flac_2000",
        "downloadMusicname": "那天下雨了",
        "downloadArtistname": "周杰伦",
        "downloadAlbumname": "太阳之子",
        "downloadMsg": null,
        "downloadStatus": "waiting",
        "springName": "nKwSearchHander",
        "audioBook": 0,
        "downloadUpdateTime": "2026-04-10 17:01:30",
        "rewriteMp3tag": 1,
        "downloadBits": "2000,320,128",
        "downloadBrTypes": "kw_flac_2000,kw_mp3_320,kw_mp3_128"
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | integer | 下载任务ID |
| downloadGid | string | 下载全局ID |
| downloadTime | string | 下载创建时间 |
| downloadFile | string | 下载文件名(格式:歌曲名 - 歌手名) |
| downloadMusicId | string | 歌曲ID |
| downloadPlugName | string | 插件名称 |
| downloadBrType | string | 音质类型ID(如:kw_flac_2000) |
| downloadMusicname | string | 歌曲名称 |
| downloadArtistname | string | 歌手名称 |
| downloadAlbumname | string | 专辑名称 |
| downloadMsg | string | 下载消息(可能为null) |
| downloadStatus | string | 下载状态(waiting/loading/success/error/retry/supplement/supplement_success) |
| springName | string | Spring Bean名称 |
| audioBook | integer | 是否为有声书(0=否, 1=是) |
| downloadUpdateTime | string | 最后更新时间 |
| rewriteMp3tag | integer | 是否重写MP3标签(1=是, 0=否) |
| downloadBits | string | 音质比特率列表(逗号分隔,如:"2000,320,128") |
| downloadBrTypes | string | 音质类型ID列表(逗号分隔,如:"kw_flac_2000,kw_mp3_320,kw_mp3_128") |

**音质选择优先级**（`DownloadServiceController#downloadSong`）:
1. `brType`：手动指定音质（PlugBrType 枚举名）
2. `downloadFormat`：按参数指定格式，在 `brTypes` 中取该格式 bit 最大的档位
3. 全局配置 `system.download.file.audio.format`：按配置格式在 `brTypes` 中取最高档位（`auto` 取不区分格式的最大档）
4. `brTypes` 兜底：取 `brTypes` 中码率最高的一档

> 建议根据搜索结果回传 `brTypes`，否则第 2/3 步匹配时可能因列表为空报错。

**DownloadInfo 补充字段**（3.1 ~ 3.3 返回的下载任务对象均包含）:

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| downloadMusicInfo | string | 下载歌曲详细信息(JSON 字符串,可能为 null/未返回) |
| parentDownloadId | integer | 父级下载ID(失败后由其它插件重试生成子任务时使用,主任务为 null) |
| downloadRetryNum | integer | 已重试次数 |
| downloadRetryTime | string | 下次重试时间(可能为 null) |

**注意事项**:
- `downloadBrType` 为音质 id（如 `kw_flac_2000`），`downloadBits`/`downloadBrTypes` 为创建任务时记录的可用档位
- `downloadStatus` 取值：`waiting`/`loading`/`success`/`error`/`retry`/`supplement`/`supplement_success`
- 返回成功后任务进入下载队列，实际下载结果可通过任务列表接口查看

---

##### 3.2 下载歌手的全部专辑
**接口地址**: `/api/download/downloadArtistAlbum`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 批量下载指定歌手的所有专辑

**请求参数**:
```json
{
    "artistName": "潘儿",
    "artistid": "90082",
    "plugName": "kw",
    "pic": "https://img4.kuwo.cn/star/starheads/240/s4s54/14/4175099840.jpg",
    "total": "2",
    "dataInfo": {
        "ARTIST": "潘儿",
        "ALBUMNUM": "2",
        "SONGNUM": "17"
    }
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| artistName | string | 否 | 歌手名称 |
| artistid | string | 是 | 歌手ID |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| pic | string | 否 | 歌手头像URL |
| total | string | 否 | 作品总数 |
| bit | integer | 否 | 音质比特率(如:2000代表FLAC无损,不填则使用默认音质) |
| downloadFormat | string | 否 | 期望的下载格式(兼容字段，当前实现未使用) |
| dataInfo | object | 否 | 扩展信息对象 |

**响应参数**:
```json
{
    "msg": "下载成功",
    "code": 200,
    "data": [
        {
            "id": 786,
            "downloadGid": "2328807",
            "downloadTime": "2026-04-10 16:58:17",
            "downloadFile": "香烟 女孩 夏天 - 潘儿",
            "downloadMusicId": "2328807",
            "downloadPlugName": "kw",
            "downloadBrType": "kw_mp3_128",
            "downloadMusicname": "香烟 女孩 夏天",
            "downloadArtistname": "潘儿",
            "downloadAlbumname": "香烟 女孩 夏天",
            "downloadMsg": null,
            "downloadStatus": "waiting",
            "springName": "nKwSearchHander",
            "audioBook": 0,
            "downloadUpdateTime": "2026-04-10 16:58:17",
            "rewriteMp3tag": 1,
            "downloadBits": "128",
            "downloadBrTypes": "kw_mp3_128"
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | integer | 下载任务ID |
| downloadGid | string | 下载全局ID |
| downloadTime | string | 下载创建时间 |
| downloadFile | string | 下载文件名(格式:歌曲名 - 歌手名) |
| downloadMusicId | string | 歌曲ID |
| downloadPlugName | string | 插件名称 |
| downloadBrType | string | 音质类型ID(如:kw_mp3_128) |
| downloadMusicname | string | 歌曲名称 |
| downloadArtistname | string | 歌手名称 |
| downloadAlbumname | string | 专辑名称 |
| downloadMsg | string | 下载消息(可能为null) |
| downloadStatus | string | 下载状态(waiting/loading/success/error/retry/supplement/supplement_success) |
| springName | string | Spring Bean名称 |
| audioBook | integer | 是否为有声书(0=否, 1=是) |
| downloadUpdateTime | string | 最后更新时间 |
| rewriteMp3tag | integer | 是否重写MP3标签(1=是, 0=否) |
| downloadBits | string | 音质比特率(字符串类型) |
| downloadBrTypes | string | 音质类型ID |

**注意事项**:
- 此操作会批量下载指定歌手的所有专辑中的歌曲
- 返回的是下载任务列表,每个任务对应一首歌曲
- 建议在后台执行,避免阻塞
- 如果未指定bit参数,系统会使用默认音质

---

##### 3.3 下载专辑
**接口地址**: `/api/download/downloadAlbum`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 批量下载指定专辑的所有歌曲

**请求参数**:
```json
{
    "artistName": "Jay",
    "artistid": "11007730",
    "pic": "https://img3.kuwo.cn/star/albumcover/120/23/78/3227440250.jpg",
    "total": null,
    "albumName": "Разве это не любовь",
    "albumid": "8871872",
    "plugName": "kw",
    "dataInfo": {
        "artist": "Jay",
        "pub": "2018-09-02",
        "musiccnt": "1",
        "company": "Sferoom Free"
    }
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| artistName | string | 否 | 歌手名称(多个歌手用&分隔) |
| artistid | string | 否 | 歌手ID |
| pic | string | 否 | 专辑封面URL |
| total | integer | 否 | 歌曲总数(可能为null) |
| albumName | string | 否 | 专辑名称 |
| albumid | string | 是 | 专辑ID |
| plugName | string | 是 | 插件名称(qq/kg/netease/kw等) |
| bit | integer | 否 | 音质比特率(如:2000代表FLAC无损,不填则使用默认音质) |
| downloadFormat | string | 否 | 期望的下载格式(兼容字段，当前实现未使用) |
| dataInfo | object | 否 | 扩展信息对象 |

**响应参数**:
```json
{
    "msg": "下载成功",
    "code": 200,
    "data": [
        {
            "id": 796,
            "downloadGid": "54221778",
            "downloadTime": "2026-04-10 16:59:42",
            "downloadFile": "Разве это не любовь (Explicit) - Jay",
            "downloadMusicId": "54221778",
            "downloadPlugName": "kw",
            "downloadBrType": "kw_flac_2000",
            "downloadMusicname": "Разве это не любовь (Explicit)",
            "downloadArtistname": "Jay",
            "downloadAlbumname": "Разве это не любовь",
            "downloadMsg": null,
            "downloadStatus": "waiting",
            "springName": "nKwSearchHander",
            "audioBook": 0,
            "downloadUpdateTime": "2026-04-10 16:59:42",
            "rewriteMp3tag": 1,
            "downloadBits": "2000,320,128",
            "downloadBrTypes": "kw_flac_2000,kw_mp3_320,kw_mp3_128"
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | integer | 下载任务ID |
| downloadGid | string | 下载全局ID |
| downloadTime | string | 下载创建时间 |
| downloadFile | string | 下载文件名(格式:歌曲名 - 歌手名) |
| downloadMusicId | string | 歌曲ID |
| downloadPlugName | string | 插件名称 |
| downloadBrType | string | 音质类型ID(如:kw_flac_2000) |
| downloadMusicname | string | 歌曲名称 |
| downloadArtistname | string | 歌手名称 |
| downloadAlbumname | string | 专辑名称 |
| downloadMsg | string | 下载消息(可能为null) |
| downloadStatus | string | 下载状态(waiting/loading/success/error/retry/supplement/supplement_success) |
| springName | string | Spring Bean名称 |
| audioBook | integer | 是否为有声书(0=否, 1=是) |
| downloadUpdateTime | string | 最后更新时间 |
| rewriteMp3tag | integer | 是否重写MP3标签(1=是, 0=否) |
| downloadBits | string | 音质比特率列表(逗号分隔,如:"2000,320,128") |
| downloadBrTypes | string | 音质类型ID列表(逗号分隔,如:"kw_flac_2000,kw_mp3_320,kw_mp3_128") |

**注意事项**:
- 多个歌手名称使用 & 符号分隔,如: "周杰伦&方文山"
- 系统会自动解析并创建专辑中每首歌曲的下载任务
- 返回的是下载任务列表,每个任务对应一首歌曲
- 如果未指定bit参数,系统会使用默认音质
- downloadBits 和 downloadBrTypes 可能包含多个值,用逗号分隔

---

##### 3.4 下载解析的URL歌曲
**接口地址**: `/api/download/downloadParserUrl`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 解析音乐平台URL并添加到下载队列

**请求参数**（`DownlaodParserUrl`）:
```json
{
    "url": "http://xxxx/xxx/xxx/xxx/xx/",
    "isAudioBook": false,
    "bookName": "",
    "artist": "",
    "br": null,
    "plugType": null,
    "downloadFormat": null
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| url | string | 是 | 音乐平台分享链接或音频文件URL |
| isAudioBook | boolean | 否 | 是否为有声书(默认false) |
| bookName | string | 否 | 有声书名称(仅当isAudioBook=true时有效) |
| artist | string | 否 | 歌手/作者名称(有声书模式下写入 musicArtists/musicAlbum) |
| br | integer | 否 | 兼容字段，当前解析流程未使用 |
| plugType | string | 否 | 兼容字段，当前解析流程未使用 |
| downloadFormat | string | 否 | 兼容字段，当前下载流程未使用 |

**响应参数**（`data` 为 `DownloadInfo` 列表，字段同 3.1）:
```json
{
    "code": 200,
    "msg": "下载成功",
    "data": [
        {
            "id": 1,
            "downloadGid": "001234567890",
            "downloadMusicId": "001234567890",
            "downloadPlugName": "kw",
            "downloadBrType": "kw_flac_2000",
            "downloadMusicname": "歌曲名称",
            "downloadArtistname": "歌手名",
            "downloadAlbumname": "专辑名称",
            "downloadStatus": "waiting"
        }
    ]
}
```

**支持的URL类型**:
- QQ音乐分享链接
- 酷我音乐分享链接
- 酷狗概念版分享链接
- 网易云音乐分享链接
- 直接音频文件URL

**注意事项**:
- 支持音乐平台分享链接和直接音频URL
- isAudioBook 用于标识是否为有声书,默认为false
- 如果是有声书,需要填写 bookName 字段
- artist 字段可以填写歌手或作者名称
- 解析失败会返回错误提示

---

##### 3.5 下载解析的URL歌曲(替代解析方法)
**接口地址**: `/api/download/downloadParserUrlResult`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 使用已解析的音乐列表直接创建下载任务

**请求参数**（`List<Music>`，字段名使用 `Music` 实体，不是搜索结果结构）:
```json
[
    {
        "id": "001234567890",
        "musicName": "歌曲名称",
        "musicArtists": ["歌手名"],
        "musicAlbum": "专辑名称",
        "plugName": "qqvip",
        "musicDuration": 240000,
        "musicImage": "https://...",
        "albumId": "album456",
        "artistsIds": ["artist123"]
    }
]
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| [].id | string | 是 | 歌曲ID |
| [].musicName | string | 否 | 歌曲名称 |
| [].musicArtists | array | 否 | 歌手名称列表 |
| [].musicAlbum | string | 否 | 专辑名称 |
| [].plugName | string | 是 | 插件名称(用于选择对应插件处理器) |
| [].musicDuration | integer | 否 | 时长(毫秒) |
| [].musicImage | string | 否 | 封面URL |
| [].albumId | string | 否 | 专辑ID |
| [].artistsIds | array | 否 | 歌手ID列表 |
| [].bits | array | 否 | 可选音质列表(PlugBrType 枚举名) |

**响应参数**（`data` 为 `DownloadInfo` 列表，字段同 3.1）:
```json
{
    "code": 200,
    "msg": "下载成功",
    "data": [
        {
            "id": 1,
            "downloadGid": "001234567890",
            "downloadMusicId": "001234567890",
            "downloadPlugName": "qqvip",
            "downloadBrType": "qqvip_flac_2000",
            "downloadMusicname": "歌曲名称",
            "downloadArtistname": "歌手名",
            "downloadAlbumname": "专辑名称",
            "downloadStatus": "waiting"
        }
    ]
}
```

**使用场景**:
- 当前端已经自行解析URL获取到音乐信息后,直接调用此接口创建下载任务
- 避免后端重复解析,提高效率

---

##### 3.6 下载解析的文本歌曲
**接口地址**: `/api/download/downloadParserText`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 解析文本中的歌曲信息并异步添加到下载队列

**请求参数**:
```json
{
    "text": "晴天 jay",
    "downloadFormat": null
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| text | string | 是 | 包含歌曲信息的文本(每行一首歌,格式:歌曲名 歌手名) |
| downloadFormat | string | 否 | 期望的下载格式(兼容字段，当前实现未使用) |

**响应参数**:
```json
{
    "msg": "开始解析并下载，稍后在下载中查看！（每首识别大致需要500毫秒耐心等待）",
    "code": 200
}
```

**文本格式示例**:
```
周杰伦 青花瓷
林俊杰 江南
陈奕迅 十年
```

**注意事项**:
- 此接口为异步处理,立即返回成功消息
- 实际解析和下载在后台线程中进行
- 每首歌曲识别约需500毫秒
- 解析结果可在下载任务列表中查看
- 识别失败的歌曲会被跳过

---

##### 3.7 批量下载解析的文本歌曲(替代解析方法)
**接口地址**: `/api/download/downloadParserTextResult`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 使用已解析的文本结果直接创建下载任务

**请求参数**:
```json
[
    {
        "plugSearchMusicResult": {
            "id": "001234567890",
            "name": "歌曲名称",
            "artistName": ["歌手名"],
            "albumName": "专辑名称",
            "plugName": "kw",
            "duration": 240000
        }
    }
]
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| [].plugSearchMusicResult | object | 是 | 解析后的音乐信息对象 |
| [].plugSearchMusicResult.id | string | 是 | 歌曲ID |
| [].plugSearchMusicResult.name | string | 是 | 歌曲名称 |
| [].plugSearchMusicResult.artistName | array | 否 | 歌手名称列表 |
| [].plugSearchMusicResult.albumName | string | 否 | 专辑名称 |
| [].plugSearchMusicResult.plugName | string | 是 | 插件名称 |
| [].downloadFormat | string | 否 | 期望的下载格式(兼容字段，当前实现未使用) |
| [].songName / [].artistsName / [].plugName / [].isDetection | - | 否 | 解析阶段字段，创建下载任务时不需要 |

**响应参数**（`data` 为 `DownloadInfo` 列表，字段同 3.1）:
```json
{
    "code": 200,
    "msg": "下载成功",
    "data": [
        {
            "id": 1,
            "downloadGid": "001234567890",
            "downloadMusicId": "001234567890",
            "downloadPlugName": "kw",
            "downloadBrType": "kw_flac_2000",
            "downloadMusicname": "歌曲名称",
            "downloadArtistname": "歌手名",
            "downloadAlbumname": "专辑名称",
            "downloadStatus": "waiting"
        }
    ]
}
```

**使用场景**:
- 当前端已经自行解析文本获取到音乐信息后,直接调用此接口
- 适合需要自定义解析逻辑的场景

---

#### 4. 下载任务模块 (TaskController)

##### 4.1 获取任务列表
**接口地址**: `/api/task/list`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 分页查询下载任务列表,支持多种筛选条件

**请求参数**:
```json
{
    "downloadMusicname": "那天下雨了",
    "downloadArtistname": "周杰伦",
    "downloadAlbumname": "太阳之子",
    "downloadPlugName": "kw",
    "downloadStatus": "success",
    "audioBook": 0,
    "downloadTimeStart": "2026-04-10 00:00:00",
    "downloadTimeEnd": "2026-04-11 00:00:00",
    "pageSize": 10,
    "pageIndex": 1
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| downloadMusicname | string | 否 | 歌曲名称(模糊搜索) |
| downloadArtistname | string | 否 | 歌手名称(模糊搜索) |
| downloadAlbumname | string | 否 | 专辑名称(模糊搜索) |
| downloadPlugName | string | 否 | 插件名称(精确匹配) |
| downloadStatus | string | 否 | 下载状态(success/error/waiting/loading/retry/supplement/supplement_success) |
| audioBook | integer | 否 | 是否为有声书(0/1,精确匹配) |
| downloadTimeStart | string | 否 | 下载创建时间范围-开始(格式:yyyy-MM-dd HH:mm:ss) |
| downloadTimeEnd | string | 否 | 下载创建时间范围-结束(格式:yyyy-MM-dd HH:mm:ss) |
| pageSize | integer | 是 | 每页数量 |
| pageIndex | integer | 是 | 页码 |

**注意事项**:
- 列表固定过滤 `downloadMusicId != "0"`、`downloadPlugName IS NOT NULL`、`parentDownloadId IS NULL`（只展示主任务，重试产生的子任务不在列表中）
- 按 `downloadUpdateTime` 倒序返回
- `downloadTimeStart`/`downloadTimeEnd` 比较的是 `downloadTime`(创建时间)字段，需同时提供才生效

**响应参数**:
```json
{
    "msg": "操作成功",
    "code": 200,
    "data": {
        "records": [
            {
                "id": 797,
                "downloadGid": "550531860",
                "downloadTime": "2026-04-10 17:01:30",
                "downloadFile": "那天下雨了 - 周杰伦",
                "downloadMusicId": "550531860",
                "downloadPlugName": "kw",
                "downloadBrType": "kw_flac_2000",
                "downloadMusicname": "那天下雨了",
                "downloadArtistname": "周杰伦",
                "downloadAlbumname": "太阳之子",
                "downloadMsg": null,
                "downloadStatus": "success",
                "springName": "nKwSearchHander",
                "audioBook": 0,
                "downloadUpdateTime": "2026-04-10 17:01:32",
                "rewriteMp3tag": 1,
                "downloadBits": "2000,320,128",
                "downloadBrTypes": "kw_flac_2000,kw_mp3_320,kw_mp3_128"
            }
        ],
        "total": 1,
        "size": 10,
        "current": 1,
        "pages": 1
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| records | array | 任务列表 |
| records[].id | integer | 下载任务ID |
| records[].downloadGid | string | 下载全局ID |
| records[].downloadTime | string | 下载创建时间 |
| records[].downloadFile | string | 下载文件名(格式:歌曲名 - 歌手名) |
| records[].downloadMusicId | string | 歌曲ID |
| records[].downloadPlugName | string | 插件名称 |
| records[].downloadBrType | string | 音质类型ID |
| records[].downloadMusicname | string | 歌曲名称 |
| records[].downloadArtistname | string | 歌手名称 |
| records[].downloadAlbumname | string | 专辑名称 |
| records[].downloadMsg | string | 下载消息(可能为null) |
| records[].downloadStatus | string | 下载状态(waiting/loading/success/error/retry/supplement/supplement_success) |
| records[].springName | string | Spring Bean名称 |
| records[].audioBook | integer | 是否为有声书(0=否, 1=是) |
| records[].downloadUpdateTime | string | 最后更新时间 |
| records[].rewriteMp3tag | integer | 是否重写MP3标签(1=是, 0=否) |
| records[].downloadBits | string | 音质比特率列表(逗号分隔) |
| records[].downloadBrTypes | string | 音质类型ID列表(逗号分隔) |
| records[].downloadMusicInfo | string | 下载歌曲详细信息(JSON 字符串,可能为 null/未返回) |
| records[].parentDownloadId | integer | 父级下载ID(主任务为 null) |
| records[].downloadRetryNum | integer | 重试次数 |
| records[].downloadRetryTime | string | 重试时间(可能为 null) |
| total | integer | 总记录数 |

|  |  |  |
| --- | --- | --- |
| size | integer | 每页数量 |
| current | integer | 当前页码 |
| pages | integer | 总页数 |

---

##### 4.2 删除任务
**接口地址**: `/api/task/del`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据ID删除指定的下载任务(同时删除以该任务为父任务的子任务)

**请求参数**:
```json
{
    "id": 1
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| id | integer | 是 | 任务ID |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**注意事项**:
- 删除条件为 `id = ? OR parent_download_id = ?`，会连同该任务失败重试产生的子任务一起清理
- `id` 为空时返回错误 `{"code":500,"msg":"操作失败"}`

---

##### 4.3 重新下载任务
**接口地址**: `/api/task/refreshTask`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 将指定任务状态重置为等待,重新加入下载队列

**请求参数**:
```json
{
    "id": 1
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| id | integer | 是 | 任务ID |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**注意事项**:
- 仅把该任务 `downloadStatus` 更新为 `waiting`，不修改重试次数
- `id` 为空时返回错误 `{"code":500,"msg":"操作失败"}`
- 与 4.5 的 GET `/api/task/refreshTask` 同路径不同方法，注意区分

---

##### 4.4 重新下载错误任务
**接口地址**: `/api/task/againTask`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 批量重新下载所有失败的任务

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**说明**:
- 把 `downloadStatus=error` 且 `downloadMusicId != "0"` 且 `downloadPlugName IS NOT NULL` 的任务状态改回 `waiting`
- 同时会清理与这些错误任务关联的同步记录（`sq_sync`），清理异常被忽略不影响返回

**注意事项**:
- 旧文档中的 `msg="成功"` 不准确，`AjaxResult.success()` 默认文案为「操作成功」

---

##### 4.5 刷新正在下载的任务
**接口地址**: `/api/task/refreshTask`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 批量把所有 `loading`(正在下载)状态的任务重置为 `waiting`，让它们重新进入下载队列

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**注意事项**:
- 旧文档中的 `/api/task/refreshDownloading` 路径在代码中不存在，实际路径为 `/api/task/refreshTask`（与 4.3 的 POST 共用路径）
- 只更新 `downloadStatus = loading` 的记录为 `waiting`，不会清理 `downloadRetryNum`

---

##### 4.6 删除所有错误任务
**接口地址**: `/api/task/delErrorTask`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 批量删除所有失败的下载任务

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**说明**: 删除前会同步清理这些任务关联的 `sq_sync` 记录（异常忽略）

---

##### 4.7 删除成功任务
**接口地址**: `/api/task/delSuccessTask`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 批量删除所有成功的下载任务

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**说明**: 删除前会同步清理这些任务关联的 `sq_sync` 记录（异常忽略）

---

##### 4.8 删除正在等待任务
**接口地址**: `/api/task/delWaitingTask`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 批量删除所有等待中的下载任务

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**说明**: 仅按 `downloadStatus=waiting` 删除下载任务记录，不额外清理 `sq_sync`

---

##### 4.9 查看重试产生的子任务
**接口地址**: `/api/task/errorTaskRetry`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据父任务ID查询该任务重试时由其它插件补充生成的子任务列表（方法名为历史命名，实际并不执行重试）

**请求参数**:
```json
{
    "id": 1
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| id | integer | 是 | 父任务ID |

**响应参数**（`data` 为 `DownloadInfo` 列表）:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": [
        {
            "id": 808,
            "parentDownloadId": 1,
            "downloadMusicId": "550531860",
            "downloadPlugName": "netease",
            "downloadStatus": "waiting"
        }
    ]
}
```

**注意事项**:
- 查询条件为 `parent_download_id = id`，只返回子任务；无子任务时 `data` 为空数组
- `id` 为空时返回错误 `{"code":500,"msg":"这次下载无自动下载任务或者下载任务是空!"}`
- 旧文档中「根据任务ID重试指定错误任务」的描述有误；批量重试错误任务请用 `POST /api/task/advancedTask`（`operationType=rewrite`）或 `GET /api/task/againTask`

---

##### 4.10 高级任务处理
**接口地址**: `/api/task/advancedTask`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据多种筛选条件批量删除或重新下载任务

**请求参数**:
```json
{
    "operationType": "delete",
    "downloadCreateTimeStart": "2026-04-01 00:00:00",
    "downloadCreateTimeEnd": "2026-04-10 00:00:00",
    "downloadPlugName": "kw",
    "downloadBrType": "kw_flac_2000",
    "downloadMusicname": "那天下雨了",
    "downloadArtistname": "周杰伦",
    "downloadAlbumname": "太阳之子",
    "downloadStatus": "error",
    "downloadUpdateTimeStart": "2026-04-01 00:00:00",
    "downloadUpdateTimeEnd": "2026-04-10 00:00:00"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| operationType | string | 是 | 操作类型:`delete`(删除) 或 `rewrite`(重新下载) |
| downloadCreateTimeStart | string | 否 | 创建时间范围-开始(格式:yyyy-MM-dd HH:mm:ss) |
| downloadCreateTimeEnd | string | 否 | 创建时间范围-结束(格式:yyyy-MM-dd HH:mm:ss) |
| downloadPlugName | string | 否 | 插件名称(如:kw、qq、netease) |
| downloadBrType | string | 否 | 音质类型ID(如:kw_flac_2000) |
| downloadMusicname | string | 否 | 歌曲名称(精确匹配) |
| downloadArtistname | string | 否 | 歌手名称(精确匹配) |
| downloadAlbumname | string | 否 | 专辑名称(精确匹配) |
| downloadStatus | string | 否 | 下载状态(waiting/loading/success/error/retry/supplement/supplement_success) |
| downloadUpdateTimeStart | string | 否 | 更新时间范围-开始(格式:yyyy-MM-dd HH:mm:ss) |
| downloadUpdateTimeEnd | string | 否 | 更新时间范围-结束(格式:yyyy-MM-dd HH:mm:ss) |

**响应参数**:

`rewrite`：
```json
{
    "code": 200,
    "msg": "重试成功！"
}
```

`delete`：
```json
{
    "code": 200,
    "msg": "操作成功"
}
```

**操作类型说明**:
- **delete**: 根据筛选条件批量删除匹配的下载任务
- **rewrite**: 根据筛选条件批量将匹配的任务重置为等待下载状态,同时清空重试次数和重试时间

**注意事项**:
- operationType 必须填写,仅支持 `delete` 和 `rewrite` 两个值；未填返回 `{"code":500,"msg":"需要选择操作类型！"}`，其它值返回 `{"code":500,"msg":"操作失败！（操作类型不在支持的范围内，目前支持删除、重试）"}`
- 删除失败返回 `{"code":500,"msg":"删除失败！"}`，重试更新失败返回 `{"code":500,"msg":"重试失败！"}`
- 所有筛选条件为可选参数,多个条件之间为 AND 关系(同时满足)
- 时间范围条件需要 start 和 end 同时提供才会生效
- rewrite 操作会将匹配任务的状态重置为 waiting,并将 downloadRetryNum 置为 0、downloadRetryTime 置为 null、downloadUpdateTime 更新为当前时间
- 建议先用较精确的条件筛选,避免误操作大量任务

---

#### 5. 插件功能模块 (PlugController)

##### 5.1 获取酷狗登录二维码
**接口地址**: `/api/plug/kg/getQrImage`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取酷狗音乐APP扫码登录的二维码（同时后端会异步开始轮询扫码状态，并把二维码 key 缓存到配置 `plug.kg.qrcode.code`）

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "<酷狗上游 data.qrcode_img 原样返回的二维码图片内容>"
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 酷狗上游 `data.qrcode_img` 字段内容（未拼 data URL 前缀）；获取失败时为空串 `""` |

**注意事项**:
- 酷狗插件未开启时返回 `{"code":500,"msg":"酷狗插件未开启"}`
- 旧文档中的 `{qrCodeUrl, qrCodeKey}` 对象结构已过时，当前直接返回字符串

---

##### 5.2 获取酷狗扫码信息
**接口地址**: `/api/plug/kg/checkQrCodeStatus`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 检查酷狗扫码登录的状态；扫码成功后会自动换取登录信息并保存

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": true
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | boolean | `true`=扫码并换取登录成功；`false`=尚未确认/已过期/未开启 |

**注意事项**:
- 为单次查询，状态轮询由前端定时调用（后端在获取二维码时也会异步轮询）
- 换取的登录信息写入 `plug.kg.user.info`；失败时会清空该配置

---

##### 5.3 微信扫酷狗登录二维码生成
**接口地址**: `/api/plug/kg/getWxQrImage`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取微信扫码登录酷狗的二维码（同时异步开始轮询）

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "data:image/jpge;base64,..."
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 带 `data:image/...;base64,` 前缀的二维码字符串（上游 mime 字符串原样拼接）；失败时为空串 |

**注意事项**:
- 上游返回的 UUID 会缓存到 `plug.kg.qrcode.wx.code`
- 代码里的 MIME 类型原样使用上游返回的 `data:image/jpge;base64,`（`jpge` 为酷狗上游拼写，不是文档笔误）

---

##### 5.4 微信扫酷狗登录二维码检测
**接口地址**: `/api/plug/kg/checkWxQrCodeStatus`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 检查微信扫码登录酷狗的状态；成功后换取登录信息并保存

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": true
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | boolean | `true`=登录信息获取成功；`false`=未成功或未开启 |

---

##### 5.5 刷新酷狗token
**接口地址**: `/api/plug/kg/refreshToken`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 手动刷新酷狗音乐的访问令牌（校验并刷新登录态）

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功"
}
```

**注意事项**:
- 成功返回 `{"code":200,"msg":"成功"}`，失败返回 `{"code":500,"msg":"失败"}`；插件未开启返回 `{"code":500,"msg":"酷狗插件未开启"}`
- 刷新失败时会把 `plug.kg.open` 置为 `false`

---

##### 5.6 酷狗签到
**接口地址**: `/api/plug/kg/signIn`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 执行酷狗音乐每日签到任务

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功"
}
```

**注意事项**:
- 成功返回 `{"code":200,"msg":"成功"}`，失败返回 `{"code":500,"msg":"失败"}`
- 签到成功会更新 `plug.kg.sign.last.time`（最后一次签到时间）与 `plug.kg.sign.begin-end.time`（VIP 有效期起止，格式 `开始时间-结束时间`）

---

##### 5.7 QQVIP登录相关(QQ二维码)
**接口地址**: `/api/plug/qqvip/getQrImage`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取QQ音乐扫码登录的二维码图片(base64格式)

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "data:image/png;base64,iVBORw0KGgoAAAANS..."
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 带 `data:<mime>;base64,` 前缀的二维码图片 |

**注意事项**:
- 二维码由 `QQHander.getQQLoginQr()` 生成；登录成功后需调用 5.9 检测接口完成 cookie 刷新

---

##### 5.8 微信登录二维码
**接口地址**: `/api/plug/qqvip/getWechatQrImage`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取微信扫码登录QQ音乐的二维码图片(base64格式)

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "data:image/png;base64,iVBORw0KGgoAAAANS..."
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| data | string | 带 `data:<mime>;base64,` 前缀的二维码图片 |

---

##### 5.9 QQ二维码检测
**接口地址**: `/api/plug/qqvip/checkQrCodeStatus`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 检查QQ扫码登录的状态并刷新 cookie

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "扫码成功"
}
```

**注意事项**:
- 需要 QQVIP 插件已开启（`plug.qqvip.open=true`）且配置中已有 cookie（`plug.qqvip.cookie`），否则返回失败提示
- 成功后会把新的 cookie 信息写回配置

---

##### 5.10 手动刷新QQ登录cookie
**接口地址**: `/api/plug/qqvip/refreshQQvipCookie`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 手动刷新QQ音乐的登录cookie信息

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": "刷新成功"
}
```

**注意事项**:
- 失败返回 `{"code":500,"msg":"登录信息失效，请重新通过短信登录！"}`

---

##### 5.11 获取 Apple 登录状态
**接口地址**: `/api/plug/apple/getLoginStatus`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 读取 Apple Music 登录态（是否已登录、是否在等待 2FA 验证码、登录脚本状态等）

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": {
        "ok": true,
        "loggedIn": true,
        "needsCode": false,
        "twofaFilePending": false,
        "loginState": "ok",
        "loginPending": false,
        "loginFailed": false,
        "command": null,
        "serviceOk": true,
        "serviceUrl": "http://wrapper-lite:12340",
        "regions": ["US"],
        "dataDir": "/wrapper-data",
        "log": "...login.log 尾部...",
        "error": null
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| ok | boolean | 本插件是否正常产出状态(当前恒为 true) |
| loggedIn | boolean | 数据卷里是否解析到可用 token(真正已登录) |
| needsCode | boolean | 是否正停在等待 2FA 验证码这一步 |
| twofaFilePending | boolean | 是否有残留的 2fa.txt |
| loginState | string | 容器内登录脚本状态：`idle`/`running`/`ok`/`failed:退出码`/`no-request`/`no-binary` |
| loginPending | boolean | 是否已提交账号密码但容器内还未执行登录命令 |
| loginFailed | boolean | 登录是否失败(loginState 以 failed 开头) |
| command | string | 需在 wrapper-lite 容器内执行的登录命令(登录挂起时给出) |
| serviceOk | boolean | wrapper-lite 服务接口是否可达 |
| serviceUrl | string | 配置的 wrapper-lite 服务地址(`plug.apple.wrapperurl`) |
| regions | array | wrapper-lite 报告的可服务地区(不可达时为空) |
| dataDir | string | wrapper 数据卷在本服务内的挂载路径(`plug.apple.wrapperdata`) |
| log | string | 容器内 login.log 尾部内容 |
| error | string | 失败原因(正常为 null) |

**注意事项**:
- 若 `loggedIn=false` 且 `needsCode=true`，请调用 5.14 提交手机收到的 6 位验证码
- 相关配置：`plug.apple.open`、`plug.apple.wrapperurl`、`plug.apple.wrapperdata`、`plug.apple.wrapperdataincontainer`

---

##### 5.12 Apple wrapper 服务状态
**接口地址**: `/api/plug/apple/status`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 获取 Apple wrapper 服务整体状态（登录态、wrapper-lite 接口探活、数据卷目录、可服务地区等）

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功",
    "data": {
        "ok": true,
        "loggedIn": true,
        "needsCode": false,
        "serviceOk": true,
        "serviceUrl": "http://wrapper-lite:12340",
        "regions": ["US"],
        "dataDir": "/wrapper-data",
        "...": "字段与 5.11 相同"
    }
}
```

**注意事项**:
- 返回结构与 5.11 相同，均为 `AppleWrapperStatus`；`ok=false` 时错误信息在 `data.error`，`msg` 为错误原因
- 排障时先看 `serviceOk`/`serviceUrl`（wrapper 是否可达）与 `regions`（有内容说明 wrapper 侧已登录）

---

##### 5.13 Apple 登录
**接口地址**: `/api/plug/apple/login`  
**请求方式**: POST  
**Content-Type**: application/json（请求体可空）  
**是否需要登录**: 是  
**接口描述**: 触发 Apple 账号登录；默认强制重新登录（不复用数据卷里已有登录态）

**请求参数**:
```json
{
    "username": "apple@example.com",
    "password": "your-password",
    "force": false
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| username | string | 否 | Apple 账号；不传时取配置 `plug.apple.username` |
| password | string | 否 | Apple 密码；不传时取配置 `plug.apple.password` |
| force | boolean | 否 | 是否强制重新登录。默认 `true`；只有显式传 `false`/`"false"`/`"0"` 才复用已有登录态 |

**响应参数**（`data` 为 `AppleWrapperLoginResult`）:
```json
{
    "code": 200,
    "msg": "已写入登录请求，等待 wrapper-lite 执行",
    "data": {
        "ok": true,
        "loggedIn": false,
        "needCode": true,
        "needRestart": true,
        "log": "...login.log 尾部...",
        "message": "已写入登录请求，等待 wrapper-lite 执行",
        "command": "sh /app/rootfs/data/wrapper-login.sh",
        "error": null
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| ok | boolean | 本次调用是否正常执行完（true 不代表已登录，登录态看 loggedIn） |
| loggedIn | boolean | 是否已拿到 token（真正登录成功） |
| needCode | boolean | wrapper 是否正在等待 2FA 验证码 |
| needRestart | boolean | 是否有待容器执行的登录命令（compose 入口监听会自动执行） |
| log | string | 容器内登录脚本输出尾部（密码错误/等验证码等判断依据） |
| message | string | 提示信息 |
| command | string | 手动兜底命令（一般无需人工执行） |
| error | string | 失败原因 |

**注意事项**:
- 成功时 `code=200` 且 `msg` 取 `data.message`（如「已写入登录请求，等待 wrapper-lite 执行」）；失败时 `code=500`，`msg` 取 `data.error`，`data` 仍包含完整结果对象
- 账号密码只在首次登录时传一次即可：不传时自动读取已保存配置
- 登录需要 wrapper-lite 数据卷（`plug.apple.wrapperdata` 与 wrapper 容器挂载同一目录）

---

##### 5.14 提交 Apple 2FA 验证码
**接口地址**: `/api/plug/apple/verifyCode`  
**请求方式**: POST  
**Content-Type**: application/json（请求体可空）  
**是否需要登录**: 是  
**接口描述**: 提交手机收到的 Apple 两步验证验证码（写入数据卷 `2fa.txt`，由容器内登录进程读取）

**请求参数**:
```json
{
    "code": "123456"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| code | string | 是 | 6 位 2FA 验证码（数字类型会被转成字符串处理） |

**响应参数**（`data` 为 `AppleWrapperCodeResult`）:
```json
{
    "code": 200,
    "msg": "登录成功",
    "data": {
        "ok": true,
        "loginSuccessful": true,
        "message": "登录成功",
        "error": null,
        "log": "...login.log 尾部..."
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| ok | boolean | 验证码是否写入成功 |
| loginSuccessful | boolean | 登录是否成功；为 null 表示验证码已写入但 60 秒内还没等到结果 |
| message | string | 提示信息 |
| error | string | 失败原因 |
| log | string | 容器内登录脚本日志尾部 |

**注意事项**:
- 提交前先通过 5.11 确认 `needsCode=true`
- 成功时 `msg` 取 `data.message`（如「登录成功」）；失败时 `code=500`、`msg` 取 `data.error`，`data` 仍返回完整结果

---

##### 5.15 读取 Apple Token
**接口地址**: `/api/plug/apple/getToken`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 从登录态数据卷解析临时 token（dev，约 1 小时过期）与长期 token（music）

**响应参数**（`data` 为 `AppleWrapperToken`）:
```json
{
    "code": 200,
    "msg": "成功",
    "data": {
        "ok": true,
        "loggedIn": true,
        "dev": [
            {
                "type": "dev",
                "iss": "AMPWeb",
                "exp": "2026-10-28T11:07:15",
                "token": "eyJ...",
                "expireAt": "2026-10-28 11:07:15",
                "remainSeconds": 3594,
                "expired": false
            }
        ],
        "music": [
            {
                "type": "music",
                "iss": null,
                "exp": null,
                "token": "eyJ...",
                "expireAt": null,
                "remainSeconds": null,
                "expired": null
            }
        ],
        "devToken": "eyJ...",
        "mediaUserToken": "eyJ...",
        "error": null,
        "path": "/wrapper-data/kvs.sqlitedb"
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| ok | boolean | 是否成功解析出 token |
| loggedIn | boolean | 是否已登录 |
| dev | array | 临时 token 列表(dev，JWT，约 1 小时过期，按剩余有效期倒序) |
| music | array | 长期 token 列表(music) |
| devToken | string | 选中的开发者 token，对应请求头 `Authorization: Bearer` 与配置 `plug.apple.token` |
| mediaUserToken | string | 选中的媒体用户 token，对应请求头 `Media-User-Token` 与配置 `plug.apple.mediausertoken` |
| error | string | 失败原因 |
| path | string | 登录态库文件路径(未登录时也返回，用于排查挂载) |
| dev[]/music[].type | string | token 类型：`dev`/`music` |
| dev[]/music[].iss | string | JWT 签发方(仅 dev token 有值，如 AMPWeb) |
| dev[]/music[].exp | string | 原始过期时间字符串 |
| dev[]/music[].token | string | token 原文 |
| dev[]/music[].expireAt | string | 解析后的过期时间(yyyy-MM-dd HH:mm:ss) |
| dev[]/music[].remainSeconds | long | 距过期剩余秒数(负数表示已过期，无法解析时为 null) |
| dev[]/music[].expired | boolean | 是否已过期(无法解析时为 null) |

---

##### 5.16 刷新 Apple Token 配置
**接口地址**: `/api/plug/apple/refreshToken`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 读取 Apple token 并写回插件配置 `plug.apple.token` / `plug.apple.mediausertoken`

**响应参数**:
```json
{
    "code": 200,
    "msg": "成功"
}
```

**注意事项**:
- 失败返回 `{"code":500,"msg":"刷新失败，请先确认已完成登录，且 plug.apple.wrapperdata 挂载了 wrapper-lite 的数据卷"}`

---

> 注：汽水音乐插件（`/api/plug/qishui/**` 与 `/api/config/qishui/**`）当前在代码中已注释屏蔽（见提交 9d44ac3），暂不对外开放；恢复后在此补充接口说明，算法/协议细节见仓库根目录 `QISHUI_*.md`。

---

#### 6. 解析模块 (ParserController)

> 注:以下接口已标记为 `@Deprecated`(弃用),当前仍可用，建议使用下载模块中的替代接口（3.4 ~ 3.7）

##### 6.1 解析URL歌曲(弃用)
**接口地址**: `/api/parser/parserUrl`  
**请求方式**: POST  
**是否需要登录**: 是  
**接口描述**: 解析音乐平台URL获取歌曲信息

**请求参数**（无 `@RequestBody`，使用表单/查询参数绑定 `DownlaodParserUrl`）:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| url | string | 是 | 音乐平台分享链接或音频文件URL |
| isAudioBook | boolean | 否 | 是否为有声书 |
| artist | string | 否 | 歌手/作者名称(有声书模式下使用) |

**响应参数**: `data` 为 `List<Music>`（字段同 2.3）

---

##### 6.2 下载解析好的歌曲信息(弃用)
**接口地址**: `/api/parser/download/parserUrl`  
**请求方式**: POST  
**是否需要登录**: 是  
**接口描述**: 解析 URL 并返回解析后的歌曲列表（历史接口，当前实现与 6.1 相同，不执行下载）

**请求参数**（无 `@RequestBody`，表单/查询参数绑定）: 同 6.1

**响应参数**: `data` 为 `List<Music>`

---

##### 6.3 解析文本歌曲(弃用)
**接口地址**: `/api/parser/parserText`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 解析文本中的歌曲信息并返回解析结果

**请求参数**（`ParserTextParam`）:
```json
{
    "text": "周杰伦 青花瓷\n林俊杰 江南"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| text | string | 是 | 包含歌曲信息的文本(每行一首歌,格式:歌曲名 歌手名) |
| downloadFormat | string | 否 | 兼容字段，未使用 |

**响应参数**: `data` 为 `List<ParserEntity>`

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| songName | string | 解析出的歌曲名 |
| artistsName | string | 解析出的歌手名 |
| plugName | string | 匹配到的插件标识 |
| isDetection | boolean | 是否识别成功 |
| downloadFormat | string | 兼容字段 |
| plugSearchMusicResult | object | 搜索匹配到的歌曲信息(字段同 2.2 的 records[]) |

---

##### 6.4 解析URL歌曲信息(弃用)
**接口地址**: `/api/parser/parserUrlInfo`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 解析音乐平台 URL 获取歌单/专辑摘要信息（当前仅支持网易云歌单链接）

**请求参数**:
```json
{
    "url": "https://music.163.com/playlist?id=xxxx"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| url | string | 是 | 音乐平台分享链接 |

**响应参数**（`data` 为 `ParserInfo`）:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "name": "歌单名称",
        "plugNmae": "netease",
        "id": "123456",
        "url": "https://music.163.com/playlist?id=123456",
        "type": "playlist",
        "count": 100,
        "desc": "歌单描述",
        "cover": "https://..."
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| name | string | 名称 |
| plugNmae | string | 插件名称(原字段拼写如此，即 plugName) |
| id | string | 歌单/专辑ID |
| url | string | 原始链接 |
| type | string | 类型(如 `playlist`) |
| count | long | 歌曲数量 |
| desc | string | 描述 |
| cover | string | 封面URL |

**注意事项**:
- 非网易云歌单链接会抛出异常「目前仅支持网易云歌单，需要其他的issues留言！」（由全局异常处理器返回错误）

---

#### 7. 监听歌单模块 (MonitorController)

> 类路径 `/api/monitor`，**所有接口都需要登录**（类和方法上均无 `@RequireLogin(false)`）。
> 三个接口均使用 `@RequestMapping`（不限定 HTTP 方法），GET/POST 均可调用；带请求体的接口使用 JSON 请求体。

**监控对象 `SqMonitor` 字段**（`sq_monitor` 表）:

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | integer | 主键（自增），删除时使用 |
| plugName | string | 插件名称（如 `netease`、`qq`、`kg`、`kw`、`mg`） |
| type | string | 监控类型 |
| enabled | string | 是否启用 |
| targetId | string | 监控目标 ID（歌单/专辑/歌手） |
| targetName | string | 监控目标名称 |
| targetUrl | string | 监控目标链接 |
| targetCount | integer | 目标内歌曲数量 |
| targetDesc | string | 目标描述 |
| targetCover | string | 目标封面地址 |
| targetUpdateTime | integer | 歌单更新时间戳（如网易云 trackUpdateTime，毫秒/秒级 Unix 时间戳） |
| createTime | string | 创建时间，`yyyy-MM-dd HH:mm:ss` |
| updateTime | string | 更新时间，`yyyy-MM-dd HH:mm:ss` |

---

##### 7.1 获取监控列表
**接口地址**: `/api/monitor/list`  
**请求方式**: GET / POST（`@RequestMapping` 不限定方法，无请求参数）  
**是否需要登录**: 是  
**接口描述**: 获取所有歌单监控任务列表

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": [
        {
            "id": 1,
            "plugName": "netease",
            "type": "playlist",
            "enabled": "1",
            "targetId": "playlist123",
            "targetName": "歌单名称",
            "targetUrl": "https://music.163.com/#/playlist?id=123",
            "targetCount": 50,
            "targetDesc": "歌单描述",
            "targetCover": "https://p1.music.126.net/xxx.jpg",
            "targetUpdateTime": 1730000000000,
            "createTime": "2026-04-10 15:30:00",
            "updateTime": "2026-04-10 15:30:00"
        }
    ]
}
```

---

##### 7.2 添加监控任务
**接口地址**: `/api/monitor/add`  
**请求方式**: POST（`@RequestMapping` 不限定方法，需带 JSON 请求体）  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 添加新的歌单监控任务

**请求参数**: 直接提交 `SqMonitor` 对象（`id` 无需传，`createTime`/`updateTime` 由服务端写入当前时间）

```json
{
    "plugName": "netease",
    "type": "playlist",
    "enabled": "1",
    "targetId": "playlist123",
    "targetName": "歌单名称",
    "targetUrl": "https://music.163.com/#/playlist?id=123",
    "targetCount": 50,
    "targetDesc": "歌单描述",
    "targetCover": "https://p1.music.126.net/xxx.jpg",
    "targetUpdateTime": 1730000000000
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| plugName | string | 是 | 插件名称，重复检测依据之一 |
| targetId | string | 是 | 监控目标ID(歌单/专辑/歌手)，重复检测依据之一 |
| type | string | 否 | 监控类型 |
| enabled | string | 否 | 是否启用 |
| targetName | string | 否 | 监控目标名称 |
| targetUrl | string | 否 | 监控目标链接 |
| targetCount | integer | 否 | 目标歌曲数量 |
| targetDesc | string | 否 | 目标描述 |
| targetCover | string | 否 | 目标封面 |
| targetUpdateTime | integer | 否 | 目标更新时间戳 |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": true
}
```

**响应说明**:
- 新增成功：`code=200`，`msg="操作成功"`，`data=true`（保存失败时为 `false`）
- 重复添加：`code=500`，`msg="已存在,不要重复添加"`，`data=null`

**注意事项**:
- 服务端按 `plugName` + `targetId` 组合查重，已存在则直接返回错误「已存在,不要重复添加」
- `createTime`、`updateTime` 由服务端覆盖为当前时间，请求里传了也会被覆盖

---

##### 7.3 删除监控任务
**接口地址**: `/api/monitor/delete`  
**请求方式**: POST（`@RequestMapping` 不限定方法，需带 JSON 请求体）  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据主键 ID 删除指定的歌单监控任务

**请求参数**:
```json
{
    "id": 1
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| id | integer | 是 | 监控任务ID（`SqMonitor.id`） |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": true
}
```

**响应说明**:
- `data` 为 `removeById` 的结果，记录不存在或删除失败时返回 `data=false`（`code` 仍为 200）
- 请求未传 `id`（为 `null`）时 `removeById(null)` 会抛异常，由全局异常处理器返回错误，请务必传 `id`

---

#### 8. 阿里云盘扩展模块 (ExpandController)

> 类路径 `/api/expand/ali`，**所有接口都需要登录**。
> 除 `getAuthorizationCode`/`getConfirmCode`/`checkFolder`/`autoCreateFolder` 明确为 `@PostMapping` 外，其余接口为 `@RequestMapping`（GET/POST 均可）。
> 依赖配置项 `EXPAND_ALIYUN_APPID`（应用 ID）、`EXPAND_ALIYUN_ACCESS_TOKEN`（授权后写入）以及 `EXPAND_ALIYUN_ACCESS_TOKEN_EXPIRE_TIME`（过期时间）；未授权时接口会提示「暂无授权信息请重新授权」/「没有发现appId请先填写APPID」。

##### 8.1 获取阿里云盘授权码URL
**接口地址**: `/api/expand/ali/getAuthorizationCode`  
**请求方式**: POST（`@PostMapping`，无请求参数）  
**是否需要登录**: 是  
**接口描述**: 获取阿里云盘OAuth2.0授权链接（`aliHander.getAuthCodeUrl(appid)` 的原始返回对象）

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "code_verifier": "随机字符串（长度 125，PKCE plain 模式的 code_challenge）",
        "location": "https://open.aliyundrive.com/oauth/authorize?client_id=...&redirect_uri=...&scope=...&response_type=code&code_challenge_method=plain&code_challenge=..."
    }
}
```

**注意事项**:
- `data` 是 `AliyunDriveUtils.getAuthorizationCode` 构造的 JSON 对象，实际字段为 `code_verifier`（上一步生成的随机串，调 8.2 时原样传回）与 `location`（302 响应的 `Location` 头，即授权页地址，需在浏览器打开）
- 未配置 `EXPAND_ALIYUN_APPID` 时返回 `code=500, msg="没有发现appId请先填写APPID"`
- 上游未返回 302（获取失败）时返回 `code=500, msg="获取阿里云盘授权码url失败"`

---

##### 8.2 获取确认授权码
**接口地址**: `/api/expand/ali/getConfirmCode`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 使用授权码换取 access_token，并写入配置 `EXPAND_ALIYUN_ACCESS_TOKEN` / `EXPAND_ALIYUN_ACCESS_TOKEN_EXPIRE_TIME`

**请求参数**:
```json
{
    "code": "auth_code_xxx",
    "code_verifier": "verifier_xxx"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| code | string | 是 | 授权码 |
| code_verifier | string | 是 | 验证码（与 8.1 返回的 codeVerifier 对应） |

**响应参数**:
```json
{
    "code": 200,
    "msg": "授权成功"
}
```

**注意事项**:
- 未配置 `EXPAND_ALIYUN_APPID` 返回「没有发现appId请先填写APPID」；`code`/`code_verifier` 任一为空返回「参数错误」
- 上游换取失败返回 `code=500, msg="获取阿里云盘确认授权码失败"`
- 成功写入配置后返回 `code=200, msg="授权成功"`；若数据库更新失败，则回落到上游原始返回作为 `data`（`code=200`）

---

##### 8.3 校验access_token是否有效
**接口地址**: `/api/expand/ali/checkAccessToken`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 检查当前配置的 `EXPAND_ALIYUN_ACCESS_TOKEN` 是否有效

**响应参数**:
```json
{
    "code": 200,
    "msg": "授权成功"
}
```

**响应说明**:
- 无授权信息：`code=500, msg="暂无授权信息请重新授权"`
- 校验异常：`code=500, msg="校验阿里云盘授权码失败,重试授权一下！"`
- 有效：`code=200, msg="授权成功"`
- 无效/过期：`code=500, msg="授权已过期请重新授权"`

---

##### 8.4 获取并设置用户信息
**接口地址**: `/api/expand/ali/getAndSetUserInfo`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 获取阿里云盘用户 `default_drive_id / resource_drive_id / name / user_id / avatar / user_name / nick_name` 并写入对应配置项

**响应参数**:
```json
{
    "code": 200,
    "msg": "获取阿里云盘用户信息成功"
}
```

**响应说明**:
- 无授权信息：`code=500, msg="暂无授权信息请重新授权"`
- 获取失败：`code=500, msg="获取阿里云盘用户信息失败"`

---

##### 8.5 校验文件夹是否存在
**接口地址**: `/api/expand/ali/checkFolder`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 检查指定路径的文件夹是否存在

**请求参数**:
```json
{
    "path": "备份文件/SqMusic/backup"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| path | string | 是 | 文件夹路径，**必须以 `备份文件` 或 `资源文件` 开头**，用 `/` 分隔，如 `备份文件/SqMusic` |

**响应参数**:
```json
{
    "code": 200,
    "msg": "检测通过",
    "data": true
}
```

**响应说明**:
- `path` 为空：`code=500, msg="空值不允许设置，可以获取默认保存位置！"`
- 无授权信息：`code=500, msg="暂无授权信息请重新授权"`
- 校验异常：`code=500, msg="校验阿里云盘文件夹失败,是否需要使用默认目录！"`
- 存在：`code=200, msg="检测通过", data=true`
- 不存在：`code=500, msg="文件夹不存在", data=false`

**注意事项**:
- 路径第一段决定网盘位置：`备份文件` 对应备份盘（`EXPAND_ALIYUN_BACKUP_DRIVE_ID`），`资源文件` 对应资源库（`EXPAND_ALIYUN_RESOURCE_DRIVE_ID`）；其它首段（包括以 `/` 开头的路径）会因 `drive_id` 为空直接返回 false

---

##### 8.6 获取默认保存位置
**接口地址**: `/api/expand/ali/getDefaultSavePath`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 获取阿里云盘默认的文件保存路径

**响应参数**:
```json
{
    "code": 200,
    "msg": "获取默认保存位置成功",
    "data": "备份文件/SqMusic"
}
```

**响应说明**:
- 未设置默认保存位置：`code=500, msg="暂无默认保存位置请设置！"`
- 获取成功：`code=200, msg="获取默认保存位置成功", data="备份文件/SqMusic"`（当前实现固定返回 `备份文件/` + 默认目录名 `SqMusic`）
- 注意 `aliHander.getDefaultFilePath()` 返回空串/空值时才会走错误分支；默认值下恒为 `备份文件/SqMusic`

---

##### 8.7 自动创建文件夹
**接口地址**: `/api/expand/ali/autoCreateFolder`  
**请求方式**: POST  
**Content-Type**: application/json  
**是否需要登录**: 是  
**接口描述**: 根据路径自动创建阿里云盘文件夹

**请求参数**:
```json
{
    "path": "备份文件/SqMusic/2026"
}
```

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| path | string | 是 | 要创建的文件夹路径，**必须以 `备份文件` 或 `资源文件` 开头** |

**响应参数**:
```json
{
    "code": 200,
    "msg": "创建成功"
}
```

**响应说明**:
- `path` 为空：`code=500, msg="空值不允许设置，可以获取默认保存位置！"`
- 创建失败：`code=500, msg="创建阿里云盘文件夹失败,是否需要使用默认目录！"` 或 `code=500, msg="创建失败"`
- 创建成功：`code=200, msg="创建成功"`

**注意事项**:
- `createFolder` 会从 `root` 开始按 `/` 逐级创建（同名目录会复用），首段同样必须是 `备份文件` 或 `资源文件`，否则 `drive_id` 为空导致异常并返回失败

---

##### 8.8 手动同步一次(全量)
**接口地址**: `/api/expand/ali/syncOnce`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 执行全量同步,清空历史记录后重新上传所有文件

**响应参数**:
```json
{
    "code": 200,
    "msg": "正在后台同步！"
}
```

**注意事项**:
- 此操作在后台线程执行,立即返回（返回码始终为 `code=200, msg="正在后台同步！"`，同步结果需看日志/8.10 结果）
- 会先清空 `sq_ali_sync` 同步记录，然后重新上传所有文件
- 适合首次同步或需要完全重新同步的场景

---

##### 8.9 增量同步
**接口地址**: `/api/expand/ali/incrementalSync`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 只上传新增或修改的文件

**响应参数**:
```json
{
    "code": 200,
    "msg": "正在后台增量同步！"
}
```

**注意事项**:
- 此操作在后台线程执行，立即返回
- 仅上传新增或修改的文件,提高效率
- 适合日常定期同步

---

##### 8.10 查询所有已上传的文件列表
**接口地址**: `/api/expand/ali/queryAllUploadFile`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 查询所有已经上传到阿里云盘的文件记录（`sq_ali_sync` 全表）

**响应参数**:
```json
{
    "code": 200,
    "msg": "查询成功",
    "data": [
        {
            "id": 1,
            "sha1": "3f786850e387550fdab836ed7e6dc881de23001b",
            "md5": "0cc175b9c0f1b6a831c399e269772661",
            "shardingSha1": "分片1k sha1",
            "path": "/music/周杰伦/青花瓷.flac",
            "aliIdPath": "file_id_1/file_id_2",
            "aliPath": "备份文件/SqMusic/周杰伦/青花瓷.flac",
            "name": "青花瓷.flac",
            "musicName": "青花瓷",
            "musicArtist": "周杰伦",
            "musicAlbum": "魔杰座",
            "suffix": "flac",
            "uploadTime": "2026-04-10 15:30:00",
            "result": "success",
            "rapid": 1,
            "downloadId": 123
        }
    ]
}
```

**字段说明** (`SqAliSync`):

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| id | integer | 主键 |
| sha1 | string | 文件 sha1 |
| md5 | string | 文件 md5 |
| shardingSha1 | string | 分片 1k sha1（阿里云盘秒传校验用） |
| path | string | 本地文件路径 |
| aliIdPath | string | 阿里云盘 id 路径 |
| aliPath | string | 阿里云盘路径 |
| name | string | 文件名称 |
| musicName | string | 歌曲名称 |
| musicArtist | string | 歌手 |
| musicAlbum | string | 专辑名称 |
| suffix | string | 文件后缀 |
| uploadTime | string | 上传时间，`yyyy-MM-dd HH:mm:ss` |
| result | string | 上传结果 |
| rapid | integer | 是否秒传：1=是，0=否 |
| downloadId | integer | 对应下载记录 ID（`sq_download` 主键） |

---

##### 8.11 查询所有已上传的文件列表(树状展示)
**接口地址**: `/api/expand/ali/queryAllUploadFileTree`  
**请求方式**: GET/POST  
**是否需要登录**: 是  
**接口描述**: 以树状结构展示已上传的文件（由 8.10 的 `path` 按 `/` 拆分构树，根节点 `name="根目录"` 仅用于内部，响应返回其 `children`）

> 注：接口里 `@RequestMapping("/queryAllUploadFileTree")`，与 8.10 一样均不限定请求方法。

**响应参数**:
```json
{
    "code": 200,
    "msg": "查询成功",
    "data": [
        {
            "name": "music",
            "type": "folder",
            "children": [
                {
                    "name": "周杰伦",
                    "type": "folder",
                    "children": [
                        {
                            "name": "青花瓷.flac",
                            "type": "file",
                            "fileInfo": {
                                "id": 1,
                                "path": "/music/周杰伦/青花瓷.flac",
                                "uploadTime": "2026-04-10 15:30:00"
                            }
                        }
                    ]
                }
            ]
        }
    ]
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| name | string | 文件/文件夹名称 |
| type | string | 类型(folder/file) |
| children | array | 子节点列表(仅文件夹有) |
| fileInfo | object | 文件详细信息(仅文件有，为 `SqAliSync` 完整对象) |

**注意事项**:
- 同一路径前缀只会生成一个文件夹节点；空 `path` 的记录会被跳过
- 路径中的反斜杠 `\` 会被统一替换成 `/`

---

#### 9. 音质类型模块 (PlugBrType)

> 音质类型枚举 `com.sqmusicplus.v3.base.enums.PlugBrType`，用于指定搜索/下载的音质和格式。
> 当前枚举值通过 `GET /api/config/getPlugBrTypeList` 返回（详见 1.10），字段为 `value / type / bit / plugName / springName / id`。

**平台说明**:
- **KW**: 酷我音乐
- **MG**: 咪咕音乐
- **NETEASE**: 网易云音乐
- **QQVIP**: QQ音乐VIP
- **KG**: 酷狗音乐（仅保留 `KG_MP3_128` 一档，其余 `KG_*` 已注释）
- **APPLE**: Apple Music
- **TIDAL**: Tidal
- **QOBUZ**: Qobuz
- **Free**: `Free_Download_2000`（免费下载兜底档）
- ~~QQ~~：`QQ_*` 枚举已全部注释停用（QQ 请用 `QQVIP_*`）
- ~~QISHUI~~：汽水音乐 `QISHUI_*` 枚举已注释屏蔽，暂不可用

---

##### 9.1 酷我音乐 (KW)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| KW_MP3_128 | 128kmp3 | mp3 | 128 | kw | nKwSearchHander | kw_mp3_128 |
| KW_MP3_192 | 192kmp3 | mp3 | 192 | kw | nKwSearchHander | kw_mp3_192 |
| KW_MP3_320 | 320kmp3 | mp3 | 320 | kw | nKwSearchHander | kw_mp3_320 |
| KW_APE_1000 | 1000kape | ape | 1000 | kw | nKwSearchHander | kw_ape_1000 |
| KW_FLAC_2000 | 2000kflac | flac | 2000 | kw | nKwSearchHander | kw_flac_2000 |

---

##### 9.2 咪咕音乐 (MG)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| MG_MP3_64 | LQ | mp3 | 64 | mg | mgHander | mg_mp3_64 |
| MG_MP3_128 | PQ | mp3 | 128 | mg | mgHander | mg_mp3_128 |
| MG_MP3_320 | HQ | mp3 | 320 | mg | mgHander | mg_mp3_320 |

> 注意：`MG_FLAC_2000` / `MG_FLAC_1000` 已被注释，当前咪咕仅保留 MP3 三档（LQ/PQ/HQ）。

---

##### 9.3 QQ音乐 (QQ) — 已停用

`QQ_MP3_128`、`QQ_MP3_320`、`QQ_Flac_2000`、`QQ_Flac_3000`、`QQ_Flac_4000`、`QQ_Flac_5000` 在枚举源码中已全部注释，**当前不可用于下载**；QQ 音乐请使用下方 9.4 的 `QQVIP_*` 档位。

> 历史文档中的旧档位表（`HQ_M500`/`HQ_M800`/`SQ_F000`/`HR_RS01`/`HR_Q000`/`HR_AI00` 及 `fal c` 拼写错误）仅供参考，代码中均已不存在。

---

##### 9.4 网易云音乐 (NETEASE)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| NETEASE_MP3_128 | standard | mp3 | 128 | netease | neteaseHander | netease_mp3_128 |
| NETEASE_MP3_192 | higher | mp3 | 192 | netease | neteaseHander | netease_mp3_192 |
| NETEASE_MP3_320 | exhigh | mp3 | 320 | netease | neteaseHander | netease_mp3_320 |
| NETEASE_FLAC_2000 | lossless | flac | 2000 | netease | neteaseHander | netease_flac_2000 |
| NETEASE_FLAC_3000 | hires | flac | 3000 | netease | neteaseHander | netease_flac_3000 |

---

##### 9.5 QQ音乐VIP (QQVIP)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| QQVIP_MP3_128 | 128 | mp3 | 128 | qqvip | qqvipHander | qqvip_mp3_128 |
| QQVIP_MP3_320 | 320 | mp3 | 320 | qqvip | qqvipHander | qqvip_mp3_320 |
| QQVIP_Flac_2000 | flac | flac | 2000 | qqvip | qqvipHander | qqvip_flac_2000 |
| QQVIP_Flac_3000 | flac | flac | 3000 | qqvip | qqvipHander | qqvip_flac_3000 |
| QQVIP_Flac_4000 | flac | flac | 4000 | qqvip | qqvipHander | qqvip_flac_4000 |
| QQVIP_Flac_5000 | flac | flac | 5000 | qqvip | qqvipHander | qqvip_flac_5000 |
| QQVIP_Ape_2000 | ape | ape | 2000 | qqvip | qqvipHander | qqvip_ape_2000 |
| QQVIP_M4A_2000 | m4a | m4a | 3000 | qqvip | qqvipHander | qqvip_m4a_2000 |

---

##### 9.6 酷狗音乐 (KG)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| KG_MP3_128 | 128 | mp3 | 128 | kg | kgHander | kg_mp3_128 |

> 注意：`KG_MP3_320`、`KG_Flac_890`、`KG_Flac_2000`、`KG_Flac_3000`、`KG_Flac_4000`、`KG_Flac_5000` 在枚举中已注释，当前仅暴露 `KG_MP3_128` 一档。

---

##### 9.7 Apple Music (APPLE)

> Apple 档位已按官方音质档位重构：**一个档位一个枚举**，`value` 为 wrapper/amdl m3u8 中的音频编码器名，`type` 统一为 `m4a`。

| 枚举值 | value | type | bit | plugName | springName | id | 说明 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| APPLE_AAC_HE_64 | aac-he | m4a | 64 | apple | appleMusicHander | apple_aac_he_64 | 高效率 HE-AAC ≈64kbps |
| APPLE_AAC_128 | aac-legacy | m4a | 128 | apple | appleMusicHander | apple_aac_128 | 中档 AAC 128kbps |
| APPLE_AAC_256 | aac | m4a | 256 | apple | appleMusicHander | apple_aac_256 | 高品质 AAC 256kbps（默认兜底档） |
| APPLE_AAC_BINAURAL_256 | aac-binaural | m4a | 256 | apple | appleMusicHander | apple_aac_binaural_256 | 空间音频下混（双耳） |
| APPLE_AAC_DOWNMIX_256 | aac-downmix | m4a | 256 | apple | appleMusicHander | apple_aac_downmix_256 | 空间音频下混（立体声） |
| APPLE_AC3_640 | ac3 | m4a | 640 | apple | appleMusicHander | apple_ac3_640 | Dolby Audio 5.1/7.1 AC-3 640kbps |
| APPLE_ALAC_2000 | alac | m4a | 2000 | apple | appleMusicHander | apple_alac_2000 | 无损 ALAC ≤24bit/48kHz |
| APPLE_ALAC_HIRES_6000 | alac-hires | m4a | 6000 | apple | appleMusicHander | apple_alac_hires_6000 | 高解析无损 ALAC ≤24bit/192kHz |
| APPLE_ATMOS_768 | atmos | m4a | 768 | apple | appleMusicHander | apple_atmos_768 | 杜比全景声 E-AC-3 JOC ≈768kbps |

**旧 id 兼容映射 (`LEGACY_ID`)**：`PlugBrType.findById()` 找不到新 id 时会查兼容表，前端缓存/历史配置中的旧 id 不会解析成 `null`

| 旧 id | 映射到 |
| --- | --- |
| apple_aac_he_128 | APPLE_AAC_HE_64 |
| apple_aac_legacy_192 | APPLE_AAC_128 |
| apple_aac_320 | APPLE_AAC_256 |
| apple_aac_binaural_320 | APPLE_AAC_BINAURAL_256 |
| apple_aac_downmix_320 | APPLE_AAC_DOWNMIX_256 |
| apple_atmos_4000 | APPLE_ATMOS_768 |

> 说明：旧名 `apple_aac_320` 等按「听感等效 MP3 320kbps」命名，**不是码率**；Apple Music 最高有损档为 AAC-LC 256kbps（`BANDWIDTH=256000`），没有 320kbps 下发档位。
> 解析不出音质时的兜底：`PlugBrType.getAppleFallbackTypes()` 只返回 `[APPLE_AAC_256]` 一档（避免前端误以为可下无损）。

---

##### 9.8 Tidal

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| TIDAL_M4A_320 | HIGH | mp3 | 320 | tidal | tidalSearchHander | tidal_m4a_320 |
| TIDAL_FLAC_LOSSLESS | LOSSLESS | flac | 1411 | tidal | tidalSearchHander | tidal_flac_lossless |
| TIDAL_HI_FLAC_RES_LOSSLESS | HI_RES_LOSSLESS | flac | 2800 | tidal | tidalSearchHander | tidal_flac_res_lossless |

---

##### 9.9 Qobuz

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| QOBUZ_MP3_320 | 320 | mp3 | 320 | qobuz | qobuzSearchHander | qobuz_mp3_320 |
| QOBUZ_FLAC_LOSSLESS | lossless | flac | 1411 | qobuz | qobuzSearchHander | qobuz_flac_lossless |
| QOBUZ_FLAC_HIRES | hires | flac | 2800 | qobuz | qobuzSearchHander | qobuz_flac_hires |

---

##### 9.10 免费下载兜底 (Free)

| 枚举值 | value | type | bit | plugName | springName | id |
| --- | --- | --- | --- | --- | --- | --- |
| Free_Download_2000 | flac | flac | 2000 | free | freeMp3Hander | free_flac_2000 |

---

##### 9.11 字段说明

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| value | string | 音质值(用于API请求) |
| type | string | 音频格式(mp3/flac/ape/m4a，历史文档误写的 aac/ogg/wav 已不存在) |
| bit | integer | 比特率档位值(kbps，Apple 无损为名义排序码率) |
| plugName | string | 插件名称标识 |
| springName | string | 处理该音质的 Handler Bean 名称 |
| id | string | 唯一标识ID(用于前端选择，见 `PlugBrType.findById`) |

**常用静态方法**:
- `PlugBrType.findById(id)`：按 id 查枚举，带旧 id 兼容兜底
- `PlugBrType.findByPlugNameAndBit(plugName, bit)`：按插件名 + bit 查枚举
- `PlugBrType.findMaxByTypeAndPlugName(type, plugName)`：按格式和插件名取 bit 最大档，`type="auto"` 时忽略格式
- `PlugBrType.findMaxByTypeAndPlugNameAndBits(type, plugName, bits)`：限定候选集合取最大档
- `PlugBrType.getAppleFallbackTypes()`：Apple 解析不出音质时的保底档位（仅 `APPLE_AAC_256`）

---

#### 10. Tidal 音频分段代理模块 (TidalSegmentProxyController)

> Tidal CDN 分段代理，解决浏览器 CORS 问题，支持流式转发音频分段。
> 类路径 `/api/proxy/tidal`，**类上无 `@RequireLogin(false)`，三个接口都需要登录**（文档旧版误写为「否」）。
> 代理本身会向 Tidal CDN 发起请求：`connectTimeout=10s`、`readTimeout=60s`、`User-Agent` 为桌面浏览器、`Accept-Encoding: identity`，64KB 缓冲流式转发，不落盘不缓存。

##### 10.1 预检请求 (CORS)
**接口地址**: `/api/proxy/tidal`  
**请求方式**: OPTIONS  
**是否需要登录**: 是  
**接口描述**: 处理 CORS 预检请求,返回允许跨域的头信息

**响应头**:
| 头名称 | 值 | 说明 |
| --- | --- | --- |
| Access-Control-Allow-Origin | * | 允许所有来源 |
| Access-Control-Allow-Methods | GET, HEAD, OPTIONS | 允许的请求方法 |
| Access-Control-Allow-Headers | Range, Accept, Origin | 允许的请求头 |
| Access-Control-Max-Age | 3600 | 预检结果缓存时间(秒) |

**响应状态码**: 200 OK（无响应体）

---

##### 10.2 直接代理分段
**接口地址**: `/api/proxy/tidal/direct`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 直接代理指定的 Tidal CDN 音频分段 URL

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| url | string | 是 | Tidal CDN 分段 URL(需 URL 编码；服务端会再 `URLDecoder.decode` 一次) |

**响应**: 流式转发音频数据 (Content-Type 透传上游，缺省 `audio/mp4`)

**响应头**: `Content-Length`/`Content-Range`/`Accept-Ranges`/`Cache-Control`/`ETag`/`Last-Modified` 原样透传上游；并附带 CORS 头 `Access-Control-Allow-Origin: *`、`Access-Control-Allow-Methods`、`Access-Control-Allow-Headers`、`Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges, ETag, Last-Modified`

**错误响应**:
| 状态码 | 说明 |
| --- | --- |
| 400 | 缺少 `url`（或 `url` 为空），响应体 `Missing url parameter` |
| 502 | 上游 CDN 返回非 200/206，响应体 `CDN Error: <上游状态码>`；或代理过程异常，响应体 `Proxy Error: <异常信息>` |

---

##### 10.3 模板代理分段
**接口地址**: `/api/proxy/tidal`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 通过模板 URL 代理 Tidal 音频分段,自动替换 `$Number$` 占位符

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| baseurl | string | 否 | 模板 URL,包含 `$Number$` 占位符 |
| number | integer | 否 | 分段序号,替换 `$Number$` |
| url | string | 否 | 完整分段 URL |

**处理逻辑**:
- 仅当 `baseurl` 和 `number` **同时存在**时，用 `baseurl.replace("$Number$", String.valueOf(number))` 生成实际 URL（覆盖 `url` 参数）
- 否则直接使用 `url` 参数
- 两者都没有（或生成的 URL 为空）时返回 400，响应体 `Missing url parameter`

**响应**: 流式转发音频数据 (Content-Type 透传上游，缺省 `audio/mp4`)，响应头同 10.2

---

#### 11. MCP 说明

> MCP (Model Context Protocol) 是 Simple SQ Music Plus 提供的 AI 模型集成接口,允许 AI 助手直接调用系统的各项功能。

##### 11.1 概述

Simple SQ Music Plus 集成了 MCP (Model Context Protocol) 服务器,支持两种传输方式:

| 方式 | 地址 | 说明 |
| --- | --- | --- |
| HTTP (Streamable HTTP) | `/mcp` (默认，由 `mcp.http-path` 配置) | 远程 AI 代理连接 |
| STDIO | 标准输入/输出 | 本地 AI 助手连接 (如 Claude Desktop) |

##### 11.2 配置说明

在 `application.yml` 中配置 MCP 相关参数（`McpConfig` 使用 `@ConditionalOnProperty(prefix="mcp", name="enabled", havingValue="true")`，**未配置 `mcp.enabled=true` 时整个 MCP 不启用**）:

```yaml
mcp:
  enabled: true                    # 是否启用 MCP（必须显式配置为 true 才生效）
  http-path: /mcp                  # HTTP 传输路径 (默认 /mcp)
  stdio-enabled: false             # 是否启用 STDIO 传输 (默认 false)
```

##### 11.3 安全认证 (HTTP)

HTTP 传输通过 `ServerTransportSecurityValidator` 校验请求头 `sqmusic`，格式:

```
sqmusic: <JWT Token>
```

Token 由 `POST /api/config/login` 登录接口获取（`data.tokenValue`）。校验失败通过 `ServerTransportSecurityException` 抛出，状态码分两种：

| 情况 | HTTP 状态码 | 错误信息 |
| --- | --- | --- |
| 请求头缺少 `sqmusic` 或为空 | 401 | `缺少 sqmusic 请求头` |
| `sqmusic` 的 token 无效 / 已过期 | 403 | `JWT Token 无效或已过期` |

> 注意：文档旧版只写了「未通过验证返回 HTTP 403」，实际缺少请求头时返回的是 **401**。
> STDIO 传输不做 Token 校验（仅本地进程使用）。
> 另：MCP Servlet 之前注册了 `McpAcceptHeaderFilter`（order=0，匹配 `${mcp.http-path}/*`），会自动给 `Accept` 头补全 `application/json`，解决 MCP SDK 内容协商导致的 HTTP 406。

##### 11.4 可用工具

系统会自动发现所有 `@RestController` 控制器方法并注册为 MCP 工具（`ControllerMcpBridge.discoverTools()`），工具命名规则:

```
{控制器名小写}_{方法名}
```

例如:
- `config_getConfigList` - 获取系统配置列表
- `music_searchSong` - 搜索歌曲
- `downloadservice_downloadSong` - 下载歌曲
- `task_list` - 获取任务列表

##### 11.5 参数传递规则

| Controller 参数 | MCP 传参方式 | 示例 |
|----------------|-------------|------|
| `@RequestBody POJO` | 展平为各字段 | `{"plugName":"kg"}` |
| `@RequestParam` | 直接传参 | `{"pageIndex":1}` |
| `@PathVariable` | 直接传参 | `{"id":"xxx"}` |
| 无注解 POJO | 前缀 `.` 分隔 | `{"paramName.field":"val"}` |

##### 11.6 内置帮助工具

**工具名**: `mcp_help`

查看所有可用 MCP 工具及其参数说明，或查询指定工具的详细用法（始终第一个注册）。

**参数**:

| 参数 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| tool | string | 否 | 要查询的工具名称,不填则列出所有工具 |

##### 11.7 使用示例

**远程 AI 代理连接**:

```bash
# 使用 curl 测试 MCP 服务
curl -X POST http://localhost:8099/mcp \
  -H "sqmusic: <JWT_TOKEN>" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "tools/call",
    "params": {
      "name": "mcp_help",
      "arguments": {}
    }
  }'
```

**Claude Desktop 配置** (`claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "sqmusic": {
      "command": "java",
      "args": ["-jar", "simple-sq-music-plus.jar"],
      "env": {
        "MCP_ENABLED": "true",
        "MCP_STDIO_ENABLED": "true"
      }
    }
  }
}
```

---

#### 12. Apple 下载/解密联调接口 (AppleStreamController)

> 类路径 `/api/plug/apple/stream`，全部为 `@GetMapping`（GET）接口，**全部需要登录**（类上无 `@RequireLogin(false)`），请求头带 `sqmusic: <token>`（或 `Authorization: Bearer <token>`）。
> 用于在本地/NAS 上用 curl 排查 Apple 音质、加密与解密链路：先看计划，再决定从哪里下载。
> 2.10 的 `GET /api/plug/apple/stream/qualities` 也属于本控制器（详见 2.10）。

**通用说明**:
- `quality` 参数可填 `PlugBrType` 的 `id`（如 `apple_alac_2000`）或 `value`（如 `alac`），服务端会先经过 `PlugBrType.findById` 归一化成 `value` 再交给清单匹配；留空则用清单第一条音频流
- 音频流解析失败（wrapper 不可达、登录态失效、清单缺失等）时，返回 `AjaxResult.error(异常信息)`（`code=500`）；下载类接口（12.2/12.3/12.4）失败时返回 **HTTP 500** 且响应体为 JSON `{"code":500,"msg":"<原因>","data":null}`
- 下载类接口（12.2/12.3）会附带以下响应头，便于本地区分档位与校验完整性：

| 响应头 | 说明 |
| --- | --- |
| Content-Type | `audio/mp4` |
| Content-Disposition | `attachment; filename="{adamId}_{codec}_{enc\|dec\|plain}.m4a"` |
| X-Apple-Adam-Id | 歌曲 ID |
| X-Apple-Codec | 音频编码器（如 `alac` / `aac` / `atmos`，未知为 `unknown`） |
| X-Apple-Encrypted | 是否有 `EXT-X-KEY`：`true`/`false` |
| X-Apple-Segment-Count | 分片数量 |
| X-Apple-Decryption-Key | 有可用 32 位 hex 密钥时返回 |
| X-Apple-Key-Is-Kid | 当 `decryptionKey` 实际是 KID 而非内容密钥时为 `true`（此时解出来是噪声，不要用） |
| X-Apple-Total-Bytes | 清单预估的总字节数（可用于对比实际文件大小判断是否截断） |

---

##### 12.1 下载计划
**接口地址**: `/api/plug/apple/stream/plan`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 返回完整下载计划——音频流清单、init 段、分片列表、`skd://` 密钥引用、contentKey（base64）与 32 位 hex 密钥、现成的 ffmpeg 命令，以及本服务上可直接下载的加密/解密地址。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| quality | string | 否 | 目标音质 id 或 value，留空用清单第一条 |
| baseUrl | string | 否 | 生成 `server` 地址用的前缀（服务在反代后面时手动指定，如 `http://192.168.31.70:8080`）；不传则按当前请求推导 |
| withPlaylist | boolean | 否 | 是否把清单原文（`masterM3u8` / `playlistM3u8`）也带回来，默认 `false` |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "adamId": "535739349",
        "requestedQuality": "alac-hires",
        "codec": "alac",
        "alacBitDepth": 24,
        "alacSampleRate": 96000,
        "playlistSource": "/m3u8",
        "variants": 4,
        "audioGroups": 2,
        "playlistUrl": "https://.../playlist.m3u8",
        "initUrl": "https://.../init.mp4",
        "initLength": 1234,
        "keyMethod": "SAMPLE-AES",
        "keyUri": "skd://itunes.apple.com/...",
        "keyPrefetch": false,
        "keyTemplateAvailable": true,
        "keyMulti": false,
        "keys": [
            {
                "keyUri": "skd://itunes.apple.com/...",
                "segmentCount": 12,
                "decryptionKey": null,
                "keyMethod": "SAMPLE-AES",
                "templateAvailable": true,
                "prefetch": false
            }
        ],
        "contentKey": "base64 content key or ctx blob",
        "decryptionKey": null,
        "keyIsKid": false,
        "encryptionChecked": true,
        "encryption": {
            "scheme": "cbcs",
            "method": "SAMPLE-AES"
        },
        "segmentCount": 12,
        "totalBytes": 38123456,
        "segments": ["https://.../seg1.mp4"],
        "notes": [],
        "localCommand": {
            "download": "GET /api/plug/apple/stream/encrypted?adamId=535739349  ->  535739349_alac_enc.m4a",
            "template": "GET /api/plug/apple/stream/template?adamId=535739349  ->  535739349_template.json",
            "decrypt": "AppleFairplayCli ...",
            "avoid": "...",
            "easiest": "GET /api/plug/apple/stream/decrypted?adamId=535739349 ...",
            "ffprobe": "ffprobe ..."
        },
        "server": {
            "plan": "http://localhost:8099/api/plug/apple/stream/plan?adamId=535739349&quality=alac-hires",
            "encrypted": "http://localhost:8099/api/plug/apple/stream/encrypted?adamId=535739349&quality=alac-hires",
            "decrypted": "http://localhost:8099/api/plug/apple/stream/decrypted?adamId=535739349&quality=alac-hires",
            "key": "http://localhost:8099/api/plug/apple/stream/key?adamId=535739349",
            "template": "http://localhost:8099/api/plug/apple/stream/template?adamId=535739349",
            "auth": "所有地址都要带请求头 sqmusic: <登录拿到的 token>"
        }
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| adamId | string | 歌曲 ID |
| requestedQuality | string | 实际使用的音质 value |
| codec | string | 编码器：`alac` / `aac` / `aac-he` / `atmos` 等 |
| alacBitDepth / alacSampleRate | integer | alac 流的位深与采样率（两档 alac 在清单同名，靠 init 的 alac magic cookie 区分） |
| playlistSource | string | 清单来源（如 `/m3u8`、`/webplayback`） |
| variants | integer | 主清单中音频流变体数量 |
| audioGroups | integer | 主清单中音频组数量 |
| playlistUrl | string | 选中的媒体清单 URL |
| initUrl / initLength | string / integer | `EXT-X-MAP` init 段地址与长度 |
| keyMethod | string | `EXT-X-KEY` 的 METHOD（如 `SAMPLE-AES`） |
| keyUri | string | `EXT-X-KEY` 的 URI（`skd://...` 或 `data:;base64,...`） |
| keyPrefetch | boolean | 是否为 Apple 共享 prefetch 密钥（`skd://itunes.apple.com/...#s1/e1` 形态） |
| keyTemplateAvailable | boolean | wrapper 是否只返回了 ctx/state 模板（FairPlay，无法导出 hex 密钥） |
| keyMulti | boolean | 清单中是否出现多把密钥 |
| keys | array | 每把密钥的汇总（`keyUri/segmentCount/decryptionKey/keyMethod/templateAvailable/prefetch`） |
| contentKey | string | wrapper 返回的 contentKey（base64 或模板 blob） |
| decryptionKey | string | 32 位 hex 解密密钥；模板流（alac/atmos）为 `null` |
| keyIsKid | boolean | `decryptionKey` 是否实际等于提问的 KID（此时解出为噪声） |
| encryptionChecked | boolean | 是否实际校验过加密状态 |
| encryption | object | `scheme`（`cenc`/`cbcs`）与 `method` |
| segmentCount / totalBytes | integer | 分片数量与清单预估总字节数 |
| segments | array | 分片 URL 列表 |
| notes | array | 解析过程中的提示/告警 |
| localCommand | object | 可直接复制到 NAS/PC 执行的命令：`download/template/decrypt/avoid/easiest/ffprobe`，多密钥时有 `multiKey`，KID/未加密时有 `note` |

|  |  |  |
| --- | --- | --- |
| server | object | 本服务上可直接 curl 的地址：`plan/encrypted/decrypted/key/template/auth` |
| masterM3u8 / playlistM3u8 | string | 仅 `withPlaylist=true` 时返回的清单原文 |

**注意事项**:
- 仅 `withPlaylist=true` 时才返回 `masterM3u8` / `playlistM3u8`
- `decryptionKey` 为空且 `keyTemplateAvailable=true`、或 `keyIsKid=true` 时，ffmpeg 解出来会是噪声（ffmpeg 仍返回退出码 0），请看 `localCommand.avoid` / `localCommand.note`

---

##### 12.2 下载加密流
**接口地址**: `/api/plug/apple/stream/encrypted`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 服务端把 init + 分片按顺序拼好后直接下发**加密**的 m4a，本地用 `decryptionKey` 自行解密（`curl -o xxx_enc.m4a`）。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| quality | string | 否 | 目标音质 id 或 value |

**响应**: 二进制流 `audio/mp4`（加密 m4a），响应头见 12 章通用说明（文件名后缀 `_enc.m4a`，`tag="enc"`）
- 清单 `totalBytes > 0` 时会写入 `Content-Length` 与 `X-Apple-Total-Bytes`

**错误**:
- 解析计划失败：HTTP 500 + JSON `{code:500,msg:"<原因>",data:null}`
- 流已开始下发后中断：状态码无法更改，日志会记录警告/错误，调用方需按文件大小或 `ffprobe` 判断是否完整

---

##### 12.3 下载解密后的明文
**接口地址**: `/api/plug/apple/stream/decrypted`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 服务端下完顺手解密，直接下发**明文** m4a（NAS 当普通音频文件即可）。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| quality | string | 否 | 目标音质 id 或 value |

**处理逻辑**:
1. 若判定为 FairPlay 模板流（`encryption.scheme=cbcs` 或 `contentKey` 长度 > 64）：按 cbcs/FairPlay 模板逐样本解密（`AppleFairplayUtils.decrypt`），落临时文件后下发，标签 `dec`
2. 否则若 `keyIsKid=true`：拒绝并返回 HTTP 500 JSON，提示「拿到的不是内容密钥：decryptionKey 与 init 里 tenc 的 KID 相同（...），用它解出来是纯噪声。走 wrapper /m3u8（skd:// 每曲密钥）才能拿到真密钥，/webplayback 这条不行」
3. 否则先写临时加密文件；有 32 位 hex `decryptionKey` 时调 ffmpeg 解密（标签 `dec`），没有则原样下发明文（标签 `plain`）

**响应**: 二进制流 `audio/mp4`（明文 m4a），文件名后缀为 `_dec.m4a` 或 `_plain.m4a`
- 明文文件大小已知时写入 `Content-Length`（实际文件长度）
- 临时文件使用系统临时目录（`DownloadUtils.getProgramTempDir()`），请求结束即清理

**注意事项**:
- 代价是服务端要落临时文件并跑一次 ffmpeg / FairPlay 解密，适合联调验证，不适合大批量
- 解密失败（HTTP 未提交时）返回 HTTP 500 JSON `{code:500,msg:"<原因>",data:null}`

---

##### 12.4 导出 FairPlay 模板
**接口地址**: `/api/plug/apple/stream/template`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 导出 wrapper `/key` 返回的 ctx/state 模板 JSON，供本地 `AppleFairplayCli` 解密 alac / atmos（SAMPLE-AES(cbcs) + FairPlay）流使用。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| uri | string | 否 | m3u8 里 `EXT-X-KEY` 的 `skd://` 地址；留空则用主密钥（覆盖分片最多的一把） |

**响应**:
- 成功：`Content-Type: application/json;charset=UTF-8`，`Content-Disposition: attachment; filename="{adamId}_template.json"`，`X-Apple-Key-Uri: <截断后的 uri>`，响应体为 wrapper 返回的模板 JSON（含 `ctx`、`state` 等字段）
- 失败：HTTP 500 JSON `{code:500,msg:"<原因>",data:null}`

**失败场景与文案**:
| 场景 | 提示 |
| --- | --- |
| 清单里没有 `EXT-X-KEY` | `这首歌的清单里没有 EXT-X-KEY，未加密，不需要模板：/encrypted 下到的就是明文` |
| 密钥是清单内嵌 data URI | `这把密钥是清单内嵌的 data URI，不是 FairPlay 模板，不需要导出：用 /key 拿 32 位 hex 交给 ffmpeg 即可` |
| wrapper `/key` 调用失败 | `wrapper /key 调用失败（uri=...）：检查 wrapper 是否可达、登录态是否有效` |
| wrapper 没返回 ctx/state | `wrapper 没返回 ctx/state 模板：这条流是 cenc（AAC），不用模板，直接 /key 拿 32 位 hex 交给 ffmpeg -decryption_key` |

**注意事项**:
- alac 的模板里 `contentKey` 是 temari 引擎算密钥用的上下文（ctx 32KB 查找表 + state 8KB + 寄存器），**没有 32 位 hex 密钥可以给 ffmpeg/mp4decrypt**，只能按模板在进程内解

---

##### 12.5 密钥自检
**接口地址**: `/api/plug/apple/stream/verify`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 只拉第一个分片的头部，在服务端解密几百帧，判断 `decryptionKey` 能不能真正解出 AAC。不落盘、不调用 ffmpeg。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| quality | string | 否 | 目标音质 id 或 value |

**响应参数**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "adamId": "535739349",
        "codec": "aac",
        "playlistSource": "/m3u8",
        "keyIsKid": false,
        "encryptionChecked": true,
        "verify": {
            "checked": true,
            "keyUsable": true,
            "key": "0123456789abcdef0123456789abcdef",
            "kid": "fedcba9876543210fedcba9876543210",
            "samples": 256,
            "okFrames": 253,
            "okRatio": 98.8,
            "topShare": 49.6,
            "histogram": [48, 51, 2, 3, 1, 1, 1, 1],
            "sampleInfoSize": 2,
            "verdict": "..."
        },
        "notes": []
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| verify.checked | boolean | 是否实际做了校验 |
| verify.keyUsable | boolean | 密钥是否可用（正常 AAC 首元素为 SCE(000)/CPE(001) 占比 ≥99%；密钥错时八种取值各约 12.5%） |
| verify.key / verify.kid | string | 参与校验的密钥与 tenc 的 KID |
| verify.samples / verify.okFrames | integer | 解密样本数与首元素合法的帧数 |
| verify.okRatio | number | 首元素为 SCE/CPE 的占比（%） |
| verify.topShare | number | 八种首元素取值里最大一类的占比（%） |
| verify.histogram | array | 八种首元素的分布计数 |
| verify.sampleInfoSize | integer | 样本描述长度 |
| verify.verdict | string | 结论文案 |

**注意事项**:
- 解析计划失败直接返回 `AjaxResult.error(异常信息)`（`code=500`），不会抛 HTTP 500
- 因为 ffmpeg 解错密钥也会返回退出码 0，所以需要靠本接口的占比判据判断密钥是否真的可用

---

##### 12.6 只取密钥
**接口地址**: `/api/plug/apple/stream/key`  
**请求方式**: GET  
**是否需要登录**: 是  
**接口描述**: 只取解密密钥（base64 `contentKey` + 32 位 hex `decryptionKey`）；不传 `uri` 时先解析清单，按清单里每把密钥分别换。

**请求参数**:

| 参数名 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| adamId | string | 是 | Apple 歌曲 ID |
| uri | string | 否 | 指定某一把 `EXT-X-KEY` 的 URI 单独换；留空按清单解析所有密钥 |

**密钥来源三种形态**:
- `URI="data:;base64,xxx"`：密钥内嵌在清单里（wrapper `/webplayback` 的产物），本地 base64 解出来就是 contentKey，不需要问 wrapper
- `URI="skd://itunes.apple.com/P000000000/s1/e1"`：Apple 共享 prefetch 密钥，wrapper 只接受 `adamId=0`（传真实歌曲 id 会被 400 拒绝），换到的是模板而非每首歌的密钥
- 其他 `skd://xxx`：普通每曲密钥，用真实 `adamId` 找 wrapper `/key` 换

**响应参数（拿到 32 位 hex 密钥时）**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "adamId": "535739349",
        "keyUri": "skd://itunes.apple.com/...",
        "keyMethod": "SAMPLE-AES",
        "contentKey": "base64...",
        "decryptionKey": "0123456789abcdef0123456789abcdef",
        "keySource": "wrapper /key",
        "keyPrefetch": false,
        "keyTemplateAvailable": false,
        "decryptCommand": "ffmpeg -hide_banner -decryption_key 0123... -i 535739349_enc.m4a -c copy 535739349.m4a",
        "keyMulti": false,
        "keys": [],
        "keyIsKid": false,
        "encryptionChecked": true,
        "encryption": { "scheme": "cenc", "method": "SAMPLE-AES" },
        "notes": []
    }
}
```

| 字段名 | 类型 | 说明 |
| --- | --- | --- |
| keyUri | string | 密钥 URI（超 120 字符会被截断加 `...`） |
| keyMethod | string | `EXT-X-KEY` 的 METHOD，指定 uri 单独换时为 `null` |
| contentKey | string | base64 内容密钥 |
| decryptionKey | string/null | 32 位 hex 密钥；模板流（alac/atmos）为 `null` |
| keySource | string | 来源说明：`wrapper /key`、`wrapper /key（共享 prefetch，adamId=0）`、`清单内嵌密钥（data URI）` |
| keyPrefetch | boolean | 是否共享 prefetch 密钥 |
| keyTemplateAvailable | boolean | wrapper 是否只返回了 ctx/state 模板 |
| decryptCommand | string | 现成的 ffmpeg 解密命令 |
| warning | string | 仅 `decryptionKey` 长度不为 32 时返回，提示 ffmpeg 大概率解不了 |
| note | string | 仅 prefetch 密钥时返回，说明共享上下文模板与 SAMPLE-AES/cbcs |

**无 hex 密钥（alac/atmos 模板流）时的响应**:
```json
{
    "code": 200,
    "msg": "操作成功",
    "data": {
        "adamId": "535739349",
        "keyUri": "skd://itunes.apple.com/...",
        "keyTemplateAvailable": true,
        "keyPrefetch": false,
        "contentKeyLength": 400,
        "decryptionKey": null,
        "explanation": "这条流是 SAMPLE-AES(cbcs) + FairPlay 模板：contentKey 是 400 字符的上下文数据，真正密钥由 temari 引擎从 ctx 表现算，没有 32 位 hex 可给外部工具",
        "howTo": "本地解：GET /api/plug/apple/stream/template?adamId=535739349 存成 535739349_template.json，再用 AppleFairplayCli 解；或者直接 GET /api/plug/apple/stream/decrypted?adamId=535739349 拿服务端解好的明文",
        "keyMulti": false,
        "keys": [],
        "notes": []
    }
}
```

**错误与提示**:
| 场景 | 返回 |
| --- | --- |
| 清单里没有 `EXT-X-KEY` | `code=500, msg="清单里没有 EXT-X-KEY，这首歌未加密，/encrypted 下到的就是明文，改名 .m4a 直接能播"` |
| 内嵌 data URI 但 base64 解不出来 | `code=500, msg="密钥是清单内嵌的 data URI，但 base64 解不出来：<uri>"` |
| wrapper `/key` 调用失败 | `code=500, msg="wrapper /key 调用失败（uri=...）：检查 wrapper 是否可达、登录态是否有效；wrapper 日志里会有具体原因（如 key retrieval failed）..."` |
| wrapper 没返回 contentKey | `code=500, msg="wrapper /key 没返回 contentKey..."`（带模板时为「只返回了 ctx/state 上下文模板...」） |

**注意事项**:
- 不传 `uri` 时会解析清单，按每把密钥都换一遍并返回 `keys` 数组；同一份清单可能同时包含 prefetch 与每曲密钥（Apple enhancedHls 即如此）
- 主密钥取 `plan.decryptionKey` 对应的那把；alac 没有 hex 时按覆盖分片数最多的那把

---



### 贡献指南

欢迎提交 Issue 和 Pull Request！

### 许可证

本项目采用 MIT 许可证

---

**开始使用 Simple SQ Music Plus，享受便捷的音乐管理体验！** 🎶
