#!/bin/sh
# 拼出 docs/design/bv-feature-parity.html（可直接打开）；第一个参数是发布用无外壳版本的输出路径，可省略。
cd "$(dirname "$0")" || exit 1
PARTS="2-style.html 3-body.html ../4-data.js 1-palettes.js 4-kit.js 5a-mocks.js 5b-mocks.js 5c-panes.js 6-domains.js 7-engine.js"
[ -n "$1" ] && cat $PARTS > "$1"
{ printf '<!doctype html>\n<html lang="zh-CN">\n<head>\n<meta charset="utf-8">\n<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">\n</head>\n<body>\n'; cat $PARTS; printf '\n</body>\n</html>\n'; } > ../../bv-feature-parity.html
