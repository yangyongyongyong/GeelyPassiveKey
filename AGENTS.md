# AGENTS.md

面向在本仓库工作的 AI/自动化代理。先读本文件，再动手。

## 1. 项目结构

- `GeelyKeyRadarApp/`：Android 侧载 App（Java，无 Gradle；`build.sh` 直接调用 aapt2/javac/d8/apksigner）。
- `cloudflare/geelyupdate/`：稳定版更新镜像 + 私有 beta KV 通道的 Cloudflare Worker。
- `cloudflare/geelylog/`：匿名日志上报/设备 UID 服务。
- `docs/`：发布说明、逆向资料、设计记录。
- 根目录 `README.md`：用户向说明与当前版本摘要。

## 2. 构建与测试

```bash
cd GeelyKeyRadarApp
SKIP_INSTALL=1 ANDROID_KEYSTORE=/path/to/stable.keystore bash build.sh
```

- `build.sh` 会先跑全部纯 Java 单测 + APK 命名回归，再 `aapt2 → javac → d8 → apksigner`。
- 本地签名必须使用与已安装 App 相同的稳定证书；当前证书 SHA-256：
  `279948c5d7401188fb72c218e954fc088b8d9cd5eb1aece6dd077b19c08145c4`。
- 只打印 APK 路径（不构建、不碰手机）：

```bash
bash build.sh --print-apk-path
```

- 支持本地覆盖版本号（不改工作区 Manifest，aapt2 `--replace-version`）：

```bash
VERSION_NAME_OVERRIDE=4.6.40-min-dev.641 \
VERSION_CODE_OVERRIDE=641 \
SKIP_INSTALL=1 ANDROID_KEYSTORE=/path/to/stable.keystore \
bash build.sh
```

- `tests/version_naming_test.sh` 会主动 `unset` 上述覆盖变量，保证命名回归只读 Manifest。

## 3. ADB 连接约定（重要）

用户手机是 **vivo V2426A（PD2426）**。真实设备 UID 只放在本机 `~/.geely-beta.env`
和 Worker KV 白名单，**不要写进仓库/文档**（公开 APK 即使被读到 UID，没有访问令牌也无法下载 beta）。

**用户在家时无线 adb 通常是常开的。** 不要一看到 `adb devices` 为空就说“手机没连上/adb 没开”；先做下面的发现流程，再下结论。

### 3.1 发现顺序

1. `adb devices -l`。
2. `adb mdns services`。macOS 上本机常开 Clash Verge TUN，mDNS 多播可能被劫持，**服务列表为空不代表手机不在线**。
3. 手机通常在局域网 `192.168.199.0/24`（历史地址 `192.168.199.143`；DHCP 可能变化，用 `arp -an` 确认）。
4. 无线调试端口每次开关都会变（历史上出现过 `33831`、`33885`、`41347` 等）。端口未知时，扫描该手机 IP 的临时端口段：

```bash
python3 - <<'PY'
import asyncio
HOST = "192.168.199.143"   # 先用 arp -an 确认
async def probe(port, sem, found):
    async with sem:
        try:
            r, w = await asyncio.wait_for(asyncio.open_connection(HOST, port), 0.35)
            w.close(); found.append(port); print("OPEN", port)
        except Exception:
            pass
async def main():
    sem, found = asyncio.Semaphore(800), []
    await asyncio.gather(*(probe(p, sem, found) for p in range(30000, 50001)))
    print("open=", sorted(found))
asyncio.run(main())
PY
```

5. `adb connect <LAN_IP>:<PORT>`。连接成功后 `adb devices` 应显示 `device`。

### 3.2 注意

- 手机上若显示 `10.10.14.1`，那是 VPN/TUN 地址，**不要连它**；用局域网 IP（如 `192.168.199.143`）。
- 连接成功后再 `. /` 读取日志：
  ```bash
  adb shell run-as com.luca.geelykeyradar ls -l files
  adb exec-out run-as com.luca.geelykeyradar cat files/passive_key.log > /tmp/passive_key.log
  adb exec-out run-as com.luca.geelykeyradar cat files/passive_key_diagnostic.log > /tmp/passive_key_diagnostic.log
  ```
- `adb install -r` 若返回 `INSTALL_FAILED_ABORTED: User rejected permissions`，是手机锁屏/安装确认未点，**不是包或签名问题**；让用户解锁并点允许，或走 App 内更新。不要反复盲试。
- 只停止自己启动的进程/任务。

## 4. 更新通道

### 4.1 正式通道

- 触发：推送与 Manifest 匹配的 tag，例如 `v4.6.40-min`。
- GitHub Actions `android-release.yml` 构建签名 APK → GitHub Release → 预热并校验 Cloudflare 稳定清单：
  `https://geelyupdate.mq.lucadesign.uk/update.json`
- 版本规则：tag 必须等于 `v${versionName}`；versionCode 单调递增。
- 发布命令（用户明确要求 release 时）：
  ```bash
  git tag v4.6.40-min
  git push origin main
  git push origin v4.6.40-min
  gh run watch <run-id> --exit-status
  ```

### 4.2 私有 beta 通道

- 本地构建 + 上传，不走 GitHub Actions，不产生公开 Release：
  ```bash
  cd GeelyKeyRadarApp
  ./beta-publish.sh
  ```
- 本机配置在 `~/.geely-beta.env`（0600，**绝不提交**）：
  ```bash
  export ANDROID_KEYSTORE="/path/to/stable.keystore"
  export BETA_ADMIN_TOKEN="与 Worker secret ADMIN_TOKEN 一致"
  export BETA_CLIENT_TOKEN="与 Worker secret BETA_CLIENT_TOKEN 一致"
  export BETA_UIDS="GPK-XXXX-XXXX-XXXX-XXXX-XXXX"
  ```
- Worker 侧：
  - `cloudflare/geelyupdate/wrangler.jsonc` 绑定 KV `BETA`（id 已写入）。
  - Worker secret：`ADMIN_TOKEN`（上传）、`BETA_CLIENT_TOKEN`（App 下载主门禁）；可选 `BETA_UIDS`。
  - 首次配置：`cloudflare/geelyupdate/setup-beta.sh` → 设置上述 secret → `npm run deploy`。
- 端点（beta 下载需要 **UID + 令牌双门禁**）：
  - `GET /beta/update.json`：`X-Geely-UID` 白名单 + `X-Geely-Beta-Token`
  - `GET /beta/releases/<version>/<apk>`：同样校验；任一不匹配返回 404
  - `GET/POST /admin/beta`：Bearer `ADMIN_TOKEN`
  - `BETA_CLIENT_TOKEN` 不在公开仓库/公开 APK 里；用户首次开启测试通道时从 `~/.geely-beta.env` 粘贴到 App。即使 UID 泄露，没有令牌也拿不到 beta。
- App：维护 → **测试通道**；首次开启会要求粘贴访问令牌，之后每 2 分钟检查 beta 源，也可点“立即检查更新”。
- 版本规则：beta 与正式共用递增序列。当前正式 `4.6.46-min / 651`，beta 由 `beta-publish.sh` 自动取 max(正式, 上次 beta)+1（下一个为 643）。beta 验证通过后把同一个包/更高 versionCode promote 为正式；不要用远高于正式版的跳号，否则回正式版会因 Android 降级限制装不上。
- beta APK 仍必须用同一签名证书；`UpdateManager` 安装前校验 SHA-256、包名、versionCode 和签名。

## 5. 当前关键设计（避免回退）

- **Wi-Fi 驻留不彻底停扫**：已连接通道用 `SCAN_MODE_BALANCED`，附近通道用 `SCAN_MODE_LOW_POWER`，保留本车硬件过滤；发现本车/官方连接/待发车控立即切回全速。禁止改回“完全停扫 + 定时探测”，那会导致息屏靠近罚站。
- 驻留期间停掉 PendingIntent 系统代扫；主低频扫描每 5 分钟重建一次；保留近距传感器用于口袋遮挡补偿。
- 通知栏在 Wi-Fi 断开/附近信号消失的宽限期内立即显示“即将恢复全速扫描”，不要一直显示“Wi-Fi 驻留省电”。
- 官方小组件备用通道已整体移除（UI、绑定、token、锁态读取全部删除）；车锁状态与车控只使用官方通知栏。地库网络差时小组件状态经常与车辆不一致，禁止重新引入。
- 上锁使用旧官方通知 token 有风险：历史缓存 token 或官方锁态明确 `UNLOCKED` 时才允许 6 秒复核；`LOCKED`/`UNKNOWN` 时只发一次并提示手动锁车，避免重复上锁。`插线禁控` 只拦解闭锁命令，不停止 BLE 扫描。
- `UpdatePolicy` 只允许正式 Cloudflare/GitHub 地址和（开启测试通道时的）Worker `/beta/` 地址；不要放宽到任意域名。

## 6. 日志与诊断

- 关键事件：`files/passive_key.log`（滚动 4×256KB）
- 诊断细节：`files/passive_key_diagnostic.log`（滚动 6×512KB）
- 动作快照：`files/action-snapshots/*.zip`
- 常用检索：`UNLOCK_TRACE`、`WIFI_PAUSE_ENTER/EXIT`、`WIFI_RECHECK`、`SCAN_START mode=`、`CONTROL_TOKEN_SOURCE`、`LOCK_VERIFY_*`、`LOCK_UNCONFIRMED_ALERT`。

## 7. 提交与发布

- 只提交用户要求的内容；不提交 `~/.geely-beta.env`、`.dev.vars`、keystore、APK、build 目录。
- Git 提交信息末尾加：
  `Co-Authored-By: Claude Code <noreply@anthropic.com>`
- 发布前先跑完整 `build.sh`（含全部测试）并确认 Manifest 版本与 tag 匹配。
