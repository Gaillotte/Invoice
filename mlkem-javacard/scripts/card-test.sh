#!/usr/bin/env bash
# End-to-end test on a real card: install through the ISD, register a fresh peer key,
# then check Encaps against Decaps on the host, and PQ-SUCI (GET IDENTITY) against the SIDF.
#
#   scripts/card-test.sh v1|v2 [--key ISD_HEX] [--reader NAME] [--runs N] [--lock] [--keep]
#
# Steps: gradle cap hostJar -> gp-load.sh install -> mlkem-host keygen -> perso (peer key and
# the test SUPI 001-01-0123456789) -> check -> suci-check
# V2: MLKEM_ISSUER_KEY must hold the issuer key (64 hex digits); with --lock the peer key is
# locked for good, so the card can no longer be personalised again. Without --keep the applet
# and package are deleted at the end.
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
[ $# -ge 1 ] || { sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
version=$1; shift
gp_opts=(); host_opts=(); runs=5; lock=""; keep=0
while [ $# -gt 0 ]; do
    case "$1" in
        --key) gp_opts+=(--key "$2"); shift 2 ;;
        --reader) gp_opts+=(--reader "$2"); host_opts+=(--reader "$2"); shift 2 ;;
        --runs) runs=$2; shift 2 ;;
        --lock) lock=--lock; shift ;;
        --keep) keep=1; shift ;;
        *) echo "unknown option: $1" >&2; exit 1 ;;
    esac
done

cd "$here"
gradle -q cap hostJar
host() { java -jar "$here/build/libs/mlkem-host.jar" "${host_opts[@]}" "$@"; }
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT

echo "== install $version through the ISD"
scripts/gp-load.sh "$version" install "${gp_opts[@]}"
scripts/gp-load.sh "$version" smoke "${gp_opts[@]}"
echo "== fresh peer key pair"
host keygen "$work/peer"
echo "== personalise"
host perso --ek "$work/peer.ek.hex" --mcc 001 --mnc 01 --msin 0123456789 $lock
echo "== Encaps on the card, Decaps on the host"
host check --dk "$work/peer.dk.hex" --runs "$runs"
echo "== PQ-SUCI: GET IDENTITY on the card, de-concealment on the host"
host suci-check --dk "$work/peer.dk.hex" --imsi 001010123456789 --runs "$runs"
if [ $keep -eq 0 ]; then
    echo "== delete"
    scripts/gp-load.sh "$version" delete "${gp_opts[@]}"
fi
