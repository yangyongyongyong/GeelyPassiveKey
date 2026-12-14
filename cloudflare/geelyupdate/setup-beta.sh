#!/usr/bin/env bash
# 首次启用私有 beta 源：创建 KV namespace 并写入 wrangler.jsonc。
set -euo pipefail
cd "$(dirname "$0")"

if ! grep -q 'REPLACE_WITH_BETA_KV_NAMESPACE_ID' wrangler.jsonc; then
    echo "wrangler.jsonc 已经配置 BETA KV，无需重复创建。"
else
    echo "创建 Cloudflare KV namespace BETA…"
    output="$(npx wrangler kv namespace create BETA 2>&1)" || {
        printf '%s\n' "$output"
        echo "创建失败；请先 npx wrangler login，或手动把已有 namespace id 填入 wrangler.jsonc" >&2
        exit 1
    }
    printf '%s\n' "$output"
    id="$(printf '%s' "$output" | grep -oE '[0-9a-f]{32}' | head -1 || true)"
    if [ -z "$id" ]; then
        echo "无法从 wrangler 输出解析 KV id；请手动填写 wrangler.jsonc 的 BETA id" >&2
        exit 1
    fi
    python3 - "$id" <<'PY'
import pathlib
import sys

path = pathlib.Path("wrangler.jsonc")
text = path.read_text(encoding="utf-8")
text = text.replace("REPLACE_WITH_BETA_KV_NAMESPACE_ID", sys.argv[1])
path.write_text(text, encoding="utf-8")
PY
    echo "已写入 BETA KV id: ${id}"
fi

cat <<'EOF'

下一步：
  npx wrangler secret put ADMIN_TOKEN   # 与 ~/.geely-beta.env 的 BETA_ADMIN_TOKEN 一致
  npx wrangler secret put BETA_UIDS    # 可选；也可在首次 beta-publish 时上传 uids
  npm run deploy

发布 beta：
  cd GeelyKeyRadarApp && ./beta-publish.sh
EOF
