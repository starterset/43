package am.mghon._43.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record DestinationCover(
        @Column(name = "cover_bytes") byte[] bytes,
        @Column(name = "cover_content_type", length = 10) String contentType,
        @Column(name = "cover_width") Integer width,
        @Column(name = "cover_height") Integer height) {

    public DestinationCover {
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
