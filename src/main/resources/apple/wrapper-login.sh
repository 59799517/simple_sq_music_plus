#!/bin/sh
# wrapper-lite 容器内登录脚本
#
# 背景：wrapper-lite 没有登录接口，登录只能由容器内的 launcher 完成；
#       sqmusic 与 wrapper-lite 共用同一个数据卷，所以后端把账号密码写进卷里，由这个脚本在容器里跑一次登录。
#
# 触发方式（二选一）：
#   1. compose 里的 wrapper-lite entrypoint 已挂监听，卷里出现 login.request 就自动执行，无需手动；
#   2. 手动在容器里执行：sh /app/rootfs/data/wrapper-login.sh
#      数据卷不在 /app/rootfs/data 时：WRAPPER_DATA_DIR=/你的/路径 sh wrapper-login.sh
#      找不到 launcher 时：WRAPPER_BIN=/app/wrapper sh wrapper-login.sh
#
# 2FA 验证码由 sqmusic 写进 <数据卷>/2fa.txt（调 /api/plug/apple/verifyCode 即可），
# 登录成功后 token 落在数据卷里，sqmusic 会自动同步进配置。
#
# 注意行尾必须是 LF：本脚本跑在容器的 dash 下，带 CRLF 会在 set 那行报 "Illegal option -"，整段都不执行。
set -u

DATA="${WRAPPER_DATA_DIR:-/app/rootfs/data}"
if [ ! -d "$DATA" ]; then DATA=/wrapper-data; fi
# --base-dir 必须传 chroot 内的路径：launcher 会把 ./rootfs（/app/rootfs）当根目录，
# 数据卷在容器里是 /app/rootfs/data，进了 chroot 就是 /data。
# 传容器路径 /app/rootfs/data 会让 lite 去读 <chroot>/app/rootfs/data（即卷里的 app/ 子目录），
# 于是 2fa.txt / kvs.sqlitedb 全落到别处，表现就是「一直在等验证码、登录完没有 token」。
BASE="${WRAPPER_BASE_DIR:-}"
if [ -z "$BASE" ]; then
  if [ -d /app/rootfs/data ]; then BASE=/data; else BASE="$DATA"; fi
fi
REQ="$DATA/login.request"
STATE="$DATA/login.state"
LOG="$DATA/login.log"
# 库文件位置随 base-dir 走：实测数据卷根就是 launcher 的数据目录（adi.pb、mpl_db、2fa.txt 都平铺在这里），
# 旧的深层路径只在老版本/别的 base-dir 下才出现，两个位置都探一下，别再写死一个。
KVS="$DATA/mpl_db/kvs.sqlitedb"
if [ ! -f "$KVS" ] && [ -f "$DATA/data/data/com.apple.android.music/files/mpl_db/kvs.sqlitedb" ]; then
  KVS="$DATA/data/data/com.apple.android.music/files/mpl_db/kvs.sqlitedb"
fi

say() { echo "[$(date '+%F %T')] $*" >>"$LOG"; }

if [ ! -s "$REQ" ]; then
  printf 'no-request\n' >"$STATE"
  echo "缺少 $REQ：先在 sqmusic 界面提交一次 Apple 账号密码"
  exit 1
fi
# 关键：登录请求只在「刚提交」的短时间内有效。
# 容器入口监听在容器重启时也会扫这个文件，如果上次提交的请求一直没人消费（服务被杀、登录成功没删干净），
# 重启就会拿着旧请求再登录一次，Apple 当成新登录推 2FA，表现成「一部署重启又要填验证码」。
# 过期请求直接作废，要登录就重新提交（TTL 默认 10 分钟，WRAPPER_LOGIN_TTL 可调）。
TTL="${WRAPPER_LOGIN_TTL:-600}"
NOW="$(date +%s)"
MTIME="$(stat -c %Y "$REQ" 2>/dev/null || echo "$NOW")"
AGE=$((NOW - MTIME))
if [ "$AGE" -gt "$TTL" ]; then
  printf 'stale-request\n' >"$STATE"
  say "登录请求已过期（${AGE}s 前提交，上限 ${TTL}s），不执行登录；需要登录请在 sqmusic 界面重新提交账号密码"
  rm -f "$REQ"
  echo "登录请求已过期，不执行登录：请在 sqmusic 界面重新提交一次 Apple 账号密码"
  exit 1
fi
#去掉 Windows 换行残留的 \r，否则账号或密码会带着它去登录，Apple 只会回「账号信息有误」
CRED="$(head -n 1 "$REQ" | tr -d '\r')"
if [ -z "$CRED" ]; then
  printf 'no-request\n' >"$STATE"
  echo "$REQ 是空的：先在 sqmusic 界面重新提交一次 Apple 账号密码"
  exit 1
fi

# 新老版本 launcher 名字不一样：新版是 /app/wrapper，老版是 wrapper-lite-rootless
BIN="${WRAPPER_BIN:-}"
if [ -z "$BIN" ]; then
  for c in /app/wrapper /app/wrapper-lite-rootless /wrapper-lite-rootless \
           /usr/local/bin/wrapper-lite-rootless /app/wrapper-lite; do
    if [ -x "$c" ]; then BIN="$c"; break; fi
  done
fi
if [ -z "$BIN" ]; then BIN="$(command -v wrapper-lite-rootless 2>/dev/null || command -v wrapper 2>/dev/null || true)"; fi
if [ -z "$BIN" ] || [ ! -x "$BIN" ]; then
  printf 'no-binary\n' >"$STATE"
  echo "没找到 wrapper launcher，可用 WRAPPER_BIN=/路径 再执行一次"
  exit 1
fi

rm -f "$REQ"
# launcher 用相对路径建 ./rootfs 与 ./rootfs/dev，必须在它自己所在目录（一般是 /app）执行，
# 否则会报 "mkdir ./rootfs/dev failed: No such file or directory" 然后什么都不做
BIN_DIR="$(dirname "$BIN")"
if [ ! -d "$BIN_DIR/rootfs" ] && [ -d /app/rootfs ]; then BIN_DIR=/app; fi
cd "$BIN_DIR" 2>/dev/null || cd /app 2>/dev/null || true
# 旧库改名挪开：同一文件系统 rename，运行中的服务仍持有旧 inode，不会被这次登录打断
for f in "$KVS" "$KVS-wal" "$KVS-shm"; do
  [ -e "$f" ] && mv -f "$f" "$f.bak" 2>/dev/null
done
# 上一次登录留下的 token 文件也挪开，否则登录过程中会被当成「已登录成功」
for t in DEV_TOKEN MUSIC_TOKEN; do
  [ -e "$DATA/$t" ] && mv -f "$DATA/$t" "$DATA/$t.bak" 2>/dev/null
done
# 上一次登录残留的验证码必须清掉：launcher 一起来就会读 2fa.txt，读到旧码只会回「验证码错误」或
# 直接判定 2FA 失败；新码由 sqmusic 在 launcher 等待期间写入，时间上永远晚于这一步
rm -f "$DATA/2fa.txt"
: >"$LOG"
printf 'running\n' >"$STATE"
say "$BIN --login <账号> --code-from-file --base-dir $BASE（工作目录 $(pwd)，数据卷 $DATA）"

"$BIN" --login "$CRED" --code-from-file --base-dir "$BASE" >>"$LOG" 2>&1
RC=$?
# 新版 launcher 把长参数换成了 -L user:pass -F，遇到「不认这个参数」时换写法再来一次
if [ "$RC" -ne 0 ] && tail -n 40 "$LOG" | grep -Eqi 'unknown option|unrecognized|invalid option|unexpected argument|usage:'; then
  say "launcher 不认 --login，改用 -L/-F 重试"
  "$BIN" -L "$CRED" -F --base-dir "$BASE" >>"$LOG" 2>&1
  RC=$?
fi

# 退出码 0 也不代表成功：launcher 在验证码超时、账号被拒时同样返回 0，所以先看日志有没有失败标记
# （初始化阶段它就会建一个空的 kvs.sqlitedb，因此「库文件存在」不能当成功依据）
if [ "$RC" -eq 0 ] && tail -n 80 "$LOG" | grep -Eqi '2FA code timeout|auth error|login failed|failed to cache'; then
  say "日志显示登录失败（验证码超时或账号被拒），按失败处理"
  RC=92
fi
# 再兜一层：工作目录不对、launcher 内部提前返回时也是 0，还要验 token 有没有真的落盘
if [ "$RC" -eq 0 ] && [ ! -f "$KVS" ] && [ ! -f "$DATA/DEV_TOKEN" ] && [ ! -f "$DATA/MUSIC_TOKEN" ]; then
  say "launcher 返回 0 但没有写出登录态，按失败处理（工作目录 $(pwd)，常见原因是 ./rootfs 不在当前目录）"
  RC=90
fi

if [ "$RC" -eq 0 ]; then
  rm -f "$DATA/2fa.txt"
  printf 'ok\n' >"$STATE"
  say "登录成功，token 已落盘"
  # 主路径：写标记文件通知 compose 的 supervisor 重载服务（不依赖信号，PID 1 是 supervisor 时最可靠）
  printf 'reload\n' >"$DATA/service.reload"
  say "已写 service.reload 标记，supervisor 将在 2 秒内重启服务加载新 token"
  # 兼容旧 compose（服务本身是 PID 1）：仍发 TERM 尝试；新版 supervisor 注册了 handler 也能收到
  if [ "${WRAPPER_RESTART_ON_SUCCESS:-1}" = "1" ]; then
    sync
    # 不吞错误：kill 的失败/权限问题写进 login.log，排查「登录成功但服务没换 token」时有据可查
    if kill -TERM 1 2>>"$LOG"; then
      say "已向 PID 1 发 TERM，等待服务退出并加载新 token"
    else
      say "kill -TERM 1 失败（退出码 $?）：旧 entrypoint 的服务是 PID 1，信号可能被容器内核拦截；请改用带 supervisor 的 compose entrypoint"
    fi
    sleep 3
    if kill -KILL 1 2>>"$LOG"; then
      say "已向 PID 1 发 KILL，容器应由 restart 策略拉起"
    else
      say "kill -KILL 1 失败（退出码 $?）：PID 1 是容器 init 时内核会忽略信号，本脚本无法重启容器；reload 交给 compose entrypoint 的 supervisor"
    fi
  fi
else
  # 登录失败把旧库和旧 token 挪回来，避免当前能用的账号被这次失败拖下水
  for f in "$KVS" "$KVS-wal" "$KVS-shm"; do
    [ -e "$f.bak" ] && mv -f "$f.bak" "$f" 2>/dev/null
  done
  for t in DEV_TOKEN MUSIC_TOKEN; do
    [ -e "$DATA/$t.bak" ] && mv -f "$DATA/$t.bak" "$DATA/$t" 2>/dev/null
  done
  printf 'failed:%s\n' "$RC" >"$STATE"
  say "登录失败，退出码 $RC，旧登录态已还原，详细输出见 $LOG"
  if [ "$RC" -eq 90 ]; then
    say "提示：launcher 正常退出但没写 token。用 WRAPPER_BIN=/实际路径 再跑一次；还要确认 ./rootfs 与 launcher 在同一目录（一般是 /app）"
  fi
  if [ "$RC" -eq 92 ]; then
    say "提示：60 秒内没读到验证码（2FA code timeout），或账号密码被 Apple 拒绝；重跑一次，手机一响就写 2fa.txt"
  fi
  #Apple 直接拒绝账号密码时，日志里是 auth error / Check the account information，别让人一直等验证码
  if tail -n 80 "$LOG" | grep -Eqi 'auth error|invalid password|incorrect password|account information|iTunesStoreError'; then
    say "提示：Apple 拒绝了账号密码。确认填的是 Apple ID 密码（不是 App 专用密码）；账号开启两步验证时会先向设备推送验证码"
  fi
fi
exit "$RC"
