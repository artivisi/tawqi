package id.artivisi.tawqi.service;

import java.util.UUID;

/** Published inside the transaction in which a personal signer signs. */
public record SignatureMade(UUID signingRequestId, String ipAddress) {
}
