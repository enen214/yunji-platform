import com.fasterxml.jackson.databind.JsonNode;
import com.sunshine.yunji.content.article.domain.GuideStyleCompiler;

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
