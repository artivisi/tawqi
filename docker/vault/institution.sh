#!/bin/sh
# Per-institution Vault setup on the production cluster (docs/deployment.md,
# "Vault bootstrap"). Two phases, with the offline root signing in between:
#
#   institution.sh csr    <code> "<institution name>" <intermediate.csr>
#   (offline)  root-ca.sh sign <intermediate.csr> <intermediate.pem>
#   institution.sh import <code> "<institution name>" <intermediate.pem> <verify-host>
#
# Creates, for institution <code>:
#   pki-<code>                    issuing CA (O = institution name), role signer-cert
#   transit-<code>                signer keys (signer-*) and key webhook-secrets
#   policy tawqi-<code>           limited to the two mounts above
#   approle auth/approle/role/tawqi-<code>
#
# Installation config: tawqi.vault.pki-mount=pki-<code>, transit-mount=transit-<code>,
# transit-key-prefix=signer-, webhook-secret-key=webhook-secrets.
#
# Requires VAULT_ADDR and VAULT_TOKEN.
set -eu
: "${VAULT_ADDR:?VAULT_ADDR is required}"
: "${VAULT_TOKEN:?VAULT_TOKEN is required}"

usage() {
    sed -n '2,20p' "$0" >&2
    exit 2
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
    vault secrets enable -path="$pki" pki
    vault secrets tune -max-lease-ttl=43800h "$pki"
    vault write -field=csr "$pki/intermediate/generate/internal" \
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

    vault write "$pki/intermediate/set-signed" certificate=@"$pem"
    vault write "$pki/config/urls" \
        issuing_certificates="https://$verify_host/ca.pem" \
        crl_distribution_points="https://$verify_host/crl"
    # Tawqi issues through sign-verbatim: the subject (CN, title, OU, O) comes from
    # the CSR it builds; the role fixes TTL and key usage.
    vault write "$pki/roles/signer-cert" \
        allow_any_name=true enforce_hostnames=false \
        key_type=rsa key_bits=2048 max_ttl=8760h \
        key_usage=DigitalSignature,ContentCommitment ext_key_usage="" \
        no_store=false

    vault secrets enable -path="$transit" transit
    vault write -f "$transit/keys/webhook-secrets" type=aes256-gcm96

    vault policy write "tawqi-$code" - <<EOF
path "$pki/sign-verbatim/signer-cert" { capabilities = ["update"] }
path "$pki/revoke"                    { capabilities = ["update"] }
path "$pki/ca/pem"                    { capabilities = ["read"] }
path "$pki/ca_chain"                  { capabilities = ["read"] }
path "$pki/crl"                       { capabilities = ["read"] }
path "$pki/crl/pem"                   { capabilities = ["read"] }
path "$transit/keys/signer-*"         { capabilities = ["create", "read", "update"] }
path "$transit/sign/signer-*"         { capabilities = ["update"] }
path "$transit/encrypt/webhook-secrets" { capabilities = ["update"] }
path "$transit/decrypt/webhook-secrets" { capabilities = ["update"] }
EOF

    if ! vault auth list -format=json | grep -q '"approle/"'; then
        vault auth enable approle
    fi
    vault write "auth/approle/role/tawqi-$code" \
        token_policies="tawqi-$code" token_ttl=1h token_max_ttl=4h
    echo "Institution '$name' ($code) ready."
    echo "role_id:   $(vault read -field=role_id "auth/approle/role/tawqi-$code/role-id")"
    echo "secret_id: vault write -f auth/approle/role/tawqi-$code/secret-id"
    ;;
*)
    usage
    ;;
esac
