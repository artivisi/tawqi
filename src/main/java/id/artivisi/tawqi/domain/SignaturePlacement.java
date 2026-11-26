package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Visible signature box in PDF points from the bottom-left corner.
 * {@code page}: 1-based from the first page, or negative from the last (-1 = last page).
 */
@Embeddable
public record SignaturePlacement(
        @Column(name = "placement_page", nullable = false) int page,
        @Column(name = "placement_x", nullable = false) float x,
        @Column(name = "placement_y", nullable = false) float y,
        @Column(name = "placement_width", nullable = false) float width,
        @Column(name = "placement_height", nullable = false) float height) {

    /** Zero-based page index in a document of {@code pageCount} pages. */
    public int pageIndex(int pageCount) {
        int index = page > 0 ? page - 1 : pageCount + page;
        if (page == 0 || index < 0 || index >= pageCount) {
            throw new IllegalArgumentException(
                    "signaturePlacement.page " + page + " is outside a document of " + pageCount + " pages");
        }
        return index;
    }
}
