import com.sunshine.yunji.content.article.domain.GuideLayoutValidator;
import com.sunshine.yunji.content.article.domain.GuideLayoutValidator.Finding;

/**
 * 校验器契约用例（不依赖 Spring、不连库、不需要 Maven）。
 *
 * 为什么单独写：tests/ 下都是 HTTP / 浏览器级脚本，改动校验规则时没人跑得到，
 * 而前端是**按 rule + fieldPath 做定位**的——码或路径一变，前端就静默失效。
 * 这里只断言「喂一段 JSON，产出哪条规则、路径指到哪个字段」。
 *
 * 跑法：bash scripts/guide-validator-probe/run.sh（退出码非 0 即失败）
 */
public class GuideValidatorProbe {

    private static int failures = 0;

    public static void main(String[] args) {
        // ① 规则总数与接口口径一致（加删规则必须同步这里，属于有意的硬约束）
        expect("规则总数", GuideLayoutValidator.ruleCount() == 54, "期望 54，实际 " + GuideLayoutValidator.ruleCount());

        // ② role=group 不再被判非法（清单第 1 条）：只该剩下"没有 body"这一类无关错误
        var r = GuideLayoutValidator.validate(doc(el("e1", "text", "group", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("role=group 不报 ELEMENT_ROLE_INVALID", !has(r, "ELEMENT_ROLE_INVALID"), rules(r));

        // ②' body 被隐藏：读者端会少一段内容，必须阻断（Trae 审计 P1-3）
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"visible\":false,"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("body 被隐藏报 BODY_HIDDEN", has(r, "BODY_HIDDEN"), rules(r));
        expect("BODY_HIDDEN 的 fieldPath", hasPath(r, "elements[e1].visible"), paths(r));

        // ②'' 非法 shapeKind：读者端只剩空块，必须警告（A2 素材上线后新增）
        String decorRect = "{\"x\":0.1,\"y\":0,\"w\":0.8}";
        r = GuideLayoutValidator.validate(doc(el("e1", "frame", "decorative", decorRect, "\"inlineStyle\":{\"shapeKind\":\"star\"},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("非法 shapeKind 报 SHAPE_KIND_UNKNOWN", has(r, "SHAPE_KIND_UNKNOWN"), rules(r));
        expect("SHAPE_KIND_UNKNOWN 的 fieldPath", hasPath(r, "elements[e1].inlineStyle.shapeKind"), paths(r));
        r = GuideLayoutValidator.validate(doc(el("e1", "frame", "decorative", decorRect, "\"inlineStyle\":{\"shapeKind\":\"circle\"},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("合法 shapeKind 不报 SHAPE_KIND_UNKNOWN", !has(r, "SHAPE_KIND_UNKNOWN"), rules(r));

        // ③ order=-1：规则码 + 字段路径都要对（路径是前端定位的依据）
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":-1,\"text\":\"一句话。\"}", "{}"));
        expect("order=-1 报 SENTENCE_ORDER_INVALID", has(r, "SENTENCE_ORDER_INVALID"), rules(r));
        expect("order 的 fieldPath", hasPath(r, "elements[e1].sentences[s1].order"), paths(r));

        // ④ 坐标越界：路径要指到 rect，而不是只有元素 id
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":1.4,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("rect 越界报 RECT_OUT_OF_RANGE", has(r, "RECT_OUT_OF_RANGE"), rules(r));
        expect("rect 的 fieldPath", hasPath(r, "elements[e1].rect"), paths(r));

        // ⑤ inlineStyle 里的未知键 / 自定义字体：写了不生效必须点出来
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"inlineStyle\":{\"fontsize\":20,\"fontFamily\":\"PingFang\"},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("拼错的样式键报 CAP_STYLE_UNSUPPORTED", has(r, "CAP_STYLE_UNSUPPORTED"), rules(r));
        expect("fontFamily 报 CAP_FONT_FAMILY", has(r, "CAP_FONT_FAMILY"), rules(r));
        expect("inlineStyle 的 fieldPath", hasPath(r, "elements[e1].inlineStyle.fontsize"), paths(r));
        expect("fontFamily 的 fieldPath", hasPath(r, "elements[e1].inlineStyle.fontFamily"), paths(r));

        // ⑤' B7 内置字体：四个 key 合法不报，非法值才报（规则总数不变）
        for (String family : new String[]{"sans", "serif", "kai", "song"}) {
            r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"inlineStyle\":{\"fontFamily\":\"" + family + "\"},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
            expect("内置字体 " + family + " 不报 CAP_FONT_FAMILY", !has(r, "CAP_FONT_FAMILY"), rules(r));
        }
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"inlineStyle\":{\"fontFamily\":\"Comic Sans\"},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("非内置字体报 CAP_FONT_FAMILY", has(r, "CAP_FONT_FAMILY"), rules(r));
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{\"banner\":{\"fontFamily\":\"Comic Sans\"}}"));
        expect("命名样式里的非法字体也报 CAP_FONT_FAMILY", has(r, "CAP_FONT_FAMILY"), rules(r));
        expect("命名样式字体的 fieldPath", hasPath(r, "styles[banner].fontFamily"), paths(r));

        // ⑥ 命名样式表里的未知键同样要扫（这块最容易漏）
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{\"banner\":{\"fontSize\":16,\"position\":\"sticky\"}}"));
        expect("命名样式未知键报 CAP_STYLE_UNSUPPORTED", has(r, "CAP_STYLE_UNSUPPORTED"), rules(r));
        expect("命名样式的 fieldPath", hasPath(r, "styles[banner].position"), paths(r));

        // ⑦ 固定高度：hStrategy 与 rect.h 两条路径都要能触发，且各指各的字段
        r = GuideLayoutValidator.validate(doc("{\"id\":\"e1\",\"type\":\"text\",\"role\":\"body\",\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"hStrategy\":\"STRETCH\",\"inlineStyle\":{}}", "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("hStrategy 触发 RECT_FIXED_HEIGHT", has(r, "RECT_FIXED_HEIGHT"), rules(r));
        expect("hStrategy 的 fieldPath", hasPath(r, "elements[e1].hStrategy"), paths(r));
        r = GuideLayoutValidator.validate(doc("{\"id\":\"e1\",\"type\":\"text\",\"role\":\"body\",\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8,\"h\":120},\"inlineStyle\":{}}", "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("rect.h 触发 RECT_FIXED_HEIGHT", has(r, "RECT_FIXED_HEIGHT"), rules(r));
        expect("rect.h 的 fieldPath", hasPath(r, "elements[e1].rect.h"), paths(r));

        // ⑧ 旋转是校验器自己读的键，不能被当成"未实现的样式键"误报
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"inlineStyle\":{\"rotation\":0},"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("rotation 不误报 CAP_STYLE_UNSUPPORTED", !has(r, "CAP_STYLE_UNSUPPORTED"), rules(r));

        // ⑨ 图片三条：最容易回归、也最影响运营（读者端直接裂图）
        String imgEl = "{\"id\":\"e1\",\"type\":\"image\",\"role\":\"body\",\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"hStrategy\":\"CONTENT\",\"inlineStyle\":{},\"styleRefIds\":[]}";
        r = GuideLayoutValidator.validate(doc(imgEl, "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("图片没地址报 IMAGE_URL_MISSING", has(r, "IMAGE_URL_MISSING"), rules(r));
        r = GuideLayoutValidator.validate(doc(imgEl.replace("\"styleRefIds\":[]", "\"imageUrl\":\"http://a/b.png\",\"styleRefIds\":[]"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("http 地址报 IMAGE_URL_NOT_HTTPS", has(r, "IMAGE_URL_NOT_HTTPS"), rules(r));
        r = GuideLayoutValidator.validate(doc(imgEl.replace("\"styleRefIds\":[]", "\"imageUrl\":\"https://\",\"styleRefIds\":[]"), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("只有 https:// 报 IMAGE_URL_EMPTY_PATH", has(r, "IMAGE_URL_EMPTY_PATH"), rules(r));
        expect("图片地址的 fieldPath", hasPath(r, "elements[e1].imageUrl"), paths(r));

        // ⑩ 样式取值：字号超范围要指到 styles[<name>].fontSize
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""), "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{\"big\":{\"fontSize\":80}}"));
        expect("字号超范围报 STYLE_FONT_SIZE", has(r, "STYLE_FONT_SIZE"), rules(r));
        expect("字号取值的 fieldPath", hasPath(r, "styles[big].fontSize"), paths(r));

        // ⑪ schema 不对必须拦住（旧版前端最容易漏判）
        r = GuideLayoutValidator.validate("{\"schema\":\"guide-layout/9\",\"elements\":[],\"sentences\":[],\"styles\":{},\"readingOrder\":[]}");
        expect("坏 schema 报 SCHEMA_UNSUPPORTED", has(r, "SCHEMA_UNSUPPORTED"), rules(r));
        expect("schema 的 fieldPath", hasPath(r, "schema"), paths(r));

        // ⑫ B4 主题：themeId 只认 supportedThemeIds()，非法值点名，合法值静默
        String themeDoc = doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""),
            "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}");
        r = GuideLayoutValidator.validate(themeDoc.replace("\"schema\":\"guide-layout/1\"", "\"schema\":\"guide-layout/1\",\"themeId\":\"neon\""));
        expect("非法 themeId 报 THEME_UNKNOWN", has(r, "THEME_UNKNOWN"), rules(r));
        expect("themeId 的 fieldPath", hasPath(r, "themeId"), paths(r));
        r = GuideLayoutValidator.validate(themeDoc.replace("\"schema\":\"guide-layout/1\"", "\"schema\":\"guide-layout/1\",\"themeId\":\"blue\""));
        expect("合法 themeId 不告警", !has(r, "THEME_UNKNOWN"), rules(r));
        r = GuideLayoutValidator.validate(themeDoc);
        expect("缺省 themeId 不告警", !has(r, "THEME_UNKNOWN"), rules(r));

        // ⑬ B4 颜色 token 是合法写法，不能报 STYLE_COLOR
        r = GuideLayoutValidator.validate(doc(el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", ""),
            "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}",
            "{\"banner\":{\"color\":\"accent\",\"backgroundColor\":\"bg\"}}"));
        expect("颜色 token 不报 STYLE_COLOR", !has(r, "STYLE_COLOR"), rules(r));

        // ⑭ B2/B1 新键必须在白名单里，否则会冒出「没有实现」的假警告
        r = GuideLayoutValidator.validate(doc(
            el("e1", "text", "body", "{\"x\":0.1,\"y\":0,\"w\":0.8}", "\"inlineStyle\":{\"listKind\":\"number\",\"listLevel\":2,\"imgFit\":\"aspectFill\",\"imgRatio\":\"4:3\",\"imgShape\":\"circle\",\"colGroup\":\"g1\",\"colOrder\":1},"),
            "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"一句话。\"}", "{}"));
        expect("B2/B1 新键不报 CAP_STYLE_UNSUPPORTED", !has(r, "CAP_STYLE_UNSUPPORTED"), rules(r));

        // ⑮ B3 分栏：连续/顺序都能自洽时不打扰运营
        String colLeft = el("e1", "text", "body", "{\"x\":0.04,\"y\":0,\"w\":0.46}", "\"childIndex\":0,\"inlineStyle\":{\"colGroup\":\"g1\",\"colOrder\":0},");
        String colRight = el("e2", "text", "body", "{\"x\":0.5,\"y\":0,\"w\":0.46}", "\"childIndex\":2,\"inlineStyle\":{\"colGroup\":\"g1\",\"colOrder\":1},");
        String colGap = el("e3", "text", "body", "{\"x\":0.04,\"y\":0.02,\"w\":0.92}", "\"childIndex\":1,");
        String sLeft = "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"左句。\"}";
        String sRight = "{\"id\":\"s2\",\"elementId\":\"e2\",\"order\":0,\"text\":\"右句。\"}";
        String sGap = "{\"id\":\"s3\",\"elementId\":\"e3\",\"order\":0,\"text\":\"中间句。\"}";
        r = GuideLayoutValidator.validate(colDoc(colLeft, colRight, sLeft, sRight, "[\"s1\",\"s2\"]"));
        expect("连续同 colGroup 不报 COLUMN_GROUP_BROKEN", !has(r, "COLUMN_GROUP_BROKEN"), rules(r));
        expect("左→右阅读顺序不报 COLUMN_ORDER_MISMATCH", !has(r, "COLUMN_ORDER_MISMATCH"), rules(r));

        // ⑮' 同组被别的块隔开 → 分栏不生效，必须告警
        r = GuideLayoutValidator.validate(colDocRaw(colLeft + "," + colGap + "," + colRight, sLeft + "," + sRight + "," + sGap, "[\"s1\",\"s2\",\"s3\"]"));
        expect("同组被隔开报 COLUMN_GROUP_BROKEN", has(r, "COLUMN_GROUP_BROKEN"), rules(r));
        expect("COLUMN_GROUP_BROKEN 的 fieldPath", hasPath(r, "elements[e2].inlineStyle.colGroup"), paths(r));

        // ⑮'' 阅读顺序右→左：长按复制顺序会和眼睛看到的相反
        r = GuideLayoutValidator.validate(colDoc(colLeft, colRight, sLeft, sRight, "[\"s2\",\"s1\"]"));
        expect("右栏句子排在左栏前报 COLUMN_ORDER_MISMATCH", has(r, "COLUMN_ORDER_MISMATCH"), rules(r));
        expect("COLUMN_ORDER_MISMATCH 的 fieldPath", hasPath(r, "elements[e1].readingOrder"), paths(r));

        // ⑮''' 同组 colOrder 重复 → 谁在左谁在右说不清，必须告警
        String colDup = el("e2", "text", "body", "{\"x\":0.5,\"y\":0,\"w\":0.46}", "\"childIndex\":2,\"inlineStyle\":{\"colGroup\":\"g1\",\"colOrder\":0},");
        r = GuideLayoutValidator.validate(colDoc(colLeft, colDup, sLeft, sRight, "[\"s1\",\"s2\"]"));
        expect("同组 colOrder 重复报 COLUMN_GROUP_BROKEN", has(r, "COLUMN_GROUP_BROKEN"), rules(r));

        if (failures > 0) {
            System.out.println("\n失败 " + failures + " 项");
            System.exit(1);
        }
        System.out.println("\n全部通过");
    }

    /* ---------- 构造与断言 ---------- */

    private static String el(String id, String type, String role, String rect, String extra) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"role\":\"" + role + "\",\"rect\":" + rect
            + ",\"hStrategy\":\"CONTENT\"," + extra + "\"styleRefIds\":[]}";
    }

    private static String doc(String element, String sentence, String styles) {
        return "{\"schema\":\"guide-layout/1\",\"elements\":[" + element + "],\"sentences\":[" + sentence
            + "],\"styles\":" + styles + ",\"readingOrder\":[\"s1\"]}";
    }

    /** 分栏用例：两块 + 各自一句，readingOrder 显式给（左→右 / 右→左都要能构造）。 */
    private static String colDoc(String left, String right, String sLeft, String sRight, String order) {
        return colDocRaw(left + "," + right, sLeft + "," + sRight, order);
    }

    private static String colDocRaw(String elements, String sentences, String order) {
        return "{\"schema\":\"guide-layout/1\",\"elements\":[" + elements + "],\"sentences\":[" + sentences
            + "],\"styles\":{},\"readingOrder\":" + order + "}";
    }

    private static boolean has(GuideLayoutValidator.Result r, String rule) {
        for (Finding f : r.blocking()) if (f.rule().equals(rule)) return true;
        for (Finding f : r.warnings()) if (f.rule().equals(rule)) return true;
        return false;
    }

    private static boolean hasPath(GuideLayoutValidator.Result r, String path) {
        for (Finding f : r.blocking()) if (path.equals(f.fieldPath())) return true;
        for (Finding f : r.warnings()) if (path.equals(f.fieldPath())) return true;
        return false;
    }

    private static String rules(GuideLayoutValidator.Result r) {
        StringBuilder sb = new StringBuilder("阻塞=");
        r.blocking().forEach(f -> sb.append(f.rule()).append(" "));
        sb.append("| 警告=");
        r.warnings().forEach(f -> sb.append(f.rule()).append(" "));
        return sb.toString();
    }

    private static String paths(GuideLayoutValidator.Result r) {
        StringBuilder sb = new StringBuilder();
        r.blocking().forEach(f -> sb.append(f.fieldPath()).append(" "));
        r.warnings().forEach(f -> sb.append(f.fieldPath()).append(" "));
        return "路径=" + sb;
    }

    private static void expect(String name, boolean ok, String detail) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + name + (ok ? "" : "  ← " + detail));
        if (!ok) failures++;
    }
}
