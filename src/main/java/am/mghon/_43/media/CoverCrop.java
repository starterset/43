package am.mghon._43.media;

import jakarta.validation.constraints.Min;

import java.awt.image.BufferedImage;

public record CoverCrop(
        @Min(value = 0, message = "{editor.blog.cover.crop}") Integer x,
        @Min(value = 0, message = "{editor.blog.cover.crop}") Integer y,
        @Min(value = 1280, message = "{editor.blog.cover.crop}") Integer width) {
    static final CoverCrop CENTERED = new CoverCrop(null, null, null);

    Rectangle resolve(BufferedImage source) {
        int maxUnits = Math.min(source.getWidth() / 16, source.getHeight() / 9);
        if (maxUnits < 80) {
            throw new ImageUpload.InvalidImage("minimum");
        }
        int cropWidth = width == null ? maxUnits * 16 : width;
        if (cropWidth < 1280 || cropWidth % 16 != 0 || cropWidth > maxUnits * 16) {
            throw new ImageUpload.InvalidImage("crop");
        }
        int cropHeight = cropWidth / 16 * 9;
        int right = source.getWidth() - cropWidth;
        int bottom = source.getHeight() - cropHeight;
        int left = x == null ? right / 2 : x;
        int top = y == null ? bottom / 2 : y;
        if (left < 0 || left > right || top < 0 || top > bottom) {
            throw new ImageUpload.InvalidImage("crop");
        }
        return new Rectangle(left, top, cropWidth, cropHeight);
    }

    record Rectangle(int x, int y, int width, int height) {
        BufferedImage select(BufferedImage source) {
            return source.getSubimage(x, y, width, height);
        }
    }
}
