#!/usr/bin/env python3
"""Build a SQLite database of ML-KEM (FIPS 203) test vectors.

Usage:
    python3 -I build_db.py --sources <dir> --out mlkem_vectors.sqlite

<dir> must hold the checkouts made by fetch_sources.sh:
    <dir>/acvp-server, <dir>/cctv, <dir>/wycheproof, <dir>/pqc-kat

Every vector becomes one row of `vectors`. Byte strings are stored as BLOBs;
the `vectors_hex` view shows them as hex. See README.md for the schema.
"""
import argparse, gzip, hashlib, json, os, re, sqlite3, subprocess, sys

PARAMS = {  # parameter set -> expected byte lengths
    "ML-KEM-512":  {"ek": 800,  "dk": 1632, "c": 768},
    "ML-KEM-768":  {"ek": 1184, "dk": 2400, "c": 1088},
    "ML-KEM-1024": {"ek": 1568, "dk": 3168, "c": 1568},
}
BYTE_FIELDS = ["d", "z", "seed", "m", "ek", "dk", "c", "k"]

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
  parameter_set TEXT NOT NULL CHECK (parameter_set IN ('ML-KEM-512','ML-KEM-768','ML-KEM-1024')),
  operation TEXT NOT NULL CHECK (operation IN
    ('keygen','encaps','decaps','ek_check','dk_check','full')),
  key_format TEXT,            -- 'expanded' (dk) or 'seed' (d,z / seed)
  expected_result TEXT NOT NULL CHECK (expected_result IN ('valid','invalid','acceptable')),
  src_group TEXT, src_test TEXT,   -- ids as the source numbers them
  test_type TEXT,             -- ACVP AFT/VAL, KAT, etc.
  reason TEXT,                -- ACVP reason or Wycheproof comment
  flags TEXT,                 -- JSON array (Wycheproof flags, our tags)
  d BLOB, z BLOB, seed BLOB, m BLOB, ek BLOB, dk BLOB, c BLOB, k BLOB,
  extra TEXT,                 -- JSON of any other source fields
  fingerprint TEXT NOT NULL   -- sha256 over operation, parameter set, inputs, outputs
);
CREATE INDEX vectors_ps_op ON vectors(parameter_set, operation);
CREATE INDEX vectors_fp ON vectors(fingerprint);
CREATE TABLE intermediate_values (
  id INTEGER PRIMARY KEY, source_id INTEGER REFERENCES sources(id),
  file_id INTEGER REFERENCES files(id), parameter_set TEXT,
  position INTEGER, name TEXT, value TEXT);
CREATE TABLE accumulated_hashes (
  id INTEGER PRIMARY KEY, source_id INTEGER REFERENCES sources(id),
  parameter_set TEXT, test_count INTEGER, shake128_hex TEXT, description TEXT);
CREATE TABLE build_info (key TEXT PRIMARY KEY, value TEXT);
CREATE VIEW vectors_hex AS SELECT
  v.id, s.name AS source, f.path AS file, v.parameter_set, v.operation, v.key_format,
  v.expected_result, v.src_group, v.src_test, v.test_type, v.reason, v.flags,
  lower(hex(v.d)) AS d, lower(hex(v.z)) AS z, lower(hex(v.seed)) AS seed,
  lower(hex(v.m)) AS m, lower(hex(v.ek)) AS ek, lower(hex(v.dk)) AS dk,
  lower(hex(v.c)) AS c, lower(hex(v.k)) AS k, v.extra, v.fingerprint
FROM vectors v JOIN sources s ON s.id = v.source_id JOIN files f ON f.id = v.file_id;
CREATE VIEW summary AS SELECT s.name AS source, v.parameter_set, v.operation,
  v.expected_result, count(*) AS n
FROM vectors v JOIN sources s ON s.id = v.source_id
GROUP BY 1,2,3,4 ORDER BY 1,2,3,4;
"""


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

    def vector(self, sid, fid, ps, op, result, *, key_format=None, group=None,
               test=None, test_type=None, reason=None, flags=None, extra=None, **vals):
        if ps not in PARAMS:
            raise ValueError("unknown parameter set %r" % ps)
        unknown = set(vals) - set(BYTE_FIELDS)
        if unknown:
            raise ValueError("unknown fields %s" % unknown)
        b = {f: h2b(vals.get(f)) for f in BYTE_FIELDS}
        fp = hashlib.sha256()
        fp.update(("%s|%s|%s|" % (op, ps, key_format or "")).encode())
        for f in BYTE_FIELDS:
            fp.update(f.encode() + b"=" + (b[f].hex().encode() if b[f] is not None else b"-") + b";")
        self.con.execute(
            "INSERT INTO vectors(source_id,file_id,parameter_set,operation,key_format,"
            "expected_result,src_group,src_test,test_type,reason,flags,"
            + ",".join(BYTE_FIELDS) + ",extra,fingerprint) VALUES ("
            + ",".join("?" * (12 + len(BYTE_FIELDS) + 1)) + ")",
            (sid, fid, ps, op, key_format, result,
             None if group is None else str(group), None if test is None else str(test),
             test_type, reason, json.dumps(flags) if flags else None,
             *[b[f] for f in BYTE_FIELDS],
             json.dumps(extra, sort_keys=True) if extra else None, fp.hexdigest()))
        self.count += 1


# ---------------------------------------------------------------- ACVP
def load_acvp(db, root):
    sid = db.source(
        "NIST ACVP-Server", "https://github.com/usnistgov/ACVP-Server", root,
        "NIST software (public domain in the US; see repository LICENSE)",
        "NIST Cryptographic Algorithm Validation Program sample vectors "
        "(gen-val/json-files/ML-KEM-*). Loaded from internalProjection.json, "
        "which holds prompts and expected results together.")
    base = "gen-val/json-files"
    for d in sorted(os.listdir(os.path.join(root, base))):
        if not d.startswith("ML-KEM"):
            continue
        rel = "%s/%s/internalProjection.json" % (base, d)
        fid = db.file(sid, root, rel)
        doc = json.load(open(os.path.join(root, rel)))
        rev = doc.get("revision")
        for g in doc["testGroups"]:
            ps, fn, kf = g["parameterSet"], g.get("function"), g.get("keyFormat")
            tt = g.get("testType")
            for t in g["tests"]:
                passed = t.get("testPassed")
                extra = {"revision": rev}
                if passed is not None:
                    extra["testPassed"] = passed
                common = dict(group="%s/%s" % (d, g["tgId"]), test=t["tcId"], test_type=tt,
                              reason=t.get("reason"), extra=extra)
                res = "valid" if passed in (None, True) else "invalid"
                if doc["mode"] == "keyGen":
                    db.vector(sid, fid, ps, "keygen", "valid", key_format="seed",
                              d=t["d"], z=t["z"], ek=t["ek"], dk=t["dk"], **common)
                elif fn == "encapsulation":
                    db.vector(sid, fid, ps, "encaps", "valid", ek=t["ek"], dk=t.get("dk"),
                              m=t["m"], c=t["c"], k=t["k"], **common)
                elif fn == "decapsulation":
                    # testPassed=false marks implicit rejection: k is still the required output.
                    db.vector(sid, fid, ps, "decaps", "valid", key_format=kf or "expanded",
                              d=t.get("d"), z=t.get("z"), ek=t.get("ek"), dk=t.get("dk"),
                              c=t["c"], k=t["k"], **common)
                elif fn == "encapsulationKeyCheck":
                    db.vector(sid, fid, ps, "ek_check", res, ek=t["ek"], dk=t.get("dk"), **common)
                elif fn == "decapsulationKeyCheck":
                    db.vector(sid, fid, ps, "dk_check", res, key_format=kf or "expanded",
                              ek=t.get("ek"), dk=t["dk"], **common)
                else:
                    raise ValueError("unknown ACVP function %r in %s" % (fn, rel))


# ---------------------------------------------------------------- CCTV
def kv_blocks(path, opener=open):
    """Yield dicts from 'name = value' files; a blank line or a repeated name ends a block."""
    block = {}
    with opener(path, "rt") as f:
        for line in f:
            line = line.strip()
            if not line:
                if block:
                    yield block
                block = {}
                continue
            k, _, v = line.partition(" = ")
            if k in block:          # a repeated field starts the next vector
                yield block
                block = {}
            block[k] = v
    if block:
        yield block


def load_cctv(db, root):
    sid = db.source(
        "C2SP CCTV", "https://github.com/C2SP/CCTV/tree/main/ML-KEM", root, "CC0-1.0",
        "Community Cryptography Test Vectors: intermediate values, invalid "
        "encapsulation keys (modulus), unlucky SampleNTT keys, strcmp decapsulation "
        "vectors, and SHAKE-128 hashes of accumulated pq-crystals runs. The intermediate "
        "values and the unlucky keys were generated with the FIPS 203 draft key "
        "generation (rho, sigma) = G(d), not the final G(d || k): see README.")
    for ps in PARAMS:
        # strcmp: dk, c -> K (decapsulation must not stop at a zero byte)
        rel = "ML-KEM/strcmp/%s.txt" % ps
        fid = db.file(sid, root, rel)
        for i, b in enumerate(kv_blocks(os.path.join(root, rel))):
            db.vector(sid, fid, ps, "decaps", "valid", key_format="expanded", group="strcmp",
                      test=i, reason="ciphertext comparison must not use strcmp()",
                      flags=["Strcmp"], dk=b["dk"], c=b["c"], k=b["K"])
        # unlucky: these keys come from the FIPS 203 draft key generation,
        # (rho, sigma) = G(d) instead of the final G(d || k), so d and z do not
        # reproduce ek and dk under the final standard. Encapsulation and
        # decapsulation did not change, and the unlucky sampling depends only
        # on the rho inside ek, so those two steps are loaded as tests; d and z
        # are kept in `extra` for reference.
        rel = "ML-KEM/unluckysample/%s.txt" % ps
        fid = db.file(sid, root, rel)
        for i, b in enumerate(kv_blocks(os.path.join(root, rel))):
            ref = {"draft_keygen_d": b["d"], "draft_keygen_z": b["z"],
                   "note": "ek/dk from FIPS 203 draft key generation G(d); not reproducible "
                           "with final G(d||k)"}
            db.vector(sid, fid, ps, "encaps", "valid", group="unluckysample", test=i,
                      reason="SampleNTT needs more than 575 XOF bytes",
                      flags=["UnluckySampleNTT"], ek=b["ek"], m=b["m"], c=b["c"], k=b["K"],
                      extra=ref)
            db.vector(sid, fid, ps, "decaps", "valid", key_format="expanded",
                      group="unluckysample", test=i,
                      reason="SampleNTT needs more than 575 XOF bytes (re-encryption)",
                      flags=["UnluckySampleNTT"], ek=b["ek"], dk=b["dk"], c=b["c"], k=b["K"],
                      extra=ref)
        # modulus: one invalid ek per line
        rel = "ML-KEM/modulus/%s.txt.gz" % ps
        fid = db.file(sid, root, rel)
        with gzip.open(os.path.join(root, rel), "rt") as f:
            for i, line in enumerate(l.strip() for l in f):
                if line:
                    db.vector(sid, fid, ps, "ek_check", "invalid", group="modulus", test=i,
                              reason="coefficient >= q in encapsulation key",
                              flags=["ModulusOverflow"], ek=line)
        # intermediate values: one worked example per parameter set
        rel = "ML-KEM/intermediate/%s.txt" % ps
        fid = db.file(sid, root, rel)
        with open(os.path.join(root, rel)) as f:
            pos = 0
            for line in f:
                line = line.rstrip("\n")
                if " = " not in line:
                    continue
                name, _, value = line.partition(" = ")
                db.con.execute(
                    "INSERT INTO intermediate_values(source_id,file_id,parameter_set,position,name,value)"
                    " VALUES (?,?,?,?,?,?)", (sid, fid, ps, pos, name.strip(), value.strip()))
                pos += 1
    # accumulated hashes, parsed from the README
    rel = "ML-KEM/README.md"
    db.file(sid, root, rel)
    text = open(os.path.join(root, rel)).read()
    for count_txt, n in (("10 000", 10000), ("1 000 000", 1000000)):
        sec = text.split("hashes for %s consecutive tests are:" % count_txt, 1)[1]
        for ps, hx in re.findall(r"\*\s+(ML-KEM-\d+):\s+`([0-9a-f]{64})`", sec)[:3]:
            db.con.execute(
                "INSERT INTO accumulated_hashes(source_id,parameter_set,test_count,shake128_hex,description)"
                " VALUES (?,?,?,?,?)",
                (sid, ps, n, hx, "SHAKE-128 (32-byte output) over ek, dk, ct, K, K_reject of each test; "
                 "inputs d, z, m, ct drawn from SHAKE-128 with empty input. See CCTV ML-KEM README."))


# ---------------------------------------------------------------- Wycheproof
def load_wycheproof(db, root):
    sid = db.source(
        "C2SP Wycheproof", "https://github.com/C2SP/wycheproof", root, "Apache-2.0",
        "Project Wycheproof testvectors_v1/mlkem_*.json: decapsulation from seed, "
        "encapsulation, key generation from seed, and decapsulation-key validation. "
        "HPKE files are not loaded (they test a protocol built on ML-KEM).")
    d = os.path.join(root, "testvectors_v1")
    for name in sorted(os.listdir(d)):
        if not re.fullmatch(r"mlkem_\d+_.*\.json", name):
            continue
        rel = "testvectors_v1/" + name
        fid = db.file(sid, root, rel)
        doc = json.load(open(os.path.join(root, rel)))
        for g in doc["testGroups"]:
            ps, typ = g["parameterSet"], g["type"]
            src = g.get("source")
            for t in g["tests"]:
                common = dict(group="%s/%s" % (name, typ), test=t["tcId"], test_type=typ,
                              reason=t.get("comment"), flags=t.get("flags") or None,
                              extra={"source": src} if src else None)
                r = t["result"]
                e = lambda k: t.get(k) or None   # empty string means "no value"
                if typ == "MLKEMTest":
                    db.vector(sid, fid, ps, "decaps", r, key_format="seed", seed=e("seed"),
                              ek=e("ek"), c=e("c"), k=e("K"), **common)
                elif typ == "MLKEMEncapsTest":
                    db.vector(sid, fid, ps, "encaps", r, ek=e("ek"), m=e("m"), c=e("c"),
                              k=e("K"), **common)
                elif typ == "MLKEMKeyGen":
                    db.vector(sid, fid, ps, "keygen", r, key_format="seed", seed=e("seed"),
                              ek=e("ek"), dk=e("dk"), **common)
                elif typ == "MLKEMDecapsValidationTest":
                    db.vector(sid, fid, ps, "decaps", r, key_format="expanded", dk=e("dk"),
                              ek=e("ek"), c=e("c"), k=e("K"), **common)
                else:
                    raise ValueError("unknown Wycheproof type %r in %s" % (typ, rel))


# ---------------------------------------------------------------- pqc KAT
def load_pqc_kat(db, root):
    sid = db.source(
        "post-quantum-cryptography KAT", "https://github.com/post-quantum-cryptography/KAT",
        root, "MIT",
        "kat_MLKEM_*.rsp: 1,000 vectors per parameter set from an AES-CTR DRBG. "
        "Each count gives two rows: the full keygen/encaps/decaps chain, and a "
        "decapsulation of an invalid ciphertext (implicit rejection).")
    for ps in PARAMS:
        rel = "MLKEM/kat_MLKEM_%s.rsp" % ps.split("-")[-1]
        fid = db.file(sid, root, rel)
        for b in kv_blocks(os.path.join(root, rel)):
            n = b["count"]
            db.vector(sid, fid, ps, "full", "valid", key_format="seed", group="kat", test=n,
                      test_type="KAT", d=b["d"], z=b["z"], m=b["msg"], ek=b["pk"], dk=b["sk"],
                      c=b["ct"], k=b["ss"], extra={"drbg_seed": b["seed"]})
            db.vector(sid, fid, ps, "decaps", "valid", key_format="expanded", group="kat_reject",
                      test=n, test_type="KAT", reason="invalid ciphertext: implicit rejection",
                      flags=["ImplicitRejection"], ek=b["pk"], dk=b["sk"], c=b["ct_n"],
                      k=b["ss_n"])


# ---------------------------------------------------------------- checks
def check(db):
    """Length checks for every vector the source marks valid; returns problems found."""
    problems = []
    rows = db.con.execute(
        "SELECT v.id, s.name, v.parameter_set, v.operation, v.expected_result, "
        "length(d), length(z), length(seed), length(m), length(ek), length(dk), length(c), length(k) "
        "FROM vectors v JOIN sources s ON s.id=v.source_id")
    for (vid, src, ps, op, res, d, z, seed, m, ek, dk, c, k) in rows:
        if res != "valid" or op in ("ek_check", "dk_check"):
            continue
        L = PARAMS[ps]
        exp = {"d": (d, 32), "z": (z, 32), "seed": (seed, 64), "m": (m, 32), "k": (k, 32),
               "ek": (ek, L["ek"]), "dk": (dk, L["dk"]), "c": (c, L["c"])}
        for f, (got, want) in exp.items():
            if got is not None and got != want:
                problems.append("vector %d (%s %s %s): %s is %d bytes, expected %d"
                                % (vid, src, ps, op, f, got, want))
    # The same full chain must agree wherever d, z (and m) repeat across sources.
    q = db.con.execute(
        "SELECT a.id, b.id, a.ek=b.ek, a.dk=b.dk FROM vectors a JOIN vectors b "
        "ON a.d=b.d AND a.z=b.z AND a.parameter_set=b.parameter_set AND a.id<b.id "
        "WHERE a.operation IN ('keygen','full') AND b.operation IN ('keygen','full')")
    for a, b, ek_eq, dk_eq in q:
        if not (ek_eq and dk_eq):
            problems.append("vectors %d and %d share d,z but keys differ" % (a, b))
    return problems


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sources", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    db = DB(a.out)
    s = a.sources
    load_acvp(db, os.path.join(s, "acvp-server"))
    load_cctv(db, os.path.join(s, "cctv"))
    load_wycheproof(db, os.path.join(s, "wycheproof"))
    load_pqc_kat(db, os.path.join(s, "pqc-kat"))
    problems = check(db)
    db.con.executemany("INSERT INTO build_info VALUES (?,?)", [
        ("schema_version", "1"),
        ("vector_count", str(db.count)),
        ("length_check_problems", str(len(problems))),
    ])
    db.con.commit()
    db.con.execute("VACUUM")
    db.con.close()
    print("vectors:", db.count)
    for p in problems[:50]:
        print("PROBLEM:", p)
    print("problems:", len(problems))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
