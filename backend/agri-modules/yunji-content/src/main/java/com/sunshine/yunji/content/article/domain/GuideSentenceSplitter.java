package com.sunshine.yunji.content.article.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 句索引预切分（方案 §1.3「句索引预切分」）。
 *
 * <p>发布时按标点把每个元素的文本切成句子，重算 sentences[] 与 readingOrder，
 * 使<b>句子边界由服务端固化</b>——读者端只查表，不再自己判断断句。
 * 编辑器保存草稿时不做这件事（草稿允许运营按自己的意思断句），发布才固化。</p>
 *
 * <p>已知限制：重建 readingOrder 时按「元素首次出现的位置」展开，元素内句子连排。
 * 当前编辑器按块顺序组织，不会产生交错（e1-s1、e2-s1、e1-s2）的顺序，所以不影响；
 * 若以后支持多列并排 / 跨块阅读，需要改成「保留原 readingOrder 里每个句子的位置，只在元素内部展开」，
 * 并且**必须同时改前端**（useGuideEditor 的 rebuild() 会按块顺序无条件重算 readingOrder，
 * 只改这里的服务端逻辑会被前端覆盖掉）。</p>
 *
 * <p>规则：只按句末标点（。！？；…!?; 与换行）切；成对引号/括号内的标点不切；
 * 连续标点（？！、……）归前一句；切完只剩标点的片段并回前一句。
 * 幂等：已切好的文本再切一次结果不变。</p>
 */
public final class GuideSentenceSplitter {

    /** before/after 是句子数，split 是本次新增的句子数。 */
    public record Outcome(String layout, int before, int after) {
        public int split() { return Math.max(0, after - before); }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<Character> TERMINATORS = Set.of('。', '！', '？', '；', '…', '!', '?', ';', '\n');
    private static final Map<Character, Character> PAIRS = Map.of(
        '「', '」', '『', '』', '“', '”', '‘', '’', '（', '）', '(', ')', '《', '》', '〈', '〉', '【', '】');

    private GuideSentenceSplitter() {}

    public static Outcome split(String canonicalJson) {
        try {
            JsonNode root = JSON.readTree(canonicalJson);
            if (root == null || !root.isObject()) return new Outcome(canonicalJson, 0, 0);
            JsonNode sentencesNode = root.get("sentences");
            if (sentencesNode == null || !sentencesNode.isArray() || sentencesNode.isEmpty()) {
                return new Outcome(canonicalJson, 0, 0);
            }

            // 1. 按元素分组，保留原有句子先后
            Map<String, List<JsonNode>> byElement = new LinkedHashMap<>();
            for (JsonNode s : sentencesNode) {
                String elementId = s.path("elementId").asText("");
                byElement.computeIfAbsent(elementId, k -> new ArrayList<>()).add(s);
            }

            // 2. 逐元素重切，sid 集合全局唯一
            Set<String> usedIds = new HashSet<>();
            Map<String, List<String>> idsByElement = new LinkedHashMap<>();
            ArrayNode rebuilt = JSON.createArrayNode();
            int order = 0;
            int before = sentencesNode.size();
            for (var entry : byElement.entrySet()) {
                List<String> ids = new ArrayList<>();
                for (JsonNode s : entry.getValue()) {
                    String baseId = s.path("id").asText("");
                    for (String piece : splitText(s.path("text").asText(""))) {
                        String id = baseId.isEmpty() ? "s" + (usedIds.size() + 1) : baseId;
                        if (!usedIds.add(id)) {
                            int n = 2;
                            while (!usedIds.add(id = baseId + "_" + n)) n++;
                        }
                        ObjectNode node = JSON.createObjectNode();
                        node.put("id", id);
                        node.put("elementId", entry.getKey());
                        node.put("order", order++);
                        node.put("text", piece);
                        rebuilt.add(node);
                        ids.add(id);
                    }
                }
                idsByElement.put(entry.getKey(), ids);
            }
            ((ObjectNode) root).set("sentences", rebuilt);

            // 3. readingOrder：沿用原顺序里元素的出场次序，元素内按句子顺序展开
            List<String> orderIds = new ArrayList<>();
            Set<String> placed = new LinkedHashSet<>();
            JsonNode readingOrder = root.get("readingOrder");
            if (readingOrder != null && readingOrder.isArray()) {
                Map<String, String> sentenceElement = new LinkedHashMap<>();
                for (JsonNode s : sentencesNode) sentenceElement.put(s.path("id").asText(""), s.path("elementId").asText(""));
                for (JsonNode n : readingOrder) {
                    String sid = n.asText("");
                    String elementId = sentenceElement.get(sid);
                    if (elementId == null || !placed.add(elementId)) continue;
                    orderIds.addAll(idsByElement.getOrDefault(elementId, List.of()));
                }
            }
            for (var entry : idsByElement.entrySet()) {
                if (!placed.add(entry.getKey())) continue;
                orderIds.addAll(entry.getValue());
            }
            ArrayNode orderNode = JSON.createArrayNode();
            for (String id : orderIds) orderNode.add(id);
            ((ObjectNode) root).set("readingOrder", orderNode);

            String out = JSON.writeValueAsString(root);
            return new Outcome(out, before, rebuilt.size());
        } catch (Exception e) {
            return new Outcome(canonicalJson, 0, 0);
        }
    }

    /** 把一段文本按句末标点切开；引号括号内的标点不切。 */
    public static List<String> splitText(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        StringBuilder cur = new StringBuilder();
        Deque<Character> open = new ArrayDeque<>();
        char[] cs = text.toCharArray();
        for (int i = 0; i < cs.length; i++) {
            char c = cs[i];
            if (c == '\n') {
                flush(cur, out);
                continue;
            }
            cur.append(c);
            Character close = PAIRS.get(c);
            if (close != null && !isClose(c)) {
                open.push(close);
            } else if (!open.isEmpty() && open.peek() == c) {
                open.pop();
            } else if (open.isEmpty() && TERMINATORS.contains(c)) {
                // 连续标点（？！、……）与紧跟的右引号/右括号都归本句
                while (i + 1 < cs.length && (TERMINATORS.contains(cs[i + 1]) || isClose(cs[i + 1]))) cur.append(cs[++i]);
                flush(cur, out);
            }
        }
        flush(cur, out);
        return out;
    }

    private static void flush(StringBuilder cur, List<String> out) {
        String seg = cur.toString().strip();
        cur.setLength(0);
        if (seg.isEmpty()) return;
        if (onlyPunctuation(seg) && !out.isEmpty()) {
            out.set(out.size() - 1, out.get(out.size() - 1) + seg);
            return;
        }
        out.add(seg);
    }

    private static boolean isClose(char c) {
        return PAIRS.containsValue(c);
    }

    private static boolean onlyPunctuation(String seg) {
        for (char c : seg.toCharArray()) {
            if (Character.isWhitespace(c)) continue;
            if (TERMINATORS.contains(c) || PAIRS.containsKey(c) || isClose(c)) continue;
            // 逗号/顿号/冒号/点号这类不是句末标点，但独立成段时也应并回前一句
            if (".，,、：:·—-\"'".indexOf(c) >= 0) continue;
            return false;
        }
        return true;
    }
}
