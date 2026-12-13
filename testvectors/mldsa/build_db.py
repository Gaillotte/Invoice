#!/usr/bin/env python3
"""Build a SQLite database of ML-DSA (FIPS 204) test vectors.

Usage:
    python3 -I build_db.py --sources <dir> --out mldsa_vectors.sqlite

<dir> must hold the checkouts made by fetch_sources.sh:
    <dir>/acvp-server, <dir>/cctv, <dir>/wycheproof, <dir>/pqc-kat

Every vector becomes one row of `vectors`. Byte strings are stored as BLOBs;
the `vectors_hex` view shows them as hex. For HashML-DSA vectors the builder
also stores the pre-hash PH(M) and the DER OID of the hash function, computed
with Python's hashlib, so a test program needs no SHA-2 implementation.
See README.md for the schema and the pass rules.
"""
import argparse, hashlib, json, os, re, sqlite3, subprocess

PARAMS = {  # parameter set -> expected byte lengths
    "ML-DSA-44": {"pk": 1312, "sk": 2560, "sig": 2420},
    "ML-DSA-65": {"pk": 1952, "sk": 4032, "sig": 3309},
    "ML-DSA-87": {"pk": 2592, "sk": 4896, "sig": 4627},
}
BYTE_FIELDS = ["xi", "pk", "sk", "msg", "ctx", "rnd", "mu", "oid", "ph", "sig"]

SCHEMA = """
CREATE TABLE sources (
  id INTEGER PRIMARY KEY, name TEXT UNIQUE, url TEXT, git_commit TEXT,
  commit_date TEXT, license TEXT, description TEXT);
CREATE TABLE files (
  id INTEGER PRIMARY KEY, source_id INTEGER REFERENCES sources(id),
  path TEXT, sha256 TEXT, UNIQUE(source_id, path));
CREATE TABLE vectors (
  id INTEGER PRIMARY KEY,
  source_id INTEGER NOT NULL REFERENCES sources(id),
  file_id INTEGER NOT NULL REFERENCES files(id),
  parameter_set TEXT NOT NULL CHECK (parameter_set IN ('ML-DSA-44','ML-DSA-65','ML-DSA-87')),
  operation TEXT NOT NULL CHECK (operation IN ('keygen','sign','verify','full')),
  interface TEXT CHECK (interface IN ('internal','pure','prehash','mu')),
  key_format TEXT,            -- 'expanded' (sk) or 'seed' (xi); NULL for verify
  deterministic INTEGER,      -- 1 = rnd is 32 zero bytes, 0 = hedged (rnd given)
  expected_result TEXT NOT NULL CHECK (expected_result IN ('valid','invalid')),
  src_group TEXT, src_test TEXT,   -- ids as the source numbers them
  test_type TEXT,             -- ACVP AFT, KAT, etc.
  reason TEXT,                -- ACVP reason or Wycheproof comment
  flags TEXT,                 -- JSON array (Wycheproof flags, our tags)
  hash_alg TEXT,              -- HashML-DSA hash function (ACVP name)
  xi BLOB, pk BLOB, sk BLOB, msg BLOB, ctx BLOB, rnd BLOB, mu BLOB,
  oid BLOB, ph BLOB, sig BLOB,
  extra TEXT,                 -- JSON of any other source fields
  fingerprint TEXT NOT NULL   -- sha256 over operation, parameter set, inputs, outputs
);
CREATE INDEX vectors_ps_op ON vectors(parameter_set, operation);
CREATE INDEX vectors_fp ON vectors(fingerprint);
CREATE TABLE accumulated_hashes (
  id INTEGER PRIMARY KEY, source_id INTEGER REFERENCES sources(id),
  parameter_set TEXT, test_count INTEGER, shake128_hex TEXT, description TEXT);
CREATE TABLE benchmark_messages (
  id INTEGER PRIMARY KEY, source_id INTEGER REFERENCES sources(id),
  parameter_set TEXT, alternate INTEGER, position INTEGER, msg BLOB);
CREATE TABLE build_info (key TEXT PRIMARY KEY, value TEXT);
CREATE VIEW vectors_hex AS SELECT
  v.id, s.name AS source, f.path AS file, v.parameter_set, v.operation, v.interface,
  v.key_format, v.deterministic, v.expected_result, v.src_group, v.src_test, v.test_type,
  v.reason, v.flags, v.hash_alg,
  lower(hex(v.xi)) AS xi, lower(hex(v.pk)) AS pk, lower(hex(v.sk)) AS sk,
  lower(hex(v.msg)) AS msg, lower(hex(v.ctx)) AS ctx, lower(hex(v.rnd)) AS rnd,
  lower(hex(v.mu)) AS mu, lower(hex(v.oid)) AS oid, lower(hex(v.ph)) AS ph,
  lower(hex(v.sig)) AS sig, v.extra, v.fingerprint
FROM vectors v JOIN sources s ON s.id = v.source_id JOIN files f ON f.id = v.file_id;
CREATE VIEW summary AS SELECT s.name AS source, v.parameter_set, v.operation, v.interface,
  v.expected_result, count(*) AS n
FROM vectors v JOIN sources s ON s.id = v.source_id
GROUP BY 1,2,3,4,5 ORDER BY 1,2,3,4,5;
"""

# HashML-DSA: DER OID of each hash function (FIPS 204 section 5.4) and PH(M).
OID_ARC = {"SHA2-256": 1, "SHA2-384": 2, "SHA2-512": 3, "SHA2-224": 4, "SHA2-512/224": 5,
           "SHA2-512/256": 6, "SHA3-224": 7, "SHA3-256": 8, "SHA3-384": 9, "SHA3-512": 10,
           "SHAKE-128": 11, "SHAKE-256": 12}
HASHLIB = {"SHA2-224": "sha224", "SHA2-256": "sha256", "SHA2-384": "sha384",
           "SHA2-512": "sha512", "SHA2-512/224": "sha512_224", "SHA2-512/256": "sha512_256",
           "SHA3-224": "sha3_224", "SHA3-256": "sha3_256", "SHA3-384": "sha3_384",
           "SHA3-512": "sha3_512"}


def prehash(alg, m):
    oid = bytes([0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, OID_ARC[alg]])
    if alg == "SHAKE-128":
        d = hashlib.shake_128(m).digest(32)
    elif alg == "SHAKE-256":
        d = hashlib.shake_256(m).digest(64)
    else:
        d = hashlib.new(HASHLIB[alg], m).digest()
    return oid, d


def h2b(x):
    if x is None:
        return None
    x = x.strip()
    if len(x) % 2 or re.search(r"[^0-9a-fA-F]", x):
        raise ValueError("not hex: %r" % x[:40])
    return bytes.fromhex(x)


def sha256_file(p):
    hh = hashlib.sha256()
    with open(p, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            hh.update(chunk)
    return hh.hexdigest()


def git_info(repo):
    def run(*a):
        return subprocess.run(["git", "-C", repo, *a], capture_output=True,
                              text=True, check=True).stdout.strip()
    return run("rev-parse", "HEAD"), run("log", "-1", "--format=%cs")


class DB:
    def __init__(self, path):
        if os.path.exists(path):
            os.remove(path)
        self.con = sqlite3.connect(path)
        self.con.executescript(SCHEMA)
        self.files = {}
        self.count = 0

    def source(self, name, url, repo, license_, desc):
        commit, date = git_info(repo)
        cur = self.con.execute(
            "INSERT INTO sources(name,url,git_commit,commit_date,license,description)"
            " VALUES (?,?,?,?,?,?)", (name, url, commit, date, license_, desc))
        return cur.lastrowid

    def file(self, sid, root, rel):
        key = (sid, rel)
        if key not in self.files:
            cur = self.con.execute(
                "INSERT INTO files(source_id,path,sha256) VALUES (?,?,?)",
                (sid, rel, sha256_file(os.path.join(root, rel))))
            self.files[key] = cur.lastrowid
        return self.files[key]

    def vector(self, sid, fid, ps, op, result, *, interface=None, key_format=None,
               deterministic=None, group=None, test=None, test_type=None, reason=None,
               flags=None, hash_alg=None, extra=None, strict=True, **vals):
        vals = {k: v for k, v in vals.items() if v is not None}
        for k in vals:
            if k not in BYTE_FIELDS:
                raise KeyError(k)
        exp = PARAMS[ps]
        if strict:  # valid vectors must have the standard lengths
            for f in ("pk", "sk", "sig"):
                if f in vals and len(vals[f]) != exp[f]:
                    raise ValueError("%s %s: %s is %d bytes, expected %d" %
                                     (ps, test, f, len(vals[f]), exp[f]))
        if "xi" in vals and strict and len(vals["xi"]) != 32:
            raise ValueError("xi length")
        fp = hashlib.sha256()
        for part in (op, ps, interface or "", str(deterministic)):
            fp.update(part.encode() + b"\0")
        for f in BYTE_FIELDS:
            fp.update(f.encode() + b"=" + (vals.get(f) or b"") + b"\0")
        cols = ["source_id", "file_id", "parameter_set", "operation", "interface", "key_format",
                "deterministic", "expected_result", "src_group", "src_test", "test_type",
                "reason", "flags", "hash_alg", "extra", "fingerprint"] + list(vals)
        row = [sid, fid, ps, op, interface, key_format, deterministic, result,
               None if group is None else str(group), None if test is None else str(test),
               test_type, reason, json.dumps(flags) if flags else None, hash_alg,
               json.dumps(extra, sort_keys=True) if extra else None, fp.hexdigest()] + \
            list(vals.values())
        self.con.execute("INSERT INTO vectors(%s) VALUES (%s)" %
                         (",".join(cols), ",".join("?" * len(cols))), row)
        self.count += 1


# ------------------------------------------------------------ ACVP-Server
def load_acvp(db, root):
    sid = db.source("acvp-server", "https://github.com/usnistgov/ACVP-Server", root,
                    "NIST (public domain)",
                    "NIST ACVP demonstration vectors (internalProjection.json, which has "
                    "inputs and expected outputs together)")
    base = os.path.join(root, "gen-val", "json-files")
    for d in sorted(os.listdir(base)):
        if not d.startswith("ML-DSA"):
            continue
        rel = "gen-val/json-files/%s/internalProjection.json" % d
        fid = db.file(sid, root, rel)
        doc = json.load(open(os.path.join(root, rel)))
        mode = doc["mode"]
        for g in doc["testGroups"]:
            ps = g["parameterSet"]
            for t in g["tests"]:
                common = dict(group=g["tgId"], test=t["tcId"], test_type=g.get("testType"))
                if mode == "keyGen":
                    db.vector(sid, fid, ps, "keygen", "valid", key_format="seed",
                              xi=h2b(t["seed"]), pk=h2b(t["pk"]), sk=h2b(t["sk"]), **common)
                    continue
                if g.get("externalMu"):
                    iface = "mu"
                elif g["signatureInterface"] == "internal":
                    iface = "internal"
                elif g["preHash"] == "preHash":
                    iface = "prehash"
                else:
                    iface = "pure"
                msg = h2b(t.get("message"))
                ctx = h2b(t.get("context")) if iface in ("pure", "prehash") else None
                if iface in ("pure", "prehash") and ctx is None:
                    ctx = b""
                oid = ph = None
                alg = t.get("hashAlg") if iface == "prehash" else None
                if alg:
                    oid, ph = prehash(alg, msg)
                if mode == "sigGen":
                    det = 1 if g["deterministic"] else 0
                    db.vector(sid, fid, ps, "sign", "valid", interface=iface,
                              key_format="expanded", deterministic=det, hash_alg=alg,
                              xi=h2b(t.get("seed")), pk=h2b(t["pk"]), sk=h2b(t["sk"]),
                              msg=msg, ctx=ctx, rnd=None if det else h2b(t["rnd"]),
                              mu=h2b(t.get("mu")), oid=oid, ph=ph, sig=h2b(t["signature"]),
                              extra={"revision": doc["revision"]}, **common)
                else:  # sigVer
                    db.vector(sid, fid, ps, "verify", "valid" if t["testPassed"] else "invalid",
                              interface=iface, hash_alg=alg, reason=t.get("reason"),
                              pk=h2b(t["pk"]), msg=msg, ctx=ctx, mu=h2b(t.get("mu")),
                              oid=oid, ph=ph, sig=h2b(t["signature"]), strict=False,
                              extra={"revision": doc["revision"]}, **common)


# ------------------------------------------------------------- Wycheproof
def load_wycheproof(db, root):
    sid = db.source("wycheproof", "https://github.com/C2SP/wycheproof", root, "Apache-2.0",
                    "Signing (expanded key and seed) and verification edge cases: boundary "
                    "values, many rejection steps, malformed hints, wrong lengths, invalid "
                    "contexts and keys")
    tv = os.path.join(root, "testvectors_v1")
    for name in sorted(os.listdir(tv)):
        m = re.match(r"mldsa_(44|65|87)_(sign_noseed|sign_seed|verify)_test\.json$", name)
        if not m:
            continue
        ps = "ML-DSA-" + m.group(1)
        kind = m.group(2)
        rel = "testvectors_v1/" + name
        fid = db.file(sid, root, rel)
        doc = json.load(open(os.path.join(root, rel)))
        for gi, g in enumerate(doc["testGroups"]):
            pk = h2b(g.get("publicKey"))
            for t in g["tests"]:
                valid = t["result"] == "valid"
                flags = t.get("flags") or []
                msg = h2b(t.get("msg"))
                mu = h2b(t.get("mu"))
                ctx = h2b(t.get("ctx")) or b""
                common = dict(group=gi + 1, test=t["tcId"], reason=t.get("comment"),
                              flags=flags, strict=valid)
                if kind == "verify":
                    db.vector(sid, fid, ps, "verify", "valid" if valid else "invalid",
                              interface="pure", pk=pk, msg=msg, ctx=ctx,
                              sig=h2b(t.get("sig")), **common)
                    continue
                iface = "pure" if msg is not None else "mu"
                rnd = h2b(t.get("rnd"))
                if kind == "sign_seed":
                    key = dict(key_format="seed", xi=h2b(g.get("privateSeed")))
                else:
                    key = dict(key_format="expanded", sk=h2b(g.get("privateKey")))
                db.vector(sid, fid, ps, "sign", "valid" if valid else "invalid",
                          interface=iface, deterministic=0 if rnd else 1, pk=pk,
                          msg=msg, ctx=ctx if iface == "pure" else None, rnd=rnd,
                          mu=mu if iface == "mu" else None, sig=h2b(t.get("sig")),
                          extra={"mu": t["mu"]} if (mu and iface == "pure") else None,
                          **key, **common)


# --------------------------------------------------------------- PQC KAT
def load_kat(db, root):
    sid = db.source("pqc-kat", "https://github.com/post-quantum-cryptography/KAT", root,
                    "MIT",
                    "DRBG-generated keygen -> sign -> verify chains: internal (raw), pure "
                    "and HashML-DSA, deterministic and hedged")
    d = os.path.join(root, "MLDSA")
    for name in sorted(os.listdir(d)):
        m = re.match(r"kat_MLDSA_(44|65|87)_(det|hedged)_(raw|pure|hashed)\.rsp$", name)
        if not m:
            continue
        ps = "ML-DSA-" + m.group(1)
        det = 1 if m.group(2) == "det" else 0
        iface = {"raw": "internal", "pure": "pure", "hashed": "prehash"}[m.group(3)]
        alg = {"ML-DSA-44": "SHA2-256", "ML-DSA-65": "SHA2-384", "ML-DSA-87": "SHA2-512"}[ps] \
            if iface == "prehash" else None
        rel = "MLDSA/" + name
        fid = db.file(sid, root, rel)
        recs, cur = [], {}
        for line in open(os.path.join(root, rel)):
            line = line.strip()
            if not line or "=" not in line:
                continue
            k, v = [x.strip() for x in line.split("=", 1)]
            if k == "count" and cur:
                recs.append(cur)
                cur = {}
            cur[k] = v
        if cur:
            recs.append(cur)
        siglen = PARAMS[ps]["sig"]
        for r in recs:
            msg = h2b(r["msg"])
            sm = h2b(r["sm"])
            if int(r["mlen"]) != len(msg) or int(r["smlen"]) != len(sm) or sm[siglen:] != msg:
                raise ValueError("%s count %s: sm is not sig || msg" % (name, r["count"]))
            oid = ph = None
            if alg:
                oid, ph = prehash(alg, msg)
            db.vector(sid, fid, ps, "full", "valid", interface=iface, key_format="seed",
                      deterministic=det, hash_alg=alg, test=r["count"], test_type="KAT",
                      xi=h2b(r["xi"]), pk=h2b(r["pk"]), sk=h2b(r["sk"]), msg=msg,
                      ctx=h2b(r.get("ctx")) if iface != "internal" else None,
                      rnd=None if det else h2b(r["rng"]), oid=oid, ph=ph, sig=sm[:siglen],
                      extra={"drbg_seed": r.get("seed")})


# ------------------------------------------------------------------ CCTV
def load_cctv(db, root):
    sid = db.source("cctv", "https://github.com/C2SP/CCTV/tree/main/ML-DSA", root,
                    "CC0-1.0",
                    "Accumulated keygen+sign tests (100 and 10,000 iterations), the "
                    "accumulated field-operation test, and the signing benchmark messages")
    rel = "ML-DSA/accumulated/README.md"
    fid = db.file(sid, root, rel)
    text = open(os.path.join(root, rel)).read()
    for sec in re.split(r"^### ", text, flags=re.M)[1:]:
        ps = sec.split("\n", 1)[0].strip()
        if ps not in PARAMS:
            continue
        for n, hx in re.findall(r"- ([\d ]+) iterations: `([0-9a-f]{64})`", sec):
            n = int(n.replace(" ", ""))
            if n > 10000:
                continue  # the 60-million-iteration value is for development only
            db.con.execute("INSERT INTO accumulated_hashes(source_id,parameter_set,test_count,"
                           "shake128_hex,description) VALUES (?,?,?,?,?)",
                           (sid, ps, n, hx, "seeds from SHAKE128(\"\"), accumulate pk || "
                            "deterministic signature of the empty message, empty context"))
    m = re.search(r"## Field operation tests.*?```\s*\n([0-9a-f]{64})\s*\n```", text, re.S)
    if not m:
        raise ValueError("CCTV field-operation hash not found")
    db.con.execute("INSERT INTO accumulated_hashes(source_id,parameter_set,test_count,"
                   "shake128_hex,description) VALUES (?,?,?,?,?)",
                   (sid, "field", 8380417, m.group(1), "12 decimal lines per r in [0, q): "
                    "r mod+- q, |r|, Power2Round, then HighBits, UseHint(1), LowBits, |LowBits| "
                    "for gamma2 = (q-1)/88 and (q-1)/32"))
    for ps in PARAMS:
        for alt in (0, 1):
            rel = "ML-DSA/benchmark/%s%s.json" % (ps, ".alt" if alt else "")
            db.file(sid, root, rel)
            for i, s in enumerate(json.load(open(os.path.join(root, rel)))):
                db.con.execute("INSERT INTO benchmark_messages(source_id,parameter_set,alternate,"
                               "position,msg) VALUES (?,?,?,?,?)",
                               (sid, ps, alt, i, s.encode("ascii")))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sources", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    db = DB(a.out)
    load_acvp(db, os.path.join(a.sources, "acvp-server"))
    load_cctv(db, os.path.join(a.sources, "cctv"))
    load_wycheproof(db, os.path.join(a.sources, "wycheproof"))
    load_kat(db, os.path.join(a.sources, "pqc-kat"))
    dup = db.con.execute("SELECT count(*) FROM (SELECT fingerprint FROM vectors GROUP BY "
                         "fingerprint HAVING count(DISTINCT source_id) > 1)").fetchone()[0]
    db.con.executemany("INSERT INTO build_info VALUES (?,?)", [
        ("vectors", str(db.count)), ("cross_source_duplicates", str(dup)),
        ("standard", "FIPS 204 (August 2024)")])
    db.con.commit()
    print("%d vectors; %d fingerprints shared between sources" % (db.count, dup))
    for row in db.con.execute("SELECT source, operation, expected_result, sum(n) FROM summary "
                              "GROUP BY 1,2,3"):
        print("  %-12s %-7s %-8s %5d" % row)


if __name__ == "__main__":
    main()
