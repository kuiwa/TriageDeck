package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/** 测试用 PDF 造数：文字页、空白页、纯位图页与混合文档（ADR-0042）。 */
final class PdfFixtures {

    private PdfFixtures() {
    }

    /** 两页：首页一行大字号标题 + 三行正文，第二页空白。 */
    static byte[] textPdf() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            document.addPage(new PDPage());
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 20);
                content.newLineAtOffset(72, 700);
                content.showText("Chapter One Fractions");
                content.endText();

                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(72, 670);
                content.setLeading(14);
                content.showText("This paragraph explains how decimal multiplication works.");
                content.newLine();
                content.showText("It also lists the common mistakes students make.");
                content.newLine();
                content.showText("Always check the decimal point position at the end.");
                content.endText();
            }
            return save(document);
        }
    }

    /** 只有空白页：没有文字层也没有图片，不应送 OCR。 */
    static byte[] blankPdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (int index = 0; index < pages; index++) {
                document.addPage(new PDPage());
            }
            return save(document);
        }
    }

    /** 一页纯位图：模拟扫描页（没有文字层）。 */
    static byte[] imagePdf() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            drawImage(document, page, Color.WHITE);
            return save(document);
        }
    }

    /** 第一页文字、第二页位图：混合文档只应 OCR 第二页。 */
    static byte[] mixedPdf() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage textPage = new PDPage();
            document.addPage(textPage);
            try (PDPageContentStream content = new PDPageContentStream(document, textPage)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD), 18);
                content.newLineAtOffset(72, 700);
                content.showText("Chapter Two Division");
                content.endText();
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                content.newLineAtOffset(72, 670);
                content.showText("Division is the inverse operation of multiplication.");
                content.endText();
            }
            PDPage imagePage = new PDPage();
            document.addPage(imagePage);
            drawImage(document, imagePage, Color.LIGHT_GRAY);
            return save(document);
        }
    }

    private static byte[] save(PDDocument document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    private static void drawImage(PDDocument document, PDPage page, Color background) throws Exception {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(background);
        graphics.fillRect(0, 0, 200, 200);
        graphics.setColor(Color.BLACK);
        graphics.fillRect(20, 20, 120, 40);
        graphics.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        PDImageXObject xobject = PDImageXObject.createFromByteArray(document, png.toByteArray(), "scan.png");
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.drawImage(xobject, 100, 500, 300, 300);
        }
    }
}
