package com.instagram.it;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

/** Test images built in memory, so no binary files are committed. */
public final class ImageFixtures {

    private ImageFixtures() {
    }

    /**
     * Builds a solid-colour JPEG.
     *
     * @param width width in pixels
     * @param height height in pixels
     * @return the JPEG bytes
     */
    public static byte[] jpeg(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return encode(image, "jpg");
    }

    /**
     * Builds a PNG whose left half is fully transparent and whose right half is opaque blue.
     *
     * @param width width in pixels
     * @param height height in pixels
     * @return the PNG bytes
     */
    public static byte[] pngWithTransparentLeftHalf(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(width / 2, 0, width - width / 2, height);
        g.dispose();
        return encode(image, "png");
    }

    /**
     * Builds a 1-bit PNG (small on disk and in memory) with more than 40 megapixels: 5000 x 9000.
     *
     * @return the PNG bytes
     */
    public static byte[] hugePng() {
        return encode(new BufferedImage(5000, 9000, BufferedImage.TYPE_BYTE_BINARY), "png");
    }

    /**
     * Returns a few bytes that are not an image.
     *
     * @return the bytes
     */
    public static byte[] notAnImage() {
        return "definitely not an image".getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Decodes image bytes.
     *
     * @param bytes JPEG or PNG bytes
     * @return the decoded image
     */
    public static BufferedImage decode(byte[] bytes) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                throw new IllegalArgumentException("Not a decodable image");
            }
            return image;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] encode(BufferedImage image, String format) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, format, out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
