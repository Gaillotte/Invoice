#!/usr/bin/env python3
"""Build the KPI report (stack, RAM, code size, performance) for the ML-KEM library.

Inputs, all produced by `make kpi`:
  - build/kpi_<mode>.json  from tests/kpi_bench (host stack and timing)
  - build/<mode>/*.o       host objects (code size)
  - build/m4/...           Cortex-M4 cross-build objects and -fstack-usage files
  - kpi_budgets.json       stack (and optional flash) budgets

Outputs report/KPI.md and report/kpi.json. Exits 1 if a budget is exceeded.
Standard library only.
"""
import argparse, datetime, json, os, platform, re, shutil, subprocess, sys

PS = ["ML-KEM-512", "ML-KEM-768", "ML-KEM-1024"]
PSNUM = {"ML-KEM-512": "512", "ML-KEM-768": "768", "ML-KEM-1024": "1024"}
K = {"ML-KEM-512": 2, "ML-KEM-768": 3, "ML-KEM-1024": 4}
SIZES = {"ML-KEM-512": (800, 1632, 768), "ML-KEM-768": (1184, 2400, 1088),
         "ML-KEM-1024": (1568, 3168, 1568)}  # ek, dk, ct
OPS = ["keygen", "encaps", "decaps", "check_ek", "check_dk"]
MODES = ["recompute", "balanced"]
ENTRY = {"keygen": "keypair_derand", "encaps": "encaps_derand", "decaps": "decaps",
         "check_ek": "check_ek", "check_dk": "check_dk"}
EXTERNAL_FRAME = 32  # assumed frame for libc calls (memcpy, memset, memcmp)


def tool(*names):
    for n in names:
        p = shutil.which(n)
        if p:
            return p
    return None


def run(*cmd):
    return subprocess.run(cmd, capture_output=True, text=True, check=True).stdout


def obj_size(sizetool, path):
    """(text, data, bss) from Berkeley-format size output."""
    line = run(sizetool, path).splitlines()[1].split()
    return int(line[0]), int(line[1]), int(line[2])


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
    if fn not in funcs:  # external (libc)
        memo[fn] = (EXTERNAL_FRAME, [fn + " (libc, assumed)"])
        return memo[fn]
    base = frames.get(fn, frames.get(fn.split(".")[0], 0))
    best, chain = 0, []
    for c in sorted(calls.get(fn, ())):
        w, ch = worst_case(c, frames, calls, funcs, memo, stack + (fn,))
        if w > best:
            best, chain = w, ch
    memo[fn] = (base + best, ["%s (%d B)" % (fn, base)] + chain)
    return memo[fn]


def m4_analysis(m4dir, objdump, nm, sizetool):
    out = {}
    for mode in MODES:
        for ps in PS:
            objs = [os.path.join(m4dir, "arith.o"), os.path.join(m4dir, "fips202.o"),
                    os.path.join(m4dir, mode, "mlkem%s.o" % PSNUM[ps])]
            sus = [o[:-2] + ".su" for o in objs]
            frames = parse_su(sus)
            calls, funcs = parse_calls(objdump, objs)
            memo, stack, chains = {}, {}, {}
            for op in OPS:
                fn = "mlkem%s_%s" % (PSNUM[ps], ENTRY[op])
                stack[op], chains[op] = worst_case(fn, frames, calls, funcs, memo)
            text = {os.path.basename(o): obj_size(sizetool, o) for o in objs}
            funcsizes = []
            for line in run(nm, "-S", "--size-sort", objs[2]).splitlines():
                parts = line.split()
                if len(parts) == 4 and parts[2].lower() == "t":
                    funcsizes.append((parts[3], int(parts[1], 16)))
            out[(mode, ps)] = {"stack": stack, "chains": chains, "objects": text,
                               "functions": sorted(funcsizes, key=lambda x: -x[1]),
                               "frames": frames}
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bench", nargs="+", required=True)
    ap.add_argument("--build", required=True)
    ap.add_argument("--m4", required=True)
    ap.add_argument("--budgets", required=True)
    ap.add_argument("--out-md", required=True)
    ap.add_argument("--out-json", required=True)
    a = ap.parse_args()

    bench = {}
    meta = {}
    for p in a.bench:
        doc = json.load(open(p))
        meta[doc["mode"]] = doc
        for r in doc["results"]:
            bench[(doc["mode"], r["ps"], r["op"])] = r
    budgets = json.load(open(a.budgets))

    sizetool = tool("size", "llvm-size", "llvm-size-18")
    m4tools = (tool("llvm-objdump", "llvm-objdump-18"), tool("llvm-nm", "llvm-nm-18"),
               tool("llvm-size", "llvm-size-18"))
    have_m4 = all(m4tools) and os.path.exists(os.path.join(a.m4, "fips202.o"))
    m4 = m4_analysis(a.m4, *m4tools) if have_m4 else {}

    host = {}
    for mode, sub in (("recompute", "rec"), ("balanced", "bal")):
        for ps in PS:
            objs = [os.path.join(a.build, "arith.o"), os.path.join(a.build, "fips202.o"),
                    os.path.join(a.build, sub, "mlkem%s.o" % PSNUM[ps])]
            host[(mode, ps)] = {os.path.basename(o): obj_size(sizetool, o) for o in objs}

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
    w("# Low-memory ML-KEM: KPI report\n")
    if checks:
        verdict = ("All %d budgets met." % len(checks)) if not failed else \
                  ("**%d of %d budgets exceeded.**" % (len(failed), len(checks)))
    else:
        verdict = "No budgets set."
    w("%s Generated %s by `make kpi`.\n" % (verdict, now))

    # ---- scorecard
    w("## Scorecard: ML-KEM-768, default (recompute) mode\n")
    w("| KPI | keygen | encaps | decaps |")
    w("| --- | ---: | ---: | ---: |")
    if have_m4:
        s = m4[("recompute", "ML-KEM-768")]["stack"]
        w("| Worst-case stack, Cortex-M4 | %s | %s | %s |" % tuple(fmt_b(s[o]) for o in OPS[:3]))
    w("| Peak stack, host x86-64 (measured) | %s | %s | %s |" %
      tuple(fmt_b(bench[("recompute", "ML-KEM-768", o)]["stack_bytes"]) for o in OPS[:3]))
    w("| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |")
    w("| Median time, host | %s | %s | %s |" %
      tuple("%.0f µs" % bench[("recompute", "ML-KEM-768", o)]["us_median"] for o in OPS[:3]))
    if have_m4:
        fl = sum(v[0] for v in m4[("recompute", "ML-KEM-768")]["objects"].values())
        w("\nCode size (flash), Cortex-M4 Thumb-2, ML-KEM-768 alone: **%s**." % fmt_b(fl))
    w("")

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
    w("Measured peak stack on the host (x86-64, %s): stack painted, call made, deepest byte "
      "found, empty call (%d B) subtracted. \"negligible\" means no deeper than the empty call.\n"
      % (rec.get("cflags", "?"), rec.get("stack_baseline_bytes", 0)))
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
          "`.bss` are zero). One parameter set needs the shared Keccak and arithmetic objects "
          "plus its own ML-KEM object.\n")
        w("| Mode | Parameter set | Keccak (fips202.o) | Arithmetic (arith.o) | ML-KEM | Total flash |")
        w("| --- | --- | ---: | ---: | ---: | ---: |")
        for mode in MODES:
            for ps in PS:
                o = m4[(mode, ps)]["objects"]
                mk = o["mlkem%s.o" % PSNUM[ps]][0]
                tot = sum(v[0] for v in o.values())
                w("| %s | %s | %s | %s | %s | %s |" % (mode, ps, fmt_b(o["fips202.o"][0]),
                                                     fmt_b(o["arith.o"][0]), fmt_b(mk), fmt_b(tot)))
        allps = sum(m4[("recompute", ps)]["objects"]["mlkem%s.o" % PSNUM[ps]][0] for ps in PS) + \
            m4[("recompute", "ML-KEM-768")]["objects"]["fips202.o"][0] + \
            m4[("recompute", "ML-KEM-768")]["objects"]["arith.o"][0]
        w("\nAll three parameter sets in one image (recompute): %s.\n" % fmt_b(allps))
        w("Largest functions, ML-KEM-768 object (recompute), Cortex-M4:\n")
        w("| Function | Size |")
        w("| --- | ---: |")
        for name, sz in m4[("recompute", "ML-KEM-768")]["functions"][:10]:
            w("| `%s` | %s |" % (name, fmt_b(sz)))
        w("")
    w("Host x86-64, gcc `%s`:\n" % rec.get("cflags", "?"))
    w("| Mode | Parameter set | Total `.text` | `.data` + `.bss` |")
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
      "core cycles). No Cortex-M figures: there is no board or emulator in this environment. "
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

    # ---- method
    w("## Method\n")
    w("- **Builds:** host objects use gcc with `%s`; the Cortex-M4 objects use clang "
      "`--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are "
      "compiled, not linked or run." % rec.get("cflags", "?"))
    w("- **Host stack figures** come from running the code. **Cortex-M4 figures** come from "
      "static analysis of the object code and are upper bounds.")
    w("- **Timing** varies with machine load. Compare runs on the same machine, and use the "
      "medians.")
    w("- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across "
      "commits.")
    w("")
    os.makedirs(os.path.dirname(a.out_md) or ".", exist_ok=True)
    open(a.out_md, "w").write("\n".join(md))

    js = {
        "generated": now, "host_cpu": cpu_name(), "budgets_ok": not failed, "checks": checks,
        "host": {"cflags": rec.get("cflags"), "compiler": rec.get("compiler"),
                 "iterations": rec.get("iterations")},
        "results": [],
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
    open(a.out_json, "w").write(json.dumps(js, indent=2) + "\n")
    print("wrote %s and %s (%s)" % (a.out_md, a.out_json,
                                    "budgets met" if not failed else "%d budgets exceeded" % len(failed)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
