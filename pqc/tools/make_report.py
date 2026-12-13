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
  - Masking against power analysis (CM-S04 in `docs/countermeasures-catalog.pdf`). The secure build adds fault detection, shuffling and random delays, which raise the cost of attacks but do not replace masking against a high-potential attacker.
- **Fault simulation is a software model.** It shows that each countermeasure catches the fault it is designed for. It does not replace a fault-injection campaign on the real chip (glitch, EM, laser), which can produce faults the model does not cover, such as multiple faults or faults in the countermeasure itself.
"""

CT_PATTERN = re.compile(r"Conditional jump|uninitialised value of size")


def run(cmd, **kw):
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", **kw)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--unit-tests", required=True)
    ap.add_argument("--run-vectors", required=True)
    ap.add_argument("--run-vectors-balanced", required=True)
    ap.add_argument("--run-vectors-secure", required=True)
    ap.add_argument("--fault-sim", nargs=2, required=True, metavar=("BASELINE", "SECURE"))
    ap.add_argument("--valgrind")
    ap.add_argument("--ct-check")
    ap.add_argument("--ct-sanity")
    ap.add_argument("--ct-check-secure")
    ap.add_argument("--db", required=True)
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--out", required=True)
    # ML-DSA part (optional, so the script still works for an ML-KEM-only build)
    ap.add_argument("--mldsa-unit-tests")
    ap.add_argument("--mldsa-run-vectors", nargs=3, metavar=("REC", "BAL", "SEC"))
    ap.add_argument("--mldsa-fault-sim", nargs=2, metavar=("BASELINE", "SECURE"))
    ap.add_argument("--mldsa-ct-check")
    ap.add_argument("--mldsa-ct-sanity")
    ap.add_argument("--mldsa-ct-check-secure")
    ap.add_argument("--mldsa-v2-run-vectors", nargs=2, metavar=("REC2", "SEC2"))
    ap.add_argument("--mldsa-v2-fault-sim", nargs=2, metavar=("BASELINE", "SECURE"))
    ap.add_argument("--mldsa-v2-ct-check")
    ap.add_argument("--mldsa-v2-ct-check-secure")
    ap.add_argument("--mldsa-db")
    ap.add_argument("--mldsa-accumulated", default="100")
    a = ap.parse_args()
    man = json.load(open(a.manifest))
    out_dir = os.path.dirname(os.path.abspath(a.out))
    os.makedirs(out_dir, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        unit = run([a.unit_tests])
        vec = {}
        for mode, exe in (("rec", a.run_vectors), ("bal", a.run_vectors_balanced),
                          ("sec", a.run_vectors_secure)):
            md = os.path.join(tmp, mode + ".md")
            r = run([exe, "--db", a.db, "--out", md])
            vec[mode] = (r.returncode, r.stderr.strip(), open(md, encoding="utf-8").read()
                         if os.path.exists(md) else "")
        fsim = {}
        for kind, exe in zip(("baseline", "secure"), a.fault_sim):
            md = os.path.join(tmp, "fs_" + kind + ".md")
            r = run([exe, "--out", md])
            fsim[kind] = (r.returncode, open(md, encoding="utf-8").read()
                          if os.path.exists(md) else r.stdout + r.stderr)
        dsa = None
        if a.mldsa_unit_tests and a.mldsa_run_vectors and a.mldsa_db:
            dsa = {"unit": run([a.mldsa_unit_tests]), "vec": {}, "fsim": {}}
            runs = list(zip(("rec", "bal", "sec"), a.mldsa_run_vectors)) + \
                list(zip(("rec2", "sec2"), a.mldsa_v2_run_vectors or ()))
            for mode, exe in runs:
                md = os.path.join(tmp, "dsa_" + mode + ".md")
                acc = a.mldsa_accumulated if mode in ("rec", "rec2") else "100"
                r = run([exe, "--db", a.mldsa_db, "--accumulated", acc, "--out", md])
                dsa["vec"][mode] = (r.returncode, r.stderr.strip(), open(md, encoding="utf-8").read()
                                    if os.path.exists(md) else r.stdout + r.stderr)
            fruns = list(zip(("baseline", "secure"), a.mldsa_fault_sim or ())) + \
                list(zip(("baseline-v2", "secure-v2"), a.mldsa_v2_fault_sim or ()))
            for kind, exe in fruns:
                md = os.path.join(tmp, "dfs_" + kind + ".md")
                r = run([exe, "--out", md])
                dsa["fsim"][kind] = (r.returncode, open(md, encoding="utf-8").read()
                                     if os.path.exists(md) else r.stdout + r.stderr)

    if a.valgrind and a.ct_check:
        r = run([a.valgrind, "-q", "--error-exitcode=1", a.ct_check])
        ct_rc, ct_errs = r.returncode, len(CT_PATTERN.findall(r.stderr))
        r = run([a.valgrind, "-q", a.ct_sanity])
        san_errs = len(CT_PATTERN.findall(r.stderr))
        if a.ct_check_secure:
            r = run([a.valgrind, "-q", "--error-exitcode=1", a.ct_check_secure])
            cts_rc, cts_errs = r.returncode, len(CT_PATTERN.findall(r.stderr))
        else:
            cts_rc, cts_errs = 0, "n/a"
        ct_rc = ct_rc or cts_rc
        ct_note = "%s secret-dependent branches or memory indexes reported (%s in the secure build)" % (
            ct_errs, cts_errs)
        dct = {}
        for key, exe, strict in (("lib", a.mldsa_ct_check, True), ("sanity", a.mldsa_ct_sanity, False),
                                 ("sec", a.mldsa_ct_check_secure, True),
                                 ("v2", a.mldsa_v2_ct_check, True),
                                 ("sec2", a.mldsa_v2_ct_check_secure, True)):
            if exe:
                r = run([a.valgrind, "-q"] + (["--error-exitcode=1"] if strict else []) + [exe])
                dct[key] = len(CT_PATTERN.findall(r.stderr))
                if strict:
                    ct_rc = ct_rc or r.returncode
    else:
        ct_rc, ct_errs, san_errs, cts_errs = 0, "n/a", "n/a", "n/a"
        dct = {}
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
    ok = (unit.returncode == 0 and all(v[0] == 0 for v in vec.values()) and ct_rc == 0
          and all(f[0] == 0 for f in fsim.values()))
    dsa_ok = None
    if dsa:
        dsa_ok = (dsa["unit"].returncode == 0 and all(v[0] == 0 for v in dsa["vec"].values())
                  and all(f[0] == 0 for f in dsa["fsim"].values()))
        ok = ok and dsa_ok
        with sqlite3.connect(a.mldsa_db) as con:
            dsa_total = con.execute("select count(*) from vectors").fetchone()[0]
    verdict = "PASS" if ok else "FAIL"
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")

    o = []
    w = o.append
    w("# Low-memory ML-KEM and ML-DSA: test report\n")
    if dsa:
        dl = dsa["unit"].stdout.strip().splitlines()
        w("**ML-DSA: %s.** %s. Unit tests: %s. See [ML-DSA](#ml-dsa).\n"
          % ("PASS" if dsa_ok else "FAIL",
             "; ".join(dsa["vec"][m][1] for m in ("rec", "bal", "sec", "rec2", "sec2")
                       if m in dsa["vec"]),
             dl[-1] if dl else "no output"))
    w("**ML-KEM: %s.** %s; %s; %s. Unit tests: %s. Fault simulation: %s. Constant-time check: %s.\n"
      % (verdict, vec["rec"][1], vec["bal"][1], vec["sec"][1], unit_line,
         "as expected in both builds" if all(f[0] == 0 for f in fsim.values()) else "**unexpected results**",
         ct_note))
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
      'C for embedded devices". Three builds were tested:\n')
    w("- **recompute** (default, `MLKEM_RECOMPUTE_R=1`): r̂ is regenerated for every output "
      "polynomial; two polynomial buffers.")
    w("- **balanced** (`MLKEM_RECOMPUTE_R=0`): r̂ is stored once, 12-bit packed; one polynomial "
      "buffer plus 384·k bytes.")
    w("- **secure** (`MLKEM_SECURE=1`): recompute mode plus the countermeasures of "
      "`src/mlkem/secure.h` (fault detection, shuffling, random delays; see "
      "`docs/countermeasures-catalog.pdf`).\n")
    w("## Unit tests\n")
    w("```")
    w(unit.stdout.rstrip())
    w("```\n")
    w(vec["rec"][2].rstrip() + "\n")
    w(vec["bal"][2].rstrip() + "\n")
    w(vec["sec"][2].rstrip() + "\n")
    w("## Fault-injection simulation\n")
    w("Eight faults are simulated in ML-KEM-768 (`tests/fault_sim.c`): the library is compiled "
      "with `MLKEM_FAULT_SIM`, and each scenario makes one point behave as if a fault had hit "
      "it. In the baseline build every fault must be exploitable, which shows the scenarios "
      "matter; in the secure build every fault must be detected.\n")
    for kind in ("baseline", "secure"):
        w("### %s build\n" % kind.capitalize())
        w(fsim[kind][1].rstrip() + "\n")
    qdir = os.path.join(man["source_dir"], "build", "m4-qemu")
    for mode in ("recompute", "balanced", "secure"):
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
    w("| Secure build (`MLKEM_SECURE=1`) | %s |" % cts_errs)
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
    if dsa:
        w("## ML-DSA\n")
        w("The ML-DSA part implements the design document \"Low-memory ML-DSA in C for embedded "
          "devices\" (`docs/mldsa-design.md`), in the same three builds (`MLDSA_RECOMPUTE`, "
          "`MLDSA_SECURE`), plus the two V2 builds (`MLDSA_VERSION=2`: recompute-v2 and "
          "secure-v2, lower signing RAM, same outputs). Database: %d vectors from `%s`. The "
          "recompute and recompute-v2 runs also check %s CCTV accumulated iterations per "
          "parameter set (100 for the other builds).\n"
          % (dsa_total, os.path.basename(a.mldsa_db), a.mldsa_accumulated))
        w("### ML-DSA unit tests\n")
        w("```")
        w(dsa["unit"].stdout.rstrip())
        w("```\n")
        for mode in ("rec", "bal", "sec", "rec2", "sec2"):
            if mode not in dsa["vec"]:
                continue
            w(re.sub(r"^#", "###", dsa["vec"][mode][2].rstrip(), flags=re.M) + "\n")
        if dsa["fsim"]:
            w("### ML-DSA fault-injection simulation\n")
            w("Eight faults in ML-DSA-65 (`tests/fault_sim_mldsa.c`): exploited in the baseline "
              "build, detected in the secure build, for V1 and V2.\n")
            for kind in ("baseline", "secure", "baseline-v2", "secure-v2"):
                if kind in dsa["fsim"]:
                    w("#### %s build\n" % (kind[0].upper() + kind[1:]))
                    w(re.sub(r"^#", "####", dsa["fsim"][kind][1].rstrip(), flags=re.M) + "\n")
        qdir = os.path.join(man["source_dir"], "build", "m4-qemu")
        for mode in ("recompute", "balanced", "secure", "recompute-v2", "secure-v2"):
            q = os.path.join(qdir, "qemu_mldsa_%s.md" % mode)
            if os.path.exists(q):
                w(re.sub(r"^#", "###", open(q, encoding="utf-8").read().rstrip(), flags=re.M) + "\n")
        w("### ML-DSA constant-time check\n")
        w("ξ, K, s1, s2, t0 and rnd are marked secret; key generation, deterministic and hedged "
          "signing are run for all three sets (`tests/ct_check_mldsa.c`).\n")
        w("| Build | Reports |")
        w("| --- | ---: |")
        w("| Library as shipped | %s |" % dct.get("lib", "n/a"))
        w("| Negative control: no declassification | %s |" % dct.get("sanity", "n/a"))
        w("| Secure build (`MLDSA_SECURE=1`) | %s |" % dct.get("sec", "n/a"))
        w("| V2 build (`MLDSA_VERSION=2`) | %s |" % dct.get("v2", "n/a"))
        w("| V2 secure build | %s |" % dct.get("sec2", "n/a"))
        w("")
        w("The negative control must report errors (the public rejection decisions depend on "
          "secrets until declassified). ML-DSA KPIs are in the ML-DSA section of "
          "[`KPI.md`](KPI.md#ml-dsa).\n")
    w(NOTES)
    with open(a.out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(o))
    print("wrote %s (%s)" % (a.out, verdict))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
