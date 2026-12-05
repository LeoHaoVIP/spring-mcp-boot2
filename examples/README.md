# 示例

## 跑起来

### IDEA

1. `File → Open` 选项目根目录（有 `pom.xml` 那一层）
2. 等 Maven 索引完成
3. `Project Structure → Modules`，把这两个目录标记类型：
   - `examples/demo/src` → **Sources**
   - `examples/demo/resources` → **Resources**
4. 运行 `com.example.mcp.DemoApplication`

端口 18080，只绑 `127.0.0.1`。

### 命令行

```bash
mvn -q compile
mvn -q dependency:build-classpath -Dmdep.outputFile=cp.txt
java -cp "target/classes;examples/demo/resources;$(cat cp.txt)" com.example.mcp.DemoApplication
```

> Windows 用 `;` 分隔 classpath，Linux/macOS 用 `:`。

启动成功会看到：

```
MCP tool registered: count_targets
MCP tool registered: nearest_to_coast
MCP tool registered: get_track
Started DemoApplication in 3.4 seconds
```

## 测

```bash
bash test-mcp.sh                                  # 默认 127.0.0.1:18080
bash test-mcp.sh http://10.0.0.5:8080/mcp         # 指定地址
bash test-mcp.sh http://10.0.0.5:8080/mcp token   # 带 Bearer token
```

会依次跑 7 个用例：initialize、tools/list、tools/call、未知工具、缺参数、未知方法、notification。

## 三种测法对比

| 方式 | 适合 | 门槛 |
|---|---|---|
| **curl** | 验证接口通不通、看原始 JSON | 只要 curl |
| **MCP Inspector** | 可视化点工具、看 schema 和返回 | 需要 npx |
| **客户端接入** | 验证真实 Agent 能不能用 | 需要配 Cursor/Claude |

### MCP Inspector

官方调试工具，能列出所有工具、点按钮调用、看请求响应：

```bash
npx @modelcontextprotocol/inspector
```

打开 `http://localhost:6274`，Transport 选 **Streamable HTTP**，URL 填 `http://127.0.0.1:18080/mcp`，点 Connect。

### Cursor

`~/.cursor/mcp.json`：

```json
{
  "mcpServers": {
    "situation": {
      "url": "http://127.0.0.1:18080/mcp"
    }
  }
}
```

### Claude Desktop

原生只支持 stdio，用 `mcp-remote` 桥接：

```json
{
  "mcpServers": {
    "situation": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "http://127.0.0.1:18080/mcp"]
    }
  }
}
```
