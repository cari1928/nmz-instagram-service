package com.instagram.media.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.instagram.common.exception.BadRequestException;

class ImageRenditionServiceTest {

    private final ImageRenditionService service = new ImageRenditionService();

    @Test
    void shrinksWideImagesTo1080KeepingTheAspectRatio() throws IOException {
        BufferedImage out = decode(service.render(encode(solid(2000, 1000, BufferedImage.TYPE_INT_RGB), "png")));

        assertThat(out.getWidth()).isEqualTo(1080);
        assertThat(out.getHeight()).isEqualTo(540);
    }

    @Test
    void doesNotUpscaleNarrowImages() throws IOException {
        BufferedImage out = decode(service.render(encode(solid(800, 600, BufferedImage.TYPE_INT_RGB), "jpg")));

        assertThat(out.getWidth()).isEqualTo(800);
        assertThat(out.getHeight()).isEqualTo(600);
    }

    @Test
    void flattensTransparencyOntoWhite() throws IOException {
        BufferedImage transparent = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        byte[] jpeg = service.render(encode(transparent, "png"));

        BufferedImage out = decode(jpeg);
        assertThat(out.getColorModel().hasAlpha()).isFalse();
        assertThat(new Color(out.getRGB(50, 50)).getRed()).isGreaterThan(250);
        assertThat(new Color(out.getRGB(50, 50)).getBlue()).isGreaterThan(250);
    }

    @Test
    void outputIsAValidJpeg() throws IOException {
        byte[] jpeg = service.render(encode(solid(300, 300, BufferedImage.TYPE_INT_RGB), "png"));

        assertThat(jpeg[0]).isEqualTo((byte) 0xFF);
        assertThat(jpeg[1]).isEqualTo((byte) 0xD8);
        assertThat(decode(jpeg)).isNotNull();
    }

    @Test
    void rejectsImagesOver40Megapixels() throws IOException {
        // 1-bit image keeps the test cheap: 8000x6000 = 48 MP
        byte[] huge = encode(new BufferedImage(8000, 6000, BufferedImage.TYPE_BYTE_BINARY), "png");

        assertThatThrownBy(() -> service.render(huge)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsBytesThatAreNotAnImage() {
        assertThatThrownBy(() -> service.render("not an image".getBytes())).isInstanceOf(BadRequestException.class);
    }

    private static BufferedImage solid(int width, int height, int type) {
        BufferedImage image = new BufferedImage(width, height, type);
        var g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return image;
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }
}
