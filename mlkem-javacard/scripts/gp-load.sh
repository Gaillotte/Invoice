#!/usr/bin/env bash
# Load, install, list or delete the ML-KEM-768 applet through the card's Issuer Security
# Domain (ISD), with GlobalPlatformPro (gp.jar) over a PC/SC reader.
#
#   scripts/gp-load.sh v1|v2 ACTION [options] [-- extra gp options]
#
# Actions
#   list      list packages and applets on the card
#   load      load the package only (LOAD); no instance is created
#   install   delete any earlier copy, load the package, create the applet instance
#   instance  create the applet instance from a package that is already loaded
#   delete    delete the applet instance and the package
#   smoke     SELECT the applet and send GET_INFO
#
# Options
#   --key HEX          ISD key (ENC = MAC = DEK). Without it, gp uses its default test key
#                      404142...4F, which only works on development cards.
#   --reader NAME      PC/SC reader (part of its name)
#   --cap FILE         CAP file (default: build/cap/mlkem-<version>.cap)
#   --gp FILE          gp.jar (default: tools/gp.jar, downloaded on first use)
#   --dry-run          print the gp commands without running them
#
# V2 install needs the issuer HMAC key, 32 bytes, in MLKEM_ISSUER_KEY (64 hex digits) or in
# a file named by --issuer-key-file. It is passed in the C9 install parameters, so it goes
# over the ISD secure channel; use a card whose ISD keys are not the defaults.
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
PKG_AID=F0504F53544D4C4B454D
APP_AID=${PKG_AID}01
GP_URL=${GP_URL:-https://github.com/martinpaljak/GlobalPlatformPro/releases/latest/download/gp.jar}

usage() { sed -n '2,25p' "$0" | sed 's/^# \{0,1\}//'; exit "${1:-1}"; }

[ $# -ge 2 ] || usage
version=$1; action=$2; shift 2
case "$version" in v1|v2) ;; *) echo "version must be v1 or v2" >&2; usage ;; esac

cap="$here/build/cap/mlkem-$version.cap"
gp_jar="$here/tools/gp.jar"
key=""; reader=""; dry=0; issuer_file=""; extra=()
while [ $# -gt 0 ]; do
    case "$1" in
        --key) key=$2; shift 2 ;;
        --reader) reader=$2; shift 2 ;;
        --cap) cap=$2; shift 2 ;;
        --gp) gp_jar=$2; shift 2 ;;
        --issuer-key-file) issuer_file=$2; shift 2 ;;
        --dry-run) dry=1; shift ;;
        --) shift; extra=("$@"); break ;;
        -h|--help) usage 0 ;;
        *) echo "unknown option: $1" >&2; usage ;;
    esac
done

common=()
[ -n "$key" ] && common+=(--key "$key")
[ -n "$reader" ] && common+=(--reader "$reader")

gp() {
    if [ $dry -eq 1 ]; then
        # never print the issuer key
        local shown=() hide=0
        for a in "$@"; do
            if [ $hide -eq 1 ]; then shown+=("<issuer key>"); hide=0; continue; fi
            [ "$a" = "--params" ] && hide=1
            shown+=("$a")
        done
        echo "gp ${shown[*]}"
        return 0
    fi
    java -jar "$gp_jar" "$@"
}

need_gp() {
    [ $dry -eq 1 ] && return 0
    if [ ! -f "$gp_jar" ]; then
        echo "Downloading GlobalPlatformPro to $gp_jar"
        mkdir -p "$(dirname "$gp_jar")"
        curl -fsSL -o "$gp_jar" "$GP_URL"
        sha256sum "$gp_jar"
    fi
}

need_cap() {
    if [ ! -f "$cap" ] && [ $dry -eq 0 ]; then
        echo "No CAP file at $cap: run 'gradle cap' first" >&2; exit 1
    fi
}

params=()
install_params() {
    [ "$version" = v2 ] || return 0
    local k
    if [ -n "$issuer_file" ]; then k=$(tr -d ' \n\r' < "$issuer_file"); else k=${MLKEM_ISSUER_KEY:-}; fi
    if ! [[ "$k" =~ ^[0-9A-Fa-f]{64}$ ]]; then
        echo "V2 needs the 32-byte issuer key: MLKEM_ISSUER_KEY or --issuer-key-file (64 hex digits)" >&2
        exit 1
    fi
    params=(--params "$k")
}

need_gp
case "$action" in
    list)
        gp "${common[@]}" --list "${extra[@]}" ;;
    load)
        need_cap
        gp "${common[@]}" --load "$cap" "${extra[@]}" ;;
    install)
        need_cap; install_params
        # --force: delete an earlier copy of the package and its instance first
        gp "${common[@]}" --force --install "$cap" "${params[@]}" "${extra[@]}" ;;
    instance)
        install_params
        gp "${common[@]}" --package "$PKG_AID" --applet "$APP_AID" --create "$APP_AID" "${params[@]}" "${extra[@]}" ;;
    delete)
        gp "${common[@]}" --delete "$APP_AID" --delete "$PKG_AID" "${extra[@]}" ;;
    smoke)
        # SELECT, then GET_INFO: expect 01|02, state, attack count, 9000
        gp "${common[@]}" --debug --apdu "00A404000B${APP_AID}" --apdu 8040000005 "${extra[@]}" ;;
    *)
        echo "unknown action: $action" >&2; usage ;;
esac
