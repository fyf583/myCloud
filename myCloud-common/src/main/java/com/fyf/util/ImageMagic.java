package com.fyf.util;

/**
 * 图片文件头（魔数）识别。
 * <p>
 * 只读取前 {@link #HEADER_LENGTH} 个字节就能判断真实类型，不把整张图读进内存。
 * 不信任前端文件名与 Content-Type：伪装成 .png 的 HTML 会在这里返回 null。
 * <p>
 * 放在 common 里而不是相册服务内部，是为了让单测可以直接覆盖（见 ImageMagicTest），
 * 后续文件服务上传头像/附件时也能复用。
 */
public final class ImageMagic {

    /** 文件头长度：12 字节足够识别 jpg / png / gif / webp / bmp */
    public static final int HEADER_LENGTH = 12;

    private ImageMagic() {
    }

    /**
     * 按文件头魔数匹配扩展名。
     *
     * @param h   文件头字节数组（至少 len 个有效字节）
     * @param len 实际读到的字节数
     * @return 规范扩展名（jpg/png/gif/webp/bmp）；匹配不到返回 null
     */
    public static String match(byte[] h, int len) {
        if (h == null || len <= 0) {
            return null;
        }
        if (len >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (len >= 8 && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) {
            return "png";
        }
        if (len >= 4 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') {
            return "gif";
        }
        if (len >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return "webp";
        }
        if (len >= 2 && h[0] == 'B' && h[1] == 'M') {
            return "bmp";
        }
        return null;
    }
}
