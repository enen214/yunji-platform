package com.sunshine.yunji.content.article.domain;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 手写 PDF 1.4 字节流：把渲染好的长图切成若干页，每页嵌入一张 JPEG（B6 导出）。
 *
 * <p>不引入任何依赖：Catalog / Pages / 每页 Page + XObject(Image, DCTDecode) + Contents(q … cm /Im0 Do Q)
 * 全部自己拼，图片直接以 JPEG 原样引用，不做 Flate 编码。</p>
 *
 * <p>页宽 = 图片宽（px 当 pt 用，保持版式比例，不缩放到 A4 再裁），页高 = 每页切片高度；
 * 切片按图片高度均分，每页不超过 A3 高度。</p>
 *
 * <p>这是<strong>图片型 PDF</strong>：文字不可选中、不可检索（本机没有 PDF 字体嵌入能力，也不允许加依赖）。</p>
 */
public final class GuidePdfWriter {

    /** A3 高度（pt）：297mm × 420mm 的长边。 */
    private static final double A3_HEIGHT_PT = 1190.55;
    private static final float JPEG_QUALITY = 0.9f;

    private GuidePdfWriter() {}

    /** 页数：按图片高度均分，每页不超过 A3 高度。 */
    public static int pageCount(int imageHeightPx) {
        return Math.max(1, (int) Math.ceil(imageHeightPx / A3_HEIGHT_PT));
    }

    public static byte[] write(BufferedImage source) {
        BufferedImage image = source.getType() == BufferedImage.TYPE_INT_RGB ? source : toRgb(source);
        int width = image.getWidth();
        int height = image.getHeight();
        int pages = pageCount(height);
        int slice = (int) Math.ceil(height / (double) pages);

        List<byte[]> jpegs = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        for (int i = 0; i < pages; i++) {
            int y = i * slice;
            int h = Math.min(slice, height - y);
            if (h <= 0) break;
            jpegs.add(jpeg(copy(image, y, h)));
            sizes.add(new int[]{width, h});
        }

        int pageCount = jpegs.size();
        // 对象编号：1 = Catalog，2 = Pages，第 i 页 = 3+3i（Page）/ 4+3i（Image）/ 5+3i（Contents）
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) kids.append(3 + 3 * i).append(" 0 R ");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0); // 0 号对象是自由项，占位
        try {
            write(out, "%PDF-1.4\n");
            out.write(new byte[]{0x25, (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});

            offsets.add(out.size());
            write(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

            offsets.add(out.size());
            write(out, "2 0 obj\n<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + pageCount + " >>\nendobj\n");

            for (int i = 0; i < pageCount; i++) {
                int pageId = 3 + 3 * i;
                int imageId = 4 + 3 * i;
                int contentId = 5 + 3 * i;
                int w = sizes.get(i)[0];
                int h = sizes.get(i)[1];
                byte[] jpeg = jpegs.get(i);

                offsets.add(out.size());
                write(out, pageId + " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + w + " " + h
                    + "] /Resources << /XObject << /Im0 " + imageId + " 0 R >> >> /Contents " + contentId + " 0 R >>\nendobj\n");

                offsets.add(out.size());
                write(out, imageId + " 0 obj\n<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n");
                out.write(jpeg);
                write(out, "\nendstream\nendobj\n");

                String content = "q\n" + w + " 0 0 " + h + " 0 0 cm\n/Im0 Do\nQ\n";
                offsets.add(out.size());
                write(out, contentId + " 0 obj\n<< /Length " + content.length() + " >>\nstream\n" + content + "endstream\nendobj\n");
            }

            int xrefOffset = out.size();
            int total = offsets.size();
            write(out, "xref\n0 " + total + "\n");
            write(out, "0000000000 65535 f \n");
            for (int i = 1; i < total; i++) write(out, String.format("%010d 00000 n \n", offsets.get(i)));
            write(out, "trailer\n<< /Size " + total + " /Root 1 0 R >>\nstartxref\n" + xrefOffset + "\n%%EOF\n");
        } catch (IOException e) {
            throw new IllegalStateException("生成 PDF 失败", e);
        }
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static BufferedImage toRgb(BufferedImage source) {
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    /** 切出独立像素的一份（getSubimage 是共享光栅的视图，写 JPEG 前复制一份更稳）。 */
    private static BufferedImage copy(BufferedImage source, int y, int height) {
        BufferedImage part = new BufferedImage(source.getWidth(), height, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = part.createGraphics();
        try {
            g.drawImage(source, 0, -y, null);
        } finally {
            g.dispose();
        }
        return part;
    }

    private static byte[] jpeg(BufferedImage image) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) throw new IllegalStateException("当前 JDK 没有 JPEG 编码器");
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(JPEG_QUALITY);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new IllegalStateException("编码 JPEG 失败", e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
