package com.triagedeck.learn.service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import com.triagedeck.learn.config.LearnProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 给视觉模型准备图片（ADR-0049 §4）：按 EXIF 方向转正、长边缩放到上限。
 *
 * <p>只处理发给模型的字节，不覆盖用户上传的原图；WebP 与无法解码的内容原样透传。
 * 方向为 1 且尺寸未超限时不重新编码，避免无谓的质量损失。</p>
 */
@Component
public class LearnImagePreprocessor {

    private static final String JPEG = "image/jpeg";
    private static final String PNG = "image/png";

    private final int maxEdge;

    @Autowired
    public LearnImagePreprocessor(LearnProperties properties) {
        this(properties.getModelImageMaxEdge());
    }

    LearnImagePreprocessor(int maxEdge) {
        this.maxEdge = Math.max(maxEdge, 256);
    }

    public byte[] prepare(byte[] original, String contentType) {
        if (original == null || original.length == 0) {
            return original;
        }
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (!JPEG.equals(type) && !PNG.equals(type)) {
            return original;
        }
        int orientation = JPEG.equals(type) ? Exif.readOrientation(original) : 1;
        BufferedImage result;
        try (ImageInputStream input =
                     ImageIO.createImageInputStream(new ByteArrayInputStream(original))) {
            if (input == null) {
                return original;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return original;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                boolean needsOrientation = orientation > 1;
                boolean needsScale = Math.max(width, height) > maxEdge;
                if (!needsOrientation && !needsScale) {
                    return original;
                }
                BufferedImage decoded = read(reader, width, height);
                if (decoded == null) {
                    return original;
                }
                result = needsOrientation ? orient(decoded, orientation) : decoded;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return original;
        }
        result = scale(result);
        String format = PNG.equals(type) ? "png" : "jpg";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(result, format, out)) {
                return original;
            }
        } catch (IOException | RuntimeException e) {
            return original;
        }
        return out.toByteArray();
    }

    /** 超大图先按整数倍抽样解码，避免解码炸弹把堆打满；随后再平滑缩到上限。 */
    private BufferedImage read(ImageReader reader, int width, int height) throws IOException {
        ImageReadParam param = reader.getDefaultReadParam();
        int longest = Math.max(width, height);
        if (longest > maxEdge * 2) {
            int factor = (int) Math.ceil((double) longest / (maxEdge * 2.0));
            param.setSourceSubsampling(factor, factor, 0, 0);
        }
        return reader.read(0, param);
    }

    private BufferedImage scale(BufferedImage source) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        if (longest <= maxEdge) {
            return source;
        }
        double ratio = (double) maxEdge / longest;
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage target = new BufferedImage(width, height, typeOf(source));
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static BufferedImage orient(BufferedImage source, int orientation) {
        int width = source.getWidth();
        int height = source.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage target = new BufferedImage(swap ? height : width, swap ? width : height,
                typeOf(source));
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
            default -> new AffineTransform();
        };
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, transform, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static int typeOf(BufferedImage source) {
        return source.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB;
    }

    /** 只解析 JPEG 的 EXIF Orientation（IFD0 tag 0x0112）；解析不了按 1 处理。 */
    private static final class Exif {

        private Exif() {
        }

        static int readOrientation(byte[] jpeg) {
            if (jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
                return 1;
            }
            int index = 2;
            while (index + 4 <= jpeg.length) {
                if ((jpeg[index] & 0xFF) != 0xFF) {
                    index++;
                    continue;
                }
                int marker = jpeg[index + 1] & 0xFF;
                if (marker == 0xFF) {
                    index++;
                    continue;
                }
                if (marker == 0x01 || marker == 0xD8 || (marker >= 0xD0 && marker <= 0xD7)) {
                    index += 2;
                    continue;
                }
                if (marker == 0xD9 || marker == 0xDA) {
                    return 1;
                }
                int length = ((jpeg[index + 2] & 0xFF) << 8) | (jpeg[index + 3] & 0xFF);
                int dataStart = index + 4;
                int dataEnd = index + 2 + length;
                if (length < 2 || dataEnd > jpeg.length) {
                    return 1;
                }
                if (marker == 0xE1 && dataEnd - dataStart >= 6 && isExifHeader(jpeg, dataStart)) {
                    int orientation = parseTiff(jpeg, dataStart + 6, dataEnd);
                    if (orientation > 1) {
                        return orientation;
                    }
                }
                index = dataEnd;
            }
            return 1;
        }

        private static boolean isExifHeader(byte[] jpeg, int start) {
            return jpeg[start] == 'E' && jpeg[start + 1] == 'x' && jpeg[start + 2] == 'i'
                    && jpeg[start + 3] == 'f' && jpeg[start + 4] == 0 && jpeg[start + 5] == 0;
        }

        private static int parseTiff(byte[] data, int start, int end) {
            if (start + 8 > end) {
                return 1;
            }
            boolean little;
            if (data[start] == 'I' && data[start + 1] == 'I') {
                little = true;
            } else if (data[start] == 'M' && data[start + 1] == 'M') {
                little = false;
            } else {
                return 1;
            }
            if (read16(data, start + 2, little) != 42) {
                return 1;
            }
            long ifdOffset = read32(data, start + 4, little);
            if (ifdOffset < 0 || ifdOffset > end - start - 2L) {
                return 1;
            }
            int ifd = (int) (start + ifdOffset);
            int count = read16(data, ifd, little);
            for (int i = 0; i < count; i++) {
                long entry = ifd + 2L + i * 12L;
                if (entry + 12 > end) {
                    return 1;
                }
                if (read16(data, (int) entry, little) == 0x0112) {
                    int type = read16(data, (int) entry + 2, little);
                    long components = read32(data, (int) entry + 4, little);
                    if (type == 3 && components >= 1) {
                        int value = read16(data, (int) entry + 8, little);
                        return value >= 1 && value <= 8 ? value : 1;
                    }
                    return 1;
                }
            }
            return 1;
        }

        private static int read16(byte[] data, int offset, boolean little) {
            if (offset < 0 || offset + 2 > data.length) {
                return 0;
            }
            int first = data[offset] & 0xFF;
            int second = data[offset + 1] & 0xFF;
            return little ? first | (second << 8) : (first << 8) | second;
        }

        private static long read32(byte[] data, int offset, boolean little) {
            if (offset < 0 || offset + 4 > data.length) {
                return 0;
            }
            long b0 = data[offset] & 0xFFL;
            long b1 = data[offset + 1] & 0xFFL;
            long b2 = data[offset + 2] & 0xFFL;
            long b3 = data[offset + 3] & 0xFFL;
            return little
                    ? b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)
                    : (b0 << 24) | (b1 << 16) | (b2 << 8) | b3;
        }
    }
}
