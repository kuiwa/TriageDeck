package com.triagedeck.learn.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * 把 PDF 页渲染成 JPEG，供 OCR 使用（ADR-0042）。
 *
 * <p>渲染是 CPU 与内存密集操作：{@link PDFRenderer} 不要求线程安全，必须串行调用；
 * 输出 150 dpi JPEG（约 200–300KB/页），既能保持正文可读，又不会让请求体过大。</p>
 */
final class PdfPageImageRenderer {

    private static final float JPEG_QUALITY = 0.85f;

    private final PDFRenderer renderer;

    PdfPageImageRenderer(PDDocument document) {
        this.renderer = new PDFRenderer(document);
    }

    /** {@code pageIndex} 从 0 开始。 */
    byte[] jpeg(int pageIndex, int dpi) throws IOException {
        BufferedImage image = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
        try {
            return toJpeg(image);
        } finally {
            image.flush();
        }
    }

    private static byte[] toJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(JPEG_QUALITY);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64 * 1024, image.getWidth()));
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
