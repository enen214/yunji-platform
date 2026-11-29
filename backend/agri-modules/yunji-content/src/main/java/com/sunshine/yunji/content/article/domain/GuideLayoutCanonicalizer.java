package com.sunshine.yunji.content.article.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/**
 * 攻略排版文档的规范化（canonicalize）唯一实现。
 *
 * <p>保存、校验、发布三处都必须走这里，保证同一份内容永远得到同一个指纹：
 * 对象键按字典序重排、去掉运行时/派生字段，再紧凑序列化。</p>
 *
 * <p>被剔除的键：{@code plan}（服务端编译产物）、{@code uiState}/{@code previewState}
 * （编辑器视图态）、{@code selectedId}/{@code zoom}（当前选中与缩放）。这些字段改来改去
 * 不该让内容指纹发生变化。</p>
 */
public final class GuideLayoutCanonicalizer {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> DERIVED = Set.of("plan", "uiState", "previewState", "selectedId", "zoom");

    private GuideLayoutCanonicalizer() {}

    /** 规范化后的紧凑 JSON；入参非法时抛 422 由调用方转成业务错误。 */
    public static String canonicalize(String raw) {
        try {
            JsonNode root = JSON.readTree(raw);
            if (root == null || !root.isObject()) throw new com.sunshine.yunji.content.shared.BusinessException(422, "攻略排版文档根节点必须是对象");
            return JSON.writeValueAsString(sorted(root));
        } catch (com.sunshine.yunji.content.shared.BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new com.sunshine.yunji.content.shared.BusinessException(422, "攻略排版文档不是合法 JSON");
        }
    }

    /** 递归重排对象键；数组保持原顺序（顺序本身是内容）。 */
    private static JsonNode sorted(JsonNode node) {
        if (node == null || node.isNull()) return JsonNodeFactory.instance.nullNode();
        if (node.isObject()) {
            TreeMap<String, JsonNode> keys = new TreeMap<>();
            node.fields().forEachRemaining(e -> {
                if (!DERIVED.contains(e.getKey())) keys.put(e.getKey(), sorted(e.getValue()));
            });
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            keys.forEach(out::set);
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = JsonNodeFactory.instance.arrayNode();
            for (JsonNode item : node) out.add(sorted(item));
            return out;
        }
        return node;
    }

    /** 把服务端编译产物塞回文档（不改动其它键），供读者端直接消费。 */
    public static String withPlan(String canonical, JsonNode plan) {
        try {
            ObjectNode root = (ObjectNode) JSON.readTree(canonical);
            root.set("plan", plan);
            return JSON.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 供测试与诊断：列出被剔除的键。 */
    public static List<String> derivedKeys() { return new ArrayList<>(DERIVED); }
}
