#!/usr/bin/env python3
"""Run a test-vector database (ML-KEM, or ML-DSA with --alg mldsa) on the Cortex-M4 firmware, under QEMU or on a board.

The firmware (target/fw_main.c) executes one library call per request and
answers with the result, the peak stack and a tick count. This script turns
every database vector into requests, checks the answers with the same rules
as tests/run_vectors.c, and writes a Markdown section and a JSON file with
the on-target KPIs: measured stack, instruction counts and linked code size.

Links:
  --link batch  (QEMU, default) requests preloaded into the board's PSRAM with
                -device loader, answers read from the UART written to a file;
                batches run as parallel QEMU processes.
  --link uart   (QEMU) request by request over the emulated UART (TCP socket):
                the same path as a real board, but about 17 KB/s.
  --serial PORT a real board, request by request (needs pyserial).
Under QEMU, -icount shift=0 makes the SysTick ticks count instructions.

Standard library only (except pyserial for --serial).
"""
import argparse
import concurrent.futures
import hashlib
import json
import os
import pathlib
import re
import shutil
import socket
import sqlite3
import statistics
import struct
import subprocess
import sys
import tempfile
import time

PS = ["ML-KEM-512", "ML-KEM-768", "ML-KEM-1024"]
OP_INFO, OP_KEYGEN, OP_ENCAPS, OP_DECAPS, OP_CHECK_EK, OP_CHECK_DK, OP_CALIBRATE, OP_NOP, \
    OP_EXIT = range(9)
OP_NAMES = {OP_KEYGEN: "keygen", OP_ENCAPS: "encaps", OP_DECAPS: "decaps",
            OP_CHECK_EK: "check_ek", OP_CHECK_DK: "check_dk"}
OP_DSA_KEYGEN, OP_DSA_SIGN, OP_DSA_VERIFY = 10, 11, 12
DPS = ["ML-DSA-44", "ML-DSA-65", "ML-DSA-87"]
DSA_OP_NAMES = {OP_DSA_KEYGEN: "keygen", OP_DSA_SIGN: "sign", OP_DSA_VERIFY: "verify"}
IFACE = {"internal": 0, "pure": 1, "prehash": 2, "mu": 3}
KEEP = None            # field value meaning "the value kept on the device"
FIELD_CAP = 8192       # firmware input buffer
BATCH_ADDR = 0x21000000
BATCH_MAX = 15 << 20   # PSRAM is 16 MB
CAL_N = (100000, 300000)


def sha3(b):
    return hashlib.sha3_256(b).digest()


# --------------------------------------------------------------- protocol
def encode(op, ps=0, fields=()):
    out = bytearray(b"MK") + bytes([op, ps, len(fields)])
    for f in fields:
        if f is KEEP:
            out += b"\xff\xff\xff\xff"
        else:
            out += struct.pack("<I", len(f)) + f
    return bytes(out)


def parse_one(read):
    """Reads one response with read(n) -> bytes."""
    if read(2) != b"RS":
        raise ConnectionError("bad response magic")
    status, stack, ticks = struct.unpack("<iII", read(12))
    nf = read(1)[0]
    fields = []
    for _ in range(nf):
        (n,) = struct.unpack("<I", read(4))
        fields.append(read(n))
    return status, stack, ticks, fields


def preamble():
    return [(OP_INFO, 0, ()),
            (OP_CALIBRATE, 0, (struct.pack("<I", CAL_N[0]),)),
            (OP_CALIBRATE, 0, (struct.pack("<I", CAL_N[1]),)),
            (OP_NOP, 0, ()), (OP_NOP, 0, ()), (OP_NOP, 0, ())]


# -------------------------------------------------------------- vector plans
def seed_of(r):
    if r["d"] is not None and r["z"] is not None:
        if len(r["d"]) != 32 or len(r["z"]) != 32:
            return None
        return r["d"], r["z"]
    if r["seed"] is not None and len(r["seed"]) == 64:
        return r["seed"][:32], r["seed"][32:]
    return None


def b(x):
    return x if x is not None else b""


def plan(r):
    """Turns a vector into (requests, check), where check(responses) returns
    (passed, message); or into a final (passed, harness, message) when the
    harness itself decides. Same rules as tests/run_vectors.c."""
    ps = PS.index(r["ps"])
    want_ok = r["expected"] != "invalid"
    acceptable = r["expected"] == "acceptable"
    op = r["op"]

    def harness(msg):
        ok = not want_ok or acceptable
        return ok, True, "" if ok else msg

    for col in ("ek", "dk", "c"):
        if r[col] is not None and len(r[col]) > FIELD_CAP:
            return harness("input larger than the firmware buffer")

    if op in ("keygen", "full"):
        s = seed_of(r)
        if s is None:
            return harness("seed missing or wrong length")
        reqs = [(OP_KEYGEN, ps, s)]
        full = op == "full"
        if full:
            if r["m"] is None or len(r["m"]) != 32:
                return False, False, "m missing"
            reqs += [(OP_ENCAPS, ps, (KEEP, r["m"])), (OP_DECAPS, ps, (KEEP, KEEP))]

        def check(resp):
            st, f = resp[0]
            if st:
                return False, "keygen returned %d" % st
            if r["ek"] is not None and sha3(r["ek"]) != f[0]:
                return False, "ek differs"
            if r["dk"] is not None and sha3(r["dk"]) != f[1]:
                return False, "dk differs"
            if not full:
                return True, ""
            st, f = resp[1]
            if st:
                return False, "encaps returned %d" % st
            if r["c"] is not None and sha3(r["c"]) != f[0]:
                return False, "ciphertext differs"
            if r["k"] is not None and r["k"] != f[1]:
                return False, "encaps shared key differs"
            st2, f2 = resp[2]
            if st2:
                return False, "decaps returned %d" % st2
            if f2[0] != f[1]:
                return False, "decaps key differs from encaps key"
            return True, ""
        return reqs, check

    if op == "encaps":
        if r["m"] is None or len(r["m"]) != 32:
            return harness("m missing or wrong length")

        def check(resp):
            st, f = resp[0]
            if not want_ok:
                ok = st != 0 or acceptable
                return ok, "" if ok else "invalid ek accepted"
            if st:
                return False, "encaps returned %d" % st
            if r["c"] is not None and sha3(r["c"]) != f[0]:
                return False, "ciphertext differs"
            if r["k"] is not None and r["k"] != f[1]:
                return False, "shared key differs"
            return True, ""
        return [(OP_ENCAPS, ps, (b(r["ek"]), r["m"]))], check

    if op == "decaps":
        if r["kf"] == "seed":
            s = seed_of(r)
            if s is None:
                return harness("seed missing or wrong length")
            reqs = [(OP_KEYGEN, ps, s), (OP_DECAPS, ps, (b(r["c"]), KEEP))]
        else:
            reqs = [(OP_DECAPS, ps, (b(r["c"]), b(r["dk"])))]

        def check(resp):
            if len(resp) == 2:
                st, f = resp[0]
                if want_ok and r["ek"] is not None and (st or sha3(r["ek"]) != f[0]):
                    return False, "ek derived from seed differs"
            st, f = resp[-1]
            if not want_ok:
                ok = st != 0 or acceptable
                return ok, "" if ok else "invalid input accepted"
            if st:
                return False, "decaps returned %d" % st
            if r["k"] is not None and r["k"] != f[0]:
                return False, "shared key differs"
            return True, ""
        return reqs, check

    if op in ("ek_check", "dk_check"):
        is_ek = op == "ek_check"

        def check(resp):
            st, _ = resp[0]
            ok = acceptable or (st == 0 if want_ok else st != 0)
            return ok, "" if ok else "check returned %d, expected %s" % (st, r["expected"])
        return [(OP_CHECK_EK if is_ek else OP_CHECK_DK, ps, (b(r["ek" if is_ek else "dk"]),))], check
    return False, False, "unknown operation " + op


def plan_mldsa(r):
    """ML-DSA vector -> (requests, check) or (passed, harness, message); same
    rules as tests/run_vectors_mldsa.c."""
    ps = DPS.index(r["ps"])
    valid = r["expected"] == "valid"
    op = r["op"]
    for col in ("pk", "sk", "msg", "sig"):
        if r[col] is not None and len(r[col]) > FIELD_CAP:
            return False, False, "input larger than the firmware buffer"
    if op == "keygen":
        def check(resp):
            st, f = resp[0]
            if st:
                return False, "keygen returned %d" % st
            if sha3(r["pk"]) != f[0]:
                return False, "pk differs"
            if sha3(r["sk"]) != f[1]:
                return False, "sk differs"
            return True, ""
        return [(OP_DSA_KEYGEN, ps, (r["xi"],))], check
    iface = r["iface"]
    m = {"internal": r["msg"], "pure": r["msg"], "prehash": r["ph"], "mu": r["mu"]}[iface]
    msg_fields = (b(m), b(r["ctx"]), b(r["oid"]))
    ifb = bytes([IFACE[iface]])
    if op == "verify":
        def check(resp):
            st, _ = resp[0]
            ok = (st == 0) if valid else (st != 0)
            return ok, "" if ok else "verify returned %d, expected %s" % (st, r["expected"])
        return [(OP_DSA_VERIFY, ps, (ifb, b(r["pk"])) + msg_fields + (b(r["sig"]),))], check
    # sign and full
    rnd = b"" if r["det"] else b(r["rnd"])
    reqs = []
    if r["kf"] == "seed":
        if r["xi"] is None or len(r["xi"]) != 32:
            ok = not valid
            return ok, True, "" if ok else "xi missing or wrong length"
        reqs.append((OP_DSA_KEYGEN, ps, (r["xi"],)))
        key = KEEP
    else:
        key = b(r["sk"])
    reqs.append((OP_DSA_SIGN, ps, (ifb, key) + msg_fields + (rnd,)))
    verify = valid and (r["kf"] == "seed" or r["pk"] is not None)
    if verify:
        pk = KEEP if r["kf"] == "seed" else r["pk"]
        reqs.append((OP_DSA_VERIFY, ps, (ifb, pk) + msg_fields + (KEEP,)))

    def check(resp):
        i = 0
        if r["kf"] == "seed":
            st, f = resp[0]
            if st:
                return False, "keygen returned %d" % st
            if r["pk"] is not None and sha3(r["pk"]) != f[0]:
                return False, "pk derived from xi differs"
            if r["sk"] is not None and sha3(r["sk"]) != f[1]:
                return False, "sk derived from xi differs"
            i = 1
        st, f = resp[i]
        if not valid:
            return st != 0, "" if st != 0 else "invalid input accepted for signing"
        if st:
            return False, "sign returned %d" % st
        if r["sig"] is not None and sha3(r["sig"]) != f[0]:
            return False, "signature differs"
        if verify and resp[i + 1][0]:
            return False, "own signature rejected (%d)" % resp[i + 1][0]
        return True, ""
    return reqs, check


# ------------------------------------------------------------------ links
def free_port():
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    return port


def check_inputs(a):
    """Resolve and check the programs and files named on the command line
    before anything is started: QEMU must be an executable found on PATH or
    given as a path, the firmware and the database regular files. Commands
    are then always run as argument lists, without a shell."""
    if not os.path.isfile(a.db):
        raise SystemExit("qemu_runner: database not found: %s" % a.db)
    if a.serial:
        return
    qemu = shutil.which(a.qemu)
    if qemu is None:
        raise SystemExit("qemu_runner: QEMU not found or not executable: %s" % a.qemu)
    a.qemu = os.path.realpath(qemu)
    if not os.path.isfile(a.elf):
        raise SystemExit("qemu_runner: firmware ELF not found: %s" % a.elf)
    a.elf = os.path.realpath(a.elf)


def qemu_base(a):
    cmd = [a.qemu, "-M", a.machine, "-display", "none", "-monitor", "none",
           "-semihosting-config", "enable=on,target=native"]
    if not a.no_icount:
        cmd += ["-icount", "shift=0"]
    return cmd


def run_batch(a, reqs, workdir, index):
    """Runs one batch of requests in a fresh QEMU; returns the responses."""
    body = b"".join(encode(*q) for q in reqs) + encode(OP_EXIT)
    if len(body) + 8 > BATCH_MAX:
        raise ValueError("batch too large")
    blob = os.path.join(workdir, "batch%03d.bin" % index)
    resp = os.path.join(workdir, "resp%03d.bin" % index)
    with open(blob, "wb") as f:
        f.write(struct.pack("<II", 0x31424B4D, len(body)) + body)
    # QEMU option values use ',' as a separator: forward slashes, and a
    # temporary folder whose path has no commas.
    cmd = qemu_base(a) + ["-serial", "file:" + resp.replace("\\", "/"),
                          "-device", "loader,file=%s,addr=0x%x,force-raw=on"
                          % (blob.replace("\\", "/"), BATCH_ADDR),
                          "-kernel", a.elf]
    r = subprocess.run(cmd, shell=False, capture_output=True, text=True,
                       timeout=a.timeout * len(reqs) + 60)
    data = open(resp, "rb").read() if os.path.exists(resp) else b""
    pos = 0
    out = []

    def read(n):
        nonlocal pos
        if pos + n > len(data):
            raise ConnectionError("batch %d: firmware stopped after %d responses (QEMU exit %d) %s"
                                  % (index, len(out), r.returncode, (r.stdout + r.stderr)[-300:]))
        chunk = data[pos:pos + n]
        pos += n
        return chunk
    for _ in range(len(reqs) + 1):  # + EXIT
        out.append(parse_one(read))
    if r.returncode != 0:
        raise RuntimeError("batch %d: QEMU exited with %d" % (index, r.returncode))
    return out[:-1]


class Interactive:
    """Request by request: QEMU's UART over TCP, or a board's serial port."""

    def __init__(self, a):
        self.qemu = None
        if a.serial:
            import serial  # pyserial
            self.s = serial.Serial(a.serial, a.baud, timeout=a.timeout)
            self.write, self._read = self.s.write, self.s.read
        else:
            port = free_port()
            cmd = qemu_base(a) + ["-serial", "tcp:127.0.0.1:%d,server=on,wait=on" % port,
                                  "-kernel", a.elf]
            self.qemu = subprocess.Popen(cmd, shell=False, stdout=subprocess.DEVNULL,
                                         stderr=subprocess.DEVNULL)
            deadline = time.time() + 20
            while True:
                try:
                    self.s = socket.create_connection(("127.0.0.1", port), timeout=2)
                    break
                except OSError:
                    if time.time() > deadline:
                        raise
                    time.sleep(0.1)
            self.s.settimeout(a.timeout)
            self.write, self._read = self.s.sendall, self.s.recv

    def read(self, n):
        buf = bytearray()
        while len(buf) < n:
            chunk = self._read(n - len(buf))
            if not chunk:
                raise ConnectionError("device closed the link")
            buf += chunk
        return bytes(buf)

    def run(self, reqs):
        out = []
        for q in reqs:
            self.write(encode(*q))
            out.append(parse_one(self.read))
        return out

    def close(self):
        try:
            self.write(encode(OP_EXIT))
            parse_one(self.read)
        except Exception:
            pass
        self.s.close()
        if self.qemu:
            try:
                self.qemu.wait(timeout=10)
            except subprocess.TimeoutExpired:
                self.qemu.kill()


# -------------------------------------------------------------- code size
def map_sizes(path):
    """Linked size per part, from the GNU ld map: {part: [flash, ram]}, parts
    being fwlib_common, fwlib_<mode>_<ps>, libc and firmware (the test harness)."""
    sizes = {}
    pending = None
    started = False
    line_re = re.compile(r"^ (\.\S+)?\s+0x([0-9a-f]+)\s+0x([0-9a-f]+)\s+(\S+)$")
    for line in open(path, encoding="utf-8", errors="replace"):
        line = line.rstrip("\n")
        if line.startswith("Linker script and memory map"):
            started = True
            continue
        if not started:
            continue
        m = re.match(r"^ (\.\S+)$", line)
        if m:
            pending = m.group(1)
            continue
        m = line_re.match(line)
        if not m:
            pending = None
            continue
        sec = m.group(1) or pending
        pending = None
        size, obj = int(m.group(3), 16), m.group(4)
        if not sec or size == 0 or not re.search(r"\.(o|obj)\)?$", obj):
            continue
        g = re.search(r"(fwlib_\w+)\.dir", obj)
        if g:
            part = g.group(1)
        elif re.search(r"lib(c|g|gcc|nosys|c_nano)\w*\.a", obj):
            part = "libc"
        else:
            part = "firmware"
        e = sizes.setdefault(part, [0, 0])
        if sec.startswith((".text", ".rodata", ".ARM.exidx")) or sec.startswith(".data"):
            e[0] += size
        if sec.startswith((".data", ".bss")) or sec == "COMMON":
            e[1] += size
    return sizes


# ------------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--elf", required=True, help="firmware ELF (ignored with --serial)")
    ap.add_argument("--map", help="linker map, for code size")
    ap.add_argument("--db", required=True)
    ap.add_argument("--alg", choices=["mlkem", "mldsa"], default="mlkem",
                    help="which database and firmware operations (default mlkem)")
    ap.add_argument("--qemu", default="qemu-system-arm")
    ap.add_argument("--machine", default="mps2-an386")
    ap.add_argument("--link", choices=["batch", "uart"], default="batch")
    ap.add_argument("--serial", help="a real board on this serial port (request by request)")
    ap.add_argument("--baud", type=int, default=921600)
    ap.add_argument("--sample", type=int, default=0, help="run every Nth vector (0/1 = all)")
    ap.add_argument("--jobs", type=int, default=0, help="parallel QEMU batches (default: CPUs)")
    ap.add_argument("--batch-vectors", type=int, default=400, help="vectors per QEMU batch")
    ap.add_argument("--timeout", type=float, default=60.0, help="seconds allowed per request")
    ap.add_argument("--no-icount", action="store_true",
                    help="QEMU without -icount (faster; ticks are then not instructions)")
    ap.add_argument("--out-json", required=True)
    ap.add_argument("--out-md", required=True)
    a = ap.parse_args()
    t_start = time.time()

    check_inputs(a)
    # Read-only: the runner never changes the vector database.
    con = sqlite3.connect(pathlib.Path(os.path.abspath(a.db)).as_uri() + "?mode=ro", uri=True)
    if a.alg == "mldsa":
        global PS, OP_NAMES, plan
        PS, OP_NAMES, plan = DPS, DSA_OP_NAMES, plan_mldsa
        blobs = ["xi", "pk", "sk", "msg", "ctx", "rnd", "mu", "oid", "ph", "sig"]
        # A complete literal query (no SQL assembled at run time): its last
        # columns are the blobs, in the order of the list above.
        rows = con.execute(
            "SELECT v.id, s.name, v.parameter_set, v.operation, coalesce(v.key_format,''),"
            " v.expected_result, coalesce(v.src_group,''), coalesce(v.src_test,''),"
            " coalesce(v.reason,''), coalesce(v.interface,''), coalesce(v.deterministic,1),"
            " v.xi, v.pk, v.sk, v.msg, v.ctx, v.rnd, v.mu, v.oid, v.ph, v.sig"
            " FROM vectors v JOIN sources s ON s.id = v.source_id ORDER BY v.id").fetchall()
        keys = ["id", "source", "ps", "op", "kf", "expected", "group", "test", "reason",
                "iface", "det"] + blobs
    else:
        blobs = ["d", "z", "seed", "m", "ek", "dk", "c", "k"]
        rows = con.execute(
            "SELECT v.id, s.name, v.parameter_set, v.operation, coalesce(v.key_format,''),"
            " v.expected_result, coalesce(v.src_group,''), coalesce(v.src_test,''),"
            " coalesce(v.reason,''), v.d, v.z, v.seed, v.m, v.ek, v.dk, v.c, v.k"
            " FROM vectors v JOIN sources s ON s.id = v.source_id ORDER BY v.id").fetchall()
        keys = ["id", "source", "ps", "op", "kf", "expected", "group", "test", "reason"] + blobs
    step = a.sample if a.sample > 1 else 1
    vectors = []
    for row in rows[::step]:
        r = dict(zip(keys, row))
        for k in blobs:
            if r[k] is not None:
                r[k] = bytes(r[k])
        vectors.append(r)

    # Plans; harness decisions need no device.
    planned = []  # (vector, requests, check) or (vector, None, (ok, harness, msg))
    for r in vectors:
        p = plan(r)
        if len(p) == 3:
            planned.append((r, None, p))
        else:
            planned.append((r, p[0], p[1]))

    # Batches of whole vectors, each led by the preamble.
    batches, cur, size = [], [], 0
    for item in planned:
        if item[1] is None:
            continue
        n = sum(len(encode(*q)) for q in item[1])
        if cur and (len(cur) >= a.batch_vectors or size + n > BATCH_MAX - (1 << 20)):
            batches.append(cur)
            cur, size = [], 0
        cur.append(item)
        size += n
    if cur:
        batches.append(cur)

    def requests_of(batch):
        return preamble() + [q for item in batch for q in item[1]]

    results = []  # (batch, responses)
    if a.serial or a.link == "uart":
        link = Interactive(a)
        try:
            for i, bt in enumerate(batches):
                results.append((bt, link.run(requests_of(bt))))
                print("[device] batch %d/%d, %.0f s" % (i + 1, len(batches), time.time() - t_start),
                      file=sys.stderr, flush=True)
        finally:
            link.close()
    else:
        jobs = a.jobs or os.cpu_count() or 1
        with tempfile.TemporaryDirectory(prefix="mlkemq") as work, \
                concurrent.futures.ThreadPoolExecutor(max_workers=jobs) as ex:
            futs = {ex.submit(run_batch, a, requests_of(bt), work, i): bt
                    for i, bt in enumerate(batches)}
            done = 0
            for fu in concurrent.futures.as_completed(futs):
                results.append((futs[fu], fu.result()))
                done += 1
                if done % max(1, len(batches) // 10) == 0 or done == len(batches):
                    print("[qemu] %d/%d batches, %.0f s" % (done, len(batches), time.time() - t_start),
                          file=sys.stderr, flush=True)

    # Check answers and collect KPIs.
    info, tpi, base_stack, base_ticks = "", [], [], []
    stack, ticks = {}, {}
    outcome = {}
    for bt, resp in results:
        pre, resp = resp[:6], resp[6:]
        info = pre[0][3][0].decode("utf-8", "replace")
        tpi.append((pre[2][2] - pre[1][2]) / (2 * (CAL_N[1] - CAL_N[0])))
        base_stack += [x[1] for x in pre[3:6]]
        base_ticks += [x[2] for x in pre[3:6]]
        i = 0
        for r, reqs, check in bt:
            rs = resp[i:i + len(reqs)]
            i += len(reqs)
            for (op, ps, _), (st, stk, tk, _) in zip(reqs, rs):
                if st == -100:
                    raise RuntimeError("firmware rejected a request (vector %s)" % r["id"])
                key = (PS[ps], OP_NAMES[op])
                stack[key] = max(stack.get(key, 0), stk)
                if st == 0:
                    ticks.setdefault(key, []).append(tk)
            ok, msg = check([(st, f) for st, _, _, f in rs])
            outcome[r["id"]] = (ok, False, msg)
    for r, reqs, res in planned:
        if reqs is None:
            outcome[r["id"]] = res

    stats, failures = {}, []
    total = passed = harness = 0
    for r in vectors:
        ok, h, msg = outcome[r["id"]]
        g = stats.setdefault((r["source"], r["ps"], r["op"], r["expected"]), [0, 0, 0])
        g[0] += 1
        total += 1
        harness += h
        if ok:
            g[1] += 1
            passed += 1
        else:
            g[2] += 1
            if len(failures) < 50:
                failures.append((r["id"], r["source"], r["ps"], r["op"], r["expected"],
                                 "%s/%s" % (r["group"], r["test"]), msg))
    failed = total - passed
    elapsed = time.time() - t_start
    mode = re.search(r"mode=([\w-]+)", info).group(1) if "mode=" in info else "?"
    tpi_v = statistics.median(tpi) if tpi else 1.0
    bstack = max(base_stack) if base_stack else 0
    bticks = min(base_ticks) if base_ticks else 0

    kpis = []
    for ps in PS:
        for op in OP_NAMES.values():
            key = (ps, op)
            if key not in stack:
                continue
            ins = sorted(max(0.0, (x - bticks) / tpi_v) for x in ticks.get(key, []))
            kpis.append({
                "ps": ps, "op": op, "stack_bytes": max(0, stack[key] - bstack), "calls": len(ins),
                "insn_median": int(statistics.median(ins)) if ins else None,
                "insn_min": int(ins[0]) if ins else None,
                "insn_max": int(ins[-1]) if ins else None,
            })
    sizes = map_sizes(a.map) if a.map and os.path.exists(a.map) else {}
    where = "board on %s" % a.serial if a.serial else "QEMU %s" % a.machine
    doc = {"alg": a.alg, "mode": mode, "info": info, "where": where, "link": "serial" if a.serial else a.link,
           "icount": not a.no_icount and not a.serial, "ticks_per_insn": tpi_v,
           "stack_baseline_bytes": bstack,
           "vectors": {"total": total, "passed": passed, "failed": failed, "harness": harness,
                       "sample_every": step},
           "elapsed_s": round(elapsed, 1), "results": kpis,
           "code_size": {k: {"flash": v[0], "ram": v[1]} for k, v in sorted(sizes.items())}}
    with open(a.out_json, "w", encoding="utf-8", newline="\n") as f:
        json.dump(doc, f, indent=2)
        f.write("\n")

    md = []
    w = md.append
    w("## Cortex-M4 (%s), %s, mode: %s\n" % (where, "ML-DSA" if a.alg == "mldsa" else "ML-KEM", mode))
    w("%s: **%d of %d vectors passed, %d failed** (%.0f s%s).\n" % (
        "All vectors passed" if not failed else "Result", passed, total, failed, elapsed,
        "" if step == 1 else ", every %dth vector" % step))
    w("Firmware: `%s`.\n" % info)
    w("| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |")
    w("| --- | --- | --- | --- | ---: | ---: | ---: |")
    for (src, ps, op, exp), (t, p, f) in stats.items():
        w("| %s | %s | %s | %s | %d | %d | %d |" % (src, ps, op, exp, t, p, f))
    w("| **Total** | | | | **%d** | **%d** | **%d** |\n" % (total, passed, failed))
    if harness:
        w("%d invalid vectors were rejected by the runner rather than the library (seed or message "
          "of the wrong length; the API takes fixed 32-byte inputs).\n" % harness)
    w("### Failures\n")
    if not failures:
        w("None.\n")
    else:
        w("| Id | Source | Parameter set | Operation | Expected | Group/test | Problem |")
        w("| ---: | --- | --- | --- | --- | --- | --- |")
        for fl in failures:
            w("| %s | %s | %s | %s | %s | %s | %s |" % fl)
        w("")
    w("### On-target KPIs\n")
    w("Peak stack measured on the target: stack painted before each call, measurement overhead "
      "(%d B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at "
      "%.4f ticks per instruction. Instruction counts are not cycle counts: on a real "
      "Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.\n"
      % (bstack, tpi_v))
    w("| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |")
    w("| --- | --- | ---: | ---: | ---: | ---: | ---: |")
    fmt = lambda v: "—" if v is None else format(v, ",")
    for k in kpis:
        w("| %s | %s | %s B | %s | %s | %s | %d |" % (k["ps"], k["op"], format(k["stack_bytes"], ","),
                                                    fmt(k["insn_median"]), fmt(k["insn_min"]),
                                                    fmt(k["insn_max"]), k["calls"]))
    w("")
    if sizes:
        w("Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not "
          "part of the library:\n")
        w("| Part | Flash | Static RAM |")
        w("| --- | ---: | ---: |")
        for k, v in sorted(sizes.items()):
            w("| `%s` | %s B | %s B |" % (k, format(v[0], ","), format(v[1], ",")))
        w("")
    with open(a.out_md, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(md))
    print("[qemu] %s: %d/%d passed, %d failed, %.0f s -> %s" % (mode, passed, total, failed,
                                                              elapsed, a.out_md))
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
