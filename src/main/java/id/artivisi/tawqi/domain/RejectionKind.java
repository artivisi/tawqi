package id.artivisi.tawqi.domain;

/** Why a signing request was rejected; carried in the webhook and GET /documents/{id}. */
public enum RejectionKind {
    /** The signer refused to sign; the reason is theirs. */
    SIGNER_REJECTED,
    /** An admin ended the holder before signing; resubmit to reach the next holder. */
    HOLDER_ENDED,
    /** The holder's term ended before signing; resubmit to reach the next holder. */
    TERM_ENDED
}
