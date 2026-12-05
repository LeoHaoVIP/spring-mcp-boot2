package com.example.mcp.core;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 工具注册表：注册、列举、调用。
 *
 * <p>调用方拿到的永远是 MCP 的 CallToolResult 结构：
 * <pre>{"content":[{"type":"text","text":"..."}],"isError":false}</pre>
 *
 * <p>两个保护：
 * <ul>
 *   <li><b>超时</b>：工具在独立线程池里跑，{@code Future.get(timeout)} 到期即返回
 *       isError，Tomcat 线程被释放。工具线程只收到中断信号，不一定立刻停——
 *       但故障域被隔离在 MCP 端点内，主业务接口不受影响。</li>
 *   <li><b>流式限长序列化</b>：结果直接写进有界 byte 缓冲，写满中断。
 *       峰值内存是 {@code maxResultBytes} 而不是结果大小。</li>
 * </ul>
 */
public class ToolRegistry {

    private static final Logger log = Logger.getLogger(ToolRegistry.class.getName());

    private final Map<String, ToolMethod> byName = new ConcurrentHashMap<String, ToolMethod>();
    private final ObjectMapper mapper;
    private final int maxResultBytes;
    private final ExecutorService executor;
    private final long timeoutMs;

    /** 无超时、无独立线程池（测试或极简场景）。 */
    public ToolRegistry(ObjectMapper mapper, int maxResultBytes) {
        this(mapper, maxResultBytes, null, 0L);
    }

    /**
     * @param executor  工具执行线程池，null 表示同步执行
     * @param timeoutMs 超时毫秒，<=0 表示不限制
     */
    public ToolRegistry(ObjectMapper mapper, int maxResultBytes,
                        ExecutorService executor, long timeoutMs) {
        this.mapper = mapper;
        this.maxResultBytes = maxResultBytes > 0 ? maxResultBytes : 8 * 1024 * 1024;
        this.executor = executor;
        this.timeoutMs = timeoutMs;
    }

    public void register(ToolMethod tm) {
        ToolMethod prev = byName.put(tm.getName(), tm);
        if (prev != null) {
            log.warning("MCP tool name conflict, overwritten: " + tm.getName()
                    + " (" + prev.getTarget().getClass().getName() + " -> "
                    + tm.getTarget().getClass().getName() + ")");
        } else {
            log.info("MCP tool registered: " + tm.getName());
        }
    }

    public int size() {
        return byName.size();
    }

    /** 诊断用：返回某个工具的被调用对象实际类型名（可用于确认 AOP 代理是否生效）。 */
    public String targetTypeOf(String toolName) {
        ToolMethod tm = byName.get(toolName);
        return tm == null ? null : tm.getTarget().getClass().getName();
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>(byName.size());
        for (ToolMethod tm : byName.values()) {
            out.add(tm.getDefinition().toJson());
        }
        Collections.sort(out, new java.util.Comparator<Map<String, Object>>() {
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name")));
            }
        });
        return out;
    }

    public Map<String, Object> call(String name, Map<String, Object> args) {
        ToolMethod tm = byName.get(name);
        if (tm == null) {
            throw new McpException(-32602, "Unknown tool: " + name);
        }
        Object[] argv = bind(tm, args, name);
        return execute(tm, argv);
    }

    // ------------------------------------------------------------------
    // 参数绑定
    // ------------------------------------------------------------------

    private Object[] bind(ToolMethod tm, Map<String, Object> args, String toolName) {
        List<ToolMethod.ParamMeta> params = tm.getParams();
        Object[] argv = new Object[params.size()];
        for (int i = 0; i < params.size(); i++) {
            ToolMethod.ParamMeta p = params.get(i);
            Object raw = args == null ? null : args.get(p.name);
            if (raw == null) {
                if (p.required) {
                    throw new McpException(-32602,
                            "Missing required argument '" + p.name + "' for tool '" + toolName + "'");
                }
                argv[i] = emptyValueFor(p.rawType);
                continue;
            }
            argv[i] = convert(raw, p.rawType, p.genericType);
        }
        return argv;
    }

    // ------------------------------------------------------------------
    // 执行
    // ------------------------------------------------------------------

    private Map<String, Object> execute(final ToolMethod tm, final Object[] argv) {
        if (executor == null || timeoutMs <= 0L) {
            return executeDirect(tm, argv);
        }

        final long started = System.currentTimeMillis();
        Callable<Object> task = new Callable<Object>() {
            public Object call() throws Exception {
                return tm.getInvokeMethod().invoke(tm.getTarget(), argv);
            }
        };

        Future<Object> future;
        try {
            future = executor.submit(task);
        } catch (RejectedExecutionException e) {
            log.warning("MCP tool " + tm.getName() + " rejected: pool saturated");
            return textResult("MCP tool pool saturated (" + e.getMessage()
                    + "). Retry later or narrow the query.", true);
        }

        try {
            Object ret = future.get(timeoutMs, TimeUnit.MILLISECONDS);
            log.fine("MCP tool " + tm.getName() + " ok in "
                    + (System.currentTimeMillis() - started) + "ms");
            return textResult(toText(tm.getName(), ret), false);
        } catch (TimeoutException e) {
            boolean cancelled = future.cancel(true);
            log.warning("MCP tool " + tm.getName() + " timed out after " + timeoutMs
                    + "ms (cancel signal " + (cancelled ? "sent" : "failed") + ")");
            return textResult("Tool '" + tm.getName() + "' timed out after " + timeoutMs
                    + " ms and returned no result. Narrow the query (time range / bbox / limit)."
                    + " Note: the underlying work may still be running in background.", true);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return textResult("Tool '" + tm.getName() + "' interrupted", true);
        } catch (ExecutionException e) {
            return errorResult(tm.getName(), unwrap(e));
        }
    }

    private Map<String, Object> executeDirect(ToolMethod tm, Object[] argv) {
        long started = System.currentTimeMillis();
        try {
            Object ret = tm.getInvokeMethod().invoke(tm.getTarget(), argv);
            log.fine("MCP tool " + tm.getName() + " ok in "
                    + (System.currentTimeMillis() - started) + "ms");
            return textResult(toText(tm.getName(), ret), false);
        } catch (InvocationTargetException e) {
            return errorResult(tm.getName(), e.getCause() == null ? e : e.getCause());
        } catch (IllegalAccessException e) {
            return errorResult(tm.getName(), e);
        } catch (RuntimeException e) {
            return errorResult(tm.getName(), e);
        }
    }

    private static Throwable unwrap(ExecutionException e) {
        Throwable c = e.getCause();
        if (c instanceof InvocationTargetException && c.getCause() != null) {
            return c.getCause();
        }
        return c == null ? e : c;
    }

    private Map<String, Object> errorResult(String tool, Throwable cause) {
        if (cause instanceof IllegalAccessException) {
            log.log(Level.SEVERE, "MCP tool " + tool + " not accessible", cause);
            return textResult("Tool not accessible: " + cause.getMessage(), true);
        }
        log.log(Level.WARNING, "MCP tool " + tool + " failed", cause);
        return textResult("Tool execution failed: "
                + cause.getClass().getSimpleName() + ": " + cause.getMessage(), true);
    }

    // ------------------------------------------------------------------
    // 结果序列化：流式限长
    // ------------------------------------------------------------------

    private String toText(String tool, Object ret) {
        if (ret == null) {
            return "ok";
        }
        if (ret instanceof CharSequence) {
            return limitString(ret.toString());
        }

        LimitedOutputStream out = new LimitedOutputStream(maxResultBytes);
        try {
            mapper.writeValue(out, ret);
        } catch (LimitedOutputStream.LimitReached reached) {
            // 预期路径：写满即中断，Jackson 停止生成
        } catch (Exception e) {
            log.log(Level.WARNING, "MCP tool " + tool + " result serialization failed", e);
            return String.valueOf(ret);
        }

        String text = out.asUtf8();
        if (out.overflow) {
            log.warning("MCP tool " + tool + " result truncated at " + maxResultBytes
                    + " bytes");
            text = text + "\n\n[MCP truncation] result exceeded " + maxResultBytes
                    + " bytes. Narrow the query (time range / bbox / limit) or use pagination.";
        }
        return text;
    }

    /**
     * 字符串返回值按码点精确累加 UTF-8 字节数截断。
     * O(n) 一次遍历，5MB 字符串也只有几十毫秒。
     */
    private String limitString(String s) {
        int bytes = 0;
        int cut = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int len = cp < 0x80 ? 1 : (cp < 0x800 ? 2 : (cp < 0x10000 ? 3 : 4));
            if (bytes + len > maxResultBytes) {
                break;
            }
            bytes += len;
            cut = i + Character.charCount(cp);
            i = cut;
        }
        if (cut >= s.length()) {
            return s;
        }
        return s.substring(0, cut)
                + "\n\n[MCP truncation] string result exceeded " + maxResultBytes + " bytes.";
    }

    /**
     * 有界字节输出流。写满立即抛 {@link LimitReached} 中断 Jackson 生成，
     * 内存占用恒定为 {@code buf.length}。
     */
    static final class LimitedOutputStream extends OutputStream {

        static final class LimitReached extends IOException {
            private static final long serialVersionUID = 1L;

            LimitReached() {
                super("result size limit reached");
            }
        }

        private final byte[] buf;
        private int pos;
        private boolean overflow;

        LimitedOutputStream(int maxBytes) {
            this.buf = new byte[maxBytes];
        }

        @Override
        public void write(int b) throws IOException {
            if (pos >= buf.length) {
                overflow = true;
                throw new LimitReached();
            }
            buf[pos++] = (byte) b;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            int room = buf.length - pos;
            if (room <= 0) {
                overflow = true;
                throw new LimitReached();
            }
            if (len <= room) {
                System.arraycopy(b, off, buf, pos, len);
                pos += len;
                return;
            }
            System.arraycopy(b, off, buf, pos, room);
            pos += room;
            overflow = true;
            throw new LimitReached();
        }

        @Override
        public void close() {
            // 由调用方复用，不释放
        }

        String asUtf8() {
            return new String(buf, 0, pos, StandardCharsets.UTF_8);
        }
    }

    // ------------------------------------------------------------------
    // 参数转换
    // ------------------------------------------------------------------

    private Object convert(Object raw, Class<?> t, Type generic) {
        if (raw == null) {
            return null;
        }
        if (t.isInstance(raw)) {
            return raw;
        }
        if (t == Optional.class) {
            Type inner = firstTypeArg(generic);
            if (inner == null) {
                return Optional.of(raw);
            }
            return Optional.ofNullable(convert(raw, SchemaGenerator.rawClassOf(inner), inner));
        }
        if (t == String.class || t == CharSequence.class) {
            return String.valueOf(raw);
        }
        if (t == char.class || t == Character.class) {
            if (raw instanceof Character) {
                return raw;
            }
            String s = String.valueOf(raw);
            return s.isEmpty() ? Character.valueOf('\0') : Character.valueOf(s.charAt(0));
        }
        if (t == int.class || t == Integer.class) {
            return num(raw).intValue();
        }
        if (t == long.class || t == Long.class) {
            return num(raw).longValue();
        }
        if (t == short.class || t == Short.class) {
            return num(raw).shortValue();
        }
        if (t == byte.class || t == Byte.class) {
            return num(raw).byteValue();
        }
        if (t == double.class || t == Double.class) {
            return num(raw).doubleValue();
        }
        if (t == float.class || t == Float.class) {
            return num(raw).floatValue();
        }
        if (t == BigDecimal.class) {
            return raw instanceof BigDecimal ? raw : new BigDecimal(String.valueOf(raw).trim());
        }
        if (t == BigInteger.class) {
            return raw instanceof BigInteger ? raw
                    : new BigInteger(String.valueOf(raw).trim());
        }
        if (t == boolean.class || t == Boolean.class) {
            if (raw instanceof Boolean) {
                return raw;
            }
            if (raw instanceof Number) {
                return Boolean.valueOf(((Number) raw).intValue() != 0);
            }
            String s = String.valueOf(raw).trim();
            return Boolean.valueOf("true".equalsIgnoreCase(s) || "1".equals(s)
                    || "yes".equalsIgnoreCase(s));
        }
        if (t.isEnum()) {
            Object[] constants = t.getEnumConstants();
            String want = String.valueOf(raw).trim();
            for (int i = 0; i < constants.length; i++) {
                if (String.valueOf(constants[i]).equalsIgnoreCase(want)) {
                    return constants[i];
                }
            }
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object ev = Enum.valueOf((Class<Enum>) t, want);
            return ev;
        }
        return mapper.convertValue(raw, t);
    }

    private static Type firstTypeArg(Type generic) {
        if (generic instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) generic).getActualTypeArguments();
            if (args.length > 0) {
                return args[0];
            }
        }
        return null;
    }

    private static Number num(Object o) {
        if (o instanceof Number) {
            return (Number) o;
        }
        return new BigDecimal(String.valueOf(o).trim());
    }

    private static Object emptyValueFor(Class<?> t) {
        if (t == int.class) {
            return Integer.valueOf(0);
        }
        if (t == long.class) {
            return Long.valueOf(0L);
        }
        if (t == double.class) {
            return Double.valueOf(0d);
        }
        if (t == float.class) {
            return Float.valueOf(0f);
        }
        if (t == short.class) {
            return Short.valueOf((short) 0);
        }
        if (t == byte.class) {
            return Byte.valueOf((byte) 0);
        }
        if (t == boolean.class) {
            return Boolean.FALSE;
        }
        if (t == char.class) {
            return Character.valueOf('\0');
        }
        if (t == Optional.class) {
            return Optional.empty();
        }
        return null;
    }

    private Map<String, Object> textResult(String text, boolean isError) {
        Map<String, Object> content = new LinkedHashMap<String, Object>();
        content.put("type", "text");
        content.put("text", text);

        List<Map<String, Object>> arr = new ArrayList<Map<String, Object>>(1);
        arr.add(content);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("content", arr);
        result.put("isError", Boolean.valueOf(isError));
        return result;
    }
}
