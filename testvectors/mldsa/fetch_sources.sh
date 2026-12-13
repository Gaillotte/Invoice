#!/usr/bin/env bash
# Fetch the ML-DSA test-vector sources, pinned to the commits the database was built from.
# Usage: ./fetch_sources.sh <empty-dir>
set -euo pipefail
dest=${1:?usage: fetch_sources.sh <dir>}
mkdir -p "$dest"
cd "$dest"

# name  url  commit  sparse-paths...
fetch() {
  local name=$1 url=$2 commit=$3; shift 3
  if [ -d "$name/.git" ]; then echo "$name exists, skipping"; return; fi
  git init -q "$name"
  git -C "$name" remote add origin "$url"
  git -C "$name" config core.sparseCheckout true
  git -C "$name" sparse-checkout set --no-cone "$@"
  GIT_LFS_SKIP_SMUDGE=1 git -C "$name" fetch -q --depth 1 --filter=blob:none origin "$commit"
  git -C "$name" checkout -q FETCH_HEAD
  echo "$name @ $commit"
}

fetch acvp-server https://github.com/usnistgov/ACVP-Server \
  c719d09ba78c58c8a2083f0967c23fafb2e088bc '/gen-val/json-files/ML-DSA*' '/LICENSE*'
fetch cctv https://github.com/C2SP/CCTV \
  b88c4b206254ac543df240097e0f1fcc6a664821 '/ML-DSA/'
fetch wycheproof https://github.com/C2SP/wycheproof \
  c0cfeee0654850a5f407628a00381e6e685227cd '/testvectors_v1/mldsa_*' '/schemas/mldsa_*' '/doc/mldsa.md' '/LICENSE'
fetch pqc-kat https://github.com/post-quantum-cryptography/KAT \
  f238e347b1323344208eb316df9993c923334817 '/MLDSA/' '/LICENSE*'
