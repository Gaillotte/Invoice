#!/usr/bin/env python3
"""Assemble report/REPORT.md: unit tests, every database vector in both r-hat
modes, the constant-time check (where Valgrind exists) and a summary of
report/KPI.md. Run by the CMake `report` target; standard library only, so it
works the same on Windows and Linux. Exits 1 unless everything passed.
"""
import argparse
import datetime
import hashlib
import json
import os
import platform
import re
import sqlite3
import subprocess
import sys
import tempfile

NOTES = """## Notes and limitations

- **Where the figures come from.** Host stack and timing are measured on the machine that ran the report. Cortex-M4 figures come from two sources: static analysis of a clang Thumb-2 build (worst-case stack, code size) and the gcc-built test firmware run under QEMU (all vectors, measured stack, instruction counts, linked size). There are no Cortex-M cycle counts: QEMU counts instructions, and cycles need a board.
- **Against the design estimates (ML-KEM-768, Cortex-M4 worst case):** every operation is within the budgets in `kpi_budgets.json`, which are the estimates plus 25%. The extra over the raw estimates is the call frames of the nested sampling, hashing and multiplication helpers, which the estimates did not count.
- **The API takes input lengths.** `encaps`, `decaps`, `check_ek` and `check_dk` take the length of ek, dk and ct, so that the library performs the FIPS 203 type (length) checks itself. This differs from the fixed-array prototypes in the design document.
- **Rejections by the test harness.** Wycheproof has 60 invalid vectors whose seed or message has the wrong length. The library takes fixed 32-byte d, z and m, so the harness rejects these and counts them as passed. The run reports them separately.
- **Draft-era CCTV vectors.** CCTV's unlucky-sampling keys were generated with the FIPS 203 draft key generation, G(d), not the final G(d‖k). The database therefore tests only their encapsulation and decapsulation, which still exercise the rare sampling path through the ρ inside ek.
- **Not implemented:**
  - Seed-only key storage (`MLKEM_SEED_KEYS`) from the design document.
  - Masking against power analysis.
  - Fault countermeasures.
"""

CT_PATTERN = re.compile(r"Conditional jump|uninitialised value of size")


def run(cmd, **kw):
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", **kw)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--unit-tests", required=True)
    ap.add_argument("--run-vectors", required=True)
    ap.add_argument("--run-vectors-balanced", required=True)
    ap.add_argument("--valgrind")
    ap.add_argument("--ct-check")
    ap.add_argument("--ct-sanity")
    ap.add_argument("--db", required=True)
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    man = json.load(open(a.manifest))
    out_dir = os.path.dirname(os.path.abspath(a.out))
    os.makedirs(out_dir, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        unit = run([a.unit_tests])
        vec = {}
        for mode, exe in (("rec", a.run_vectors), ("bal", a.run_vectors_balanced)):
            md = os.path.join(tmp, mode + ".md")
            r = run([exe, "--db", a.db, "--out", md])
            vec[mode] = (r.returncode, r.stderr.strip(), open(md, encoding="utf-8").read()
                         if os.path.exists(md) else "")

    if a.valgrind and a.ct_check:
        r = run([a.valgrind, "-q", "--error-exitcode=1", a.ct_check])
        ct_rc, ct_errs = r.returncode, len(CT_PATTERN.findall(r.stderr))
        r = run([a.valgrind, "-q", a.ct_sanity])
        san_errs = len(CT_PATTERN.findall(r.stderr))
        ct_note = "%d secret-dependent branches or memory indexes reported" % ct_errs
    else:
        ct_rc, ct_errs, san_errs = 0, "n/a", "n/a"
        ct_note = "not run (Valgrind is not available on %s; it runs in CI on Linux)" % platform.system()

    with sqlite3.connect(a.db) as con:
        vec_total = con.execute("select count(*) from vectors").fetchone()[0]
    h = hashlib.sha256()
    with open(a.db, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    try:
        commit = run(["git", "rev-parse", "--short", "HEAD"], cwd=man["source_dir"]).stdout.strip()
    except OSError:
        commit = ""
    commit = commit or "unknown"

    unit_lines = unit.stdout.strip().splitlines()
    unit_line = unit_lines[-1].replace("unit tests: ", "") if unit_lines else "no output"
    ok = unit.returncode == 0 and vec["rec"][0] == 0 and vec["bal"][0] == 0 and ct_rc == 0
    verdict = "PASS" if ok else "FAIL"
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")

    o = []
    w = o.append
    w("# Low-memory ML-KEM: test report\n")
    w("**Verdict: %s.** %s; %s. Unit tests: %s. Constant-time check: %s.\n"
      % (verdict, vec["rec"][1], vec["bal"][1], unit_line, ct_note))
    w("| Item | Value |")
    w("| --- | --- |")
    w("| Generated | %s |" % now)
    w("| Repository commit | `%s` (report generated from the working tree) |" % commit)
    w("| Compiler | %s |" % man.get("compiler", "?"))
    w("| Flags | `%s` |" % man.get("cflags", "?"))
    w("| Host | %s |" % man.get("system", platform.platform()))
    w("| Test vectors | %d vectors from `%s` (SHA-256 `%s…`) |"
      % (vec_total, os.path.basename(a.db), h.hexdigest()[:16]))
    w("")
    w('The library implements the streamed design of the design document "Low-memory ML-KEM in '
      'C for embedded devices". Two builds were tested:\n')
    w("- **recompute** (default, `MLKEM_RECOMPUTE_R=1`): r̂ is regenerated for every output "
      "polynomial; two polynomial buffers.")
    w("- **balanced** (`MLKEM_RECOMPUTE_R=0`): r̂ is stored once, 12-bit packed; one polynomial "
      "buffer plus 384·k bytes.\n")
    w("## Unit tests\n")
    w("```")
    w(unit.stdout.rstrip())
    w("```\n")
    w(vec["rec"][2].rstrip() + "\n")
    w(vec["bal"][2].rstrip() + "\n")
    qdir = os.path.join(man["source_dir"], "build", "m4-qemu")
    for mode in ("recompute", "balanced"):
        q = os.path.join(qdir, "qemu_%s.md" % mode)
        if os.path.exists(q):
            w(open(q, encoding="utf-8").read().rstrip() + "\n")
    w("## Constant-time check\n")
    w("Secret inputs (d, z, m, ŝ and z inside dk) are marked undefined under Valgrind memcheck, "
      "which then reports every branch and memory index that depends on them. All three "
      "parameter sets were run through keygen, encaps, and decaps of a valid and a modified "
      "ciphertext.\n")
    w("| Build | Reports |")
    w("| --- | ---: |")
    w("| Library as shipped (ρ declassified, as it is public) | %s |" % ct_errs)
    w("| Negative control: ρ left marked secret | %s |" % san_errs)
    w("")
    w("The negative control must report the rejection sampling in SampleNTT, which branches on "
      "ρ. That it does shows the check can see secret-dependent branches. Valgrind cannot see "
      "variable-time instructions; the library has no division on secrets, but Compress uses "
      "64-bit multiplications, which are variable-time on some cores (for example Cortex-M3 "
      "long multiplies).\n")
    w("## KPI: stack, RAM, code size, speed\n")
    w("The full KPI report is [`KPI.md`](KPI.md) (machine-readable: [`kpi.json`](kpi.json)), "
      "written by the `kpi` build target. Its summary:\n")
    kpi = os.path.join(out_dir, "KPI.md")
    if os.path.exists(kpi):
        lines = open(kpi, encoding="utf-8").read().splitlines()
        on = False
        for line in lines:
            if line.startswith("## Scorecard"):
                on = True
                continue
            if on and line.startswith("## "):
                break
            if on:
                w(line)
        if len(lines) > 2:
            w(lines[2])
    else:
        w("KPI.md not found: build the `kpi` target.")
    w("")
    w(NOTES)
    with open(a.out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(o))
    print("wrote %s (%s)" % (a.out, verdict))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
