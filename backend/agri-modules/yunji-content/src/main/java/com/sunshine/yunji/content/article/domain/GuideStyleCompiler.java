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
        "fontSize", "color", "lineHeight", "fontWeight", "textAlign", "letterSpacing", "backgroundColor", "textDecoration",
        // B7 内置字体 / B2 文字进阶：同样只存档位与数值，CSS 在 styleEntry() 里单点翻译
        "fontFamily", "textStroke", "textShadow", "textIndent",
        // B2 列表：存枚举与 0~2 档，CSS 里的缩进由两端各自乘 16，不写进 plan
        "listKind", "listLevel");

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
        "shapeKind", "shapeFill", "shapeStroke", "shapeStrokeWidth", "aspectRatio", "layer",
        // 提示块类型（B5）：必须是白名单成员，否则校验器会报「noticeKind 没有实现」的假警告
        "noticeKind",
        // 图片按比例裁切（B1）：只存枚举，plan 里原 img 仍是字符串 URL
        "imgFit", "imgRatio",
        // 分栏（B3）与图片形状（B1）：短标识符 / 0~2 整数 / 枚举
        "colGroup", "colOrder", "imgShape");

    /** 阴影档位 → CSS。档位是给运营看的，CSS 只在这里出现一次。 */
    private static final String[] SHADOWS = {
        "none",
        "0 1px 2px rgba(15,23,42,.06)",
        "0 2px 6px rgba(15,23,42,.08)",
        "0 4px 12px rgba(15,23,42,.10)",
        "0 8px 24px rgba(15,23,42,.12)"
    };

    /**
     * B7 内置字体：存 key，编译时翻成 font-family（二期换外部字体只改这张表）。
     * serif 目前没有面板入口，先留着当兜底档，避免以后加字体时再动白名单。
     */
    public static final List<String> FONT_FAMILY_KEYS = List.of("sans", "serif", "kai", "song");

    private static final Map<String, String> FONT_FAMILIES = Map.of(
        "sans", "system-ui,-apple-system,\"PingFang SC\",sans-serif",
        "serif", "\"Songti SC\",SimSun,serif",
        "kai", "\"Kaiti SC\",KaiTi,serif",
        "song", "\"Songti SC\",serif");

    /** B2 文字阴影：0~3 档，0 = 不投影；数值档位只在这里翻译成 CSS。 */
    private static final String[] TEXT_SHADOWS = {
        "none",
        "0 1px 2px rgba(0,0,0,.25)",
        "0 2px 4px rgba(0,0,0,.28)",
        "0 3px 8px rgba(0,0,0,.32)"
    };

    /**
     * 描边用四方向 text-shadow 模拟（不用 -webkit-text-stroke，小程序支持不稳）。
     * 描边色固定白色：深字浅底时是「白色描边」，深底/图上最像真正的外描边。
     */
    private static final String STROKE_COLOR = "#FFFFFF";

    /** B5 提示块：kind → 默认底色 / 左侧竖条色。显式 boxBg 仍然优先。 */
    public static final List<String> NOTICE_KINDS = List.of("info", "warn", "success", "quote");

    private static final Map<String, String> NOTICE_BG = Map.of(
        "info", "#EAF2FB", "warn", "#FFF7E6", "success", "#EAF6EE", "quote", "#F4F1EA");

    private static final Map<String, String> NOTICE_BAR = Map.of(
        "info", "#2E6B9E", "warn", "#B5761A", "success", "#2E7D4F", "quote", "#8A7A5C");

    private static final int NOTICE_BAR_WIDTH = 3;

    /**
     * B4 主题配色：文档根 {@code themeId} 缺省 green。
     *
     * <p>每套 6 个 token，是 token 解析的唯一事实来源；token 只允许出现在约定的 6 个颜色位：
     * 句子 color / backgroundColor、块 boxBg / boxBorderColor、形状 shapeFill / shapeStroke。
     * 解析在编译期完成，plan 里只出现 hex，小程序端不出现任何 token 解析逻辑。</p>
     *
     * <p>green 的 accent 是现行主色 #2E6B4F，其余五色取自代码里实际在用的值：
     * accentSoft=#E8F1EC（形状默认填充）、text=#1F3A2E（标题色）、muted=#6A817F（画布辅助文字）、
     * bg=#F7FAF8（浅灰绿底色）、surface=#FFFFFF（卡片白）。</p>
     */
    public static final List<String> THEME_KEYS = List.of("green", "ink", "warm", "blue");

    public static final List<String> COLOR_TOKENS = List.of("accent", "accentSoft", "text", "muted", "bg", "surface");

    private static final Map<String, Map<String, String>> THEMES = Map.of(
        "green", Map.of("accent", "#2E6B4F", "accentSoft", "#E8F1EC", "text", "#1F3A2E",
            "muted", "#6A817F", "bg", "#F7FAF8", "surface", "#FFFFFF"),
        "ink", Map.of("accent", "#1F2937", "accentSoft", "#E9EAEC", "text", "#14181D",
            "muted", "#5F6670", "bg", "#F5F5F3", "surface", "#FFFFFF"),
        "warm", Map.of("accent", "#A05A2C", "accentSoft", "#F4E9DA", "text", "#3A2A1E",
            "muted", "#86695A", "bg", "#FAF5EC", "surface", "#FFFFFF"),
        "blue", Map.of("accent", "#2F4E8C", "accentSoft", "#E6ECF7", "text", "#1B2A41",
            "muted", "#5F7189", "bg", "#F4F7FB", "surface", "#FFFFFF"));

    /** B1 图片按比例裁切：存枚举，渲染端的容器比例与 object-fit 由两端各自固定。 */
    private static final List<String> IMG_FITS = List.of("widthFix", "aspectFill");
    private static final List<String> IMG_RATIOS = List.of("1:1", "4:3", "16:9", "3:4");

    private GuideStyleCompiler() {}

    /**
     * 实现支持的样式键（单一事实来源）。
     * 校验器的能力预检也读这里，避免「白名单」和「校验」两处各写一份然后漂移。
     */
    public static java.util.Set<String> supportedStyleKeys() { return java.util.Set.copyOf(STYLE_KEYS); }

    /** 块级质感键（校验器读它做能力预检，避免两处各写一份）。 */
    public static java.util.Set<String> supportedBoxKeys() { return java.util.Set.copyOf(BOX_KEYS); }

    /** 内置字体档位（校验器读它判值是否合法）。 */
    public static java.util.Set<String> supportedFontFamilies() { return java.util.Set.copyOf(FONT_FAMILY_KEYS); }

    /** 提示块类型（面板与渲染端同一份名单）。 */
    public static java.util.Set<String> supportedNoticeKinds() { return java.util.Set.copyOf(NOTICE_KINDS); }

    /** 主题档位（校验器读它判 themeId 是否合法）。 */
    public static java.util.Set<String> supportedThemeIds() { return java.util.Set.copyOf(THEME_KEYS); }

    /** 颜色 token 名单（校验器读它，避免把 token 当成非法颜色）。 */
    public static java.util.Set<String> supportedColorTokens() { return java.util.Set.copyOf(COLOR_TOKENS); }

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

        // B4 主题：缺省/未识别都按 green；只影响 6 个约定颜色位上的 token，不影响其它值
        Map<String, String> theme = themeOf(root);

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

        // B3 分栏：只认「连续且 colGroup 相同」且成员数 ≥ 2 的行；孤块不输出任何新字段
        Map<String, RowPos> rows = rowPositions(ordered);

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
            RowPos row = rows.get(id);
            if (row != null) {
                block.put("rowId", row.id());
                block.put("col", row.col());
                block.put("cols", row.cols());
            }
            JsonNode aspectNode = el.path("inlineStyle").path("aspectRatio");
            if (aspectNode.isNumber() && aspectNode.asDouble() > 0) block.put("aspect", round3(aspectNode.asDouble()));
            ObjectNode shape = shapeOf(el.path("inlineStyle"), theme);
            if (shape != null) block.put("shape", shape);
            ObjectNode box = boxOf(el.path("inlineStyle"), theme);
            if (box != null) block.set("box", box);
            // B5 提示块：类型单独出一个 notice 对象（kind 是渲染语义，不塞进 box 里）
            ObjectNode notice = noticeOf(el.path("inlineStyle"));
            if (notice != null) block.set("notice", notice);
            if ("image".equals(type) || "sticker".equals(type) || "texture".equals(type)) {
                block.put("img", el.path("imageUrl").asText(""));
                // B1：img 保持字符串 URL 不动，裁切信息单独放 imgBox（老版本小程序只认字符串）
                ObjectNode imgBox = imgBoxOf(el.path("inlineStyle"));
                if (imgBox != null) block.set("imgBox", imgBox);
            }
            List<String> sids = byElement.getOrDefault(id, List.of());
            if (!sids.isEmpty()) {
                ArrayNode sidNode = block.putArray("sids");
                sids.forEach(sidNode::add);
                ObjectNode entry = styleEntry(mergeStyles(el, stylesTable), theme);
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
    private static ObjectNode boxOf(JsonNode inline, Map<String, String> theme) {
        if (inline == null || !inline.isObject()) return null;
        // B4：boxBg / boxBorderColor 是允许写 token 的两个块级颜色位，编译期换成 hex
        String bg = resolveColor(inline.path("boxBg"), theme, true, true);
        int radius = (int) clampRange(num(inline, "boxRadius", 0), 0, 24);
        int pad = (int) clampRange(num(inline, "boxPad", 0), 0, 24);
        int shadow = (int) clampRange(num(inline, "boxShadow", 0), 0, 4);
        int border = (int) clampRange(num(inline, "boxBorder", 0), 0, 2);
        String borderColor = resolveColor(inline.path("boxBorderColor"), theme, true, true);
        double opacity = clampRange(num(inline, "boxOpacity", 1), 0.2, 1);
        // B5 提示块：kind 决定默认底色与左侧竖条；显式 boxBg / boxBorder 仍然优先
        String noticeKind = inline.path("noticeKind").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        boolean hasNotice = NOTICE_KINDS.contains(noticeKind);
        boolean bare = bg.isEmpty() && radius == 0 && pad == 0 && shadow == 0 && border == 0 && opacity >= 0.999 && !hasNotice;
        if (bare) return null;
        ObjectNode box = JsonNodeFactory.instance.objectNode();
        if (!bg.isEmpty()) box.put("bg", bg);
        else if (hasNotice) box.put("bg", NOTICE_BG.get(noticeKind));
        if (radius > 0) box.put("radius", radius);
        if (pad > 0) box.put("pad", pad);
        if (shadow > 0) box.put("shadow", SHADOWS[shadow]);
        if (border > 0) {
            box.put("borderWidth", border);
            box.put("borderColor", borderColor.isEmpty() ? "#E6EEE9" : borderColor);
        }
        if (opacity < 0.999) box.put("opacity", Math.round(opacity * 100d) / 100d);
        if (hasNotice) {
            box.put("bar", NOTICE_BAR.get(noticeKind));
            box.put("barWidth", NOTICE_BAR_WIDTH);
        }
        return box;
    }

    /** 提示块类型：没写或写了未实现的值时返回 null（不给普通块加字段）。 */
    private static ObjectNode noticeOf(JsonNode inline) {
        if (inline == null || !inline.isObject()) return null;
        String kind = inline.path("noticeKind").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        if (!NOTICE_KINDS.contains(kind)) return null;
        ObjectNode notice = JsonNodeFactory.instance.objectNode();
        notice.put("kind", kind);
        return notice;
    }

    /**
     * 内置素材（需求书 A2）：形状不依赖外部图片，纯 CSS 渲染，所以存的是种类 + 填色/描边。
     * 没选形状时返回 null，不给普通文本块平白加字段。
     */
    private static ObjectNode shapeOf(JsonNode inline, Map<String, String> theme) {
        if (inline == null || !inline.isObject()) return null;
        String kind = inline.path("shapeKind").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        if (!SHAPES.contains(kind)) return null;
        ObjectNode shape = JsonNodeFactory.instance.objectNode();
        shape.put("kind", kind);
        // B4：shapeFill / shapeStroke 是允许写 token 的两个形状颜色位
        String fill = resolveColor(inline.path("shapeFill"), theme, true, true);
        shape.put("fill", fill.isEmpty() ? "#E8F1EC" : fill);
        String stroke = resolveColor(inline.path("shapeStroke"), theme, true, true);
        if (!stroke.isEmpty()) {
            shape.put("stroke", stroke);
            shape.put("strokeWidth", (int) clampRange(num(inline, "shapeStrokeWidth", 1), 0, 6));
        }
        return shape;
    }

    /** 形状白名单与两端渲染一一对应（改这里必须同步 GuideBodyRenderer 与 GuideCanvas）。 */
    public static final List<String> SHAPES = List.of("rect", "circle", "line", "triangle", "arrow", "divider");

    public static java.util.Set<String> supportedShapeKinds() { return java.util.Set.copyOf(SHAPES); }

    /** B3 分栏：一行成员在 plan 里的位置信息（只给命中分栏的块，孤块不产出）。 */
    private record RowPos(String id, int col, int cols) {}

    /**
     * 把「连续且 colGroup 相同」的可见块识别成一行。
     * 成员数 &lt; 2 视为没有分栏：运营误设一个孤立 colGroup 不会改变渲染，也不往 plan 里加字段。
     */
    private static Map<String, RowPos> rowPositions(List<JsonNode> ordered) {
        Map<String, RowPos> rows = new LinkedHashMap<>();
        for (int i = 0; i < ordered.size(); ) {
            String group = colGroupOf(ordered.get(i));
            int end = i;
            if (group != null) {
                while (end < ordered.size() && group.equals(colGroupOf(ordered.get(end)))) end++;
            }
            int count = end - i;
            if (group != null && count >= 2) {
                for (int k = i; k < end; k++) {
                    rows.put(ordered.get(k).path("id").asText(""), new RowPos(group, colOrderOf(ordered.get(k)), count));
                }
                i = end;
            } else {
                i++;
            }
        }
        return rows;
    }

    /** colGroup 只认短标识符（^[A-Za-z0-9_-]{1,16}$）；非法值当没写。 */
    private static String colGroupOf(JsonNode el) {
        String group = el.path("inlineStyle").path("colGroup").asText("").trim();
        return group.matches("[A-Za-z0-9_-]{1,16}") ? group : null;
    }

    private static int colOrderOf(JsonNode el) {
        return (int) clampRange(num(el.path("inlineStyle"), "colOrder", 0), 0, 2);
    }

    private static double round3(double v) { return Math.round(v * 1000d) / 1000d; }

    /** 主题色板；缺省或未识别的 themeId 一律按 green（不抛异常、不中断编译）。 */
    private static Map<String, String> themeOf(JsonNode root) {
        String id = root.path("themeId").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        return THEMES.getOrDefault(id, THEMES.get("green"));
    }

    /**
     * B4 颜色位解析（只在这 6 个约定位置调用）。
     *
     * <p>顺序：字面 #RRGGBB → token 查主题色板 → 都查不到就丢弃。
     * 为守住「存量逐字节不变」，做了两点收敛：</p>
     * <ul>
     *   <li>box/shape 的历史行为是「非 hex 一律丢」，这里保持（{@code dropOther=true}，且 hex 继续大写化）；</li>
     *   <li>句子 color/backgroundColor 历史上原样透传，所以 rgba(...)、white/red/transparent 继续透传，
     *       只丢弃「形似 token 的未知标识符」（去分隔符后以某个 token 名开头，如 accentDark / accent_dark / muted2），
     *       避免拼错的 token 原样写进 plan 变成无效 CSS。</li>
     * </ul>
     */
    private static String resolveColor(JsonNode value, Map<String, String> theme, boolean upperHex, boolean dropOther) {
        if (value == null || value.isNull() || value.isMissingNode()) return "";
        return resolveColorText(value.asText(""), theme, upperHex, dropOther);
    }

    private static String resolveColorText(String raw, Map<String, String> theme, boolean upperHex, boolean dropOther) {
        String text = raw.trim();
        if (text.isEmpty()) return "";
        if (text.matches("#[0-9a-fA-F]{6}")) return upperHex ? text.toUpperCase(java.util.Locale.ROOT) : raw;
        String token = tokenOf(theme, text);
        if (token != null) return token;
        // 块级/形状：历史行为就是「非 hex 一律丢」，保持不动
        if (dropOther) return "";
        // 句子色：历史行为是原样透传，所以 white / red / transparent / rgba(...) 必须留着；
        // 只丢「形似 token 的未知标识符」（accentdark / accent_dark / muted2），避免拼错的 token 变成无效 CSS。
        if (text.matches("[A-Za-z][A-Za-z0-9_-]*") && looksLikeToken(text)) return "";
        return raw;
    }

    /** 去掉 _ / - 后忽略大小写，看是否以某个主题 token 名开头。 */
    private static boolean looksLikeToken(String name) {
        String flat = name.replace("_", "").replace("-", "").toLowerCase(java.util.Locale.ROOT);
        for (String key : COLOR_TOKENS) {
            if (flat.startsWith(key.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    /** token 名按原样匹配，再退一步忽略大小写（accentSoft 这种驼峰不能被 toLowerCase 掉）。 */
    private static String tokenOf(Map<String, String> theme, String name) {
        String hit = theme.get(name);
        if (hit != null) return hit;
        for (Map.Entry<String, String> e : theme.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    /**
     * B1 图片按比例裁切：只有 imgFit=aspectFill 才输出；宽度自适应一律不裁（imgRatio 不生效）。
     * 键序固定 fit → ratio；选了 aspectFill 却没给比例时按 1:1，避免「选了没反应」。
     */
    private static ObjectNode imgBoxOf(JsonNode inline) {
        if (inline == null || !inline.isObject()) return null;
        // B1 圆形头像：形状优先于填充方式/比例，圆形必须 1:1（imgRatio 忽略）
        String shape = inline.path("imgShape").asText("").trim().toLowerCase(java.util.Locale.ROOT);
        if ("circle".equals(shape)) {
            ObjectNode circle = JsonNodeFactory.instance.objectNode();
            circle.put("fit", "aspectFill");
            circle.put("ratio", "1:1");
            circle.put("shape", "circle");
            return circle;
        }
        String fitRaw = inline.path("imgFit").asText("").trim();
        String fit = IMG_FITS.contains(fitRaw) ? fitRaw : "widthFix";
        // 「宽度自适应」= 不裁：这时比例一律不生效。
        // 否则会出现「选了宽度自适应、图却被裁」的矛盾观感（验收时实测出来的）。
        if (!"aspectFill".equals(fit)) return null;
        String ratio = inline.path("imgRatio").asText("").trim();
        // 选了裁切填充却没给比例时按 1:1：保证「选了就一定看得到裁切」，不留「选了没反应」的中间态。
        ObjectNode imgBox = JsonNodeFactory.instance.objectNode();
        imgBox.put("fit", fit);
        imgBox.put("ratio", IMG_RATIOS.contains(ratio) ? ratio : "1:1");
        return imgBox;
    }

    private static double clampRange(double v, double min, double max) { return Math.min(max, Math.max(min, v)); }

    /** 一句的最终样式：按固定键序写，保证相同样式得到逐字节相同的 JSON（去重靠它）。 */
    private static ObjectNode styleEntry(Map<String, Object> merged, Map<String, String> theme) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        for (String key : STYLE_KEYS) {
            // 描边与阴影共用 text-shadow：在 textShadow 这一格合并输出，textStroke 自身不落 plan
            if ("textStroke".equals(key)) continue;
            if ("textShadow".equals(key)) {
                String shadow = shadowCss(merged);
                if (shadow != null) node.put("textShadow", shadow);
                continue;
            }
            if (!merged.containsKey(key)) continue;
            Object v = merged.get(key);
            // B4：句子 color / backgroundColor 允许写 token，编译期换成 hex
            if ("color".equals(key) || "backgroundColor".equals(key)) {
                String hex = resolveColorText(String.valueOf(v), theme, false, false);
                if (!hex.isEmpty()) node.put(key, hex);
                continue;
            }
            if ("fontFamily".equals(key)) {
                String family = FONT_FAMILIES.get(String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT));
                if (family != null) node.put("fontFamily", family);
                continue;
            }
            if ("textIndent".equals(key)) {
                int em = (int) clampRange(toDouble(v, 0), 0, 2);
                if (em > 0) node.put("textIndent", em + "em");
                continue;
            }
            // B2 列表：bullet/number 翻成 list 枚举，none 不输出；缩进档位 >0 才写
            if ("listKind".equals(key)) {
                String kind = String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT);
                if ("bullet".equals(kind) || "number".equals(kind)) node.put("list", kind);
                continue;
            }
            if ("listLevel".equals(key)) {
                int level = (int) clampRange(toDouble(v, 0), 0, 2);
                if (level > 0) node.put("listLevel", level);
                continue;
            }
            if (v instanceof Long l) node.put(key, l);
            else if (v instanceof Number n) node.put(key, n.doubleValue());
            else if (v instanceof Boolean b) node.put(key, b);
            else node.put(key, String.valueOf(v));
        }
        return node;
    }

    /**
     * 描边优先于阴影：两者都设时只输出描边，避免两条 text-shadow 互相覆盖后
     * 出现「看起来只生效了一半」的随机结果。
     */
    private static String shadowCss(Map<String, Object> merged) {
        int stroke = (int) clampRange(toDouble(merged.get("textStroke"), 0), 0, 3);
        if (stroke > 0) {
            String px = stroke + "px";
            return "-" + px + " 0 0 " + STROKE_COLOR + "," + px + " 0 0 " + STROKE_COLOR
                + ",0 -" + px + " 0 " + STROKE_COLOR + ",0 " + px + " 0 " + STROKE_COLOR;
        }
        int shadow = (int) clampRange(toDouble(merged.get("textShadow"), 0), 0, 3);
        return shadow > 0 ? TEXT_SHADOWS[shadow] : null;
    }

    private static double toDouble(Object v, double fallback) {
        if (v instanceof Number n) return n.doubleValue();
        if (v == null) return fallback;
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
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
