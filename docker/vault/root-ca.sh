#!/bin/sh
# Root CA, shared by all installations (docs/deployment.md, "Vault bootstrap").
#
# Run against an OFFLINE Vault (air-gapped machine), never the production cluster.
# The root key stays in that offline Vault, which is sealed and stored after use.
#
#   root-ca.sh init "<root common name>"
#   root-ca.sh sign <intermediate.csr> <intermediate.pem>
#
# Requires VAULT_ADDR and VAULT_TOKEN.
set -eu
: "${VAULT_ADDR:?VAULT_ADDR is required}"
: "${VAULT_TOKEN:?VAULT_TOKEN is required}"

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
    vault secrets enable -path="$MOUNT" pki
    vault secrets tune -max-lease-ttl=175200h "$MOUNT"
    vault write -field=certificate "$MOUNT/root/generate/internal" \
        common_name="$cn" key_type=rsa key_bits=4096 ttl=175200h > /dev/null
    echo "Root CA '$cn' generated in $MOUNT"
    ;;
sign)
    [ $# -eq 2 ] || usage
    csr=$1
    out=$2
    vault write -field=certificate "$MOUNT/root/sign-intermediate" \
        csr=@"$csr" use_csr_values=true format=pem_bundle ttl=43800h > "$out"
    echo "Intermediate signed: $out"
    ;;
*)
    usage
    ;;
esac
