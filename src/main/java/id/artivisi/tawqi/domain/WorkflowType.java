package id.artivisi.tawqi.domain;

public enum WorkflowType {
    /** One signer. */
    SINGLE,
    /** Two or more signers in the order given; each is asked after the previous one signed. */
    SEQUENTIAL,
    /** Two or more signers, all asked on submission, signing in any order. */
    ANY_ORDER
}
