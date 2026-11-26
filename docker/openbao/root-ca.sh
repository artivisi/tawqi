#!/bin/sh
# Root CA, shared by all installations (docs/deployment.md, "OpenBao bootstrap").
#
# Run against an OFFLINE OpenBao (air-gapped machine), never the production cluster.
# The root key stays in that offline OpenBao, which is sealed and stored after use.
#
#   root-ca.sh init "<root common name>"
#   root-ca.sh sign <intermediate.csr> <intermediate.pem>
#
# Requires BAO_ADDR and BAO_TOKEN.
set -eu
: "${BAO_ADDR:?BAO_ADDR is required}"
: "${BAO_TOKEN:?BAO_TOKEN is required}"

MOUNT=pki-root

usage() {
    sed -n '2,11p' "$0" >&2
    exit 2
}

[ $# -ge 1 ] || usage
cmd=$1
shift

case "$cmd" in
init)
    [ $# -eq 1 ] || usage
    cn=$1
    bao secrets enable -path="$MOUNT" pki
    bao secrets tune -max-lease-ttl=175200h "$MOUNT"
    bao write -field=certificate "$MOUNT/root/generate/internal" \
        common_name="$cn" key_type=rsa key_bits=4096 ttl=175200h > /dev/null
    echo "Root CA '$cn' generated in $MOUNT"
    ;;
sign)
    [ $# -eq 2 ] || usage
    csr=$1
    out=$2
    bao write -field=certificate "$MOUNT/root/sign-intermediate" \
        csr=@"$csr" use_csr_values=true format=pem_bundle ttl=43800h > "$out"
    echo "Intermediate signed: $out"
    ;;
*)
    usage
    ;;
esac
