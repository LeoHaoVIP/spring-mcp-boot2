package com.example.mcp.core;

import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 反射生成 JSON Schema（draft-07 子集，够 MCP 用）。
 *
 * <p>设计取舍：复杂 POJO 只展开一层，嵌套对象退化为 {"type":"object"}。
 * 目的是让模型看到的 schema 短而稳，而不是完整但没人读得完。
 *
 * <p>循环引用用"路径栈"防护：进入时加入 visited，退出时移除。
 * 这样 A→B→A 不会无限递归，同时兄弟字段共享同一个类型不会被误判。
 */
public final class SchemaGenerator {

    private SchemaGenerator() {
    }

    public static Map<String, Object> generate(List<ToolMethod.ParamMeta> params) {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("type", "object");

        Map<String, Object> props = new LinkedHashMap<String, Object>();
        List<String> required = new ArrayList<String>();

        for (ToolMethod.ParamMeta p : params) {
            Map<String, Object> ps = typeSchema(p.rawType, p.genericType,
                    new HashSet<Class<?>>());
            if (p.description != null && !p.description.isEmpty()) {
                ps.put("description", p.description);
            }
            if (p.title != null && !p.title.isEmpty()) {
                ps.put("title", p.title);
            }
            if (p.header) {
                ps.put("x-mcp-header", p.name);
            }
            props.put(p.name, ps);
            if (p.required) {
                required.add(p.name);
            }
        }

        root.put("properties", props);
        if (!required.isEmpty()) {
            root.put("required", required);
        }
        root.put("additionalProperties", Boolean.FALSE);
        return root;
    }

    /** 为返回值类型生成 outputSchema。 */
    public static Map<String, Object> forType(Class<?> raw, Type generic) {
        return typeSchema(raw, generic, new HashSet<Class<?>>());
    }

    /** 从 Type 取原始 Class，取不到时返回 Object.class。 */
    public static Class<?> rawClassOf(Type type) {
        if (type instanceof Class) {
            return (Class<?>) type;
        }
        if (type instanceof ParameterizedType) {
            Type raw = ((ParameterizedType) type).getRawType();
            if (raw instanceof Class) {
                return (Class<?>) raw;
            }
        }
        return Object.class;
    }

    private static Map<String, Object> typeSchema(Class<?> raw, Type generic,
                                                  Set<Class<?>> visited) {
        if (raw == null || raw == Object.class) {
            return new LinkedHashMap<String, Object>();
        }
        if (raw == String.class || raw == CharSequence.class
                || raw == char.class || raw == Character.class) {
            return obj("string");
        }
        if (raw == int.class || raw == Integer.class
                || raw == long.class || raw == Long.class
                || raw == short.class || raw == Short.class
                || raw == byte.class || raw == Byte.class) {
            return obj("integer");
        }
        if (raw == double.class || raw == Double.class
                || raw == float.class || raw == Float.class
                || raw == BigDecimal.class) {
            return obj("number");
        }
        if (raw == boolean.class || raw == Boolean.class) {
            return obj("boolean");
        }
        if (raw == BigInteger.class) {
            return obj("integer");
        }
        if (raw == void.class || raw == Void.class) {
            return obj("null");
        }
        // Optional<T> 按 T 生成，避免被当成 POJO 展开成 {"type":"object"}
        if (raw == Optional.class) {
            Type inner = firstTypeArg(generic);
            if (inner != null) {
                return typeSchema(rawClassOf(inner), inner, visited);
            }
            return new LinkedHashMap<String, Object>();
        }
        if (raw == LocalDate.class) {
            Map<String, Object> m = obj("string");
            m.put("format", "date");
            return m;
        }
        if (raw == LocalDateTime.class || raw == OffsetDateTime.class || raw == Date.class) {
            Map<String, Object> m = obj("string");
            m.put("format", "date-time");
            return m;
        }
        if (raw.isEnum()) {
            Map<String, Object> m = obj("string");
            List<String> values = new ArrayList<String>();
            Object[] constants = raw.getEnumConstants();
            for (int i = 0; i < constants.length; i++) {
                values.add(String.valueOf(constants[i]));
            }
            m.put("enum", values);
            return m;
        }
        if (raw.isArray()) {
            Map<String, Object> m = obj("array");
            Class<?> component = raw.getComponentType();
            m.put("items", typeSchema(component, component, visited));
            return m;
        }
        if (Collection.class.isAssignableFrom(raw)) {
            Map<String, Object> m = obj("array");
            Type inner = firstTypeArg(generic);
            Class<?> itemType = inner == null ? Object.class : rawClassOf(inner);
            m.put("items", typeSchema(itemType, inner == null ? Object.class : inner, visited));
            return m;
        }
        if (Map.class.isAssignableFrom(raw)) {
            Map<String, Object> m = obj("object");
            m.put("additionalProperties", Boolean.TRUE);
            return m;
        }

        // 普通 POJO：展开一层。visited 是路径栈，进入加、退出删。
        if (visited.contains(raw)) {
            return obj("object");
        }
        visited.add(raw);
        try {
            Map<String, Object> m = obj("object");
            Map<String, Object> props = new LinkedHashMap<String, Object>();
            java.lang.reflect.Field[] fields = raw.getDeclaredFields();
            for (int i = 0; i < fields.length; i++) {
                java.lang.reflect.Field f = fields[i];
                int mod = f.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || f.isSynthetic()) {
                    continue;
                }
                props.put(f.getName(), typeSchema(f.getType(), f.getGenericType(), visited));
            }
            m.put("properties", props);
            return m;
        } finally {
            visited.remove(raw);
        }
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

    private static Map<String, Object> obj(String type) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        return m;
    }
}
