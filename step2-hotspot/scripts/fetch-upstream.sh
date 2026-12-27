#!/bin/bash
# 从 Enceka/infoscreen 取指定 commit 的前端到 android/assets/www（保留本仓库的 android.* 适配文件）
set -euo pipefail
cd "$(dirname "$0")/.."
COMMIT=${1:-7e031de0c7bb952e490c81bb038733f06e8bf8f6}
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
git clone -q https://github.com/Enceka/infoscreen.git "$TMP/up"
git -C "$TMP/up" checkout -q "$COMMIT"
W="$TMP/up/root/usr/share/e5-infoscreen/www"
DST=android/assets/www
find "$DST" -mindepth 1 ! -name 'android.*' -exec rm -rf {} + 2>/dev/null || true
mkdir -p "$DST"
cp "$W"/*.js "$W"/*.css "$W"/*.html "$W"/donate.jpg "$DST"/
cp -R "$W"/sdk "$DST"/
cp "$TMP/up/LICENSE" "$DST"/LICENSE.infoscreen
sed -i '' "s/commit \`[0-9a-f]*\`/commit \`$COMMIT\`/" android/assets/UPSTREAM.md
echo "已更新到 $COMMIT"
