# GeelyPassiveKey Cloudflare 更新镜像

- Worker：`geelypassivekey-update`
- 域名：`https://geelyupdate.mq.lucadesign.uk`
- 模式：Cloudflare Worker 代理 GitHub Release，并使用边缘 Cache API
- 不启用 R2，不依赖本地电脑，不使用 Cloudflare Tunnel

## HTTP

```text
GET /update.json
GET /releases/<versionName>/<apkName>
GET /releases/<versionName>/<apkName>.sha256
GET /v1/health
GET /update.json?refresh=1   # 发布后强制刷新边缘清单
```

`update.json` 由 Worker 从 GitHub latest Release 拉取，并把 `apkUrl` 改写为 Cloudflare 版本化地址。第一请求回源 GitHub，后续由 Cloudflare 边缘缓存；APK 使用一年 immutable 缓存。

## 本地检查

```bash
npm install
npm run check
npm run deploy:dry
npm run dev
```

## 私有 beta 通道

稳定版继续走 GitHub Release + `/update.json`；beta 包不进入公开 Release，而是存在 Worker 的 KV 中，
只有 `GPK-...` UID 白名单内的设备能读取。

### 接口

```text
GET  /beta/update.json                 # 需要 X-Geely-UID 白名单 + X-Geely-Beta-Token
GET  /beta/releases/<version>/<apk>    # 同上，且只允许当前 beta 清单里的 APK；任一不匹配 404
GET  /admin/beta                       # Bearer ADMIN_TOKEN，查看当前 beta 清单/UID 数量
POST /admin/beta                       # Bearer ADMIN_TOKEN，上传 APK + manifest
```

`POST /admin/beta` JSON 字段：

```json
{
  "versionName": "4.6.40-min-dev.641",
  "versionCode": 641,
  "apkName": "GeelyPassiveKey-v4.6.40-min-dev.641-641.apk",
  "sha256": "sha256:...",
  "size": 360000,
  "apkBase64": "....",
  "uids": ["GPK-XXXX-XXXX-XXXX-XXXX-XXXX"],
  "force": false
}
```

### 首次配置

```bash
cd cloudflare/geelyupdate
./setup-beta.sh
npx wrangler secret put ADMIN_TOKEN       # 上传认证
npx wrangler secret put BETA_CLIENT_TOKEN # App 下载主门禁，必须设置
npx wrangler secret put BETA_UIDS         # 可选，逗号分隔；也可由首次上传的 uids 写入 KV
npm run deploy
```

`ADMIN_TOKEN` 同时用于 Worker secret 和本地 `~/.geely-beta.env` 的 `BETA_ADMIN_TOKEN`。
`BETA_CLIENT_TOKEN` 同时用于 Worker secret 和本地 `~/.geely-beta.env` 的 `BETA_CLIENT_TOKEN`，
由用户在 App「测试通道」里粘贴一次；它不在公开 APK/仓库中。beta 下载必须同时通过
`X-Geely-UID` 白名单和 `X-Geely-Beta-Token`，任一不匹配返回 404。

### 本地发布

```bash
# ~/.geely-beta.env（不要提交）
export ANDROID_KEYSTORE="/path/to/stable-signing.keystore"
export BETA_ADMIN_TOKEN="..."
export BETA_CLIENT_TOKEN="..."
export BETA_UIDS="GPK-XXXX-XXXX-XXXX-XXXX-XXXX"

cd GeelyKeyRadarApp
./beta-publish.sh
```

脚本会：读取当前 beta/正式 versionCode → +1 → 本地签名构建 → 上传到 Worker KV → 打印结果。
手机 App 开启“维护 → 测试通道”后每 2 分钟检查一次，也可点“立即检查更新”。

### 版本与签名

- beta 与正式版共用同一条递增 versionCode；beta 验证通过后把同一个包 promote 到正式版。
- beta APK 必须使用与已安装 App 相同的签名证书；App 安装前会校验 SHA-256、包名、versionCode 和签名。
- 不要用远高于正式版的 beta 跳号，否则以后回正式版会因 Android 降级限制装不上。
