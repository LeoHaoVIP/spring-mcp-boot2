package com.example.mcp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 最小可运行示例。
 *
 * <p>运行方式（任选其一）：
 * <ol>
 *   <li>IDEA：把 examples/demo/src 标记为 Sources Root，运行本类</li>
 *   <li>命令行：见 examples/README.md</li>
 * </ol>
 *
 * <p>启动后：POST http://127.0.0.1:18080/mcp 就是 MCP 端点。
 */
@SpringBootApplication
public class DemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}
