#!/bin/sh
# Offline root CA with openssl (alternative to root-ca.sh, which uses an offline OpenBao).
# Run on an offline machine; keep <dir> on offline/encrypted media. Never copy it to a server.
#
#   root-ca-openssl.sh init <dir> "<root common name>" "<organisation>"
#   root-ca-openssl.sh sign <dir> <intermediate.csr> <intermediate-bundle.pem>
#
# OPENSSL must name an OpenSSL 3.x (LTS) binary, e.g. /opt/homebrew/opt/openssl@3/bin/openssl.
# Keep <dir> on a normal local or removable filesystem, not a sandboxed or synced temp dir.
#
# init: <dir>/root.key (RSA 4096, AES-256 encrypted), <dir>/passphrase (0600, random,
#       never printed), <dir>/root.pem (20 years).
# sign: issues the institution's issuing CA from a CSR made by institution.sh (5 years,
#       pathlen 0, subject taken from the CSR) and writes intermediate + root as a bundle
#       for `institution.sh import`. Each issuance is appended to <dir>/issued.log.
set -eu
: "${OPENSSL:?OPENSSL must name an OpenSSL 3.x binary}"
case "$("$OPENSSL" version)" in
"OpenSSL 3."*) ;;
*) echo "OPENSSL is $("$OPENSSL" version); OpenSSL 3.x required" >&2; exit 1 ;;
esac

usage() {
    sed -n '2,18p' "$0" >&2
    exit 2
}

[ $# -ge 1 ] || usage
cmd=$1
shift

case "$cmd" in
init)
    [ $# -eq 3 ] || usage
    dir=$1
    cn=$2
    org=$3
    [ ! -e "$dir/root.key" ] || { echo "Refusing: $dir/root.key exists" >&2; exit 1; }
    umask 077
    mkdir -p "$dir"
    chmod 700 "$dir"
    "$OPENSSL" rand -hex 32 > "$dir/passphrase"
    pass=$(cat "$dir/passphrase")
    TQ_ROOT_PASS=$pass "$OPENSSL" genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:4096 \
        -aes-256-cbc -pass env:TQ_ROOT_PASS -out "$dir/root.key"
    # Fail here, before any certificate exists, if the key cannot be decrypted.
    TQ_ROOT_PASS=$pass "$OPENSSL" pkey -in "$dir/root.key" -passin env:TQ_ROOT_PASS -noout
    TQ_ROOT_PASS=$pass "$OPENSSL" req -new -x509 -sha256 -days 7305 \
        -key "$dir/root.key" -passin env:TQ_ROOT_PASS \
        -subj "/CN=$cn/O=$org" \
        -addext "basicConstraints=critical,CA:TRUE" \
        -addext "keyUsage=critical,keyCertSign,cRLSign" \
        -addext "subjectKeyIdentifier=hash" \
        -out "$dir/root.pem"
    chmod 600 "$dir/root.key"
    chmod 644 "$dir/root.pem"
    : > "$dir/issued.log"
    echo "Root CA created in $dir:"
    "$OPENSSL" x509 -in "$dir/root.pem" -noout -subject -enddate -fingerprint -sha256
    ;;
sign)
    [ $# -eq 3 ] || usage
    dir=$1
    csr=$2
    out=$3
    for f in root.key root.pem passphrase; do
        [ -f "$dir/$f" ] || { echo "Missing $dir/$f" >&2; exit 1; }
    done
    "$OPENSSL" req -in "$csr" -noout -verify >/dev/null
    ext=$(mktemp)
    cert=$(mktemp)
    trap 'rm -f "$ext" "$cert"' EXIT
    cat > "$ext" <<EOF
basicConstraints=critical,CA:TRUE,pathlen:0
keyUsage=critical,keyCertSign,cRLSign
subjectKeyIdentifier=hash
authorityKeyIdentifier=keyid:always
EOF
    serial=$("$OPENSSL" rand -hex 16)
    pass=$(cat "$dir/passphrase")
    TQ_ROOT_PASS=$pass "$OPENSSL" x509 -req -sha256 -days 1826 -in "$csr" \
        -CA "$dir/root.pem" -CAkey "$dir/root.key" -passin env:TQ_ROOT_PASS \
        -set_serial "0x$serial" -extfile "$ext" -out "$cert"
    cat "$cert" "$dir/root.pem" > "$out"
    subject=$("$OPENSSL" x509 -in "$cert" -noout -subject)
    end=$("$OPENSSL" x509 -in "$cert" -noout -enddate)
    echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) serial=$serial $subject $end" >> "$dir/issued.log"
    echo "Issued $subject ($end), serial $serial -> $out"
    ;;
*)
    usage
    ;;
esac
