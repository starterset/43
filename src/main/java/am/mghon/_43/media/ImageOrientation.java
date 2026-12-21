package am.mghon._43.media;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class ImageOrientation {
    private ImageOrientation() {
    }

    static int read(byte[] bytes, boolean jpeg) {
        var input = ByteBuffer.wrap(bytes);
        return jpeg ? jpegOrientation(input) : pngOrientation(input);
    }

    static Rectangle encodedRegion(CoverCrop.Rectangle crop, int orientation, int uprightWidth, int uprightHeight) {
        int inverse = switch (orientation) {
            case 6 -> 8;
            case 8 -> 6;
            default -> orientation;
        };
        var upright = new Rectangle(crop.x(), crop.y(), crop.width(), crop.height());
        return transform(inverse, uprightWidth, uprightHeight).createTransformedShape(upright).getBounds();
    }

    static BufferedImage normalize(BufferedImage image, int orientation) {
        if (orientation == 1) {
            return image;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        var result = new BufferedImage(orientation >= 5 ? h : w, orientation >= 5 ? w : h,
                image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        var graphics = result.createGraphics();
        try {
            graphics.drawImage(image, transform(orientation, w, h), null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static AffineTransform transform(int orientation, int w, int h) {
        return switch (orientation) {
            case 1 -> new AffineTransform();
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> throw invalid();
        };
    }

    private static int jpegOrientation(ByteBuffer input) {
        input.position(2);
        int orientation = 0;
        while (input.remaining() >= 2) {
            if (Byte.toUnsignedInt(input.get()) != 255) {
                throw invalid();
            }
            int marker = Byte.toUnsignedInt(input.get());
            while (marker == 255 && input.hasRemaining()) {
                marker = Byte.toUnsignedInt(input.get());
            }
            if (marker == 0xda || marker == 0xd9) {
                break;
            }
            if (marker == 1) {
                continue;
            }
            if (input.remaining() < 2) {
                throw invalid();
            }
            int length = Short.toUnsignedInt(input.getShort()) - 2;
            if (length < 0 || length > input.remaining()) {
                throw invalid();
            }
            int start = input.position();
            if (marker == 0xe1 && length >= 6 && input.getInt(start) == 0x45786966
                    && input.getShort(start + 4) == 0) {
                if (orientation != 0) {
                    throw invalid();
                }
                orientation = tiffOrientation(input.slice(start + 6, length - 6));
            }
            input.position(start + length);
        }
        return orientation == 0 ? 1 : orientation;
    }

    private static int pngOrientation(ByteBuffer input) {
        input.position(8);
        int orientation = 0;
        while (input.remaining() >= 12) {
            int length = input.getInt();
            int kind = input.getInt();
            if (kind == 0x65584966) {
                if (orientation != 0) {
                    throw invalid();
                }
                orientation = tiffOrientation(input.slice(input.position(), length));
            }
            input.position(input.position() + length + 4);
        }
        return orientation == 0 ? 1 : orientation;
    }

    private static int tiffOrientation(ByteBuffer tiff) {
        if (tiff.remaining() < 8) {
            throw invalid();
        }
        switch (tiff.getShort(0)) {
            case 0x4949 -> tiff.order(ByteOrder.LITTLE_ENDIAN);
            case 0x4d4d -> tiff.order(ByteOrder.BIG_ENDIAN);
            default -> throw invalid();
        }
        int offset = tiff.getInt(4);
        if (tiff.getShort(2) != 42 || offset < 8 || offset > tiff.limit() - 2) {
            throw invalid();
        }
        int count = Short.toUnsignedInt(tiff.getShort(offset));
        if (count > (tiff.limit() - offset - 2) / 12) {
            throw invalid();
        }
        int orientation = 0;
        for (int entry = offset + 2; entry < offset + 2 + count * 12; entry += 12) {
            if (tiff.getShort(entry) != 0x0112) {
                continue;
            }
            if (orientation != 0 || tiff.getShort(entry + 2) != 3 || tiff.getInt(entry + 4) != 1) {
                throw invalid();
            }
            orientation = Short.toUnsignedInt(tiff.getShort(entry + 8));
            if (orientation < 1 || orientation > 8) {
                throw invalid();
            }
        }
        return orientation == 0 ? 1 : orientation;
    }

    private static ImageUpload.InvalidImage invalid() {
        return new ImageUpload.InvalidImage("orientation");
    }
}
