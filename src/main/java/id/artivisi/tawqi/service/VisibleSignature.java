package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.SignaturePlacement;

/**
 * Appearance of one signature. {@code qrUrl} is null for every signer after the first:
 * a document carries one verification QR code.
 */
public record VisibleSignature(
        SignaturePlacement placement,
        String qrUrl,
        String signerName,
        String roleLabel,
        String institutionName,
        String documentCode) {
}
