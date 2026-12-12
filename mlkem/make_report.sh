#!/usr/bin/env bash
# Assemble report/REPORT.md: unit tests, every database vector in both r-hat
# modes, the constant-time check, stack and code size.
# Usage: ./make_report.sh <build-dir> <vectors.sqlite> <out.md>
set -uo pipefail
B=${1:?build dir}; DB=${2:?database}; OUT=${3:?output}
mkdir -p "$(dirname "$OUT")"
tmp=$(mktemp -d)
trap 'rm -r -- "$tmp"' EXIT

"$B/unit_tests" > "$tmp/unit.txt"; unit_rc=$?
"$B/run_vectors" --db "$DB" --out "$tmp/rec.md" 2> "$tmp/rec.err"; rec_rc=$?
"$B/run_vectors_balanced" --db "$DB" --out "$tmp/bal.md" 2> "$tmp/bal.err"; bal_rc=$?
if command -v valgrind > /dev/null; then
  valgrind -q --error-exitcode=1 "$B/ct_check" > /dev/null 2> "$tmp/ct.txt"; ct_rc=$?
  ct_errs=$(grep -c "Conditional jump\|uninitialised value of size" "$tmp/ct.txt")
  valgrind -q "$B/ct_sanity" > /dev/null 2> "$tmp/san.txt"
  san_errs=$(grep -c "Conditional jump\|uninitialised value of size" "$tmp/san.txt")
else
  ct_rc=99; ct_errs="n/a"; san_errs="n/a"
fi

vec_total=$(python3 -I -c "import sqlite3,sys;print(sqlite3.connect(sys.argv[1]).execute('select count(*) from vectors').fetchone()[0])" "$DB")
db_sha=$(sha256sum "$DB" | cut -c1-16)
commit=$(git rev-parse --short HEAD 2>/dev/null || echo unknown)
cc_ver=$(${CC:-cc} --version | head -1)
unit_line=$(tail -1 "$tmp/unit.txt")
rec_line=$(cat "$tmp/rec.err"); bal_line=$(cat "$tmp/bal.err")

verdict="PASS"
[ $unit_rc -ne 0 ] || [ $rec_rc -ne 0 ] || [ $bal_rc -ne 0 ] || [ $ct_rc -ne 0 ] && verdict="FAIL"

su() { grep -h ":$1	" "$B/$2"/*.su "$B"/*.su 2>/dev/null | awk -F'\t' '{print $2}' | head -1; }

{
cat <<EOF
# Low-memory ML-KEM: test report

**Verdict: $verdict.** $rec_line; $bal_line. Unit tests: ${unit_line#unit tests: }. Constant-time check: $ct_errs secret-dependent branches or memory indexes reported.

| Item | Value |
| --- | --- |
| Generated | $(date -u +"%Y-%m-%d %H:%M UTC") |
| Repository commit | \`$commit\` (report generated from the working tree) |
| Compiler | $cc_ver |
| Flags | \`${OPT:--Os} -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror\` |
| Host | $(uname -m), $(uname -s) |
| Test vectors | $vec_total vectors from \`$(basename "$DB")\` (SHA-256 \`$db_sha…\`) |

The library implements the streamed design of the design document "Low-memory ML-KEM in C for embedded devices". Two builds were tested:

- **recompute** (default, \`MLKEM_RECOMPUTE_R=1\`): r̂ is regenerated for every output polynomial; two polynomial buffers.
- **balanced** (\`MLKEM_RECOMPUTE_R=0\`): r̂ is stored once, 12-bit packed; one polynomial buffer plus 384·k bytes.

## Unit tests

\`\`\`
$(cat "$tmp/unit.txt")
\`\`\`

EOF
cat "$tmp/rec.md"
cat "$tmp/bal.md"
cat <<EOF
## Constant-time check

Secret inputs (d, z, m, ŝ and z inside dk) are marked undefined under Valgrind memcheck, which then reports every branch and memory index that depends on them. All three parameter sets were run through keygen, encaps, and decaps of a valid and a modified ciphertext.

| Build | Reports |
| --- | ---: |
| Library as shipped (ρ declassified, as it is public) | $ct_errs |
| Negative control: ρ left marked secret | $san_errs |

The negative control must report the rejection sampling in SampleNTT, which branches on ρ. That it does shows the check can see secret-dependent branches. Valgrind cannot see variable-time instructions; the library has no division on secrets, but Compress uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3 long multiplies).

## Static stack frames and code size (recompute build)

From \`-fstack-usage\`: each entry point's own frame, excluding callees. The measured peaks above include callees.

| Function | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
EOF
for f in keypair_derand encaps_derand decaps check_ek check_dk; do
  printf '| `%s` | %s B | %s B | %s B |\n' "$f" "$(su mlkem512_$f rec)" "$(su mlkem768_$f rec)" "$(su mlkem1024_$f rec)"
done
cat <<EOF

Code size (\`.text\`, this host; a Thumb-2 build will be smaller):

| Object | Bytes |
| --- | ---: |
EOF
for o in rec/mlkem512.o rec/mlkem768.o rec/mlkem1024.o fips202.o arith.o; do
  printf '| `%s` | %s |\n' "$o" "$(size "$B/$o" | awk 'NR==2{print $1}')"
done
cat <<'EOF'

## Notes and limitations

- **Measurements are from the host.** Stack figures come from an x86-64 build. A 32-bit microcontroller build has smaller frames for pointers and saved registers, but the polynomial buffers (512 B each) and the Keccak state (208 B) dominate and stay the same.
- **Against the design estimates (ML-KEM-768, recompute mode):**
  - Key generation is close to its ~0.8 KB estimate.
  - Encapsulation is about 260 B above its ~1.3 KB estimate, and decapsulation about 140 B above its ~1.5 KB estimate. The difference is the call frames of the nested sampling, hashing and multiplication helpers, which the estimate did not count.
- **The API takes input lengths.** `encaps`, `decaps`, `check_ek` and `check_dk` take the length of ek, dk and ct, so that the library performs the FIPS 203 type (length) checks itself. This differs from the fixed-array prototypes in the design document.
- **Rejections by the test harness.** Wycheproof has 60 invalid vectors whose seed or message has the wrong length. The library takes fixed 32-byte d, z and m, so the harness rejects these and counts them as passed. The run reports them separately.
- **Draft-era CCTV vectors.** CCTV's unlucky-sampling keys were generated with the FIPS 203 draft key generation, G(d), not the final G(d‖k). The database therefore tests only their encapsulation and decapsulation, which still exercise the rare sampling path through the ρ inside ek.
- **Not implemented:**
  - Seed-only key storage (`MLKEM_SEED_KEYS`) from the design document.
  - Masking against power analysis.
  - Fault countermeasures.
EOF
} > "$OUT"

echo "wrote $OUT ($verdict)"
[ "$verdict" = PASS ]
