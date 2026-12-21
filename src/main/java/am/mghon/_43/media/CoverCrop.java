package am.mghon._43.media;

import jakarta.validation.constraints.Min;

public record CoverCrop(
        @Min(value = 0, message = "{editor.blog.cover.crop}") Integer x,
        @Min(value = 0, message = "{editor.blog.cover.crop}") Integer y,
        @Min(value = 1280, message = "{editor.blog.cover.crop}") Integer width) {
    static final CoverCrop CENTERED = new CoverCrop(null, null, null);

    Rectangle resolve(int sourceWidth, int sourceHeight) {
        int maxUnits = Math.min(sourceWidth / 16, sourceHeight / 9);
        if (maxUnits < 80) {
            throw new ImageUpload.InvalidImage("minimum");
        }
        int cropWidth = width == null ? maxUnits * 16 : width;
        if (cropWidth < 1280 || cropWidth % 16 != 0 || cropWidth > maxUnits * 16) {
            throw new ImageUpload.InvalidImage("crop");
        }
        int cropHeight = cropWidth / 16 * 9;
        int right = sourceWidth - cropWidth;
        int bottom = sourceHeight - cropHeight;
        int left = x == null ? right / 2 : x;
        int top = y == null ? bottom / 2 : y;
        if (left < 0 || left > right || top < 0 || top > bottom) {
            throw new ImageUpload.InvalidImage("crop");
        }
        return new Rectangle(left, top, cropWidth, cropHeight);
    }

    record Rectangle(int x, int y, int width, int height) {
    }
}
