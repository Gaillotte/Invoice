#!/usr/bin/env python3
"""Build the KPI report (stack, RAM, code size, performance) for the ML-KEM and ML-DSA library.

Run by CMake (`kpi` target and the `kpi_budgets` test). Reads the manifest
CMake writes (build/kpi_inputs.json), then:
  1. runs kpi_bench in every build mode (host stack and timing),
  2. cross-compiles the library for Cortex-M4 with clang, if available,
  3. measures code size with llvm-objdump (ELF and COFF, so Linux and Windows),
  4. computes the Cortex-M4 worst-case stack from the call graph,
  5. writes KPI.md and kpi.json, and exits 1 if a budget is exceeded.
Standard library only.
"""
import argparse, datetime, json, os, platform, re, shutil, subprocess, sys

PS = ["ML-KEM-512", "ML-KEM-768", "ML-KEM-1024"]
PSNUM = {"ML-KEM-512": "512", "ML-KEM-768": "768", "ML-KEM-1024": "1024"}
K = {"ML-KEM-512": 2, "ML-KEM-768": 3, "ML-KEM-1024": 4}
SIZES = {"ML-KEM-512": (800, 1632, 768), "ML-KEM-768": (1184, 2400, 1088),
         "ML-KEM-1024": (1568, 3168, 1568)}  # ek, dk, ct
OPS = ["keygen", "encaps", "decaps", "check_ek", "check_dk"]
MODES = ["recompute", "balanced", "secure"]
TAG = {"recompute": "rec", "balanced": "bal", "secure": "sec",
       "recompute-v2": "rec2", "secure-v2": "sec2"}
MODE_DEFS = {"recompute": ["-DMLKEM_RECOMPUTE_R=1"], "balanced": ["-DMLKEM_RECOMPUTE_R=0"],
             "secure": ["-DMLKEM_RECOMPUTE_R=1", "-DMLKEM_SECURE=1"]}
ENTRY = {"keygen": "keypair_derand", "encaps": "encaps_derand", "decaps": "decaps",
         "check_ek": "check_ek", "check_dk": "check_dk"}
DPS = ["ML-DSA-44", "ML-DSA-65", "ML-DSA-87"]
DSANUM = {"ML-DSA-44": "44", "ML-DSA-65": "65", "ML-DSA-87": "87"}
DSIZES = {"ML-DSA-44": (1312, 2560, 2420), "ML-DSA-65": (1952, 4032, 3309),
          "ML-DSA-87": (2592, 4896, 4627)}  # pk, sk, sig
DOPS = ["keygen", "sign", "verify"]
DENTRY = {"keygen": "keypair_internal", "sign": "sign", "verify": "verify"}
DMODE_DEFS = {"recompute": ["-DMLDSA_RECOMPUTE=1"], "balanced": ["-DMLDSA_RECOMPUTE=0"],
              "secure": ["-DMLDSA_RECOMPUTE=1", "-DMLDSA_SECURE=1"],
              "recompute-v2": ["-DMLDSA_RECOMPUTE=1", "-DMLDSA_VERSION=2"],
              "secure-v2": ["-DMLDSA_RECOMPUTE=1", "-DMLDSA_SECURE=1", "-DMLDSA_VERSION=2"]}
# ML-DSA modes: the three V1 modes plus the V2 builds (MLDSA_VERSION=2, lower
# signing RAM). ML-KEM has no V2: its loops keep MODES.
DMODES = ["recompute", "balanced", "secure", "recompute-v2", "secure-v2"]
V2PAIRS = [("recompute", "recompute-v2"), ("secure", "secure-v2")]
EXTERNAL_FRAME = 32  # assumed frame for libc calls (memcpy, memset, memcmp)


def tool(*names):
    for n in names:
        p = shutil.which(n)
        if p:
            return p
    return None


def run(*cmd):
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8",
                          errors="replace", check=True).stdout


FLASH_PREFIXES = (".text", ".rodata", ".rdata", ".ARM.exidx", ".ARM.extab", ".eh_frame",
                  ".pdata", ".xdata")
SECTION = re.compile(r"^\s*\d+\s+(\S+)\s+([0-9a-fA-F]{8,16})\s")


def obj_size(objdump, path):
    """(flash, data, bss) of an object from its section headers. Flash is code
    plus read-only data (constant tables, unwind tables); works for ELF and COFF."""
    flash = data = bss = 0
    for line in run(objdump, "-h", path).splitlines():
        m = SECTION.match(line)
        if not m:
            continue
        name, size = m.group(1), int(m.group(2), 16)
        if name.startswith(FLASH_PREFIXES):
            flash += size
        elif name.startswith(".data") or name.startswith(".sdata"):
            data += size
        elif name.startswith(".bss") or name.startswith(".sbss"):
            bss += size
    return flash, data, bss


def func_sizes(objdump, path):
    out = []
    for line in run(objdump, "-t", path).splitlines():
        m = re.search(r"\sF\s+\S+\s+([0-9a-fA-F]+)\s+(\S+)$", line)
        if m and int(m.group(1), 16):
            out.append((m.group(2), int(m.group(1), 16)))
    return sorted(out, key=lambda x: -x[1])


# ----------------------------------------------------------- Cortex-M4 build
ARM_TARGET = ["--target=thumbv7em-none-eabi", "-mcpu=cortex-m4", "-mthumb"]
ARM_FLAGS = ["-Os", "-std=c99", "-ffreestanding", "-fno-common", "-ffunction-sections",
             "-Wall", "-Wextra", "-Werror", "-fstack-usage"]


def build_m4(clang, src_dir, out_dir):
    """Compile the library for Cortex-M4 into out_dir. Returns False (and says
    why) if clang cannot target Arm."""
    if not clang:
        print("note: clang not found; Cortex-M4 figures skipped")
        return False
    inc = ["-I" + os.path.join(src_dir, *d.split("/"))
           for d in ("include", "src/common", "src/mlkem", "src/mldsa", "tests/stubs")]
    base = [clang] + ARM_TARGET + ARM_FLAGS + inc
    jobs = [("fips202.o", "common/fips202.c", []), ("pqc_common.o", "common/pqc_common.c", []),
            ("arith.o", "mlkem/arith.c", []), ("mldsa_shared.o", "mldsa/mldsa_shared.c", [])]
    for mode in DMODES:
        for ps in (PS if mode in MODES else ()):
            jobs.append((os.path.join(mode, "mlkem%s.o" % PSNUM[ps]), "mlkem/mlkem.c",
                         ["-DMLKEM_K=%d" % K[ps]] + MODE_DEFS[mode]))
        for ps in DPS:
            jobs.append((os.path.join(mode, "mldsa%s.o" % DSANUM[ps]), "mldsa/mldsa.c",
                         ["-DMLDSA_PS=%s" % DSANUM[ps]] + DMODE_DEFS[mode]))
    for out, src, defs in jobs:
        dst = os.path.join(out_dir, out)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        cmd = base + defs + ["-c", os.path.join(src_dir, "src", *src.split("/")), "-o", dst]
        r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
        if r.returncode:
            if out == "fips202.o":  # first job: probably no Arm target
                print("note: %s cannot build for Cortex-M4; M4 figures skipped\n%s"
                      % (clang, r.stderr.strip()[:400]))
                return False
            sys.stderr.write(r.stderr)
            raise SystemExit("Cortex-M4 build failed: " + " ".join(cmd))
    return True


# ------------------------------------------------------------ call graph
def parse_su(paths):
    frames = {}
    for p in paths:
        for line in open(p):
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 2:
                continue
            name = parts[0].rsplit(":", 1)[-1]
            frames[name] = max(frames.get(name, 0), int(parts[1]))
    return frames


def parse_calls(objdump, paths):
    """Map function -> set of called functions (direct calls and tail calls)."""
    calls, funcs = {}, set()
    head = re.compile(r"^[0-9a-f]+ <([^>]+)>:$")
    reloc = re.compile(r"R_ARM_THM_(?:CALL|JUMP24)\s+(\S+)")
    branch = re.compile(r"\s(?:bl|blx|b|b\.w|bl\.w)\s+(?:0x)?[0-9a-f]+\s+<([^>+]+)>")
    for p in paths:
        cur = None
        for line in run(objdump, "-dr", "--no-show-raw-insn", p).splitlines():
            m = head.match(line)
            if m:
                cur = m.group(1)
                funcs.add(cur)
                calls.setdefault(cur, set())
                continue
            if cur is None:
                continue
            m = reloc.search(line)
            if m:
                calls[cur].add(m.group(1))
                continue
            m = branch.search(line)
            if m and m.group(1) != cur:
                calls[cur].add(m.group(1))
    return calls, funcs


def worst_case(fn, frames, calls, funcs, memo, stack=()):
    """Worst-case stack of fn including callees, and the deepest call chain.
    Tail calls are counted as nested calls (conservative)."""
    if fn in memo:
        return memo[fn]
    if fn in stack:
        raise RuntimeError("recursion through %s" % fn)
    if fn not in funcs:  # external (libc, or a platform hook of the secure build)
        memo[fn] = (EXTERNAL_FRAME, [fn + " (external, assumed)"])
        return memo[fn]
    base = frames.get(fn, frames.get(fn.split(".")[0], 0))
    best, chain = 0, []
    for c in sorted(calls.get(fn, ())):
        w, ch = worst_case(c, frames, calls, funcs, memo, stack + (fn,))
        if w > best:
            best, chain = w, ch
    memo[fn] = (base + best, ["%s (%d B)" % (fn, base)] + chain)
    return memo[fn]


def m4_analysis(m4dir, objdump):
    out = {}
    for mode in DMODES:
        for ps in (PS if mode in MODES else ()):
            objs = [os.path.join(m4dir, "arith.o"), os.path.join(m4dir, "fips202.o"),
                    os.path.join(m4dir, "pqc_common.o"),
                    os.path.join(m4dir, mode, "mlkem%s.o" % PSNUM[ps])]
            sus = [o[:-2] + ".su" for o in objs]
            frames = parse_su(sus)
            calls, funcs = parse_calls(objdump, objs)
            memo, stack, chains = {}, {}, {}
            for op in OPS:
                fn = "mlkem%s_%s" % (PSNUM[ps], ENTRY[op])
                stack[op], chains[op] = worst_case(fn, frames, calls, funcs, memo)
            text = {os.path.basename(o): obj_size(objdump, o) for o in objs}
            out[(mode, ps)] = {"stack": stack, "chains": chains, "objects": text,
                               "functions": func_sizes(objdump, objs[3]),
                               "frames": frames}
        for ps in DPS:
            objs = [os.path.join(m4dir, "mldsa_shared.o"), os.path.join(m4dir, "fips202.o"),
                    os.path.join(m4dir, "pqc_common.o"),
                    os.path.join(m4dir, mode, "mldsa%s.o" % DSANUM[ps])]
            frames = parse_su([o[:-2] + ".su" for o in objs])
            calls, funcs = parse_calls(objdump, objs)
            memo, stack, chains = {}, {}, {}
            for op in DOPS:
                fn = "mldsa%s_%s" % (DSANUM[ps], DENTRY[op])
                stack[op], chains[op] = worst_case(fn, frames, calls, funcs, memo)
            out[(mode, ps)] = {"stack": stack, "chains": chains,
                               "objects": {os.path.basename(o): obj_size(objdump, o) for o in objs},
                               "functions": func_sizes(objdump, objs[3]), "frames": frames}
    return out


# ------------------------------------------------------------------ report
def fmt_b(n):
    return "%s B" % format(n, ",")


def cpu_name():
    try:
        for line in open("/proc/cpuinfo"):
            if line.startswith("model name"):
                return line.split(":", 1)[1].strip()
    except OSError:
        pass
    return platform.processor() or platform.machine()


def bench_exe(man, key, mode, allowed):
    """Path of a benchmark program named in the CMake manifest, checked before
    it is run: a known mode, and a regular executable file inside the build
    directory (no path taken from elsewhere, no shell)."""
    if mode not in allowed:
        raise SystemExit("kpi_report: unknown mode %r" % mode)
    bdir = os.path.realpath(man["build_dir"])
    exe = os.path.realpath(man[key][mode])
    try:
        inside = os.path.commonpath([bdir, exe]) == bdir
    except ValueError:  # different drives on Windows
        inside = False
    if not inside:
        raise SystemExit("kpi_report: %s is outside the build directory %s" % (exe, bdir))
    if not (os.path.isfile(exe) and os.access(exe, os.X_OK)):
        raise SystemExit("kpi_report: %s is not an executable file" % exe)
    return exe


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--manifest", required=True, help="kpi_inputs.json written by CMake")
    ap.add_argument("--budgets", required=True)
    ap.add_argument("--iterations", type=int, default=2000)
    ap.add_argument("--reuse-bench", action="store_true",
                    help="reuse the last benchmark JSON instead of running kpi_bench")
    ap.add_argument("--out-md", required=True)
    ap.add_argument("--out-json", required=True)
    ap.add_argument("--qemu-dir", help="build folder of the m4-qemu preset, for the measured "
                    "Cortex-M4 figures (default: build/m4-qemu next to this build)")
    a = ap.parse_args()
    with open(a.manifest) as f:
        man = json.load(f)
    bdir = man["build_dir"]

    bench, meta = {}, {}
    for mode in MODES:
        path = os.path.join(bdir, "kpi_%s.json" % mode)
        if not (a.reuse_bench and os.path.exists(path)):
            exe = bench_exe(man, "bench", mode, MODES)
            subprocess.run([exe, "--iterations", str(a.iterations), "--out", path],
                           shell=False, check=True)
        doc = json.load(open(path))
        meta[doc["mode"]] = doc
        for r in doc["results"]:
            bench[(doc["mode"], r["ps"], r["op"])] = r
    dmeta = {}
    for mode in DMODES:
        path = os.path.join(bdir, "kpi_mldsa_%s.json" % mode)
        if not (a.reuse_bench and os.path.exists(path)):
            exe = bench_exe(man, "bench_mldsa", mode, DMODES)
            subprocess.run([exe, "--iterations", str(max(20, a.iterations // 10)),
                            "--out", path], shell=False, check=True)
        doc = json.load(open(path))
        dmeta[doc["mode"]] = doc
        for r in doc["results"]:
            bench[(doc["mode"], r["ps"], r["op"])] = r
    budgets = json.load(open(a.budgets))

    objdump = man.get("objdump") or tool("llvm-objdump", "llvm-objdump-20", "llvm-objdump-19",
                                         "llvm-objdump-18", "llvm-objdump-17")
    if not objdump:
        raise SystemExit("llvm-objdump not found: install LLVM (it is needed for code size)")
    m4dir = os.path.join(bdir, "m4")
    have_m4 = build_m4(man.get("arm_clang") or tool("clang"), man["source_dir"], m4dir)
    m4 = m4_analysis(m4dir, objdump) if have_m4 else {}

    # Measured Cortex-M4 figures from the QEMU tests (ctest --preset m4-qemu), if run.
    qdir = a.qemu_dir or os.path.join(man["source_dir"], "build", "m4-qemu")
    qemu = {}
    for mode in MODES:
        path = os.path.join(qdir, "qemu_%s.json" % mode)
        if os.path.exists(path):
            doc = json.load(open(path))
            doc["file_time"] = datetime.datetime.fromtimestamp(
                os.path.getmtime(path), datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
            doc["by"] = {(r["ps"], r["op"]): r for r in doc["results"]}
            qemu[mode] = doc

    dqemu = {}
    for mode in DMODES:
        path = os.path.join(qdir, "qemu_mldsa_%s.json" % mode)
        if os.path.exists(path):
            doc = json.load(open(path))
            doc["by"] = {(r["ps"], r["op"]): r for r in doc["results"]}
            dqemu[mode] = doc

    def q_flash(mode, ps):
        cs = qemu[mode].get("code_size", {})
        tag = TAG[mode]
        parts = ("fwlib_common", "fwlib_%s_%s" % (tag, PSNUM[ps]))
        if not all(p in cs for p in parts):
            return None
        return sum(cs[p]["flash"] for p in parts)

    host = {}
    common = [o for o in re.split(r"[;,]", man["host_objects"]["common"]) if o]
    for mode in MODES:
        sub = TAG[mode]
        for ps in PS:
            objs = common + [man["host_objects"]["%s_%s" % (sub, PSNUM[ps])]]
            host[(mode, ps)] = {}
            for o in objs:
                name = os.path.basename(o)
                for ext in (".c.o", ".c.obj"):
                    if name.endswith(ext):
                        name = name[:-len(ext)] + ".o"
                if name == "mlkem.o":
                    name = "mlkem%s.o" % PSNUM[ps]
                host[(mode, ps)][name] = obj_size(objdump, o)
    dcommon = common[:2] + [o for o in re.split(r"[;,]", man["host_objects"].get("mldsa_common", "")) if o]
    for mode in DMODES:
        for ps in DPS:
            key = "mldsa_%s_%s" % (TAG[mode], DSANUM[ps])
            objs = [o for o in dcommon if "arith" not in os.path.basename(o)] + \
                [man["host_objects"][key]] if key in man["host_objects"] else []
            host[(mode, ps)] = {os.path.basename(o): obj_size(objdump, o) for o in objs}

    # ---- budget checks
    checks = []
    for ps, modes in budgets.get("stack_bytes", {}).items():
        for mode, ops in modes.items():
            for op, limit in ops.items():
                if have_m4:
                    got = m4[(mode, ps)]["stack"][op]
                    src = "Cortex-M4 worst case"
                else:
                    got = bench[(mode, ps, op)]["stack_bytes"]
                    src = "host measured"
                checks.append({"what": "stack %s %s %s" % (ps, mode, op), "limit": limit,
                               "value": got, "source": src, "ok": got <= limit})
    flash_limit = budgets.get("code_flash_bytes")
    if flash_limit and have_m4:
        for mode in MODES:
            for ps in PS:
                got = sum(v[0] for v in m4[(mode, ps)]["objects"].values())
                checks.append({"what": "flash %s %s" % (ps, mode), "limit": flash_limit,
                               "value": got, "source": "Cortex-M4 .text", "ok": got <= flash_limit})
    failed = [c for c in checks if not c["ok"]]

    md = []
    w = md.append
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    rec = meta.get("recompute", {})
    w("# Low-memory ML-KEM and ML-DSA: KPI report\n")
    w("ML-KEM sections first; ML-DSA from [ML-DSA](#ml-dsa) on.\n")
    if checks:
        verdict = ("All %d budgets met." % len(checks)) if not failed else \
                  ("**%d of %d budgets exceeded.**" % (len(failed), len(checks)))
    else:
        verdict = "No budgets set."
    w("%s Generated %s by the `kpi` build target.\n" % (verdict, now))

    # ---- scorecard
    w("## Scorecard: ML-KEM-768, default (recompute) mode\n")
    w("| KPI | keygen | encaps | decaps |")
    w("| --- | ---: | ---: | ---: |")
    if have_m4:
        s = m4[("recompute", "ML-KEM-768")]["stack"]
        w("| Worst-case stack, Cortex-M4 | %s | %s | %s |" % tuple(fmt_b(s[o]) for o in OPS[:3]))
    if "recompute" in qemu:
        q = qemu["recompute"]["by"]
        w("| Peak stack, Cortex-M4 under QEMU (measured) | %s | %s | %s |" %
          tuple(fmt_b(q[("ML-KEM-768", o)]["stack_bytes"]) for o in OPS[:3]))
    w("| Peak stack, host (measured) | %s | %s | %s |" %
      tuple(fmt_b(bench[("recompute", "ML-KEM-768", o)]["stack_bytes"]) for o in OPS[:3]))
    w("| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |")
    w("| Median time, host | %s | %s | %s |" %
      tuple("%.0f µs" % bench[("recompute", "ML-KEM-768", o)]["us_median"] for o in OPS[:3]))
    if "recompute" in qemu:
        q = qemu["recompute"]["by"]
        w("| Instructions, Cortex-M4 under QEMU | %s | %s | %s |" %
          tuple(format(q[("ML-KEM-768", o)]["insn_median"], ",") for o in OPS[:3]))
    if have_m4:
        fl = sum(v[0] for v in m4[("recompute", "ML-KEM-768")]["objects"].values())
        line = "\nCode size (flash), Cortex-M4, ML-KEM-768 alone: **%s** (clang objects)" % fmt_b(fl)
        if "recompute" in qemu and q_flash("recompute", "ML-KEM-768"):
            line += ", **%s** linked with gcc in the QEMU firmware" % fmt_b(q_flash("recompute", "ML-KEM-768"))
        w(line + ".")
    if qemu:
        v = qemu.get("recompute", next(iter(qemu.values())))["vectors"]
        w("\nOn the emulated Cortex-M4: %d of %d database vectors passed%s." % (
            v["passed"], v["total"],
            "" if v.get("sample_every", 1) == 1 else " (every %dth vector)" % v["sample_every"]))
    w("")

    # ---- secure build cost
    w("## Cost of the secure build (ML-KEM-768)\n")
    w("The secure build (`MLKEM_SECURE=1`, recompute mode) adds the countermeasures of "
      "`src/mlkem/secure.h`: redundant decryption, re-encryption and encapsulation, hardened "
      "comparison and selection, loop and control-flow checks, a pairwise consistency test "
      "after key generation, shuffling and random delays "
      "(see `docs/countermeasures-catalog.pdf`). Baseline = default recompute build.\n")
    w("| KPI | Operation | Baseline | Secure | Ratio |")
    w("| --- | --- | ---: | ---: | ---: |")
    ps7 = "ML-KEM-768"

    def cost_row(label, op, a, b, fmt):
        ratio = ("%.2f×" % (b / a)) if a else "—"
        w("| %s | %s | %s | %s | %s |" % (label, op, fmt(a), fmt(b), ratio))
    for op in OPS[:3]:
        if have_m4:
            cost_row("Worst-case stack, Cortex-M4", op, m4[("recompute", ps7)]["stack"][op],
                     m4[("secure", ps7)]["stack"][op], fmt_b)
    for op in OPS[:3]:
        if "recompute" in qemu and "secure" in qemu:
            cost_row("Instructions, Cortex-M4 under QEMU", op,
                     qemu["recompute"]["by"][(ps7, op)]["insn_median"],
                     qemu["secure"]["by"][(ps7, op)]["insn_median"], lambda v: format(v, ","))
    for op in OPS[:3]:
        cost_row("Median time, host", op, bench[("recompute", ps7, op)]["us_median"],
                 bench[("secure", ps7, op)]["us_median"], lambda v: "%.0f µs" % v)
    if have_m4:
        cost_row("Code size, Cortex-M4 (clang objects)", "all",
                 sum(v[0] for v in m4[("recompute", ps7)]["objects"].values()),
                 sum(v[0] for v in m4[("secure", ps7)]["objects"].values()), fmt_b)
    if "recompute" in qemu and "secure" in qemu and q_flash("recompute", ps7) and q_flash("secure", ps7):
        cost_row("Linked flash, QEMU firmware (gcc)", "all", q_flash("recompute", ps7),
                 q_flash("secure", ps7), fmt_b)
    w("\nThe secure build's key generation includes the pairwise consistency test (an "
      "encapsulation and a decapsulation), and its stack is the larger of key generation and "
      "that decapsulation. Calls to the platform hooks (`pqc_platform_random32`, "
      "`pqc_platform_fault`) are counted as %d B each in the worst case.\n" % EXTERNAL_FRAME)

    # ---- budgets
    w("## Budgets\n")
    if checks:
        w("Checked against `kpi_budgets.json`.\n")
        w("| Budget | Limit | Value | Source | Status |")
        w("| --- | ---: | ---: | --- | --- |")
        for c in checks:
            w("| %s | %s | %s | %s | %s |" % (c["what"], fmt_b(c["limit"]), fmt_b(c["value"]),
                                             c["source"], "met" if c["ok"] else "**exceeded**"))
    else:
        w("No budgets set in `kpi_budgets.json`.")
    w("")

    # ---- stack
    w("## Stack\n")
    if have_m4:
        w("Worst-case stack on a Cortex-M4: each function's frame from `-fstack-usage`, summed "
          "along the deepest path of the call graph read from the object code. Tail calls count "
          "as nested calls, and libc calls (`memcpy`, `memset`, `memcmp`) as %d B each, so the "
          "figure is an upper bound. No recursion and no indirect calls exist.\n" % EXTERNAL_FRAME)
        w("| Mode | Parameter set | keygen | encaps | decaps | check_ek | check_dk |")
        w("| --- | --- | ---: | ---: | ---: | ---: | ---: |")
        for mode in MODES:
            for ps in PS:
                s = m4[(mode, ps)]["stack"]
                w("| %s | %s | %s |" % (mode, ps, " | ".join(fmt_b(s[o]) for o in OPS)))
        w("")
        ch = m4[("recompute", "ML-KEM-768")]["chains"]["decaps"]
        w("Deepest path, ML-KEM-768 decaps (recompute): " + " → ".join(ch) + ".\n")
    w("Measured peak stack on the host (%s, %s, `%s`): stack painted, call made, deepest byte "
      "found, empty call (%d B) subtracted. \"negligible\" means no deeper than the empty call.\n"
      % (man.get("system", "?"), rec.get("compiler", "?"), rec.get("cflags", "?"),
         rec.get("stack_baseline_bytes", 0)))
    w("| Mode | Parameter set | keygen | encaps | decaps | check_ek | check_dk |")
    w("| --- | --- | ---: | ---: | ---: | ---: | ---: |")
    for mode in MODES:
        for ps in PS:
            cells = []
            for o in OPS:
                v = bench[(mode, ps, o)]["stack_bytes"]
                cells.append(fmt_b(v) if v else "negligible")
            w("| %s | %s | %s |" % (mode, ps, " | ".join(cells)))
    w("")

    # ---- RAM
    w("## RAM footprint\n")
    src = "Cortex-M4 worst-case stack" if have_m4 else "host measured stack"
    w("Total RAM for one operation = library stack (%s) + static RAM (none) + the buffers the "
      "caller must provide. Encapsulation counts ek in RAM; it can stay in flash, which saves "
      "its size.\n" % src)
    w("| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |")
    w("| --- | --- | --- | ---: | ---: | ---: |")
    ram = {}
    for mode in MODES:
        for ps in PS:
            ek, dk, ct = SIZES[ps]
            bufs = {"keygen": ek + dk + 64, "encaps": ek + ct + 32 + 32, "decaps": dk + ct + 32}
            for op in ("keygen", "encaps", "decaps"):
                st = m4[(mode, ps)]["stack"][op] if have_m4 else bench[(mode, ps, op)]["stack_bytes"]
                ram[(mode, ps, op)] = (st, bufs[op], st + bufs[op])
                w("| %s | %s | %s | %s | %s | %s |" % (mode, ps, op, fmt_b(st), fmt_b(bufs[op]),
                                                     fmt_b(st + bufs[op])))
    w("\nCaller buffers: keygen = ek + dk + d,z; encaps = ek + ct + m + shared key; "
      "decaps = dk + ct + shared key.\n")

    # ---- code size
    w("## Code size\n")
    if have_m4:
        w("Cortex-M4, Thumb-2, clang `-Os` (`.text` including constant tables; `.data` and "
          "`.bss` are zero). One parameter set needs the shared Keccak and helper objects, the "
          "ML-KEM arithmetic object, and its own ML-KEM object.\n")
        w("| Mode | Parameter set | Keccak and helpers (fips202.o, pqc_common.o) | Arithmetic (arith.o) | ML-KEM | Total flash |")
        w("| --- | --- | ---: | ---: | ---: | ---: |")
        for mode in MODES:
            for ps in PS:
                o = m4[(mode, ps)]["objects"]
                mk = o["mlkem%s.o" % PSNUM[ps]][0]
                tot = sum(v[0] for v in o.values())
                w("| %s | %s | %s | %s | %s | %s |" % (mode, ps, fmt_b(o["fips202.o"][0] + o["pqc_common.o"][0]),
                                                     fmt_b(o["arith.o"][0]), fmt_b(mk), fmt_b(tot)))
        allps = sum(m4[("recompute", ps)]["objects"]["mlkem%s.o" % PSNUM[ps]][0] for ps in PS) + \
            m4[("recompute", "ML-KEM-768")]["objects"]["fips202.o"][0] + \
            m4[("recompute", "ML-KEM-768")]["objects"]["pqc_common.o"][0] + \
            m4[("recompute", "ML-KEM-768")]["objects"]["arith.o"][0]
        w("\nAll three parameter sets in one image (recompute): %s.\n" % fmt_b(allps))
        w("Largest functions, ML-KEM-768 object (recompute), Cortex-M4:\n")
        w("| Function | Size |")
        w("| --- | ---: |")
        for name, sz in m4[("recompute", "ML-KEM-768")]["functions"][:10]:
            w("| `%s` | %s |" % (name, fmt_b(sz)))
        w("")
    w("Host (%s), %s `%s`:\n" % (man.get("system", "?"), rec.get("compiler", "?"),
                                   rec.get("cflags", "?")))
    w("| Mode | Parameter set | Code + constants | `.data` + `.bss` |")
    w("| --- | --- | ---: | ---: |")
    for mode in MODES:
        for ps in PS:
            o = host[(mode, ps)]
            w("| %s | %s | %s | %s |" % (mode, ps, fmt_b(sum(v[0] for v in o.values())),
                                        fmt_b(sum(v[1] + v[2] for v in o.values()))))
    w("")

    # ---- performance
    w("## Performance\n")
    w("Host: %s, one thread, %d timed calls per operation after 20 warm-up calls. "
      "Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not "
      "core cycles). No Cortex-M timings: the build has no board or emulator to run them on. "
      "On a target, read the DWT cycle counter around each call.\n"
      % (cpu_name(), rec.get("iterations", 0)))
    w("| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |")
    w("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |")
    for mode in MODES:
        for ps in PS:
            for op in OPS:
                r = bench[(mode, ps, op)]
                ops = 1e6 / r["us_median"] if r["us_median"] > 0 else 0
                w("| %s | %s | %s | %.1f µs | %.1f µs | %.1f µs | %.1f µs | %s | %s |" % (
                    mode, ps, op, r["us_median"], r["us_min"], r["us_mean"], r["us_p95"],
                    format(int(ops), ","), format(r["tsc_median"], ",")))
    w("\nSpeed of balanced mode relative to recompute (median time ratio):\n")
    w("| Parameter set | keygen | encaps | decaps |")
    w("| --- | ---: | ---: | ---: |")
    for ps in PS:
        w("| %s | %s |" % (ps, " | ".join(
            "%.2f×" % (bench[("recompute", ps, o)]["us_median"] / bench[("balanced", ps, o)]["us_median"])
            for o in OPS[:3])))
    w("")

    # ---- Cortex-M4 under QEMU
    w("## Cortex-M4 under QEMU (measured)\n")
    if not qemu:
        w("Not run in this build. Run `ctest --preset m4-qemu` (or `make qemu`), then build the "
          "`kpi` target again; the figures are read from `build/m4-qemu/qemu_*.json`.\n")
    else:
        any_doc = next(iter(qemu.values()))
        w("The test firmware (`target/`) runs every database vector on QEMU's `%s` machine "
          "(Cortex-M4), built with arm-none-eabi-gcc `-Os`. Stack is measured on the target by "
          "painting; instructions come from SysTick under `-icount`. Results from %s.\n"
          % (any_doc.get("where", "?").replace("QEMU ", ""), any_doc["file_time"]))
        w("| Mode | Vectors passed |")
        w("| --- | ---: |")
        for mode in MODES:
            if mode in qemu:
                v = qemu[mode]["vectors"]
                w("| %s | %d of %d%s |" % (mode, v["passed"], v["total"],
                                          "" if v.get("sample_every", 1) == 1
                                          else " (every %dth)" % v["sample_every"]))
        w("")
        w("Measured stack on the target against the static worst case of the clang build, and "
          "instructions per call (median). Instruction counts are not cycles: on a real "
          "Cortex-M4 loads, multiplies, taken branches and flash wait states add cycles.\n")
        w("| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions |")
        w("| --- | --- | --- | ---: | ---: | ---: |")
        for mode in MODES:
            if mode not in qemu:
                continue
            for ps in PS:
                for op in OPS[:3]:
                    r = qemu[mode]["by"].get((ps, op))
                    if not r:
                        continue
                    wc = fmt_b(m4[(mode, ps)]["stack"][op]) if have_m4 else "—"
                    ins = format(r["insn_median"], ",") if r["insn_median"] is not None else "—"
                    w("| %s | %s | %s | %s | %s | %s |" % (mode, ps, op, fmt_b(r["stack_bytes"]),
                                                         wc, ins))
        w("")
        w("Linked flash of the library in the firmware (gcc, `--gc-sections`; Keccak and "
          "arithmetic plus one parameter set). `memcpy`, `memset` and `memcmp` from newlib-nano "
          "add %s for the whole firmware.\n"
          % fmt_b(any_doc.get("code_size", {}).get("libc", {}).get("flash", 0)))
        w("| Mode | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |")
        w("| --- | ---: | ---: | ---: |")
        for mode in MODES:
            if mode in qemu:
                w("| %s | %s |" % (mode, " | ".join(
                    fmt_b(q_flash(mode, ps)) if q_flash(mode, ps) else "—" for ps in PS)))
        w("")

    # ================================================================ ML-DSA
    w("## ML-DSA\n")
    drec = dmeta.get("recompute", {})
    p65 = "ML-DSA-65"
    w("### Scorecard: ML-DSA-65, default (recompute) mode\n")
    w("| KPI | keygen | sign | verify |")
    w("| --- | ---: | ---: | ---: |")
    if have_m4:
        w("| Worst-case stack, Cortex-M4 | %s |" % " | ".join(
            fmt_b(m4[("recompute", p65)]["stack"][o]) for o in DOPS))
    w("| Peak stack, host (measured) | %s |" % " | ".join(
        fmt_b(bench[("recompute", p65, o)]["stack_bytes"]) for o in DOPS))
    w("| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |")
    if "recompute" in dqemu:
        q = dqemu["recompute"]["by"]
        w("| Peak stack, Cortex-M4 under QEMU (measured) | %s |" % " | ".join(
            fmt_b(q[(p65, o)]["stack_bytes"]) if (p65, o) in q else "—" for o in DOPS))
    w("| Mean time, host | %s |" % " | ".join(
        "%.0f µs" % bench[("recompute", p65, o)]["us_mean"] for o in DOPS))
    if "recompute" in dqemu:
        w("| Instructions, Cortex-M4 under QEMU (median) | %s |" % " | ".join(
            format(q[(p65, o)]["insn_median"], ",") if (p65, o) in q and q[(p65, o)]["insn_median"]
            else "—" for o in DOPS))
    if have_m4:
        fl = sum(v[0] for v in m4[("recompute", p65)]["objects"].values())
        w("\nCode size (flash), Cortex-M4, ML-DSA-65 alone: **%s** (clang objects)." % fmt_b(fl))
        both = sum(m4[("recompute", ps)]["objects"]["mlkem%s.o" % PSNUM[ps]][0] for ps in PS) + \
            sum(m4[("recompute", ps)]["objects"]["mldsa%s.o" % DSANUM[ps]][0] for ps in DPS)
        o768 = m4[("recompute", "ML-KEM-768")]["objects"]
        both += o768["fips202.o"][0] + o768["pqc_common.o"][0] + o768["arith.o"][0] + \
            m4[("recompute", p65)]["objects"]["mldsa_shared.o"][0]
        one = o768["fips202.o"][0] + o768["pqc_common.o"][0] + o768["arith.o"][0] + \
            o768["mlkem768.o"][0] + sum(m4[("recompute", p65)]["objects"][k][0]
                                         for k in ("mldsa_shared.o", "mldsa65.o"))
        w("ML-KEM-768 and ML-DSA-65 together, sharing Keccak: **%s**. All six parameter sets "
          "in one image: **%s**." % (fmt_b(one), fmt_b(both)))
    w("")
    w("### Stack\n")
    if have_m4:
        w("Worst-case stack on a Cortex-M4, same method as for ML-KEM (call graph of the object "
          "code plus `-fstack-usage` frames; an upper bound). `sign` and `verify` are the pure "
          "interface with a context, so the figure includes computing μ.\n")
        w("| Mode | Parameter set | keygen | sign | verify |")
        w("| --- | --- | ---: | ---: | ---: |")
        for mode in DMODES:
            for ps in DPS:
                st = m4[(mode, ps)]["stack"]
                w("| %s | %s | %s |" % (mode, ps, " | ".join(fmt_b(st[o]) for o in DOPS)))
        w("")
        w("Deepest path, ML-DSA-65 sign (recompute): " +
          " → ".join(m4[("recompute", p65)]["chains"]["sign"]) + ".\n")
    w("Measured peak stack on the host:\n")
    w("| Mode | Parameter set | keygen | sign | verify |")
    w("| --- | --- | ---: | ---: | ---: |")
    for mode in DMODES:
        for ps in DPS:
            w("| %s | %s | %s |" % (mode, ps, " | ".join(
                fmt_b(bench[(mode, ps, o)]["stack_bytes"]) for o in DOPS)))
    w("")
    w("### RAM footprint\n")
    w("Library stack plus the buffers the caller provides. The message is streamed into μ "
      "(`mldsa_mu_*`), so it does not count. The secret key may stay in flash when signing "
      "(it is only read), and the public key when verifying; the totals below count both "
      "keys in RAM.\n")
    w("| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |")
    w("| --- | --- | --- | ---: | ---: | ---: |")
    dram = {}
    for mode in DMODES:
        for ps in DPS:
            pk, sk, sg = DSIZES[ps]
            bufs = {"keygen": pk + sk + 32, "sign": sk + sg + 32, "verify": pk + sg}
            for op in DOPS:
                st = m4[(mode, ps)]["stack"][op] if have_m4 else bench[(mode, ps, op)]["stack_bytes"]
                dram[(mode, ps, op)] = st + bufs[op]
                w("| %s | %s | %s | %s | %s | %s |" % (mode, ps, op, fmt_b(st), fmt_b(bufs[op]),
                                                     fmt_b(st + bufs[op])))
    w("\nCaller buffers: keygen = pk + sk + ξ; sign = sk + signature + rnd; verify = pk + "
      "signature.\n")
    w("### Code size\n")
    if have_m4:
        w("Cortex-M4, Thumb-2, clang `-Os`. One parameter set needs Keccak and the helpers "
          "(shared with ML-KEM), `mldsa_shared.o` (NTT, μ) and its own object.\n")
        w("| Mode | Parameter set | Keccak and helpers | NTT and μ (mldsa_shared.o) | ML-DSA | Total flash |")
        w("| --- | --- | ---: | ---: | ---: | ---: |")
        for mode in DMODES:
            for ps in DPS:
                o = m4[(mode, ps)]["objects"]
                w("| %s | %s | %s | %s | %s | %s |" % (
                    mode, ps, fmt_b(o["fips202.o"][0] + o["pqc_common.o"][0]),
                    fmt_b(o["mldsa_shared.o"][0]), fmt_b(o["mldsa%s.o" % DSANUM[ps]][0]),
                    fmt_b(sum(v[0] for v in o.values()))))
        w("\nLargest functions, ML-DSA-65 object (recompute), Cortex-M4:\n")
        w("| Function | Size |")
        w("| --- | ---: |")
        for name, sz in m4[("recompute", p65)]["functions"][:10]:
            w("| `%s` | %s |" % (name, fmt_b(sz)))
        w("")
    w("### Performance\n")
    w("Host: %s, one thread, %d timed calls per operation after 5 warm-up calls. Each signing "
      "call signs a different message, so its time includes a varying number of rejected "
      "attempts: the **mean** is the expected signing time, min and p95 show the spread. Key "
      "generation and verification do not vary much.\n" % (cpu_name(), drec.get("iterations", 0)))
    w("| Mode | Parameter set | Operation | Mean | Median | Min | p95 | Max |")
    w("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |")
    for mode in DMODES:
        for ps in DPS:
            for op in DOPS:
                r = bench[(mode, ps, op)]
                w("| %s | %s | %s | %.0f µs | %.0f µs | %.0f µs | %.0f µs | %.0f µs |" % (
                    mode, ps, op, r["us_mean"], r["us_median"], r["us_min"], r["us_p95"], r["us_max"]))
    w("\nSpeed of balanced mode relative to recompute (mean time ratio):\n")
    w("| Parameter set | keygen | sign | verify |")
    w("| --- | ---: | ---: | ---: |")
    for ps in DPS:
        w("| %s | %s |" % (ps, " | ".join(
            "%.2f×" % (bench[("recompute", ps, o)]["us_mean"] / bench[("balanced", ps, o)]["us_mean"])
            for o in DOPS)))
    w("")
    w("### Cortex-M4 under QEMU (measured)\n")
    if not dqemu:
        w("Not run in this build (`ctest --preset m4-qemu`, then build `kpi` again).\n")
    else:
        w("Same firmware as for ML-KEM (both algorithms in one image), every ML-DSA vector. "
          "Signing instructions vary with the number of rejected attempts: the median is over "
          "the database's signing calls, and min and max show the spread.\n")
        w("| Mode | Vectors passed |")
        w("| --- | ---: |")
        for mode in DMODES:
            if mode in dqemu:
                v = dqemu[mode]["vectors"]
                w("| %s | %d of %d%s |" % (mode, v["passed"], v["total"],
                                          "" if v.get("sample_every", 1) == 1
                                          else " (every %dth)" % v["sample_every"]))
        w("")
        w("| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions (median) | Min | Max |")
        w("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |")
        f = lambda v: "—" if v is None else format(v, ",")
        for mode in DMODES:
            if mode not in dqemu:
                continue
            for ps in DPS:
                for op in DOPS:
                    r = dqemu[mode]["by"].get((ps, op))
                    if not r:
                        continue
                    wc = fmt_b(m4[(mode, ps)]["stack"][op]) if have_m4 else "—"
                    w("| %s | %s | %s | %s | %s | %s | %s | %s |" % (
                        mode, ps, op, fmt_b(r["stack_bytes"]), wc, f(r["insn_median"]),
                        f(r["insn_min"]), f(r["insn_max"])))
        w("")
        cs = next(iter(dqemu.values())).get("code_size", {})
        if cs:
            w("Linked flash in the firmware (gcc, `--gc-sections`), ML-DSA parts:\n")
            w("| Part | Flash |")
            w("| --- | ---: |")
            for k, v in sorted(cs.items()):
                if "mldsa" in k or k == "fwlib_common":
                    w("| `%s` | %s |" % (k, fmt_b(v["flash"])))
            w("")

    w("### V1 and V2 (`MLDSA_VERSION`)\n")
    w("V2 (`-DMLDSA_VERSION=2`, libraries `pqc_v2` and `pqc_v2_secure`) keeps the challenge c "
      "as two 32-byte bit masks instead of its 1 KB NTT form, computes c·s2 and c·t0 one "
      "coefficient at a time, writes the hints straight into the signature buffer, and keeps "
      "the key-generation seeds out of the caller's frame. Outputs are byte-identical to V1; "
      "the price is signing time. Only the recompute and secure modes have a V2.\n")
    w("| Parameter set | Pair | KPI | Operation | V1 | V2 | V2 / V1 |")
    w("| --- | --- | --- | --- | ---: | ---: | ---: |")
    def v2_row(ps, pair, label, op, a, b, fmt):
        ratio = ("%.2f×" % (b / a)) if a else "—"
        w("| %s | %s | %s | %s | %s | %s | %s |" % (ps, pair, label, op, fmt(a), fmt(b), ratio))
    for ps in DPS:
        for v1, v2 in V2PAIRS:
            pair = "%s → %s" % (v1, v2)
            for op in DOPS:
                if have_m4:
                    v2_row(ps, pair, "Worst-case stack, Cortex-M4", op,
                           m4[(v1, ps)]["stack"][op], m4[(v2, ps)]["stack"][op], fmt_b)
            for op in DOPS:
                if v1 in dqemu and v2 in dqemu and (ps, op) in dqemu[v2]["by"] \
                        and (ps, op) in dqemu[v1]["by"]:
                    v2_row(ps, pair, "Peak stack, Cortex-M4 under QEMU", op,
                           dqemu[v1]["by"][(ps, op)]["stack_bytes"],
                           dqemu[v2]["by"][(ps, op)]["stack_bytes"], fmt_b)
            if v1 in dqemu and v2 in dqemu and (ps, "sign") in dqemu[v2]["by"]:
                v2_row(ps, pair, "Instructions, Cortex-M4 under QEMU", "sign",
                       dqemu[v1]["by"][(ps, "sign")]["insn_median"],
                       dqemu[v2]["by"][(ps, "sign")]["insn_median"], lambda v: format(v, ","))
            v2_row(ps, pair, "Mean time, host", "sign", bench[(v1, ps, "sign")]["us_mean"],
                   bench[(v2, ps, "sign")]["us_mean"], lambda v: "%.0f µs" % v)
            if have_m4:
                v2_row(ps, pair, "Code size, Cortex-M4", "all",
                       sum(v[0] for v in m4[(v1, ps)]["objects"].values()),
                       sum(v[0] for v in m4[(v2, ps)]["objects"].values()), fmt_b)
    w("")

    w("### Cost of the secure build (ML-DSA-65)\n")
    w("`MLDSA_SECURE=1` adds verify-after-sign (every signature is verified, with t1 recomputed "
      "from the secret key, before it is released), hardened verification, a key-pair "
      "consistency check after key generation, control-flow counters, shuffling and random "
      "delays (`src/mldsa/mldsa_secure.h`).\n")
    w("| KPI | Operation | Baseline | Secure | Ratio |")
    w("| --- | --- | ---: | ---: | ---: |")
    for op in DOPS:
        if have_m4:
            cost_row("Worst-case stack, Cortex-M4", op, m4[("recompute", p65)]["stack"][op],
                     m4[("secure", p65)]["stack"][op], fmt_b)
    for op in DOPS:
        if "recompute" in dqemu and "secure" in dqemu and (p65, op) in dqemu["secure"]["by"]:
            cost_row("Instructions, Cortex-M4 under QEMU", op,
                     dqemu["recompute"]["by"][(p65, op)]["insn_median"],
                     dqemu["secure"]["by"][(p65, op)]["insn_median"], lambda v: format(v, ","))
    for op in DOPS:
        cost_row("Mean time, host", op, bench[("recompute", p65, op)]["us_mean"],
                 bench[("secure", p65, op)]["us_mean"], lambda v: "%.0f µs" % v)
    if have_m4:
        cost_row("Code size, Cortex-M4 (clang objects)", "all",
                 sum(v[0] for v in m4[("recompute", p65)]["objects"].values()),
                 sum(v[0] for v in m4[("secure", p65)]["objects"].values()), fmt_b)
    w("")

    # ---- method
    w("## Method\n")
    w("- **Builds:** host objects use %s with `%s` (CMake, %s); the Cortex-M4 objects use clang "
      "`--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are "
      "compiled, not linked or run." % (rec.get("compiler", "?"), rec.get("cflags", "?"),
                                         man.get("system", "?")))
    w("- **Code size** is code plus read-only data (constant tables and unwind tables), read "
      "from the section headers with `llvm-objdump -h`.")
    w("- **Host stack figures** come from running the code. **Cortex-M4 figures** come from "
      "static analysis of the object code and are upper bounds.")
    w("- **Timing** varies with machine load. Compare runs on the same machine, and use the "
      "medians.")
    w("- **Cortex-M4 under QEMU:** measured, but QEMU counts instructions, not cycles. Real "
      "cycle counts need a board (DWT cycle counter); the same firmware protocol works over a "
      "board's UART with `tools/qemu_runner.py --serial`.")
    w("- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across "
      "commits.")
    w("")
    os.makedirs(os.path.dirname(a.out_md) or ".", exist_ok=True)
    open(a.out_md, "w", encoding="utf-8", newline="\n").write("\n".join(md))

    js = {
        "generated": now, "host_cpu": cpu_name(), "budgets_ok": not failed, "checks": checks,
        "host": {"cflags": rec.get("cflags"), "compiler": rec.get("compiler"),
                 "system": man.get("system"),
                 "iterations": rec.get("iterations")},
        "results": [],
        "qemu": {m: {k: v for k, v in d.items() if k != "by"} for m, d in qemu.items()},
        "qemu_mldsa": {m: {k: v for k, v in d.items() if k != "by"} for m, d in dqemu.items()},
    }
    for mode in MODES:
        for ps in PS:
            entry = {"mode": mode, "ps": ps, "ops": {},
                     "host_text_bytes": sum(v[0] for v in host[(mode, ps)].values())}
            if have_m4:
                entry["m4_text_bytes"] = sum(v[0] for v in m4[(mode, ps)]["objects"].values())
            for op in OPS:
                r = dict(bench[(mode, ps, op)])
                r.pop("ps", None); r.pop("op", None)
                r["host_stack_bytes"] = r.pop("stack_bytes")
                if have_m4:
                    r["m4_worst_case_stack_bytes"] = m4[(mode, ps)]["stack"][op]
                if (mode, ps, op) in ram:
                    r["ram_total_bytes"] = ram[(mode, ps, op)][2]
                entry["ops"][op] = r
            js["results"].append(entry)
    for mode in DMODES:
        for ps in DPS:
            entry = {"mode": mode, "ps": ps, "ops": {},
                     "host_text_bytes": sum(v[0] for v in host[(mode, ps)].values())}
            if have_m4:
                entry["m4_text_bytes"] = sum(v[0] for v in m4[(mode, ps)]["objects"].values())
            for op in DOPS:
                r = dict(bench[(mode, ps, op)])
                r.pop("ps", None); r.pop("op", None)
                r["host_stack_bytes"] = r.pop("stack_bytes")
                if have_m4:
                    r["m4_worst_case_stack_bytes"] = m4[(mode, ps)]["stack"][op]
                r["ram_total_bytes"] = dram[(mode, ps, op)]
                entry["ops"][op] = r
            js["results"].append(entry)
    open(a.out_json, "w", encoding="utf-8", newline="\n").write(json.dumps(js, indent=2, ensure_ascii=False) + "\n")
    print("wrote %s and %s (%s)" % (a.out_md, a.out_json,
                                    "budgets met" if not failed else "%d budgets exceeded" % len(failed)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
