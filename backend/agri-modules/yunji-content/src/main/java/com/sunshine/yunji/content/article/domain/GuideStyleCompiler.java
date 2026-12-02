package com.sunshine.yunji.content.article.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 攻略排版样式编译的唯一出口（StyleCompiler）。
 *
 * <p>把 elements 的 styleRefIds / inlineStyle 编译成 StylePlan，管理端预览与小程序读者端
 * 都只认这份产物，不再各自实现一遍样式合并——避免两端各写一份、改一处忘一处。</p>
 *
 * <p>StylePlan 只放"渲染需要的确定值"，不放 ClassName：</p>
 * <pre>
 * {
 *   "order":    ["s_1","s_2"],                       // 阅读顺序
 *   "blocks":   [{"id":"e_t","type":"title","ml":4.0,"w":92.0,"mt":0.0,"z":0,"sids":["s_1"]},
 *                {"id":"e_i","type":"image","ml":4.0,"w":92.0,"mt":2.0,"z":1,"img":"https://…"}],
 *   "styles":   {"s_1":{"fontSize":24,…},"s_2":{"fontSize":24,…}}   // 默认形状（planVersion=1）
 * }
 *
 * 也可以输出按签名去重的形状（-Dyunji.guide.planMirror=false，planVersion=2）：
 *   "styleTable": [{"fontSize":24,"color":"#1F3A2E","lineHeight":1.4,"fontWeight":"600"}],
 *   "styleIndex": {"s_1":0,"s_2":0}                  // 句子 → styleTable 下标
 * }
 * </pre>
 *
 * <p>坐标一律换成百分比（0-100），读者端直接当 margin/width 用；字号按 375px 画布的 px 值透传，
 * 管理端画布与读者端都用 px，所以「编辑器所见 = 手机所得」成立（不要再做 rpx 换算）。</p>
 */
public final class GuideStyleCompiler {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** 与前端保持一致的允许透传的样式键。 */
    private static final List<String> STYLE_KEYS = List.of(
        "fontSize", "color", "lineHeight", "fontWeight", "textAlign", "letterSpacing", "backgroundColor", "textDecoration");

    /**
     * 块级「质感」键（需求书 A1）。一律存**档位/数值**，不存 CSS：
     * 运营只选档位，CSS 由这里单点翻译成 plan 里的 {@code box} 对象，两端照着渲染。
     *
     * <p>{@code boxShadow} 是档位 0~4（0 = 不抬起），{@code boxRadius}/{@code boxPad} 是 px 整数，
     * {@code boxBorder} 是 0~2 的描边宽度，{@code boxOpacity} 是 0.2~1 的透明度。</p>
     */
    private static final List<String> BOX_KEYS = List.of(
        "boxBg", "boxRadius", "boxPad", "boxShadow", "boxBorder", "boxBorderColor", "boxOpacity",
        // 素材/装饰（需求书 A2/A3）与层级（A5）：同样只存档位/数值
        "shapeKind", "shapeFill", "shapeStroke", "shapeStrokeWidth", "aspectRatio", "layer");

    /** 阴影档位 → CSS。档位是给运营看的，CSS 只在这里出现一次。 */
    private static final String[] SHADOWS = {
        "none",
        "0 1px 2px rgba(15,23,42,.06)",
        "0 2px 6px rgba(15,23,42,.08)",
        "0 4px 12px rgba(15,23,42,.10)",
        "0 8px 24px rgba(15,23,42,.12)"
    };

    private GuideStyleCompiler() {}

    /**
     * 实现支持的样式键（单一事实来源）。
     * 校验器的能力预检也读这里，避免「白名单」和「校验」两处各写一份然后漂移。
     */
    public static java.util.Set<String> supportedStyleKeys() { return java.util.Set.copyOf(STYLE_KEYS); }

    /** 块级质感键（校验器读它做能力预检，避免两处各写一份）。 */
    public static java.util.Set<String> supportedBoxKeys() { return java.util.Set.copyOf(BOX_KEYS); }

    /** 入参为规范化后的文档 JSON；文档结构不合法时抛 422。 */
    public static JsonNode compile(String canonicalLayout) {
        // mirrorLegacyStyles() 为 true 表示"用兼容形状"，所以去重标志要取反。
        // 这里踩过一次双重取反：写成了 compile(canonical, mirrorLegacyStyles())，
        // 默认编译直接反成去重形状——契约用例（PlanShapeProbe）当场逮住。
        return compile(canonicalLayout, !mirrorLegacyStyles());
    }

    /**
     * 指定形状编译。
     *
     * @param dedupe true = 去重形状（styleTable + styleIndex，planVersion=2）
     *               false = 兼容形状（styles 逐句展开，planVersion=1）
     *
     * 存在的意义是「演练」：默认形状由系统属性决定，但运营/开发需要能在真实文档上
     * 用另一种形状编一次、肉眼对一遍，而不是等某天打开开关才发现读不了。
     * 预览接口的 shape=dedupe 走的就是这条路，不改变发布时用的默认形状。
     */
    public static JsonNode compile(String canonicalLayout, boolean dedupe) {
        JsonNode root;
        try {
            root = JSON.readTree(canonicalLayout);
        } catch (Exception e) {
            throw new com.sunshine.yunji.content.shared.BusinessException(422, "攻略排版文档不是合法 JSON");
        }
        if (root == null || !root.isObject()) throw new com.sunshine.yunji.content.shared.BusinessException(422, "攻略排版文档根节点必须是对象");

        JsonNode stylesTable = root.path("styles");
        Map<String, JsonNode> elements = new LinkedHashMap<>();
        for (JsonNode el : root.path("elements")) {
            String id = el.path("id").asText("");
            if (!id.isEmpty()) elements.putIfAbsent(id, el);
        }
        Map<String, JsonNode> sentences = new LinkedHashMap<>();
        for (JsonNode s : root.path("sentences")) {
            String id = s.path("id").asText("");
            if (!id.isEmpty()) sentences.putIfAbsent(id, s);
        }

        // 阅读顺序：readingOrder 优先，漏掉的句子按 order 追加，一句都不能丢
        List<String> order = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode n : root.path("readingOrder")) {
            String sid = n.asText("");
            if (sentences.containsKey(sid) && seen.add(sid)) order.add(sid);
        }
        List<String> rest = new ArrayList<>();
        for (String sid : sentences.keySet()) if (!seen.contains(sid)) rest.add(sid);
        rest.sort(Comparator.comparingInt(sid -> sentences.get(sid).path("order").asInt(0)));
        order.addAll(rest);

        // 句子归属：按阅读顺序分组，块内顺序恒定
        Map<String, List<String>> byElement = new LinkedHashMap<>();
        for (String sid : order) {
            String eid = sentences.get(sid).path("elementId").asText("");
            byElement.computeIfAbsent(eid, k -> new ArrayList<>()).add(sid);
        }

        // 块顺序：以 childIndex（= 图层顺序 = elements 数组顺序）为准，y/x 只做兜底。
        // 早先按 y 排序，结果编辑器里把某块的间距调大一点，它就会挤到邻块前面去，
        // 视觉上整块跳位；顺序本来就该由图层决定，y 只是这一块的上间距。
        List<JsonNode> ordered = new ArrayList<>();
        for (JsonNode el : root.path("elements")) {
            if (el.path("id").asText("").isEmpty()) continue;
            if (!el.path("visible").asBoolean(true)) continue;
            ordered.add(el);
        }
        ordered.sort(Comparator
            .comparingInt((JsonNode el) -> el.path("childIndex").asInt(0))
            .thenComparingDouble(el -> num(el.path("rect"), "y", 0))
            .thenComparingDouble(el -> num(el.path("rect"), "x", 0)));

        ObjectNode plan = JsonNodeFactory.instance.objectNode();
        // 形状版本：1 = styles 逐句展开；2 = styleTable + styleIndex（去重）。
        // 加这个字段是为了让读取方能判形状，而不是靠"有 styles 就用 styles"去猜。
        // 注意它跟着真实形状走，不写死——写死就等于告诉读方一个假信息。
        boolean legacy = !dedupe;
        plan.put("planVersion", legacy ? 1 : 2);
        ArrayNode orderNode = plan.putArray("order");
        order.forEach(orderNode::add);

        ArrayNode blocks = plan.putArray("blocks");
        // 样式输出两种形状，二选一（不做"两份都写"——那会让体积从 281KB 涨到 312KB，白付 31KB）：
        // - 兼容形状（默认）：styles{sid: {...}}，与改造前逐字节等价，旧客户端能读；
        // - 去重形状（-Dyunji.guide.planMirror=false）：styleTable[] + styleIndex{sid: 下标}，
        //   3000 句实测 88KB（-72%），但只认 styles 的那版小程序会丢样式。
        ObjectNode legacyStyles = legacy ? plan.putObject("styles") : null;
        ArrayNode styleTable = legacy ? null : plan.putArray("styleTable");
        ObjectNode styleIndex = legacy ? null : plan.putObject("styleIndex");
        Map<String, Integer> tableIndex = new LinkedHashMap<>();
        for (JsonNode el : ordered) {
            String id = el.path("id").asText("");
            String type = el.path("type").asText("");
            ObjectNode block = blocks.addObject();
            block.put("id", id);
            block.put("type", type);
            JsonNode rect = el.path("rect");
            block.put("ml", round1(clamp01(num(rect, "x", 0)) * 100));
            block.put("w", round1(clamp01(num(rect, "w", 1)) * 100));
            block.put("mt", round1(Math.max(0, num(rect, "y", 0)) * 100));
            // 层级（A5）：layer 0~4，先按层再按 zOrder 排；没有 layer 的存量文档行为不变
            JsonNode layerNode = el.path("inlineStyle").path("layer");
            int layer = layerNode.isNumber() ? (int) clampRange(layerNode.asInt(), 0, 4) : 0;
            // zOrder 上限夹到 99：元素上限 300，不夹的话同层 zOrder=150 会盖过上一层的 z=100
            block.put("z", layer * 100 + Math.min(99, Math.max(0, el.path("zOrder").asInt(0))));
            JsonNode aspectNode = el.path("inlineStyle").path("aspectRatio");
            if (aspectNode.isNumber() && aspectNode.asDouble() > 0) block.put("aspect", round3(aspectNode.asDouble()));
            ObjectNode shape = shapeOf(el.path("inlineStyle"));
            if (shape != null) block.put("shape", shape);
            ObjectNode box = boxOf(el.path("inlineStyle"));
            if (box != null) block.set("box", box);
            if ("image".equals(type) || "sticker".equals(type) || "texture".equals(type)) {
                block.put("img", el.path("imageUrl").asText(""));
            }
            List<String> sids = byElement.getOrDefault(id, List.of());
            if (!sids.isEmpty()) {
                ArrayNode sidNode = block.putArray("sids");
                sids.forEach(sidNode::add);
                ObjectNode entry = styleEntry(mergeStyles(el, stylesTable));
                if (legacy) {
                    for (String sid : sids) legacyStyles.set(sid, entry.deepCopy());
                } else {
                    String key = entry.toString();
                    Integer idx = tableIndex.get(key);
                    if (idx == null) {
                        styleTable.add(entry);
                        idx = styleTable.size() - 1;
                        tableIndex.put(key, idx);
                    }
                    for (String sid : sids) styleIndex.put(sid, idx);
                }
            }
        }
        return plan;
    }

    /**
     * 是否输出旧形状（styles 逐句展开）。
     * 默认 true：与改造前逐字节等价，只认 styles 的那版小程序不会丢样式。
     * 用 -Dyunji.guide.planMirror=false 切到去重形状（3000 句 281KB → 88KB）。
     * 切之前必须确认线上小程序已能读 styleTable/styleIndex，否则读者端会静默丢掉全部样式。
     */
    /**
     * 当前默认形状的版本号（1 = styles 逐句展开，2 = styleTable + styleIndex）。
     * 发布审计要记它：只有这样才统计得出「库里 v1 存量还有多少篇」，
     * 否则打开去重开关那天没人知道影响面。
     */
    public static int currentPlanVersion() {
        return mirrorLegacyStyles() ? 1 : 2;
    }

    private static boolean mirrorLegacyStyles() {
        return !"false".equalsIgnoreCase(System.getProperty("yunji.guide.planMirror", "true"));
    }

    /**
     * 把块级质感档位翻译成渲染值；全默认（或一个键都没有）时返回 null，不往 plan 里塞空对象——
     * 存量攻略重编译后产物保持逐字节不变。
     */
    private static ObjectNode boxOf(JsonNode inline) {
        if (inline == null || !inline.isObject()) return null;
        String bg = trim(inline.path("boxBg"));
        int radius = (int) clampRange(num(inline, "boxRadius", 0), 0, 24);
        int pad = (int) clampRange(num(inline, "boxPad", 0), 0, 24);
        int shadow = (int) clampRange(num(inline, "boxShadow", 0), 0, 4);
        int border = (int) clampRange(num(inline, "boxBorder", 0), 0, 2);
        String borderColor = trim(inline.path("boxBorderColor"));
        double opacity = clampRange(num(inline, "boxOpacity", 1), 0.2, 1);
        boolean bare = bg.isEmpty() && radius == 0 && pad == 0 && shadow == 0 && border == 0 && opacity >= 0.999;
        if (bare) return null;
        ObjectNode box = JsonNodeFactory.instance.objectNode();
        if (!bg.isEmpty()) box.put("bg", bg);
        if (radius > 0) box.put("radius", radius);
        if (pad > 0) box.put("pad", pad);
        if (shadow > 0) box.put("shadow", SHADOWS[shadow]);
        if (border > 0) {
            box.put("borderWidth", border);
            box.put("borderColor", borderColor.isEmpty() ? "#E6EEE9" : borderColor);
        }
        if (opacity < 0.999) box.put("opacity", Math.round(opacity * 100d) / 100d);
        return box;
    }

    /**
     * 内置素材（需求书 A2）：形状不依赖外部图片，纯 CSS 渲染，所以存的是种类 + 填色/描边。
     * 没选形状时返回 null，不给普通文本块平白加字段。
     */
    private static ObjectNode shapeOf(JsonNode inline) {
        if (inline == null || !inline.isObject()) return null;
        String kind = inline.path("shapeKind").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        if (!SHAPES.contains(kind)) return null;
        ObjectNode shape = JsonNodeFactory.instance.objectNode();
        shape.put("kind", kind);
        String fill = trim(inline.path("shapeFill"));
        shape.put("fill", fill.isEmpty() ? "#E8F1EC" : fill);
        String stroke = trim(inline.path("shapeStroke"));
        if (!stroke.isEmpty()) {
            shape.put("stroke", stroke);
            shape.put("strokeWidth", (int) clampRange(num(inline, "shapeStrokeWidth", 1), 0, 6));
        }
        return shape;
    }

    /** 形状白名单与两端渲染一一对应（改这里必须同步 GuideBodyRenderer 与 GuideCanvas）。 */
    public static final List<String> SHAPES = List.of("rect", "circle", "line", "triangle", "arrow", "divider");

    public static java.util.Set<String> supportedShapeKinds() { return java.util.Set.copyOf(SHAPES); }

    private static double round3(double v) { return Math.round(v * 1000d) / 1000d; }

    private static String trim(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return "";
        String v = node.asText("").trim();
        return v.matches("#[0-9a-fA-F]{6}") ? v.toUpperCase(java.util.Locale.ROOT) : (v.isEmpty() ? "" : "");
    }

    private static double clampRange(double v, double min, double max) { return Math.min(max, Math.max(min, v)); }

    /** 一句的最终样式：按固定键序写，保证相同样式得到逐字节相同的 JSON（去重靠它）。 */
    private static ObjectNode styleEntry(Map<String, Object> merged) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        for (String key : STYLE_KEYS) {
            if (!merged.containsKey(key)) continue;
            Object v = merged.get(key);
            if (v instanceof Long l) node.put(key, l);
            else if (v instanceof Number n) node.put(key, n.doubleValue());
            else if (v instanceof Boolean b) node.put(key, b);
            else node.put(key, String.valueOf(v));
        }
        return node;
    }

    /** styleRefIds 依次叠加，inlineStyle 最后覆盖——样式优先级只在这一处定义。 */
    private static Map<String, Object> mergeStyles(JsonNode el, JsonNode stylesTable) {
        Map<String, Object> merged = new LinkedHashMap<>();
        for (JsonNode ref : el.path("styleRefIds")) {
            JsonNode style = stylesTable.get(ref.asText(""));
            if (style == null || !style.isObject()) continue;
            style.fields().forEachRemaining(e -> {
                if (!STYLE_KEYS.contains(e.getKey())) return;
                // 值为 null 的键直接跳过：否则写进 plan 时会被 String.valueOf 变成字符串 "null"，
                // 渲染出 color:null 这类无效 CSS（inlineStyle 分支本来就是这么处理的）
                Object value = plain(e.getValue());
                if (value != null) merged.put(e.getKey(), value);
            });
        }
        JsonNode inline = el.path("inlineStyle");
        if (inline.isObject()) {
            inline.fields().forEachRemaining(e -> {
                if (!STYLE_KEYS.contains(e.getKey())) return;
                Object value = plain(e.getValue());
                if (value == null || String.valueOf(value).isBlank()) merged.remove(e.getKey());
                else merged.put(e.getKey(), value);
            });
        }
        return merged;
    }

    private static Object plain(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        // 整数保持整数（fontWeight 600 不要写成 600.0），小数保持小数
        if (node.isIntegralNumber()) return node.asLong();
        if (node.isNumber()) return node.asDouble();
        if (node.isBoolean()) return node.booleanValue();
        return node.asText("");
    }

    private static double num(JsonNode node, String field, double fallback) {
        if (node == null || !node.has(field) || node.get(field).isNull()) return fallback;
        JsonNode v = node.get(field);
        return v.isNumber() ? v.asDouble() : fallback;
    }

    private static double clamp01(double v) { return Math.min(1, Math.max(0, v)); }

    private static double round1(double v) { return Math.round(v * 10d) / 10d; }
}
