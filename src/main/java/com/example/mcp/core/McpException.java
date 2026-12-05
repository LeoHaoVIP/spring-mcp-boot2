package com.example.mcp.core;

/**
 * 协议错误。code 使用 JSON-RPC 2.0 标准错误码。
 */
public class McpException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int code;

    public McpException(int code, String message) {
        super(message);
        this.code = code;
    }

    public McpException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
