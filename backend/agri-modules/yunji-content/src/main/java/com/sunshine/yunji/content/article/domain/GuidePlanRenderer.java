package com.sunshine.yunji.content.article.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 把编译产物 StylePlan 画成一张长图（B6 导出）。
 *
 * <p>换算口径与线上两端一致，不在这里发明第二套：</p>
 * <ul>
 *   <li>逻辑宽度固定 375，scale=2 → 画布 750px；字号、圆角、内边距、描边宽一律 × scale。</li>
 *   <li>块水平位置 left = ml% × 375，块宽 = w% × 375。</li>
 *   <li>块垂直位置 y 累加：每块先加 mt% × 375（mt 是「与上一块的上间距」，百分比按宽度算）。</li>
 *   <li>有 aspect 时块高 = 块宽 ÷ aspect，忽略内容高度。</li>
 * </ul>
 *
 * <p>已知不画的东西（Java2D 上没有等价实现，硬凑会难看）：box.shadow 卡片阴影、textShadow 文字阴影。</p>
 */
public final class GuidePlanRenderer {

    /** 逻辑画布宽度：编辑器画布与读者端同宽。 */
    private static final int LOGICAL_WIDTH = 375;
    /** 画布上下留白（逻辑像素，绘制时 × scale）。 */
    private static final int EDGE_PAD = 16;
    private static final double DEFAULT_LINE_HEIGHT = 1.6;
    private static final double DEFAULT_FONT_SIZE = 16;
    private static final Color DEFAULT_TEXT = new Color(0x1F, 0x3A, 0x2E);
    private static final Color IMAGE_FAIL_BG = new Color(0xEE, 0xF1, 0xF0);
    private static final Color IMAGE_FAIL_TEXT = new Color(0x8A, 0x99, 0x95);
    /** 图片下载失败且没有 imgBox 时的兜底比例（宽高比 4:3）。 */
    private static final double FALLBACK_IMG_RATIO = 4d / 3d;
    private static final Duration IMAGE_TIMEOUT = Duration.ofSeconds(5);
    private static final String IMAGE_FAIL_LABEL = "图片加载失败";

    private static final String KIND_TEXT = "text";
    private static final String KIND_IMAGE = "image";
    private static final String KIND_SHAPE = "shape";

    private GuidePlanRenderer() {}

    /**
     * @param plan         GuideStyleCompiler 的产物（两种形状都认：styles 或 styleTable + styleIndex）
     * @param sentenceText sid → 句子文本
     * @param scale        逻辑像素 → 画布像素的倍数（导出接口限 1~3，缺省 2）
     */
    public static BufferedImage render(JsonNode plan, Map<String, String> sentenceText, double scale) {
        double s = scale <= 0 ? 2 : scale;
        Ctx ctx = new Ctx(plan == null ? JsonNodeFactory.instance.objectNode() : plan,
            sentenceText == null ? Map.of() : sentenceText, s);
        try {
            List<Placed> placed = new ArrayList<>();
            double y = 0;
            List<JsonNode> blocks = new ArrayList<>();
            for (JsonNode block : ctx.plan.path("blocks")) blocks.add(block);
            for (int i = 0; i < blocks.size(); ) {
                String rowId = blocks.get(i).path("rowId").asText("");
                int end = i;
                if (!rowId.isEmpty()) {
                    while (end < blocks.size() && rowId.equals(blocks.get(end).path("rowId").asText(""))) end++;
                }
                if (!rowId.isEmpty() && end - i >= 2) {
                    // B3 分栏：行内成员并排合成，行高取成员最大高度
                    y = placeRow(ctx, blocks.subList(i, end), y, placed);
                    i = end;
                } else {
                    JsonNode block = blocks.get(i);
                    Placed p = place(ctx, block, y + pct(block, "mt", 0) / 100d * LOGICAL_WIDTH * ctx.scale);
                    placed.add(p);
                    y = p.top + p.height;
                    i++;
                }
            }
            int width = (int) Math.round(LOGICAL_WIDTH * s);
            // 最小高度取画布宽度：默认 scale=2 时就是 375 × 2 = 750，保证最短也是一张正方形
            int height = (int) Math.ceil(Math.max(y + 2 * EDGE_PAD * s, width));
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, width, height);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.translate(0, EDGE_PAD * s);
                for (Placed p : placed) draw(g, ctx, p);
            } finally {
                g.dispose();
            }
            return image;
        } finally {
            ctx.dispose();
        }
    }

    /* ------------------------------ 布局 ------------------------------ */

    private static Placed place(Ctx ctx, JsonNode block, double top) {
        return place(ctx, block, top, -1, -1);
    }

    /** @param leftOverride 行内成员的绝对 left；&lt; 0 表示按 ml 自己算。@param widthOverride 同理。 */
    private static Placed place(Ctx ctx, JsonNode block, double top, double leftOverride, double widthOverride) {
        double s = ctx.scale;
        Placed p = new Placed();
        p.block = block;
        p.scale = s;
        double naturalWidth = pct(block, "w", 100) / 100d * LOGICAL_WIDTH * s;
        p.width = widthOverride > 0 ? widthOverride : naturalWidth;
        p.left = leftOverride >= 0 ? leftOverride : pct(block, "ml", 0) / 100d * LOGICAL_WIDTH * s;
        p.top = top;
        JsonNode box = block.path("box");
        p.radius = box.path("radius").asDouble(0) * s;
        p.pad = box.path("pad").asDouble(0) * s;
        p.borderWidth = box.path("borderWidth").asDouble(0) * s;
        p.borderColor = parseColor(box.path("borderColor").asText(""), new Color(0xE6, 0xEE, 0xE9));
        p.bg = parseColor(box.path("bg").asText(""), null);
        p.bar = parseColor(box.path("bar").asText(""), null);
        p.barWidth = box.path("barWidth").asDouble(0) * s;
        p.opacity = box.hasNonNull("opacity") ? clamp(box.path("opacity").asDouble(1), 0.2, 1) : 1;

        if (block.hasNonNull("img")) {
            p.kind = KIND_IMAGE;
            p.image = ctx.image(block.path("img").asText(""));
            p.circle = "circle".equals(block.path("imgBox").path("shape").asText(""));
            double ratio = ratioOf(block.path("imgBox").path("ratio").asText(""));
            if (ratio > 0) p.height = p.width / ratio;
            else if (p.image != null) p.height = p.width * p.image.getHeight() / (double) Math.max(1, p.image.getWidth());
            else p.height = p.width / FALLBACK_IMG_RATIO;
        } else if (block.hasNonNull("shape")) {
            p.kind = KIND_SHAPE;
            p.shape = block.path("shape");
            // plan 不出高度：除 divider 外一律按正方形盒子画，divider 只是一条 2×scale 高的横线
            String kind = p.shape.path("kind").asText("rect");
            p.height = "divider".equals(kind) ? 2 * s : p.width;
        } else {
            p.kind = KIND_TEXT;
            layoutText(ctx, p);
        }

        double aspect = block.path("aspect").asDouble(0);
        if (aspect > 0) p.height = p.width / aspect;
        return p;
    }

    /**
     * B3 分栏：一行成员按 col 从左到右合成到主画布，行高取成员最大高度。
     * <p>行内每块沿用各自 ml 作为 left（编辑器里右侧块的 x 本来就在 50% 附近）；
     * w 之和超过 100 时才把 w 等比缩到 100；万一手填坐标仍会重叠/出界，
     * 再按「上一块右边界」右移 / 收紧宽度——宁可窄一点也不许重叠、不许被裁。</p>
     */
    private static double placeRow(Ctx ctx, List<JsonNode> members, double cursor, List<Placed> out) {
        List<JsonNode> sorted = new ArrayList<>(members);
        sorted.sort(Comparator.comparingInt(m -> m.path("col").asInt(0)));
        double canvasWidth = LOGICAL_WIDTH * ctx.scale;
        double widthSum = 0;
        for (JsonNode m : sorted) widthSum += pct(m, "w", 100) / 100d * canvasWidth;
        double factor = widthSum > canvasWidth ? canvasWidth / widthSum : 1;
        // 行内各块的 mt 统一取首块的 mt（与编辑器 flex 行容器一致）
        double rowTop = cursor + pct(sorted.get(0), "mt", 0) / 100d * canvasWidth;
        double bottom = rowTop;
        double prevRight = -1;
        for (JsonNode block : sorted) {
            double left = pct(block, "ml", 0) / 100d * canvasWidth;
            double width = pct(block, "w", 100) / 100d * canvasWidth * factor;
            if (prevRight >= 0 && left < prevRight) left = prevRight;
            if (left + width > canvasWidth) width = Math.max(1, canvasWidth - left);
            if (left + width > canvasWidth) left = Math.max(0, canvasWidth - width);
            Placed p = place(ctx, block, rowTop, left, width);
            out.add(p);
            prevRight = left + width;
            bottom = Math.max(bottom, p.top + p.height);
        }
        return bottom;
    }

    /** 逐句排版：前缀、缩进、折行、行高都在这里定死，绘制阶段只按行画。 */
    private static void layoutText(Ctx ctx, Placed p) {
        double s = ctx.scale;
        double contentLeft = p.left + p.pad + p.borderWidth;
        double contentWidth = Math.max(1, p.width - 2 * (p.pad + p.borderWidth));
        double y = p.top + p.pad + p.borderWidth;
        int counter = 0;
        for (JsonNode sidNode : p.block.path("sids")) {
            String sid = sidNode.asText("");
            JsonNode style = styleOf(ctx.plan, sid);
            String list = style.path("list").asText("");
            String prefix;
            if ("number".equals(list)) prefix = (++counter) + ". ";
            else if ("bullet".equals(list)) prefix = "• ";
            else { counter = 0; prefix = ""; }

            double fontSize = (style.hasNonNull("fontSize") ? style.path("fontSize").asDouble(DEFAULT_FONT_SIZE) : DEFAULT_FONT_SIZE) * s;
            double lineHeight = style.hasNonNull("lineHeight") ? style.path("lineHeight").asDouble(DEFAULT_LINE_HEIGHT) : DEFAULT_LINE_HEIGHT;
            double linePx = lineHeight * fontSize;
            boolean bold = style.path("fontWeight").asDouble(400) >= 600;
            Font font = resolveFont(style.path("fontFamily").asText(""), (float) fontSize, bold);
            FontMetrics fm = ctx.metrics(font);
            Color color = parseColor(style.path("color").asText(""), DEFAULT_TEXT);
            double listIndent = clamp(style.path("listLevel").asDouble(0), 0, 2) * 16 * s;
            double firstIndent = emOf(style.path("textIndent").asText("")) * fontSize;
            String align = style.path("textAlign").asText("left");

            double baseX = contentLeft + listIndent;
            double avail = Math.max(1, contentWidth - listIndent);
            // 列表项折行要悬挂缩进：续行从序号后面起算，跟正文左边缘对齐，
            // 否则「2. …」的第二行会顶到序号列，读起来像另起一段。
            double prefixWidth = prefix.isEmpty() ? 0 : fm.stringWidth(prefix);
            List<String> wrapped = wrap(prefix + ctx.text.getOrDefault(sid, ""), fm, firstIndent, prefixWidth, avail);
            for (int i = 0; i < wrapped.size(); i++) {
                String lineText = wrapped.get(i);
                double lineWidth = fm.stringWidth(lineText);
                double x;
                if ("center".equals(align)) x = baseX + (avail - lineWidth) / 2;
                else if ("right".equals(align)) x = baseX + avail - lineWidth;
                else x = baseX + (i == 0 ? firstIndent : prefixWidth); // justify 按 left 处理
                double ascent = fm.getAscent();
                double descent = fm.getDescent();
                Line line = new Line();
                line.text = lineText;
                line.font = font;
                line.color = color;
                line.x = x;
                line.baseline = y + (linePx - (ascent + descent)) / 2 + ascent;
                p.lines.add(line);
                y += linePx;
            }
        }
        p.height = y - p.top + p.pad + p.borderWidth;
    }

    /**
     * 折行：中文逐字、英文按单词，任何一行都不超出版心宽度。
     * 单个词比整行还宽时逐字硬拆，避免横向溢出。
     *
     * @param firstIndent 首行缩进（textIndent）
     * @param contIndent  续行缩进（列表项的悬挂缩进；非列表项传 0）
     *
     * <p>行首禁则：中文标点不能落在行首（「）」单独一行这种最扎眼）。
     * 处理方式是「追い出し」——把上一行最后一个字一起拉到下一行，
     * 而不是让标点把行撑宽。</p>
     */
    private static List<String> wrap(String text, FontMetrics fm, double firstIndent, double contIndent, double avail) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }
        String[] paragraphs = text.split("\n", -1);
        for (int pi = 0; pi < paragraphs.length; pi++) {
            double limit = Math.max(1, avail - (pi == 0 ? firstIndent : contIndent));
            StringBuilder current = new StringBuilder();
            double currentWidth = 0;
            for (String token : tokenize(paragraphs[pi])) {
                double tokenWidth = fm.stringWidth(token);
                if (current.length() > 0 && currentWidth + tokenWidth > limit) {
                    if (noLineStart(token) && current.length() > 1) {
                        // 行首禁则：把本行最后一个字拉到下一行，和标点一起成行
                        char last = current.charAt(current.length() - 1);
                        current.deleteCharAt(current.length() - 1);
                        double lastWidth = fm.charWidth(last);
                        lines.add(current.toString());
                        current.setLength(0);
                        current.append(last).append(token);
                        currentWidth = lastWidth + tokenWidth;
                        limit = Math.max(1, avail - contIndent);
                        continue;
                    }
                    lines.add(current.toString());
                    current.setLength(0);
                    currentWidth = 0;
                    limit = Math.max(1, avail - contIndent);
                }
                if (tokenWidth > limit && current.length() == 0) {
                    StringBuilder piece = new StringBuilder();
                    double pieceWidth = 0;
                    for (int i = 0; i < token.length(); i++) {
                        char c = token.charAt(i);
                        double charWidth = fm.charWidth(c);
                        if (piece.length() > 0 && pieceWidth + charWidth > limit) {
                            lines.add(piece.toString());
                            piece.setLength(0);
                            pieceWidth = 0;
                            limit = Math.max(1, avail - contIndent);
                        }
                        piece.append(c);
                        pieceWidth += charWidth;
                    }
                    current.append(piece);
                    currentWidth += pieceWidth;
                    continue;
                }
                current.append(token);
                currentWidth += tokenWidth;
            }
            lines.add(current.toString());
        }
        return lines;
    }

    /** 中文行首禁则字符：这些不能出现在行首（），。、；：？！》」』】等）。 */
    private static boolean noLineStart(String token) {
        if (token.length() != 1) return false;
        return NO_LINE_START.indexOf(token.charAt(0)) >= 0;
    }

    private static final String NO_LINE_START = "、。，．,；;：:？！?!）)］]｝}」』〉》】”’%…—～·";

    /** 中文（含全角标点）逐字成词，其余按空白分词。 */
    private static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x2E80) {
                flush(word, tokens);
                if (pendingSpace) { tokens.add(" "); pendingSpace = false; }
                tokens.add(String.valueOf(c));
            } else if (Character.isWhitespace(c)) {
                flush(word, tokens);
                pendingSpace = true;
            } else {
                if (pendingSpace) { flush(word, tokens); tokens.add(" "); pendingSpace = false; }
                word.append(c);
            }
        }
        flush(word, tokens);
        return tokens;
    }

    private static void flush(StringBuilder word, List<String> tokens) {
        if (word.length() == 0) return;
        tokens.add(word.toString());
        word.setLength(0);
    }

    /* ------------------------------ 绘制 ------------------------------ */

    private static void draw(Graphics2D g, Ctx ctx, Placed p) {
        boolean translucent = p.opacity < 0.999;
        if (translucent) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) p.opacity));
        try {
            if (KIND_IMAGE.equals(p.kind)) drawImage(g, p);
            else if (KIND_SHAPE.equals(p.kind)) drawShape(g, p);
            else drawTextBlock(g, p);
        } finally {
            if (translucent) g.setComposite(AlphaComposite.SrcOver);
        }
    }

    private static void drawTextBlock(Graphics2D g, Placed p) {
        RoundRectangle2D shape = new RoundRectangle2D.Double(p.left, p.top, p.width, p.height,
            p.radius * 2, p.radius * 2);
        if (p.bg != null) {
            g.setColor(p.bg);
            g.fill(shape);
        }
        if (p.bar != null && p.barWidth > 0) {
            java.awt.Shape old = g.getClip();
            if (p.radius > 0) g.setClip(shape);
            g.setColor(p.bar);
            g.fillRect((int) Math.round(p.left), (int) Math.round(p.top), (int) Math.round(p.barWidth), (int) Math.round(p.height));
            g.setClip(old);
        }
        if (p.borderWidth > 0) {
            g.setColor(p.borderColor);
            g.setStroke(new BasicStroke((float) p.borderWidth));
            g.draw(new RoundRectangle2D.Double(p.left + p.borderWidth / 2, p.top + p.borderWidth / 2,
                p.width - p.borderWidth, p.height - p.borderWidth, p.radius * 2, p.radius * 2));
        }
        for (Line line : p.lines) {
            g.setFont(line.font);
            g.setColor(line.color);
            g.drawString(line.text, (float) line.x, (float) line.baseline);
        }
    }

    private static void drawImage(Graphics2D g, Placed p) {
        java.awt.Shape old = g.getClip();
        // B1 圆形头像：圆形裁切优先于圆角；其余一律裁到块框内，
        // 否则 aspectFill 的 cover 绘制会比块宽多出来一截，分栏时会压到隔壁那一栏
        if (p.circle) g.setClip(new Ellipse2D.Double(p.left, p.top, p.width, p.height));
        else if (p.radius > 0) g.setClip(new RoundRectangle2D.Double(p.left, p.top, p.width, p.height, p.radius * 2, p.radius * 2));
        else g.setClip(new Rectangle2D.Double(p.left, p.top, p.width, p.height));
        try {
            if (p.image == null) {
                g.setColor(IMAGE_FAIL_BG);
                g.fillRect((int) Math.round(p.left), (int) Math.round(p.top), (int) Math.round(p.width), (int) Math.round(p.height));
                g.setColor(IMAGE_FAIL_TEXT);
                g.setFont(resolveFont("", (float) Math.max(10, 13 * p.scale), false));
                FontMetrics fm = g.getFontMetrics();
                double textWidth = fm.stringWidth(IMAGE_FAIL_LABEL);
                g.drawString(IMAGE_FAIL_LABEL, (float) (p.left + (p.width - textWidth) / 2),
                    (float) (p.top + p.height / 2 + fm.getAscent() / 2));
                return;
            }
            // cover：按较大的一边缩放后居中裁剪
            double factor = Math.max(p.width / p.image.getWidth(), p.height / p.image.getHeight());
            double drawWidth = p.image.getWidth() * factor;
            double drawHeight = p.image.getHeight() * factor;
            g.drawImage(p.image, (int) Math.round(p.left + (p.width - drawWidth) / 2),
                (int) Math.round(p.top + (p.height - drawHeight) / 2),
                (int) Math.round(drawWidth), (int) Math.round(drawHeight), null);
        } finally {
            g.setClip(old);
        }
    }

    private static void drawShape(Graphics2D g, Placed p) {
        String kind = p.shape.path("kind").asText("rect");
        Color fill = parseColor(p.shape.path("fill").asText(""), new Color(0xE8, 0xF1, 0xEC));
        Color stroke = parseColor(p.shape.path("stroke").asText(""), null);
        double strokeWidth = p.shape.path("strokeWidth").asDouble(1) * p.scale;
        int left = (int) Math.round(p.left);
        int top = (int) Math.round(p.top);
        int width = (int) Math.round(p.width);
        int height = (int) Math.round(p.height);
        switch (kind) {
            case "circle" -> {
                g.setColor(fill);
                g.fillOval(left, top, width, height);
                if (stroke != null && strokeWidth > 0) {
                    g.setColor(stroke);
                    g.setStroke(new BasicStroke((float) strokeWidth));
                    g.drawOval(left, top, width, height);
                }
            }
            case "line" -> {
                g.setColor(stroke != null ? stroke : fill);
                g.fillRect(left + width / 2 - Math.max(1, (int) Math.round(2 * p.scale)) / 2, top,
                    Math.max(1, (int) Math.round(2 * p.scale)), height);
            }
            case "triangle" -> {
                Polygon polygon = new Polygon(
                    new int[]{left, left + width, left + width / 2},
                    new int[]{top + height, top + height, top}, 3);
                g.setColor(fill);
                g.fillPolygon(polygon);
                if (stroke != null && strokeWidth > 0) {
                    g.setColor(stroke);
                    g.setStroke(new BasicStroke((float) strokeWidth));
                    g.drawPolygon(polygon);
                }
            }
            case "arrow" -> {
                Polygon polygon = new Polygon(
                    new int[]{left, left, left + width},
                    new int[]{top, top + height, top + height / 2}, 3);
                g.setColor(fill);
                g.fillPolygon(polygon);
                if (stroke != null && strokeWidth > 0) {
                    g.setColor(stroke);
                    g.setStroke(new BasicStroke((float) strokeWidth));
                    g.drawPolygon(polygon);
                }
            }
            case "divider" -> {
                g.setColor(fill);
                g.fillRect(left, top, width, Math.max(1, (int) Math.round(2 * p.scale)));
            }
            default -> {
                g.setColor(fill);
                g.fillRect(left, top, width, height);
                if (stroke != null && strokeWidth > 0) {
                    g.setColor(stroke);
                    g.setStroke(new BasicStroke((float) strokeWidth));
                    g.drawRect(left, top, width, height);
                }
            }
        }
    }

    /* ------------------------------ 取值 ------------------------------ */

    /** plan 两种形状都认：styles{sid} 或 styleTable[] + styleIndex{sid}。 */
    private static JsonNode styleOf(JsonNode plan, String sid) {
        JsonNode styles = plan.path("styles");
        if (styles.isObject() && styles.has(sid)) return styles.get(sid);
        JsonNode index = plan.path("styleIndex");
        JsonNode table = plan.path("styleTable");
        if (index.isObject() && index.has(sid) && table.isArray()) {
            int i = index.get(sid).asInt(-1);
            if (i >= 0 && i < table.size()) return table.get(i);
        }
        return JsonNodeFactory.instance.objectNode();
    }

    private static double pct(JsonNode node, String field, double fallback) {
        JsonNode v = node.path(field);
        return v.isNumber() ? v.asDouble() : fallback;
    }

    private static double clamp(double v, double min, double max) { return Math.min(max, Math.max(min, v)); }

    /** "4:3" → 4/3；不合法返回 0。 */
    private static double ratioOf(String ratio) {
        if (ratio == null) return 0;
        int idx = ratio.indexOf(':');
        if (idx <= 0 || idx == ratio.length() - 1) return 0;
        try {
            double w = Double.parseDouble(ratio.substring(0, idx).trim());
            double h = Double.parseDouble(ratio.substring(idx + 1).trim());
            return w > 0 && h > 0 ? w / h : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** "1em"/"2em" → 1/2；其它写法返回 0。 */
    private static double emOf(String indent) {
        if (indent == null) return 0;
        String t = indent.trim().toLowerCase(Locale.ROOT);
        if (!t.endsWith("em")) return 0;
        try {
            return Math.max(0, Double.parseDouble(t.substring(0, t.length() - 2).trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Color parseColor(String raw, Color fallback) {
        if (raw == null) return fallback;
        String text = raw.trim();
        if (text.isEmpty()) return fallback;
        if (text.startsWith("#")) {
            String hex = text.substring(1);
            try {
                if (hex.length() == 3) {
                    StringBuilder expanded = new StringBuilder();
                    for (int i = 0; i < 3; i++) expanded.append(hex.charAt(i)).append(hex.charAt(i));
                    hex = expanded.toString();
                }
                if (hex.length() == 6) return new Color(Integer.parseInt(hex, 16));
                if (hex.length() == 8) {
                    return new Color(Integer.parseInt(hex.substring(0, 2), 16), Integer.parseInt(hex.substring(2, 4), 16),
                        Integer.parseInt(hex.substring(4, 6), 16), Integer.parseInt(hex.substring(6, 8), 16));
                }
            } catch (NumberFormatException e) {
                return fallback;
            }
            return fallback;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.startsWith("rgb")) {
            int open = lower.indexOf('(');
            int close = lower.lastIndexOf(')');
            if (open > 0 && close > open) {
                String[] parts = lower.substring(open + 1, close).split(",");
                try {
                    int r = clampInt(Integer.parseInt(parts[0].trim()), 0, 255);
                    int g = clampInt(Integer.parseInt(parts[1].trim()), 0, 255);
                    int b = clampInt(Integer.parseInt(parts[2].trim()), 0, 255);
                    int a = 255;
                    if (parts.length > 3) a = clampInt((int) Math.round(Double.parseDouble(parts[3].trim()) * 255), 0, 255);
                    return new Color(r, g, b, a);
                } catch (RuntimeException e) {
                    return fallback;
                }
            }
            return fallback;
        }
        return switch (lower) {
            case "white" -> Color.WHITE;
            case "black" -> Color.BLACK;
            case "red" -> Color.RED;
            case "green" -> new Color(0x00, 0x80, 0x00);
            case "blue" -> Color.BLUE;
            case "gray", "grey" -> Color.GRAY;
            case "transparent" -> new Color(0, 0, 0, 0);
            default -> fallback;
        };
    }

    private static int clampInt(int v, int min, int max) { return Math.min(max, Math.max(min, v)); }

    private static Set<String> availableFamilies() {
        Set<String> cached = FontCache.AVAILABLE;
        if (cached != null) return cached;
        Set<String> names = new LinkedHashSet<>();
        for (String name : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
            names.add(name.toLowerCase(Locale.ROOT));
        FontCache.AVAILABLE = names;
        return names;
    }

    /** 字体族按逗号拆开逐个匹配本机可用字体；全不命中回退 PingFang SC → Songti SC → SansSerif。 */
    private static Font resolveFont(String fontFamily, float sizePx, boolean bold) {
        List<String> candidates = new ArrayList<>();
        if (fontFamily != null) {
            for (String part : fontFamily.split(",")) {
                String name = part.trim().replace("\"", "").replace("'", "");
                if (!name.isEmpty()) candidates.add(name);
            }
        }
        candidates.addAll(Arrays.asList("PingFang SC", "Songti SC", "SansSerif"));
        Set<String> available = availableFamilies();
        int style = bold ? Font.BOLD : Font.PLAIN;
        for (String candidate : candidates) {
            String logical = logicalFamily(candidate);
            if (logical != null) return new Font(logical, style, 1).deriveFont(sizePx);
            if (available.contains(candidate.toLowerCase(Locale.ROOT))) return new Font(candidate, style, 1).deriveFont(sizePx);
        }
        return new Font("SansSerif", style, 1).deriveFont(sizePx);
    }

    /** CSS 通用字体族 → AWT 逻辑字体；system-ui / -apple-system 没有等价物，返回 null 继续往下找。 */
    private static String logicalFamily(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "sans-serif", "sansserif" -> "SansSerif";
            case "serif" -> "Serif";
            case "monospace" -> "Monospaced";
            default -> null;
        };
    }

    private static final class FontCache {
        static Set<String> AVAILABLE;
    }

    /* ------------------------------ 内部结构 ------------------------------ */

    private static final class Ctx {
        final JsonNode plan;
        final Map<String, String> text;
        final double scale;
        private final Graphics2D scratch;
        private final Map<String, BufferedImage> images = new HashMap<>();
        private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(IMAGE_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            // 固定 HTTP/1.1：实测默认的 HTTP/2 在部分图床上握手后一直不回首包，5 秒超时白等
            .version(HttpClient.Version.HTTP_1_1)
            .build();

        Ctx(JsonNode plan, Map<String, String> text, double scale) {
            this.plan = plan;
            this.text = text;
            this.scale = scale;
            this.scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        }

        FontMetrics metrics(Font font) { return scratch.getFontMetrics(font); }

        /** 下载失败返回 null（调用方画灰底提示，不中断导出）。 */
        BufferedImage image(String url) {
            if (url == null || url.isBlank()) return null;
            if (images.containsKey(url)) return images.get(url);
            BufferedImage loaded = null;
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url.trim()))
                    .timeout(IMAGE_TIMEOUT)
                    .GET()
                    .build();
                HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() == 200) loaded = ImageIO.read(new ByteArrayInputStream(response.body()));
            } catch (Exception e) {
                loaded = null;
            }
            images.put(url, loaded);
            return loaded;
        }

        void dispose() { scratch.dispose(); }
    }

    private static final class Placed {
        JsonNode block;
        String kind = KIND_TEXT;
        double left;
        double top;
        double width;
        double height;
        double radius;
        double pad;
        double borderWidth;
        Color borderColor;
        Color bg;
        Color bar;
        double barWidth;
        double opacity = 1;
        double scale = 2;
        BufferedImage image;
        JsonNode shape;
        boolean circle;
        final List<Line> lines = new ArrayList<>();
    }

    private static final class Line {
        String text;
        Font font;
        Color color;
        double x;
        double baseline;
    }
}
