#!/bin/sh
# Development and test only: root CA and one institution in the same OpenBao.
# Production keeps the root in an offline OpenBao (root-ca.sh, institution.sh).
#
#   dev-init.sh <code> "<institution name>" <verify-host>
set -eu
[ $# -eq 3 ] || { sed -n '2,5p' "$0" >&2; exit 2; }
code=$1
name=$2
verify_host=$3
dir=$(dirname "$0")
work=$(mktemp -d)

sh "$dir/root-ca.sh" init "Tawqi Dev Root CA"
sh "$dir/institution.sh" csr "$code" "$name" "$work/intermediate.csr"
sh "$dir/root-ca.sh" sign "$work/intermediate.csr" "$work/intermediate.pem"
sh "$dir/institution.sh" import "$code" "$name" "$work/intermediate.pem" "$verify_host"
rm -rf "$work"
