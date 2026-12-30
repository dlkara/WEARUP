package com.lec.spring.service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * - 목록에 보여줄 작은 이미지 생성
 * - 이미 작거나 줄여도 이득이 없으면 null을 반환하고 원본 사용
 */
final class Thumbnail {
    static final int MAX_SIDE = 640;

    private Thumbnail() { }

    static byte[] create(byte[] original) throws IOException {
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            // - WEBP는 JDK에 디코더가 없어 원본 사용
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int longSide = Math.max(reader.getWidth(0), reader.getHeight(0));
                if (longSide <= MAX_SIDE) return null;
                // - 큰 사진은 건너뛰며 읽어 메모리 사용을 줄인 뒤 정확한 크기로 축소
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, longSide / (MAX_SIDE * 2));
                param.setSourceSubsampling(step, step, 0, 0);
                String format = reader.getFormatName();
                boolean opaque = format.equalsIgnoreCase("jpeg") || format.equalsIgnoreCase("bmp");
                BufferedImage small = resize(reader.read(0, param), jpegOrientation(original), opaque);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!ImageIO.write(small, format, output) || output.size() >= original.length) return null;
                return output.toByteArray();
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage resize(BufferedImage source, int orientation, boolean opaque) {
        double scale = Math.min(1.0, (double) MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        boolean sideways = orientation >= 5;
        BufferedImage target = new BufferedImage(sideways ? height : width, sideways ? width : height,
                opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.transform(rotation(orientation, width, height));
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    // - 휴대폰 사진은 회전 정보를 따로 저장하므로 작은 이미지에는 미리 적용
    private static AffineTransform rotation(int orientation, int w, int h) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
    }

    // - JPEG의 EXIF 회전 값(1~8). 없거나 읽을 수 없으면 1
    static int jpegOrientation(byte[] b) {
        try {
            if (u16(b, 0, false) != 0xFFD8) return 1;
            for (int at = 2; u8(b, at) == 0xFF && u8(b, at + 1) != 0xDA; at += 2 + u16(b, at + 2, false)) {
                boolean exif = u8(b, at + 1) == 0xE1 && u16(b, at + 4, false) == 0x4578 && u16(b, at + 6, false) == 0x6966;
                if (!exif) continue;
                int tiff = at + 10;
                boolean little = u8(b, tiff) == 'I';
                int directory = tiff + (int) u32(b, tiff + 4, little);
                for (int i = 0, count = u16(b, directory, little); i < count; i++) {
                    int entry = directory + 2 + i * 12;
                    if (u16(b, entry, little) != 0x0112) continue;
                    int value = u16(b, entry + 8, little);
                    return value >= 1 && value <= 8 ? value : 1;
                }
                return 1;
            }
        } catch (IndexOutOfBoundsException ex) {
            // - 잘린 EXIF는 회전 정보가 없는 것으로 처리
        }
        return 1;
    }

    private static int u8(byte[] b, int at) { return b[at] & 0xFF; }
    private static int u16(byte[] b, int at, boolean little) {
        return little ? u8(b, at) | u8(b, at + 1) << 8 : u8(b, at) << 8 | u8(b, at + 1);
    }
    private static long u32(byte[] b, int at, boolean little) {
        return little ? u16(b, at, true) | (long) u16(b, at + 2, true) << 16 : (long) u16(b, at, false) << 16 | u16(b, at + 2, false);
    }
}
