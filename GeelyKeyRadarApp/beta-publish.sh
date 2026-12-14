#!/usr/bin/env bash
# 本地构建并发布私有 beta 包到 Cloudflare Worker。
#
# 用法：
#   1. 准备 ~/.geely-beta.env（不要提交到仓库）：
#        export ANDROID_KEYSTORE="/path/to/stable-signing.keystore"
#        export BETA_ADMIN_TOKEN="与 Worker secret ADMIN_TOKEN 一致"
#        export BETA_CLIENT_TOKEN="与 Worker secret BETA_CLIENT_TOKEN 一致"
#        export BETA_UIDS="GPK-XXXX-XXXX-XXXX-XXXX-XXXX"
#   2. ./beta-publish.sh
#
# 成功后手机 App 的“测试通道”会在 2 分钟内发现新包；也可以点“立即检查更新”。
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
if [ -f "${HOME}/.geely-beta.env" ]; then
    # shellcheck disable=SC1091
    . "${HOME}/.geely-beta.env"
fi

ADMIN_URL="${BETA_ADMIN_URL:-https://geelyupdate.mq.lucadesign.uk/admin/beta}"
TOKEN="${BETA_ADMIN_TOKEN:-}"
UIDS="${BETA_UIDS:-}"
if [ -z "$TOKEN" ]; then
    echo "缺少 BETA_ADMIN_TOKEN；请写入 ~/.geely-beta.env" >&2
    exit 2
fi
if [ -z "$UIDS" ]; then
    echo "缺少 BETA_UIDS；至少填写本机 GPK UID，否则上传后无人可访问 beta" >&2
    exit 2
fi
if [ -z "${ANDROID_KEYSTORE:-}" ]; then
    echo "缺少 ANDROID_KEYSTORE；必须使用与已安装 App 相同的签名证书" >&2
    exit 2
fi
command -v xmllint >/dev/null 2>&1 || { echo "缺少 xmllint" >&2; exit 2; }
command -v python3 >/dev/null 2>&1 || { echo "缺少 python3" >&2; exit 2; }

manifest_field() {
    xmllint --nonet --xpath \
        "string(/*[local-name()='manifest']/@*[local-name()='$1'])" \
        "$APP_DIR/AndroidManifest.xml"
}

BASE_NAME="$(manifest_field versionName)"
BASE_CODE="$(manifest_field versionCode)"
if [ -z "$BASE_NAME" ] || [[ ! "$BASE_CODE" =~ ^[0-9]+$ ]]; then
    echo "AndroidManifest.xml 版本无效" >&2
    exit 2
fi

echo "查询当前 beta 版本…"
CURRENT="$(curl -fsS --max-time 30 -H "Authorization: Bearer ${TOKEN}" "${ADMIN_URL}")"
LAST_CODE="$(printf '%s' "${CURRENT}" | python3 -c '
import json,sys
try:
    data=json.load(sys.stdin)
    m=data.get("manifest") or {}
    print(int(m.get("versionCode") or 0))
except Exception:
    print(0)
')"
if (( BASE_CODE > LAST_CODE )); then
    NEXT_CODE=$((BASE_CODE + 1))
else
    NEXT_CODE=$((LAST_CODE + 1))
fi
VERSION_NAME="${BETA_VERSION_NAME:-${BASE_NAME}-dev.${NEXT_CODE}}"
if [[ ! "$VERSION_NAME" =~ ^[A-Za-z0-9._-]{1,40}$ ]]; then
    echo "beta 版本名不合法: ${VERSION_NAME}" >&2
    exit 2
fi

echo "构建 beta: v${VERSION_NAME} (versionCode=${NEXT_CODE})"
export VERSION_NAME_OVERRIDE="$VERSION_NAME"
export VERSION_CODE_OVERRIDE="$NEXT_CODE"
export SKIP_INSTALL=1
APK="$(bash "$APP_DIR/build.sh" --print-apk-path)"
bash "$APP_DIR/build.sh"
if [ ! -f "$APK" ]; then
    echo "构建产物不存在: $APK" >&2
    exit 1
fi

PAYLOAD="$(mktemp "${TMPDIR:-/tmp}/geely-beta-upload.XXXXXX.json")"
trap 'rm -f "$PAYLOAD"' EXIT
python3 - "$APK" "$VERSION_NAME" "$NEXT_CODE" "$UIDS" "$PAYLOAD" <<'PY'
import base64
import hashlib
import json
import os
import sys

apk, version_name, version_code, uids, destination = sys.argv[1:6]
data = open(apk, "rb").read()
payload = {
    "versionName": version_name,
    "versionCode": int(version_code),
    "apkName": os.path.basename(apk),
    "sha256": "sha256:" + hashlib.sha256(data).hexdigest(),
    "size": len(data),
    "apkBase64": base64.b64encode(data).decode("ascii"),
    "uids": [item for item in uids.replace(",", " ").split() if item],
}
with open(destination, "w", encoding="utf-8") as output:
    json.dump(payload, output)
print("apk=%s bytes=%d sha256=%s" % (os.path.basename(apk), len(data), payload["sha256"]))
PY

echo "上传到 ${ADMIN_URL} …"
RESPONSE="$(curl -fsS --max-time 180 \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    --data-binary "@${PAYLOAD}" \
    "${ADMIN_URL}")"
printf '%s\n' "$RESPONSE" | python3 -m json.tool

if [ -n "${BETA_CLIENT_TOKEN:-}" ]; then
    FIRST_UID="$(printf '%s' "$UIDS" | tr ',' ' ' | awk '{print $1}')"
    MANIFEST_URL="${BETA_MANIFEST_URL:-https://geelyupdate.mq.lucadesign.uk/beta/update.json}"
    if curl -fsS --max-time 30 \
        -H "X-Geely-UID: ${FIRST_UID}" \
        -H "X-Geely-Beta-Token: ${BETA_CLIENT_TOKEN}" \
        "${MANIFEST_URL}" >/dev/null; then
        echo "beta 鉴权校验通过（UID + 访问令牌）。"
    else
        echo "beta 鉴权校验失败：请确认 Worker secret BETA_CLIENT_TOKEN 与本地一致。" >&2
        exit 1
    fi
else
    echo "警告：本地未设置 BETA_CLIENT_TOKEN，跳过 beta 鉴权校验。" >&2
fi

cat <<EOF

已发布 beta v${VERSION_NAME}（构建 ${NEXT_CODE}）。
手机 App → 维护 → 开启“测试通道”，粘贴 ~/.geely-beta.env 里的 BETA_CLIENT_TOKEN；
可在 2 分钟内自动发现，或点“立即检查更新”。
正式版发布仍走 GitHub tag / 稳定清单，不受影响。
EOF
