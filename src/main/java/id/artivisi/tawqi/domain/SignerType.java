package id.artivisi.tawqi.domain;

/** docs/signer-types.md. Set at creation, never changed (enforced by DB trigger). */
public enum SignerType {
    /** One official in one position; signs in the portal with password + TOTP. */
    PERSONAL,
    /** A unit or service; signs unattended through POST /documents/sign-now, bound to an API key. */
    INSTITUTIONAL
}
