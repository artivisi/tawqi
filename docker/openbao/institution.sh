#!/bin/sh
# Per-institution OpenBao setup on the production cluster (docs/deployment.md,
# "OpenBao bootstrap"). Two phases, with the offline root signing in between:
#
#   institution.sh csr    <code> "<institution name>" <intermediate.csr>
#   (offline)  root-ca.sh sign <intermediate.csr> <intermediate.pem>
#   institution.sh import <code> "<institution name>" <intermediate.pem> <verify-host>
#
# On an existing institution, after an upgrade that adds keys or policy paths:
#   institution.sh update <code>
#
# Creates, for institution <code>:
#   pki-<code>                    issuing CA (O = institution name), role signer-cert
#   transit-<code>                signer keys (signer-*), keys webhook-secrets and totp-secrets
#   policy tawqi-<code>           limited to the two mounts above
#   approle auth/approle/role/tawqi-<code>
#
# Installation config: tawqi.openbao.pki-mount=pki-<code>, transit-mount=transit-<code>,
# transit-key-prefix=signer-, webhook-secret-key=webhook-secrets, totp-secret-key=totp-secrets.
#
# Requires BAO_ADDR and BAO_TOKEN.
set -eu
: "${BAO_ADDR:?BAO_ADDR is required}"
: "${BAO_TOKEN:?BAO_TOKEN is required}"

usage() {
    sed -n '2,23p' "$0" >&2
    exit 2
}

# Encryption keys for application secrets; existing keys are left as they are.
ensure_keys() {
    for key in webhook-secrets totp-secrets; do
        if ! bao read -format=json "$1/keys/$key" > /dev/null 2>&1; then
            bao write -f "$1/keys/$key" type=aes256-gcm96
        fi
    done
}

write_policy() {
    pki="pki-$1"
    transit="transit-$1"
    bao policy write "tawqi-$1" - <<EOF
path "$pki/sign-verbatim/signer-cert" { capabilities = ["update"] }
path "$pki/revoke"                    { capabilities = ["update"] }
path "$pki/cert/ca"                   { capabilities = ["read"] }
path "$pki/cert/ca_chain"             { capabilities = ["read"] }
path "$pki/cert/crl"                  { capabilities = ["read"] }
path "$transit/keys/signer-*"         { capabilities = ["create", "read", "update"] }
path "$transit/sign/signer-*"         { capabilities = ["update"] }
path "$transit/encrypt/webhook-secrets" { capabilities = ["update"] }
path "$transit/decrypt/webhook-secrets" { capabilities = ["update"] }
path "$transit/encrypt/totp-secrets"  { capabilities = ["update"] }
path "$transit/decrypt/totp-secrets"  { capabilities = ["update"] }
EOF
}

[ $# -ge 1 ] || usage
cmd=$1
shift

case "$cmd" in
csr)
    [ $# -eq 3 ] || usage
    code=$1
    name=$2
    out=$3
    pki="pki-$code"
    bao secrets enable -path="$pki" pki
    bao secrets tune -max-lease-ttl=43800h "$pki"
    bao write -field=csr "$pki/intermediate/generate/internal" \
        common_name="$name Signing CA" organization="$name" \
        key_type=rsa key_bits=4096 > "$out"
    echo "CSR for $pki written to $out; sign it with the offline root CA"
    ;;
import)
    [ $# -eq 4 ] || usage
    code=$1
    name=$2
    pem=$3
    verify_host=$4
    pki="pki-$code"
    transit="transit-$code"

    bao write "$pki/intermediate/set-signed" certificate=@"$pem"
    bao write "$pki/config/urls" \
        issuing_certificates="https://$verify_host/ca.pem" \
        crl_distribution_points="https://$verify_host/crl"
    # Tawqi issues through sign-verbatim: the subject (CN, title, OU, O) comes from
    # the CSR it builds; the role fixes TTL and key usage.
    bao write "$pki/roles/signer-cert" \
        allow_any_name=true enforce_hostnames=false \
        key_type=rsa key_bits=2048 max_ttl=8760h \
        key_usage=DigitalSignature,ContentCommitment ext_key_usage="" \
        no_store=false

    bao secrets enable -path="$transit" transit
    ensure_keys "$transit"
    write_policy "$code"

    if ! bao auth list -format=json | grep -q '"approle/"'; then
        bao auth enable approle
    fi
    bao write "auth/approle/role/tawqi-$code" \
        token_policies="tawqi-$code" token_ttl=1h token_max_ttl=4h
    echo "Institution '$name' ($code) ready."
    echo "role_id:   $(bao read -field=role_id "auth/approle/role/tawqi-$code/role-id")"
    echo "secret_id: bao write -f auth/approle/role/tawqi-$code/secret-id"
    ;;
update)
    [ $# -eq 1 ] || usage
    ensure_keys "transit-$1"
    write_policy "$1"
    echo "Institution $1: keys and policy up to date."
    ;;
*)
    usage
    ;;
esac
