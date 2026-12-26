package am.mghon._43.media;

final class MediaUrls {
    static final String PUBLIC_ROOT = "/media";
    static final String EDITOR_ROOT = "/staff/editor/media";

    private MediaUrls() {
    }

    static String publicUrl(MediaService.VariantMetadata variant) {
        return PUBLIC_ROOT + "/" + variant.publicId() + "/" + variant.kind().path() + "/" + variant.digest() + ".jpg";
    }

    static String previewUrl(MediaService.VariantMetadata variant) {
        return EDITOR_ROOT + "/" + variant.publicId() + "/" + variant.kind().path();
    }

    static String pendingPreview(String token) {
        return EDITOR_ROOT + "/pending/" + token + ".jpg";
    }
}
