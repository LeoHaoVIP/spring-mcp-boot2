#!/usr/bin/env bash
# MCP 端点冒烟测试
#
# 用法：
#   ./test-mcp.sh                                   # 默认 http://127.0.0.1:18080/mcp
#   ./test-mcp.sh http://10.0.0.5:8080/mcp          # 指定地址
#   ./test-mcp.sh http://10.0.0.5:8080/mcp mytoken  # 带 token
#
# 依赖：curl。没有 python 也能跑，只是 JSON 不美化。

set -u

URL="${1:-http://127.0.0.1:18080/mcp}"
TOKEN="${2:-}"

H=(-H "Content-Type: application/json")
if [ -n "$TOKEN" ]; then
  H+=(-H "Authorization: Bearer $TOKEN")
fi

pretty() {
  if command -v python >/dev/null 2>&1; then
    python -c "import sys,json;print(json.dumps(json.load(sys.stdin),ensure_ascii=False,indent=2))" 2>/dev/null || cat
  else
    cat
  fi
}

post() {
  printf '%s' "$1" | curl -s --max-time 10 -X POST "$URL" "${H[@]}" --data-binary @- | pretty
  echo
}

echo "=== 端点: $URL"
echo

echo "--- 1. initialize ---"
post '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"smoke","version":"1.0"}}}'

echo "--- 2. tools/list ---"
post '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'

echo "--- 3. tools/call get_weather ---"
post '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"get_weather","arguments":{"city":"上海"}}}'

echo "--- 4. tools/call get_latest_news ---"
post '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"get_latest_news","arguments":{"category":"tech","limit":2}}}'

echo "--- 5. 错误路径：未知工具 ---"
post '{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"no_such_tool","arguments":{}}}'

echo "--- 6. 错误路径：缺必填参数 ---"
post '{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"search_news","arguments":{"limit":5}}}'

echo "--- 7. 未知方法 ---"
post '{"jsonrpc":"2.0","id":7,"method":"no/such/method","params":{}}'

echo "--- 8. notification（应无响应体）---"
printf '%s' '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  | curl -s -o /dev/null -w "HTTP %{http_code}（202 = 正确，不回包）\n" \
    --max-time 10 -X POST "$URL" "${H[@]}" --data-binary @-
