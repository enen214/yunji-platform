import com.fasterxml.jackson.databind.JsonNode;
import com.sunshine.yunji.content.article.domain.GuideStyleCompiler;

import java.util.List;

/**
 * StylePlan 形状契约用例：不需要 Maven、不连库、不起 Spring。
 *
 * 守的是"编译产物形状变了但读取方没跟上"这类事故——它就发生过一次
 * （改成 styleTable/styleIndex 后，管理端属性面板仍读 styles，回显全空）。
 *
 * 形状是二选一的，两边都要覆盖：
 *   A. 默认（兼容形状）：planVersion=1，styles{sid:{...}}，没有 styleTable/styleIndex
 *   B. -Dyunji.guide.planMirror=false（去重形状）：planVersion=2，styleTable[] + styleIndex{}，没有 styles
 * 另外断言：两种形状下每句算出来的样式值完全一致（否则"切开关会改版面"就成了暗雷）。
 */
public class PlanShapeProbe {

    private static int failed = 0;
    private static int passed = 0;

    public static void main(String[] args) {
        String doc = document();

        // ---------- A. 默认：兼容形状 ----------
        JsonNode legacy = GuideStyleCompiler.compile(doc);
        check("默认 planVersion = 1", legacy.path("planVersion").asInt() == 1, String.valueOf(legacy.path("planVersion")));
        check("默认有 styles（4 句）", legacy.path("styles").isObject() && legacy.path("styles").size() == 4,
            "size=" + legacy.path("styles").size());
        check("默认没有 styleTable", !legacy.has("styleTable"), "has=" + legacy.has("styleTable"));
        check("默认没有 styleIndex", !legacy.has("styleIndex"), "has=" + legacy.has("styleIndex"));

        // ---------- B. 关镜像：去重形状 ----------
        System.setProperty("yunji.guide.planMirror", "false");
        JsonNode slim = GuideStyleCompiler.compile(doc);
        System.clearProperty("yunji.guide.planMirror");

        check("去重 planVersion = 2", slim.path("planVersion").asInt() == 2, String.valueOf(slim.path("planVersion")));
        check("去重没有 styles", !slim.has("styles"), "has=" + slim.has("styles"));
        check("styleTable 只有 2 份（3 块 2 种样式）", slim.path("styleTable").size() == 2,
            slim.path("styleTable").size() + " 份");
        JsonNode index = slim.path("styleIndex");
        check("styleIndex 覆盖 4 句", index.size() == 4, index.size() + " 条");
        check("s1 与 s2 同一份", index.path("s1").asInt() == index.path("s2").asInt(),
            index.path("s1") + " vs " + index.path("s2"));
        check("s3 与 s1 同份（e2 与 e1 同样式）", index.path("s3").asInt() == index.path("s1").asInt(),
            index.path("s3") + " vs " + index.path("s1"));
        check("s4 是另一份（e3 改过字号）", index.path("s4").asInt() != index.path("s1").asInt(),
            index.path("s4") + " vs " + index.path("s1"));

        // ---------- C. 两种形状算出的样式必须逐句相同 ----------
        boolean same = true;
        StringBuilder diff = new StringBuilder();
        for (String sid : new String[]{"s1", "s2", "s3", "s4"}) {
            JsonNode a = legacy.path("styles").path(sid);
            JsonNode b = slim.path("styleTable").path(index.path(sid).asInt());
            if (!a.equals(b)) {
                same = false;
                diff.append(sid).append(": ").append(a).append(" vs ").append(b).append("; ");
            }
        }
        check("两种形状逐句样式一致", same, diff.length() == 0 ? "" : diff.toString());

        // ---------- D. 体积 ----------
        check("去重形状更小", json(slim).length() < json(legacy).length(),
            json(slim).length() + " < " + json(legacy).length());

        // ---------- E. B7/B2/B5 新增档位：默认不落字段，设了才翻译 ----------
        String plain = document();
        JsonNode base = GuideStyleCompiler.compile(plain);
        JsonNode baseStyle = base.path("styles").path("s1");
        check("默认不加 fontFamily", !baseStyle.has("fontFamily"), baseStyle.toString());
        check("默认不加 textShadow/textStroke", !baseStyle.has("textShadow") && !baseStyle.has("textStroke"), baseStyle.toString());
        check("默认不加 textIndent", !baseStyle.has("textIndent"), baseStyle.toString());
        check("默认块没有 notice", !base.path("blocks").path(0).has("notice"), base.path("blocks").path(0).toString());
        check("默认块没有 box（全默认不输出新字段）", !base.path("blocks").path(0).has("box"), base.path("blocks").path(0).toString());

        String styled = document().replace("\"inlineStyle\":{\"fontSize\":20}",
            "\"inlineStyle\":{\"fontFamily\":\"kai\",\"textStroke\":2,\"textIndent\":1,\"noticeKind\":\"warn\"}");
        JsonNode plan2 = GuideStyleCompiler.compile(styled);
        JsonNode st = plan2.path("styles").path("s4");
        check("fontFamily=kai 翻译成 Kaiti 字体族", "\"Kaiti SC\",KaiTi,serif".equals(st.path("fontFamily").asText()), st.toString());
        check("textStroke=2 翻译成四方向 2px 描边",
            ("-2px 0 0 #FFFFFF,2px 0 0 #FFFFFF,0 -2px 0 #FFFFFF,0 2px 0 #FFFFFF").equals(st.path("textShadow").asText()), st.toString());
        check("textIndent=1 输出 1em", "1em".equals(st.path("textIndent").asText()), st.toString());
        JsonNode blk = plan2.path("blocks").path(2);
        check("notice.kind=warn", "warn".equals(blk.path("notice").path("kind").asText()), blk.toString());
        check("warn 默认底色 #FFF7E6", "#FFF7E6".equals(blk.path("box").path("bg").asText()), blk.toString());
        check("warn 左边框 #B5761A / 3px",
            "#B5761A".equals(blk.path("box").path("bar").asText()) && blk.path("box").path("barWidth").asInt() == 3, blk.toString());
        check("其它块不沾 notice", !plan2.path("blocks").path(0).has("notice"), plan2.path("blocks").path(0).toString());

        String both = document().replace("\"inlineStyle\":{\"fontSize\":20}",
            "\"inlineStyle\":{\"textStroke\":1,\"textShadow\":3}");
        JsonNode bothStyle = GuideStyleCompiler.compile(both).path("styles").path("s4");
        check("描边与阴影同设时描边优先",
            bothStyle.path("textShadow").asText().contains("1px 0 0 #FFFFFF"), bothStyle.toString());

        // ---------- F. B4 主题 / B2 列表 / B1 图片（本批契约） ----------
        // 期望值来自改动前 HEAD 的编译器（同一份 document()），用来钉死「存量逐字节不变」
        String legacyExpected = "{\"planVersion\":1,\"order\":[\"s1\",\"s3\",\"s4\",\"s2\"],"
            + "\"blocks\":[{\"id\":\"e1\",\"type\":\"text\",\"ml\":10.0,\"w\":80.0,\"mt\":0.0,\"z\":0,\"sids\":[\"s1\",\"s2\"]},"
            + "{\"id\":\"e2\",\"type\":\"text\",\"ml\":10.0,\"w\":80.0,\"mt\":0.0,\"z\":1,\"sids\":[\"s3\"]},"
            + "{\"id\":\"e3\",\"type\":\"text\",\"ml\":10.0,\"w\":80.0,\"mt\":0.0,\"z\":2,\"sids\":[\"s4\"]}],"
            + "\"styles\":{\"s1\":{\"fontSize\":16,\"color\":\"#333333\"},\"s2\":{\"fontSize\":16,\"color\":\"#333333\"},"
            + "\"s3\":{\"fontSize\":16,\"color\":\"#333333\"},\"s4\":{\"fontSize\":20,\"color\":\"#333333\"}}}";
        check("存量文档（无 themeId）重编译逐字节不变", json(legacy).equals(legacyExpected), json(legacy));

        String themed = document()
            .replace("\"schema\":\"guide-layout/1\"", "\"schema\":\"guide-layout/1\",\"themeId\":\"blue\"")
            .replace("\"inlineStyle\":{\"fontSize\":20}", "\"inlineStyle\":{\"color\":\"accent\",\"boxBg\":\"accentSoft\"}");
        JsonNode themedPlan = GuideStyleCompiler.compile(themed);
        check("token accent 解析成主题 hex", "#2F4E8C".equals(themedPlan.path("styles").path("s4").path("color").asText()),
            themedPlan.path("styles").path("s4").toString());
        check("token accentSoft 解析成块底色", "#E6ECF7".equals(themedPlan.path("blocks").path(2).path("box").path("bg").asText()),
            themedPlan.path("blocks").path(2).toString());

        String badToken = document().replace("\"inlineStyle\":{\"fontSize\":20}", "\"inlineStyle\":{\"color\":\"accentDark\"}");
        JsonNode badPlan = GuideStyleCompiler.compile(badToken);
        check("非法 token 被丢弃、不抛异常、不原样入 plan",
            !badPlan.path("styles").path("s4").has("color") && !json(badPlan).contains("accentDark"),
            badPlan.path("styles").path("s4").toString());

        // 回归：句子色历史上原样透传，CSS 命名色（white/transparent/rgba）不能被 token 逻辑吞掉，
        // 否则存量文档一重编译就掉色（这条是验收时自查发现的）。
        String namedColor = document().replace("\"inlineStyle\":{\"fontSize\":20}", "\"inlineStyle\":{\"color\":\"transparent\"}");
        JsonNode namedPlan = GuideStyleCompiler.compile(namedColor);
        check("CSS 命名色 transparent 原样透传，不被当非法 token 丢弃",
            "transparent".equals(namedPlan.path("styles").path("s4").path("color").asText()),
            namedPlan.path("styles").path("s4").toString());

        // 小写/下划线/带数字的 token 拼错同样要丢：不能只靠「含大写」判定（accentdark 会漏成无效 CSS）
        StringBuilder leaks = new StringBuilder();
        for (String typo : List.of("accentdark", "accent_dark", "muted2", "textColor")) {
            JsonNode p = GuideStyleCompiler.compile(document().replace("\"inlineStyle\":{\"fontSize\":20}",
                "\"inlineStyle\":{\"color\":\"" + typo + "\"}"));
            if (p.path("styles").path("s4").has("color")) leaks.append(typo).append(' ');
        }
        check("小写/下划线拼错的 token 也被丢弃", leaks.length() == 0, leaks.length() == 0 ? "accentdark/accent_dark/muted2/textColor 均已丢弃" : "漏了：" + leaks);
        JsonNode redPlan = GuideStyleCompiler.compile(document().replace("\"inlineStyle\":{\"fontSize\":20}", "\"inlineStyle\":{\"color\":\"red\"}"));
        check("CSS 命名色 red 原样透传", "red".equals(redPlan.path("styles").path("s4").path("color").asText()),
            redPlan.path("styles").path("s4").toString());

        String bullets = document().replace("\"inlineStyle\":{\"fontSize\":20}", "\"inlineStyle\":{\"listKind\":\"bullet\"}");
        check("listKind=bullet → list:\"bullet\"",
            "bullet".equals(GuideStyleCompiler.compile(bullets).path("styles").path("s4").path("list").asText()),
            GuideStyleCompiler.compile(bullets).path("styles").path("s4").toString());

        String numbered = document().replace("\"inlineStyle\":{\"fontSize\":20}",
            "\"inlineStyle\":{\"listKind\":\"number\",\"listLevel\":2}");
        JsonNode numberedStyle = GuideStyleCompiler.compile(numbered).path("styles").path("s4");
        check("listKind=number → list:\"number\"", "number".equals(numberedStyle.path("list").asText()), numberedStyle.toString());
        check("listLevel=2 输出数字 2", numberedStyle.path("listLevel").asInt() == 2, numberedStyle.toString());
        check("list 缺省不落字段", !baseStyle.has("list") && !baseStyle.has("listLevel"), baseStyle.toString());

        String imgDoc = "{\"schema\":\"guide-layout/1\",\"elements\":[{\"id\":\"i1\",\"type\":\"image\",\"role\":\"body\","
            + "\"childIndex\":0,\"zOrder\":0,\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"hStrategy\":\"CONTENT\","
            + "\"imageUrl\":\"https://cdn.example.com/a.png\",\"inlineStyle\":{},\"styleRefIds\":[]}],"
            + "\"sentences\":[{\"id\":\"s1\",\"elementId\":\"i1\",\"order\":0,\"text\":\"图。\"}],\"styles\":{},\"readingOrder\":[]}";
        JsonNode imgPlain = GuideStyleCompiler.compile(imgDoc);
        check("默认图片没有 imgBox", !imgPlain.path("blocks").path(0).has("imgBox"), imgPlain.path("blocks").path(0).toString());
        check("默认 img 仍是字符串", imgPlain.path("blocks").path(0).path("img").isTextual(), imgPlain.path("blocks").path(0).toString());

        JsonNode imgRatio = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}", "\"inlineStyle\":{\"imgRatio\":\"4:3\"}"));
        JsonNode ratioBox = imgRatio.path("blocks").path(0).path("imgBox");
        check("只设比例、填充方式仍是宽度自适应 → 不裁（不输出 imgBox）",
            !imgRatio.path("blocks").path(0).has("imgBox"),
            imgRatio.path("blocks").path(0).toString());

        JsonNode imgCrop = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}", "\"inlineStyle\":{\"imgFit\":\"aspectFill\",\"imgRatio\":\"4:3\"}"));
        JsonNode cropBox = imgCrop.path("blocks").path(0).path("imgBox");
        check("aspectFill + 4:3 → imgBox 带比例",
            "aspectFill".equals(cropBox.path("fit").asText()) && "4:3".equals(cropBox.path("ratio").asText()),
            imgCrop.path("blocks").path(0).toString());
        check("有 imgBox 时 img 仍是字符串", imgCrop.path("blocks").path(0).path("img").isTextual(),
            imgCrop.path("blocks").path(0).toString());

        JsonNode imgFill = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}", "\"inlineStyle\":{\"imgFit\":\"aspectFill\"}"));
        JsonNode fillBox = imgFill.path("blocks").path(0).path("imgBox");
        check("imgFit=aspectFill 没给比例 → 默认 1:1（不留选了没反应的中间态）",
            "aspectFill".equals(fillBox.path("fit").asText()) && "1:1".equals(fillBox.path("ratio").asText()), imgFill.path("blocks").path(0).toString());

        // ---------- G. B3 分栏 / B1 圆形头像（本批契约） ----------
        String twoCol = "{\"schema\":\"guide-layout/1\",\"elements\":["
            + "{\"id\":\"e1\",\"type\":\"text\",\"role\":\"body\",\"childIndex\":0,\"zOrder\":0,"
            + "\"rect\":{\"x\":0.04,\"y\":0,\"w\":0.46},\"hStrategy\":\"CONTENT\",\"inlineStyle\":{\"colGroup\":\"g1\",\"colOrder\":0},\"styleRefIds\":[]},"
            + "{\"id\":\"e2\",\"type\":\"text\",\"role\":\"body\",\"childIndex\":1,\"zOrder\":0,"
            + "\"rect\":{\"x\":0.5,\"y\":0,\"w\":0.46},\"hStrategy\":\"CONTENT\",\"inlineStyle\":{\"colGroup\":\"g1\",\"colOrder\":1},\"styleRefIds\":[]}],"
            + "\"sentences\":[{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"左。\"},"
            + "{\"id\":\"s2\",\"elementId\":\"e2\",\"order\":0,\"text\":\"右。\"}],\"styles\":{},\"readingOrder\":[\"s1\",\"s2\"]}";
        JsonNode colPlan = GuideStyleCompiler.compile(twoCol);
        JsonNode col0 = colPlan.path("blocks").path(0);
        JsonNode col1 = colPlan.path("blocks").path(1);
        check("连续同 colGroup → 两块都带 rowId/cols=2",
            "g1".equals(col0.path("rowId").asText()) && "g1".equals(col1.path("rowId").asText())
                && col0.path("cols").asInt() == 2 && col1.path("cols").asInt() == 2,
            col0 + " | " + col1);
        check("分栏块按 colOrder 输出 col=0/1", col0.path("col").asInt() == 0 && col1.path("col").asInt() == 1,
            col0.path("col") + " / " + col1.path("col"));
        check("colGroup/colOrder 本身不入 plan", !json(colPlan).contains("colGroup") && !json(colPlan).contains("colOrder"), json(colPlan));

        String loneCol = twoCol.replace("\"colGroup\":\"g1\",\"colOrder\":1", "\"colGroup\":\"g2\"");
        JsonNode lonePlan = GuideStyleCompiler.compile(loneCol);
        check("孤块 colGroup → plan 一个字不多",
            !lonePlan.path("blocks").path(1).has("rowId") && !lonePlan.path("blocks").path(0).has("rowId")
                && !json(lonePlan).contains("cols"),
            lonePlan.path("blocks").path(1).toString());
        check("没有 colGroup 时存量 plan 不出现 rowId", !json(legacy).contains("rowId"), json(legacy));

        JsonNode circle = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}", "\"inlineStyle\":{\"imgShape\":\"circle\"}"));
        JsonNode circleBox = circle.path("blocks").path(0).path("imgBox");
        check("imgShape=circle → imgBox{aspectFill,1:1,circle}",
            "aspectFill".equals(circleBox.path("fit").asText()) && "1:1".equals(circleBox.path("ratio").asText())
                && "circle".equals(circleBox.path("shape").asText()),
            circle.path("blocks").path(0).toString());
        JsonNode circleIgnored = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}",
            "\"inlineStyle\":{\"imgShape\":\"circle\",\"imgFit\":\"width\",\"imgRatio\":\"4:3\"}"));
        JsonNode circleIgnoredBox = circleIgnored.path("blocks").path(0).path("imgBox");
        check("圆形头像忽略 imgFit/imgRatio（永远 1:1 圆形）",
            "circle".equals(circleIgnoredBox.path("shape").asText()) && "1:1".equals(circleIgnoredBox.path("ratio").asText()),
            circleIgnored.path("blocks").path(0).toString());
        JsonNode square = GuideStyleCompiler.compile(imgDoc.replace("\"inlineStyle\":{}", "\"inlineStyle\":{\"imgShape\":\"none\"}"));
        check("imgShape=none → 不输出 shape", !square.path("blocks").path(0).path("imgBox").has("shape"),
            square.path("blocks").path(0).toString());

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) System.exit(1);
    }

    /** 3 块 4 句：e1/e2 同样式，e3 的 inlineStyle 改过字号。 */
    private static String document() {
        String e1 = "{\"id\":\"e1\",\"type\":\"text\",\"role\":\"body\",\"childIndex\":0,\"zOrder\":0,"
            + "\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"styleRefIds\":[\"st_b\"],\"inlineStyle\":{}}";
        String e2 = "{\"id\":\"e2\",\"type\":\"text\",\"role\":\"body\",\"childIndex\":1,\"zOrder\":1,"
            + "\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"styleRefIds\":[\"st_b\"],\"inlineStyle\":{}}";
        String e3 = "{\"id\":\"e3\",\"type\":\"text\",\"role\":\"body\",\"childIndex\":2,\"zOrder\":2,"
            + "\"rect\":{\"x\":0.1,\"y\":0,\"w\":0.8},\"styleRefIds\":[\"st_b\"],\"inlineStyle\":{\"fontSize\":20}}";
        String sentences = "{\"id\":\"s1\",\"elementId\":\"e1\",\"order\":0,\"text\":\"A。\"},"
            + "{\"id\":\"s2\",\"elementId\":\"e1\",\"order\":1,\"text\":\"B。\"},"
            + "{\"id\":\"s3\",\"elementId\":\"e2\",\"order\":0,\"text\":\"C。\"},"
            + "{\"id\":\"s4\",\"elementId\":\"e3\",\"order\":0,\"text\":\"D。\"}";
        return "{\"schema\":\"guide-layout/1\",\"elements\":[" + e1 + "," + e2 + "," + e3 + "],"
            + "\"sentences\":[" + sentences + "],"
            + "\"styles\":{\"st_b\":{\"fontSize\":16,\"color\":\"#333333\"}},\"readingOrder\":[]}";
    }

    private static String json(JsonNode node) {
        return node.toString();
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            System.out.println("PASS  " + name + (detail.isEmpty() ? "" : "  [" + detail + "]"));
        } else {
            failed++;
            System.out.println("FAIL  " + name + (detail.isEmpty() ? "" : "  [" + detail + "]"));
        }
    }
}
