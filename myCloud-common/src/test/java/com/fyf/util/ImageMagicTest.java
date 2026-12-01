package com.fyf.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 图片魔数识别单测：等价于 S1 验收里的「HTML/SVG 改名 .png 必须被拒」。
 */
class ImageMagicTest {

    private static String match(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return ImageMagic.match(bytes, bytes.length);
    }

    private static String match(byte[] bytes) {
        return ImageMagic.match(bytes, bytes.length);
    }

    @Test
    void detectsJpeg() {
        assertThat(match(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0})).isEqualTo("jpg");
    }

    @Test
    void detectsPng() {
        assertThat(match(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})).isEqualTo("png");
    }

    @Test
    void detectsGif() {
        assertThat(match("GIF89a")).isEqualTo("gif");
    }

    @Test
    void detectsWebp() {
        assertThat(match(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'})).isEqualTo("webp");
    }

    @Test
    void detectsBmp() {
        assertThat(match("BM12345")).isEqualTo("bmp");
    }

    @Test
    void rejectsHtmlDisguisedAsImage() {
        assertThat(match("<html><body>hack</body></html>")).isNull();
    }

    @Test
    void rejectsSvgDisguisedAsImage() {
        assertThat(match("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>")).isNull();
    }

    @Test
    void rejectsEmptyOrTooShortContent() {
        assertThat(ImageMagic.match(null, 0)).isNull();
        assertThat(ImageMagic.match(new byte[0], 0)).isNull();
        assertThat(ImageMagic.match(new byte[]{1}, 1)).isNull();
    }
}
