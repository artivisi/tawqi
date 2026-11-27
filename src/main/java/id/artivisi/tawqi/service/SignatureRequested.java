package id.artivisi.tawqi.service;

import java.util.UUID;

/** Published inside the transaction in which a signing request becomes the signer's turn. */
public record SignatureRequested(UUID signingRequestId) {
}
