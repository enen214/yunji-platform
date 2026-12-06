package com.sunshine.yunji.content.article.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 攻略自由排版文档（guide-layout/1）发布前校验。
 *
 * <p>阻断项（blocking）让保存/发布直接失败；警告项（warnings）只提示，不拦截。
 * 规则编号写进返回结果，前端按 rule 定位到具体元素，便于编辑器把光标跳到出错的地方。</p>
 *
 * <p>只读：不修改入参，也不碰数据库。</p>
 */
public final class GuideLayoutValidator {

    /**
     * 单条校验结论。level 取值 BLOCKING / WARNING。
     * fieldPath 指到具体字段（如 elements[e_3].rect.x），管理端据此把失败项定位到属性面板的某个输入框，
     * 不再只给一句「坐标超出画布」让运营自己猜是 x 还是 w。
     */
    public record Finding(String rule, String level, String elementId, String fieldPath, String message) {}

    public record Result(List<Finding> blocking, List<Finding> warnings) {
        public boolean ok() { return blocking.isEmpty(); }
        public String firstMessage() { return blocking.isEmpty() ? "" : blocking.get(0).message(); }
    }

    /** 单条规则的对外说明。 */
    public record Rule(String code, String level, String title) {}

    /**
     * 规则清单。与下方各 check* 方法里实际产出的 rule 码一一对应，
     * 新增规则必须同步这里——管理端/审计通过 {@link #ruleCount()} 核对「发布前 N 条」的口径，
     * 不再靠口头估算（上一轮就把条数估错过一次）。
     */
    public static final List<Rule> RULES = List.of(
        new Rule("LAYOUT_EMPTY", "BLOCKING", "排版文档为空"),
        new Rule("LAYOUT_NOT_JSON", "BLOCKING", "排版文档不是合法 JSON"),
        new Rule("LAYOUT_NOT_OBJECT", "BLOCKING", "根节点不是对象"),
        new Rule("SCHEMA_MISSING", "BLOCKING", "缺少 schema"),
        new Rule("SCHEMA_UNSUPPORTED", "BLOCKING", "schema 版本不支持"),
        new Rule("ELEMENTS_EMPTY", "BLOCKING", "元素列表为空"),
        new Rule("ELEMENTS_TOO_MANY", "BLOCKING", "元素数量超上限"),
        new Rule("ELEMENT_ID_MISSING", "BLOCKING", "元素缺少 id"),
        new Rule("ELEMENT_ID_DUPLICATE", "BLOCKING", "元素 id 重复"),
        new Rule("ELEMENT_TYPE_INVALID", "BLOCKING", "元素类型不支持"),
        new Rule("ELEMENT_ROLE_INVALID", "BLOCKING", "元素角色不支持"),
        new Rule("RECT_MISSING", "BLOCKING", "元素缺少坐标"),
        new Rule("RECT_OUT_OF_RANGE", "BLOCKING", "坐标/宽度不在 0~1"),
        new Rule("RECT_WIDTH_ZERO", "BLOCKING", "元素宽度为 0"),
        new Rule("RECT_OVERFLOW", "BLOCKING", "元素右边超出画布"),
        new Rule("BODY_ROTATED", "BLOCKING", "正文元素被旋转"),
        new Rule("IMAGE_URL_MISSING", "BLOCKING", "图片元素缺少地址"),
        new Rule("IMAGE_URL_NOT_HTTPS", "BLOCKING", "图片不是 https://"),
        new Rule("SENTENCES_EMPTY", "BLOCKING", "句子列表为空"),
        new Rule("SENTENCES_TOO_MANY", "BLOCKING", "句子数量超上限"),
        new Rule("SENTENCE_ID_MISSING", "BLOCKING", "句子缺少 id"),
        new Rule("SENTENCE_ID_DUPLICATE", "BLOCKING", "句子 id 重复"),
        new Rule("SENTENCE_ELEMENT_MISSING", "BLOCKING", "句子指向不存在的元素"),
        new Rule("SENTENCE_TEXT_EMPTY", "BLOCKING", "句子内容为空"),
        new Rule("SENTENCE_TEXT_TOO_LONG", "BLOCKING", "单句长度超上限"),
        new Rule("BODY_TEXT_EMPTY", "BLOCKING", "没有任何正文句子"),
        new Rule("BODY_HIDDEN", "BLOCKING", "正文元素被隐藏，读者端看不到"),
        new Rule("BODY_MISSING", "BLOCKING", "没有任何 role=body 元素"),
        new Rule("READING_ORDER_MISSING", "BLOCKING", "缺少 readingOrder"),
        new Rule("READING_ORDER_UNKNOWN", "BLOCKING", "readingOrder 引用不存在的句子"),
        new Rule("READING_ORDER_DUPLICATE", "BLOCKING", "readingOrder 重复引用"),
        new Rule("READING_ORDER_INCOMPLETE", "BLOCKING", "readingOrder 漏句"),
        new Rule("PARENT_MISSING", "BLOCKING", "父元素不存在"),
        new Rule("PARENT_CYCLE", "BLOCKING", "父子关系成环"),
        new Rule("STYLES_INVALID", "BLOCKING", "styles 不是对象"),
        new Rule("ELEMENT_NO_TEXT", "WARNING", "正文元素没有句子"),
        new Rule("DECOR_ROTATED", "WARNING", "装饰元素有旋转"),
        new Rule("CONTAINER_HIDDEN", "WARNING", "容器被隐藏"),
        new Rule("ZORDER_DUPLICATE", "WARNING", "zOrder 重复"),
        new Rule("STYLE_INVALID", "WARNING", "样式值不是对象"),
        new Rule("STYLE_FONT_SIZE", "WARNING", "字号超出 10~72"),
        new Rule("STYLE_LINE_HEIGHT", "WARNING", "行高超出 1~3"),
        new Rule("STYLE_COLOR", "WARNING", "颜色格式不合法"),
        new Rule("STYLE_REF_MISSING", "WARNING", "引用了不存在的样式"),
        new Rule("SENTENCE_NOT_SPLIT", "WARNING", "单句含多个句末标点（发布时自动切分）"),
        new Rule("SENTENCE_ORDER_INVALID", "WARNING", "句子 order 重复或为负"),
        new Rule("IMAGE_URL_EMPTY_PATH", "WARNING", "图片地址只有 https:// 没有路径"),
        // 能力预检（cap-matrix 最小版）：只做「样式键是否被实现支持」这一层，
        // 因为样式白名单是唯一能确定的事实；三端具体差异要等真机/官方文档逐条核，不在这里编。
        new Rule("CAP_STYLE_UNSUPPORTED", "WARNING", "样式键没有实现，写了也不会生效"),
        new Rule("CAP_FONT_FAMILY", "WARNING", "自定义字体不支持（小程序字体族会漂移）"),
        new Rule("RECT_FIXED_HEIGHT", "WARNING", "设了高度但当前版本不生效（按内容撑开）"),
        // 内置素材（A2）的 kind 与两端渲染一一对应，写错就是「有位置没内容」的空块
        new Rule("SHAPE_KIND_UNKNOWN", "WARNING", "装饰形状未实现，读者端只剩空块"),
        // 主题（B4）：写错 themeId 会静默回落到 green，运营会以为「换了主题没反应」，必须点出来
        new Rule("THEME_UNKNOWN", "WARNING", "主题不存在，按默认墨绿渲染"),
        // 分栏（B3）：块没挨在一起 → 分栏不生效；顺序与阅读顺序不一致 → 复制顺序和眼睛看到的相反
        new Rule("COLUMN_GROUP_BROKEN", "WARNING", "分栏组不连续或顺序重复"),
        new Rule("COLUMN_ORDER_MISMATCH", "WARNING", "分栏顺序与阅读顺序不一致")
    );

    /** 规则总数（阻断 + 警告）。 */
    public static int ruleCount() { return RULES.size(); }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> TYPES = Set.of("text", "title", "image", "sticker", "frame", "texture", "container");
    /**
     * 角色白名单。历史上这里写的是大写 "GROUP"，与其余三个小写值不一致；
     * 为兼容存量文档两种写法都收，新数据与新代码一律用小写 "group"（本类不做归一化，
     * 将来若出现按 role 分支的逻辑，判断前请先 toLowerCase）。
     */
    private static final Set<String> ROLES = Set.of("body", "decorative", "background", "group", "GROUP");
    private static final int MAX_ELEMENTS = 300;
    private static final int MAX_SENTENCES = 3000;
    private static final int MAX_SENTENCE_CHARS = 2000;
    /** 百分比坐标的分母是 375 逻辑宽（编辑器画布与读者端同宽），浮点误差留 2% 余量。 */
    private static final double EDGE_TOLERANCE = 0.02;

    /**
     * 不在样式白名单里、但校验器自己会读的键（旋转由 checkElement 从 inlineStyle 读）。
     * 扫「未实现的样式键」时跳过它们，否则会把正常用法误报成"写了不生效"。
     */
    private static final Set<String> IGNORED_STYLE_KEYS = Set.of("rotation", "rotate");

    /**
     * 规则码 → 字段名。用于把失败项定位到具体字段：
     * 有 elementId 时拼成 `elements[<id>].<字段>`，没有就是根字段名（如 readingOrder）。
     * 句子/样式表这类需要更细路径的，在调用处用 blockAt/warnAt 显式给。
     */
    private static final Map<String, String> RULE_FIELD = Map.ofEntries(
        Map.entry("SCHEMA_MISSING", "schema"), Map.entry("SCHEMA_UNSUPPORTED", "schema"),
        Map.entry("ELEMENT_ID_MISSING", "id"), Map.entry("ELEMENT_ID_DUPLICATE", "id"),
        Map.entry("ELEMENT_TYPE_INVALID", "type"), Map.entry("ELEMENT_ROLE_INVALID", "role"),
        Map.entry("RECT_MISSING", "rect"), Map.entry("RECT_OUT_OF_RANGE", "rect"),
        Map.entry("RECT_WIDTH_ZERO", "rect"), Map.entry("RECT_OVERFLOW", "rect"),
        Map.entry("RECT_FIXED_HEIGHT", "hStrategy"),
        Map.entry("BODY_ROTATED", "rotation"), Map.entry("DECOR_ROTATED", "rotation"),
        Map.entry("IMAGE_URL_MISSING", "imageUrl"), Map.entry("IMAGE_URL_NOT_HTTPS", "imageUrl"),
        Map.entry("IMAGE_URL_EMPTY_PATH", "imageUrl"),
        Map.entry("ELEMENT_NO_TEXT", "sentences"), Map.entry("CONTAINER_HIDDEN", "visible"), Map.entry("BODY_HIDDEN", "visible"),
        Map.entry("ZORDER_DUPLICATE", "zOrder"),
        Map.entry("PARENT_MISSING", "parentId"), Map.entry("PARENT_CYCLE", "parentId"),
        Map.entry("STYLE_REF_MISSING", "styleRefIds"),
        Map.entry("CAP_STYLE_UNSUPPORTED", "inlineStyle"), Map.entry("CAP_FONT_FAMILY", "inlineStyle"),
        Map.entry("SHAPE_KIND_UNKNOWN", "shapeKind"),
        Map.entry("THEME_UNKNOWN", "themeId"),
        Map.entry("COLUMN_GROUP_BROKEN", "inlineStyle.colGroup"), Map.entry("COLUMN_ORDER_MISMATCH", "readingOrder"),
        Map.entry("BODY_MISSING", "elements"), Map.entry("BODY_TEXT_EMPTY", "sentences"),
        Map.entry("ELEMENTS_EMPTY", "elements"), Map.entry("ELEMENTS_TOO_MANY", "elements"),
        Map.entry("SENTENCES_EMPTY", "sentences"), Map.entry("SENTENCES_TOO_MANY", "sentences"),
        Map.entry("READING_ORDER_MISSING", "readingOrder"), Map.entry("READING_ORDER_UNKNOWN", "readingOrder"),
        Map.entry("READING_ORDER_DUPLICATE", "readingOrder"), Map.entry("READING_ORDER_INCOMPLETE", "readingOrder"),
        Map.entry("STYLES_INVALID", "styles")
    );

    private GuideLayoutValidator() {}

    public static Result validate(String raw) {
        List<Finding> blocking = new ArrayList<>();
        List<Finding> warnings = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            blocking.add(block("LAYOUT_EMPTY", null, "排版文档为空"));
            return new Result(blocking, warnings);
        }
        JsonNode root;
        try {
            root = JSON.readTree(raw);
        } catch (Exception e) {
            blocking.add(block("LAYOUT_NOT_JSON", null, "排版文档不是合法 JSON"));
            return new Result(blocking, warnings);
        }
        if (root == null || !root.isObject()) {
            blocking.add(block("LAYOUT_NOT_OBJECT", null, "排版文档根节点必须是对象"));
            return new Result(blocking, warnings);
        }
        String schema = root.path("schema").asText("");
        if (schema.isEmpty()) blocking.add(block("SCHEMA_MISSING", null, "排版文档缺少 schema"));
        else if (!"guide-layout/1".equals(schema)) blocking.add(block("SCHEMA_UNSUPPORTED", null, "不支持的排版版本：" + schema));

        // 主题（B4）：只认 GuideStyleCompiler 的名单，缺省 = green，不写就不报
        String themeId = root.path("themeId").asText("").trim();
        if (!themeId.isEmpty() && !GuideStyleCompiler.supportedThemeIds().contains(themeId.toLowerCase(java.util.Locale.ROOT)))
            warnings.add(warnAt("THEME_UNKNOWN", null, "themeId",
                "主题 " + themeId + " 不存在（可用：" + String.join("/", GuideStyleCompiler.THEME_KEYS) + "），会按默认墨绿渲染"));

        // ---- 元素 ----
        JsonNode elements = root.get("elements");
        Map<String, JsonNode> elementById = new LinkedHashMap<>();
        Set<String> bodyIds = new LinkedHashSet<>();
        if (elements == null || !elements.isArray() || elements.isEmpty()) {
            blocking.add(block("ELEMENTS_EMPTY", null, "排版文档缺少元素（elements 为空）"));
        } else if (elements.size() > MAX_ELEMENTS) {
            blocking.add(block("ELEMENTS_TOO_MANY", null, "元素数量 " + elements.size() + " 超过上限 " + MAX_ELEMENTS));
        } else {
            for (JsonNode el : elements) {
                String id = el.path("id").asText("");
                if (id.isEmpty()) { blocking.add(block("ELEMENT_ID_MISSING", null, "存在没有 id 的元素")); continue; }
                if (elementById.putIfAbsent(id, el) != null) {
                    blocking.add(block("ELEMENT_ID_DUPLICATE", id, "元素 id 重复：" + id));
                    continue;
                }
                checkElement(el, id, blocking, warnings, bodyIds);
            }
            for (JsonNode el : elements) {
                String id = el.path("id").asText("");
                if (id.isEmpty() || elementById.get(id) != el) continue;
                String parentId = el.path("parentId").asText("");
                if (!parentId.isEmpty() && !elementById.containsKey(parentId)) blocking.add(block("PARENT_MISSING", id, "父元素不存在：" + parentId));
            }
            detectParentCycle(elementById, blocking);
            checkZOrder(elements, blocking, warnings);
        }

        // ---- 句子 ----
        JsonNode sentences = root.get("sentences");
        Map<String, String> sentenceElement = new LinkedHashMap<>();
        Set<String> textElementIds = new LinkedHashSet<>();
        Map<String, Set<Integer>> ordersByElement = new LinkedHashMap<>();
        if (sentences == null || !sentences.isArray() || sentences.isEmpty()) {
            blocking.add(block("SENTENCES_EMPTY", null, "排版文档缺少正文句子（sentences 为空）"));
        } else if (sentences.size() > MAX_SENTENCES) {
            blocking.add(block("SENTENCES_TOO_MANY", null, "句子数量 " + sentences.size() + " 超过上限 " + MAX_SENTENCES));
        } else {
            for (JsonNode s : sentences) {
                String sid = s.path("id").asText("");
                if (sid.isEmpty()) { blocking.add(block("SENTENCE_ID_MISSING", null, "存在没有 id 的句子")); continue; }
                if (sentenceElement.containsKey(sid)) { blocking.add(block("SENTENCE_ID_DUPLICATE", null, "句子 id 重复：" + sid)); continue; }
                String elementId = s.path("elementId").asText("");
                String text = s.path("text").asText("");
                sentenceElement.put(sid, elementId);
                if (elementId.isEmpty()) {
                    blocking.add(block("SENTENCE_ELEMENT_MISSING", null, "句子 " + sid + " 没有归属元素"));
                } else if (!elementById.isEmpty() && !elementById.containsKey(elementId)) {
                    blocking.add(block("SENTENCE_ELEMENT_MISSING", elementId, "句子 " + sid + " 指向不存在的元素 " + elementId));
                } else {
                    textElementIds.add(elementId);
                }
                String sentenceAt = (elementId.isEmpty() ? "sentences" : "elements[" + elementId + "].sentences") + "[" + sid + "]";
                if (text.isBlank()) blocking.add(blockAt("SENTENCE_TEXT_EMPTY", elementId, sentenceAt + ".text", "句子 " + sid + " 内容为空"));
                else if (text.length() > MAX_SENTENCE_CHARS) blocking.add(blockAt("SENTENCE_TEXT_TOO_LONG", elementId, sentenceAt + ".text", "句子 " + sid + " 长度 " + text.length() + " 超过 " + MAX_SENTENCE_CHARS + " 字"));
                else if (GuideSentenceSplitter.splitText(text).size() > 1)
                    warnings.add(warnAt("SENTENCE_NOT_SPLIT", elementId, sentenceAt + ".text", "句子 " + sid + " 含多个句末标点，发布时会按标点自动切分"));
                // order 只在同一元素内比：不同块各自从 0 编号是常见写法，不该算重复
                if (s.has("order")) {
                    int orderValue = s.path("order").asInt(0);
                    String bucket = elementId.isEmpty() ? "_" : elementId;
                    if (orderValue < 0) {
                        warnings.add(warnAt("SENTENCE_ORDER_INVALID", elementId, sentenceAt + ".order", "句子 " + sid + " 的 order 为负数（" + orderValue + "），排序时会跑到最前"));
                    } else if (!ordersByElement.computeIfAbsent(bucket, k -> new LinkedHashSet<>()).add(orderValue)) {
                        warnings.add(warnAt("SENTENCE_ORDER_INVALID", elementId, sentenceAt + ".order", "句子 " + sid + " 的 order 在同块内重复"));
                    }
                }
            }
        }
        for (String id : bodyIds) {
            if (!textElementIds.contains(id)) warnings.add(warn("ELEMENT_NO_TEXT", id, "正文元素没有句子：" + id));
        }
        // 至少一句归到 role=body 的可读元素
        if (bodyIds.isEmpty()) blocking.add(block("BODY_MISSING", null, "排版文档里没有任何 role=body 的元素，读者看不到正文"));
        else if (!bodyIds.stream().anyMatch(textElementIds::contains)) blocking.add(block("BODY_TEXT_EMPTY", null, "没有任何正文句子，攻略正文不能为空"));

        // ---- 阅读顺序 ----
        JsonNode readingOrder = root.get("readingOrder");
        if (readingOrder == null || !readingOrder.isArray() || readingOrder.isEmpty()) {
            blocking.add(block("READING_ORDER_MISSING", null, "排版文档缺少 readingOrder"));
        } else {
            Set<String> seen = new LinkedHashSet<>();
            for (JsonNode n : readingOrder) {
                String sid = n.asText("");
                if (sid.isEmpty()) continue;
                if (!sentenceElement.containsKey(sid)) blocking.add(block("READING_ORDER_UNKNOWN", null, "readingOrder 引用了不存在的句子：" + sid));
                else if (!seen.add(sid)) blocking.add(block("READING_ORDER_DUPLICATE", null, "readingOrder 重复引用句子：" + sid));
            }
            if (seen.size() < sentenceElement.size()) {
                List<String> missing = new ArrayList<>();
                for (String sid : sentenceElement.keySet()) if (!seen.contains(sid)) missing.add(sid);
                blocking.add(block("READING_ORDER_INCOMPLETE", null, "readingOrder 漏掉 " + missing.size() + " 句：" + String.join("、", missing.subList(0, Math.min(5, missing.size())))));
            }
        }

        // ---- 样式表 ----
        checkStyles(root.get("styles"), blocking, warnings);
        checkStyleRefs(elementById, root.get("styles"), blocking, warnings);

        // ---- 分栏（B3）----
        checkColumns(root, warnings);

        return new Result(blocking, warnings);
    }

    /**
     * B3 分栏自洽：同组块必须连续、同组 colOrder 不重复，且左栏句子在 readingOrder 里全部排在右栏之前。
     * 只告警不阻断——画布仍能上下堆叠降级显示，但要让运营知道「分栏不会生效 / 复制顺序和眼睛不一致」。
     */
    private static void checkColumns(JsonNode root, List<Finding> warnings) {
        JsonNode elements = root.path("elements");
        if (!elements.isArray()) return;
        List<JsonNode> ordered = new ArrayList<>();
        for (JsonNode el : elements) {
            if (el.path("id").asText("").isEmpty()) continue;
            if (!el.path("visible").asBoolean(true)) continue;
            ordered.add(el);
        }
        // 与编译器同一套块顺序：childIndex 为主，y/x 只做兜底
        ordered.sort(Comparator
            .comparingInt((JsonNode el) -> el.path("childIndex").asInt(0))
            .thenComparingDouble(el -> num(el.path("rect"), "y", 0))
            .thenComparingDouble(el -> num(el.path("rect"), "x", 0)));

        Map<String, Integer> reading = new HashMap<>();
        int cursor = 0;
        for (JsonNode n : root.path("readingOrder")) {
            String sid = n.asText("");
            if (!sid.isEmpty() && !reading.containsKey(sid)) reading.put(sid, cursor++);
        }
        Map<String, List<Integer>> sentencePos = new LinkedHashMap<>();
        for (JsonNode s : root.path("sentences")) {
            String eid = s.path("elementId").asText("");
            Integer pos = reading.get(s.path("id").asText(""));
            if (!eid.isEmpty() && pos != null) sentencePos.computeIfAbsent(eid, k -> new ArrayList<>()).add(pos);
        }

        Set<String> seenGroups = new HashSet<>();
        int start = 0;
        while (start < ordered.size()) {
            String group = colGroupOf(ordered.get(start));
            if (group == null) { start++; continue; }
            int end = start;
            while (end < ordered.size() && group.equals(colGroupOf(ordered.get(end)))) end++;
            int count = end - start;
            String firstId = ordered.get(start).path("id").asText("");
            if (!seenGroups.add(group)) {
                warnings.add(warnAt("COLUMN_GROUP_BROKEN", firstId, "elements[" + firstId + "].inlineStyle.colGroup",
                    "同一分栏组「" + group + "」的块没有挨在一起，分栏不会生效（中间隔了别的块）"));
            }
            if (count >= 2) {
                Set<Integer> cols = new HashSet<>();
                for (int k = start; k < end; k++) {
                    int col = colOrderOf(ordered.get(k));
                    if (!cols.add(col)) {
                        String dupId = ordered.get(k).path("id").asText("");
                        warnings.add(warnAt("COLUMN_GROUP_BROKEN", dupId, "elements[" + dupId + "].inlineStyle.colGroup",
                            "同一分栏组「" + group + "」里有两块 colOrder 相同（都是 " + col + "），这几块没有挨在一起，分栏不会生效"));
                    }
                }
                for (int a = start; a < end; a++) {
                    for (int b = a + 1; b < end; b++) {
                        JsonNode idA = ordered.get(a);
                        JsonNode idB = ordered.get(b);
                        int colA = colOrderOf(idA);
                        int colB = colOrderOf(idB);
                        if (colA == colB) continue;
                        JsonNode left = colA < colB ? idA : idB;
                        JsonNode right = colA < colB ? idB : idA;
                        if (outOfOrder(sentencePos.get(left.path("id").asText("")), sentencePos.get(right.path("id").asText("")))) {
                            String id = left.path("id").asText("");
                            warnings.add(warnAt("COLUMN_ORDER_MISMATCH", id, "elements[" + id + "].readingOrder",
                                "并排后复制顺序会和眼睛看到的顺序不一致：左栏的句子应全部排在右栏之前"));
                        }
                    }
                }
            }
            start = end;
        }
    }

    /** 左栏存在比右栏更靠后的句子 → 顺序不一致。 */
    private static boolean outOfOrder(List<Integer> left, List<Integer> right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) return false;
        return Collections.max(left) > Collections.min(right);
    }

    /** colGroup 只认短标识符；非法值当没写（编译器同样忽略）。 */
    private static String colGroupOf(JsonNode el) {
        String group = el.path("inlineStyle").path("colGroup").asText("").trim();
        return group.matches("[A-Za-z0-9_-]{1,16}") ? group : null;
    }

    private static int colOrderOf(JsonNode el) {
        double raw = num(el.path("inlineStyle"), "colOrder", 0);
        return (int) Math.min(2, Math.max(0, raw));
    }

    private static void checkElement(JsonNode el, String id, List<Finding> blocking, List<Finding> warnings, Set<String> bodyIds) {
        String type = el.path("type").asText("");
        String role = el.path("role").asText("");
        if (!TYPES.contains(type)) blocking.add(block("ELEMENT_TYPE_INVALID", id, "元素类型不支持：" + type));
        if (!ROLES.contains(role)) blocking.add(block("ELEMENT_ROLE_INVALID", id, "元素角色不支持：" + role));
        if ("body".equals(role)) bodyIds.add(id);

        JsonNode rect = el.get("rect");
        if (rect == null || !rect.isObject()) {
            blocking.add(block("RECT_MISSING", id, "元素缺少 rect 坐标"));
        } else {
            double x = num(rect, "x", 0), y = num(rect, "y", 0), w = num(rect, "w", 0);
            if (x < 0 || x > 1 || y < 0 || y > 1) blocking.add(block("RECT_OUT_OF_RANGE", id, "坐标必须落在 0~1 之间（x=" + x + "，y=" + y + "）"));
            if (w <= 0) blocking.add(block("RECT_WIDTH_ZERO", id, "元素宽度必须大于 0"));
            else if (w > 1) blocking.add(block("RECT_OUT_OF_RANGE", id, "元素宽度不能超过 100%（w=" + w + "）"));
            else if (x + w > 1 + EDGE_TOLERANCE) blocking.add(block("RECT_OVERFLOW", id, "元素右边超出画布（x+w=" + (x + w) + "）"));
        }

        double rotation = num(el, "rotation", num(el.path("inlineStyle"), "rotation", num(el.path("inlineStyle"), "rotate", 0)));
        if (Math.abs(rotation) > 0.001) {
            if ("body".equals(role)) blocking.add(block("BODY_ROTATED", id, "正文元素不能旋转（当前 " + rotation + " 度）"));
            else warnings.add(warn("DECOR_ROTATED", id, "装饰元素有旋转 " + rotation + " 度"));
        }

        // 图片地址只认 https://（方案 §4 写死：图片走腾讯云 COS 外链）。
        // 明确不支持包内相对路径（/static/...）与云存储裸 key：读者端 <image> 直接吃这个字符串，
        // 相对路径在小程序里会解析失败；要支持必须三处同步改（本校验 + 读者端渲染 + 上传流程），
        // 只放开校验会得到"能存能发布、但手机上裂图"的最差结果。
        if ("image".equals(type) || "sticker".equals(type) || "texture".equals(type)) {
            // 先 trim 再判：否则 " https://x" 会在两处判断里被不同对待（前缀判严格、长度判宽松）
            String url = el.path("imageUrl").asText("").trim();
            if (url.isEmpty()) blocking.add(block("IMAGE_URL_MISSING", id, "图片元素缺少 imageUrl"));
            else if (!url.startsWith("https://")) blocking.add(block("IMAGE_URL_NOT_HTTPS", id, "图片地址必须使用 https://（当前：" + url + "）"));
            else if (url.length() <= "https://".length()) warnings.add(warn("IMAGE_URL_EMPTY_PATH", id, "图片地址只有 https:// 没有具体路径，读者端会显示裂图"));
        }
        if ("container".equals(type) && !el.path("visible").asBoolean(true)) warnings.add(warn("CONTAINER_HIDDEN", id, "容器被隐藏，其子元素不会显示"));
        // 隐藏的正文块 = 读者端直接少一段内容，编译器也不给它出 block；这不是"视觉选择"而是内容丢失，必须拦。
        if ("body".equals(role) && !el.path("visible").asBoolean(true)) blocking.add(block("BODY_HIDDEN", id, "正文元素被隐藏（visible=false），读者端不会显示这块内容"));

        // —— 能力预检（cap-matrix 最小版）——
        // 编辑器只能写白名单内的键，但文档还会从导入、接口、手改进来。编译器只拷贝白名单内的键，
        // 所以写了不生效的键必须点出来，否则运营会以为「设了没反应」是 bug。
        JsonNode inline = el.path("inlineStyle");
        if (inline.isObject()) {
            var keys = inline.fieldNames();
            while (keys.hasNext()) {
                String key = keys.next();
                // 内置字体：键本身已实现，只有「值不在 sans/serif/kai/song 里」才提示
                if ("fontFamily".equals(key)) {
                    String family = inline.path(key).asText("").trim();
                    if (!family.isEmpty() && !GuideStyleCompiler.supportedFontFamilies().contains(family))
                        warnings.add(warnAt("CAP_FONT_FAMILY", id, "elements[" + id + "].inlineStyle." + key,
                            "字体 " + family + " 不是内置档位（可用：" + String.join("/", GuideStyleCompiler.FONT_FAMILY_KEYS) + "），会被忽略"));
                    continue;
                }
                // 块级质感键（boxBg/boxRadius/…）由编译器翻译成 plan.box，不算"没实现"
                if (GuideStyleCompiler.supportedStyleKeys().contains(key) || GuideStyleCompiler.supportedBoxKeys().contains(key) || IGNORED_STYLE_KEYS.contains(key)) continue;
                if ("font-family".equals(key)) {
                    warnings.add(warnAt("CAP_FONT_FAMILY", id, "elements[" + id + "].inlineStyle." + key, "不支持直接写 font-family（小程序字体族会漂移），这个键会被忽略"));
                } else {
                    warnings.add(warnAt("CAP_STYLE_UNSUPPORTED", id, "elements[" + id + "].inlineStyle." + key, "样式键 " + key + " 没有实现，写了不会生效"));
                }
            }
            // 内置素材：shapeKind 大小写不敏感，但必须在两端都实现的名单里。
            // 写错（拼错、旧版本残留、手改导入）不会报错，只会渲染成一个占着位置的空块，最难查。
            String shapeKind = inline.path("shapeKind").asText("").trim().toLowerCase(java.util.Locale.ROOT);
            if (!shapeKind.isEmpty() && !GuideStyleCompiler.supportedShapeKinds().contains(shapeKind))
                warnings.add(warnAt("SHAPE_KIND_UNKNOWN", id, "elements[" + id + "].inlineStyle.shapeKind",
                    "形状 " + shapeKind + " 没有实现（可用：" + String.join("/", GuideStyleCompiler.SHAPES) + "），画布和手机上会只剩一个空块"));
        }
        // 固定高度：hStrategy / rect.h 目前不参与渲染（编译器只出 ml/w/mt/z，两端 boxStyle 也不读高度），
        // 设了既不会裁切、也不会真有固定高度。按「设了但不生效」提示，别让运营以为生效了。
        // 同时看 rect.h：导入或用旧编辑器写进来的文档常常只有 h，没有 hStrategy。
        String hStrategy = el.path("hStrategy").asText("");
        boolean fixedStrategy = !hStrategy.isEmpty() && !"CONTENT".equals(hStrategy);
        boolean hasFixedHeight = el.has("rect") && el.path("rect").has("h") && !el.path("rect").path("h").isNull();
        if (fixedStrategy || hasFixedHeight) {
            String how = fixedStrategy ? hStrategy : "rect.h=" + el.path("rect").path("h").asText("");
            String at = fixedStrategy ? "hStrategy" : "rect.h";
            warnings.add(warnAt("RECT_FIXED_HEIGHT", id, "elements[" + id + "]." + at, "这块设了高度（" + how + "），当前版本按内容撑开、高度不生效"));
        }
    }

    private static void detectParentCycle(Map<String, JsonNode> elementById, List<Finding> blocking) {
        for (String start : elementById.keySet()) {
            Set<String> path = new HashSet<>();
            String cursor = start;
            while (cursor != null && !cursor.isEmpty()) {
                if (!path.add(cursor)) { blocking.add(block("PARENT_CYCLE", start, "元素父子关系成环：" + start)); break; }
                cursor = elementById.get(cursor) == null ? null : elementById.get(cursor).path("parentId").asText("");
            }
        }
    }

    private static void checkZOrder(JsonNode elements, List<Finding> blocking, List<Finding> warnings) {
        Set<Integer> used = new HashSet<>();
        for (JsonNode el : elements) {
            if (!el.has("zOrder")) continue;
            int z = el.path("zOrder").asInt(0);
            if (!used.add(z)) warnings.add(warn("ZORDER_DUPLICATE", el.path("id").asText(""), "zOrder 重复：" + z));
        }
    }

    private static void checkStyles(JsonNode styles, List<Finding> blocking, List<Finding> warnings) {
        if (styles == null) return;
        if (!styles.isObject()) { blocking.add(block("STYLES_INVALID", null, "styles 必须是对象")); return; }
        var it = styles.fields();
        while (it.hasNext()) {
            var entry = it.next();
            JsonNode s = entry.getValue();
            if (!s.isObject()) { warnings.add(warn("STYLE_INVALID", null, "样式 " + entry.getKey() + " 不是对象")); continue; }
            if (s.has("fontSize")) {
                double size = s.path("fontSize").asDouble(0);
                if (size < 10 || size > 72) warnings.add(warnAt("STYLE_FONT_SIZE", null, "styles[" + entry.getKey() + "].fontSize", "样式 " + entry.getKey() + " 字号 " + size + " 超出 10~72"));
            }
            if (s.has("lineHeight")) {
                double lh = s.path("lineHeight").asDouble(0);
                if (lh < 1 || lh > 3) warnings.add(warnAt("STYLE_LINE_HEIGHT", null, "styles[" + entry.getKey() + "].lineHeight", "样式 " + entry.getKey() + " 行高 " + lh + " 超出 1~3"));
            }
            for (String key : List.of("color", "backgroundColor")) {
                if (!s.has(key)) continue;
                String color = s.path(key).asText("");
                // 主题 token（B4）在编译期换成 hex，本身是合法写法，不能报「颜色格式不合法」
                if (!color.matches("#[0-9a-fA-F]{3,8}") && !color.matches("rgba?\\([^)]*\\)") && !GuideStyleCompiler.supportedColorTokens().contains(color)) warnings.add(warnAt("STYLE_COLOR", null, "styles[" + entry.getKey() + "]." + key, "样式 " + entry.getKey() + " 的 " + key + " 不是合法颜色：" + color));
            }
            // 命名样式里的未知键同样会被编译器白名单过滤掉（编译器对 styles 表也按 STYLE_KEYS 筛），
            // 所以这里要跟 inlineStyle 用同一套白名单扫一遍，否则「改了命名样式没反应」查不出原因。
            var styleKeys = s.fieldNames();
            while (styleKeys.hasNext()) {
                String key = styleKeys.next();
                if ("fontFamily".equals(key)) {
                    String family = s.path(key).asText("").trim();
                    if (!family.isEmpty() && !GuideStyleCompiler.supportedFontFamilies().contains(family))
                        warnings.add(warnAt("CAP_FONT_FAMILY", null, "styles[" + entry.getKey() + "]." + key,
                            "样式 " + entry.getKey() + " 的字体 " + family + " 不是内置档位（可用：" + String.join("/", GuideStyleCompiler.FONT_FAMILY_KEYS) + "），会被忽略"));
                    continue;
                }
                if (GuideStyleCompiler.supportedStyleKeys().contains(key) || IGNORED_STYLE_KEYS.contains(key)) continue;
                if ("font-family".equals(key)) {
                    warnings.add(warnAt("CAP_FONT_FAMILY", null, "styles[" + entry.getKey() + "]." + key, "样式 " + entry.getKey() + " 直接写了 font-family，小程序字体族会漂移，这个键会被忽略"));
                } else {
                    warnings.add(warnAt("CAP_STYLE_UNSUPPORTED", null, "styles[" + entry.getKey() + "]." + key, "样式 " + entry.getKey() + " 里的 " + key + " 没有实现，写了不会生效"));
                }
            }
        }
    }

    private static void checkStyleRefs(Map<String, JsonNode> elementById, JsonNode styles, List<Finding> blocking, List<Finding> warnings) {
        for (var e : elementById.entrySet()) {
            JsonNode refs = e.getValue().get("styleRefIds");
            if (refs == null || !refs.isArray()) continue;
            for (JsonNode r : refs) {
                String ref = r.asText("");
                if (ref.isEmpty()) continue;
                if (styles == null || !styles.has(ref)) warnings.add(warn("STYLE_REF_MISSING", e.getKey(), "元素引用了不存在的样式：" + ref));
            }
        }
    }

    private static double num(JsonNode node, String field, double fallback) {
        if (node == null || !node.has(field) || node.get(field).isNull()) return fallback;
        JsonNode v = node.get(field);
        return v.isNumber() ? v.asDouble() : fallback;
    }

    private static Finding block(String rule, String elementId, String message) {
        return new Finding(rule, "BLOCKING", elementId, fieldOf(rule, elementId), message);
    }
    private static Finding warn(String rule, String elementId, String message) {
        return new Finding(rule, "WARNING", elementId, fieldOf(rule, elementId), message);
    }
    /** 需要比「元素.字段」更细的路径时用（句子文本、样式表里的某个键）。 */
    private static Finding blockAt(String rule, String elementId, String fieldPath, String message) {
        return new Finding(rule, "BLOCKING", elementId, fieldPath, message);
    }
    private static Finding warnAt(String rule, String elementId, String fieldPath, String message) {
        return new Finding(rule, "WARNING", elementId, fieldPath, message);
    }

    /** 由规则码推字段路径；推不出来的（少数结构性问题）返回 null，前端就只按元素定位。 */
    private static String fieldOf(String rule, String elementId) {
        String field = RULE_FIELD.get(rule);
        if (field == null) return null;
        return elementId == null || elementId.isEmpty() ? field : "elements[" + elementId + "]." + field;
    }
}
