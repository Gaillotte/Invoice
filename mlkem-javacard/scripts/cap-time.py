#!/usr/bin/env python3
"""Encaps time estimate of the applet: executed Java Card bytecodes times a cost model.

Usage: cap-time.py CAP PROF_TSV REPORT

Inputs
  CAP       built with -debug (gradle convertDebugV1/V2): the Java Card bytecode
            of every method, and a line-number table for each.
  PROF_TSV  from EncapsTimeTest under the profiling agent (gradle profileV1/V2):
            how often each class-file instruction ran, tagged with its source line.

Method
  The converter rewrites class-file bytecode into Java Card bytecode (sadd for
  iadd + i2s, sinc for a short i++, getfield_s_this, ...), so the class-file counts
  are not the card's. For every (method, source line) the mean execution count of
  the line's class-file instructions is applied to the Java Card instructions of
  the same line in the CAP. This is exact for straight-line code and close for
  loop headers, which mix instructions run once with instructions run each pass.

  The executed Java Card bytecodes are then weighted by class (local and short
  operations 1, int operations 2, array access 3, invokes 10, ...) and divided by
  the card's speed in weighted bytecodes per second. That speed, the weights and
  the cost of native API calls are assumptions, not measurements: Phase 0 of the
  plan measures them on the target card. The bytecode counts are measured.
"""
import sys
import zipfile
from collections import defaultdict

# --------------------------------------------------------------------------- CAP

def u1(b, o):
    return b[o]


def u2(b, o):
    return (b[o] << 8) | b[o + 1]


def s2(b, o):
    v = u2(b, o)
    return v - 0x10000 if v & 0x8000 else v


def component(z, name):
    for n in z.namelist():
        if n.endswith('/' + name + '.cap'):
            return z.read(n)[3:]
    raise SystemExit('no %s component: was the CAP built with -debug?' % name)


def parse_debug(info):
    o = 0
    count = u2(info, o); o += 2
    strings = []
    for _ in range(count):
        ln = u2(info, o); o += 2
        strings.append(info[o:o + ln].decode('utf-8')); o += ln
    o += 2
    classes = u2(info, o); o += 2
    methods = []
    for _ in range(classes):
        cname = strings[u2(info, o)].split('/')[-1]
        o += 10
        icount = u1(info, o); o += 1
        fcount = u2(info, o); o += 2
        mcount = u2(info, o); o += 2
        o += 2 * icount + fcount * 10
        for _ in range(mcount):
            name = strings[u2(info, o)]
            desc = strings[u2(info, o + 2)]
            access = u2(info, o + 4)
            loc = u2(info, o + 6)
            hsize = u1(info, o + 8)
            body = u2(info, o + 9)
            vcount = u2(info, o + 11)
            lcount = u2(info, o + 13)
            o += 15 + vcount * 9
            lines = []
            for _ in range(lcount):
                lines.append((u2(info, o), u2(info, o + 2), u2(info, o + 4)))
                o += 6
            methods.append(dict(cls=cname, name=name, desc=desc, access=access, loc=loc,
                                hsize=hsize, body=body, lines=lines))
    return methods


# Java Card bytecodes (JCVM 3.0.5 spec, chapter 7): opcode -> (mnemonic, operand bytes).
# Operand length -1 marks the variable-length switches.
OPS = {}


def op(code, name, n=0):
    OPS[code] = (name, n)


for i, n in enumerate(['nop', 'aconst_null', 'sconst_m1', 'sconst_0', 'sconst_1', 'sconst_2',
                       'sconst_3', 'sconst_4', 'sconst_5', 'iconst_m1', 'iconst_0', 'iconst_1',
                       'iconst_2', 'iconst_3', 'iconst_4', 'iconst_5']):
    op(i, n)
op(0x10, 'bspush', 1); op(0x11, 'sspush', 2); op(0x12, 'bipush', 1); op(0x13, 'sipush', 2)
op(0x14, 'iipush', 4); op(0x15, 'aload', 1); op(0x16, 'sload', 1); op(0x17, 'iload', 1)
for i in range(4):
    op(0x18 + i, 'aload_%d' % i); op(0x1c + i, 'sload_%d' % i); op(0x20 + i, 'iload_%d' % i)
op(0x24, 'aaload'); op(0x25, 'baload'); op(0x26, 'saload'); op(0x27, 'iaload')
op(0x28, 'astore', 1); op(0x29, 'sstore', 1); op(0x2a, 'istore', 1)
for i in range(4):
    op(0x2b + i, 'astore_%d' % i); op(0x2f + i, 'sstore_%d' % i); op(0x33 + i, 'istore_%d' % i)
op(0x37, 'aastore'); op(0x38, 'bastore'); op(0x39, 'sastore'); op(0x3a, 'iastore')
op(0x3b, 'pop'); op(0x3c, 'pop2'); op(0x3d, 'dup'); op(0x3e, 'dup2')
op(0x3f, 'dup_x', 1); op(0x40, 'swap_x', 1)
for i, n in enumerate(['sadd', 'iadd', 'ssub', 'isub', 'smul', 'imul', 'sdiv', 'idiv', 'srem',
                       'irem', 'sneg', 'ineg', 'sshl', 'ishl', 'sshr', 'ishr', 'sushr', 'iushr',
                       'sand', 'iand', 'sor', 'ior', 'sxor', 'ixor']):
    op(0x41 + i, n)
op(0x59, 'sinc', 2); op(0x5a, 'iinc', 2)
op(0x5b, 's2b'); op(0x5c, 's2i'); op(0x5d, 'i2b'); op(0x5e, 'i2s'); op(0x5f, 'icmp')
for i, n in enumerate(['ifeq', 'ifne', 'iflt', 'ifge', 'ifgt', 'ifle', 'ifnull', 'ifnonnull',
                       'if_acmpeq', 'if_acmpne', 'if_scmpeq', 'if_scmpne', 'if_scmplt',
                       'if_scmpge', 'if_scmpgt', 'if_scmple', 'goto']):
    op(0x60 + i, n, 1)
op(0x71, 'jsr', 2); op(0x72, 'ret', 1)
op(0x73, 'stableswitch', -1); op(0x74, 'itableswitch', -1)
op(0x75, 'slookupswitch', -1); op(0x76, 'ilookupswitch', -1)
for i, n in enumerate(['areturn', 'sreturn', 'ireturn', 'return']):
    op(0x77 + i, n)
for i, t in enumerate('absi'):
    op(0x7b + i, 'getstatic_' + t, 2)
    op(0x7f + i, 'putstatic_' + t, 2)
    op(0x83 + i, 'getfield_' + t, 1)
    op(0x87 + i, 'putfield_' + t, 1)
op(0x8b, 'invokevirtual', 2); op(0x8c, 'invokespecial', 2); op(0x8d, 'invokestatic', 2)
op(0x8e, 'invokeinterface', 4); op(0x8f, 'new', 2); op(0x90, 'newarray', 1)
op(0x91, 'anewarray', 2); op(0x92, 'arraylength'); op(0x93, 'athrow')
op(0x94, 'checkcast', 3); op(0x95, 'instanceof', 3); op(0x96, 'sinc_w', 3); op(0x97, 'iinc_w', 3)
for i, n in enumerate(['ifeq_w', 'ifne_w', 'iflt_w', 'ifge_w', 'ifgt_w', 'ifle_w', 'ifnull_w',
                       'ifnonnull_w', 'if_acmpeq_w', 'if_acmpne_w', 'if_scmpeq_w', 'if_scmpne_w',
                       'if_scmplt_w', 'if_scmpge_w', 'if_scmpgt_w', 'if_scmple_w', 'goto_w']):
    op(0x98 + i, n, 2)
for i, t in enumerate('absi'):
    op(0xa9 + i, 'getfield_%s_w' % t, 2)
    op(0xad + i, 'getfield_%s_this' % t, 1)
    op(0xb1 + i, 'putfield_%s_w' % t, 2)
    op(0xb5 + i, 'putfield_%s_this' % t, 1)


def decode(code):
    """Yields (pc, opcode) for a method body; fails unless it decodes to the exact end."""
    pc = 0
    while pc < len(code):
        c = code[pc]
        if c not in OPS:
            raise SystemExit('unknown Java Card opcode 0x%02x at %d' % (c, pc))
        n = OPS[c][1]
        if n < 0:
            name = OPS[c][0]
            if name == 'stableswitch':
                n = 6 + 2 * (s2(code, pc + 5) - s2(code, pc + 3) + 1)
            elif name == 'itableswitch':
                lo = int.from_bytes(code[pc + 3:pc + 7], 'big', signed=True)
                hi = int.from_bytes(code[pc + 7:pc + 11], 'big', signed=True)
                n = 10 + 2 * (hi - lo + 1)
            elif name == 'slookupswitch':
                n = 4 + 4 * u2(code, pc + 3)
            else:
                n = 4 + 6 * u2(code, pc + 3)
        yield pc, c
        pc += 1 + n
    if pc != len(code):
        raise SystemExit('method body does not decode to its end')


# ---------------------------------------------------------------------- cost model
# Weights in "simple bytecodes" (a local load or a short add = 1). Assumed.

CLASSES = [
    ('local and short ops', 1.0),
    ('int ops', 2.0),
    ('multiply, divide', 3.0),
    ('array access', 3.0),
    ('field and static access', 2.0),
    ('branches', 1.0),
    ('invoke', 10.0),
    ('return', 3.0),
    ('other', 20.0),
]
WEIGHT = dict(CLASSES)


def klass(name):
    if name.startswith('invoke'):
        return 'invoke'
    if name.endswith('return'):
        return 'return'
    if name.startswith(('getfield', 'putfield', 'getstatic', 'putstatic')):
        return 'field and static access'
    if name[1:] in ('aload', 'astore') and name[0] in 'absi' or name == 'arraylength':
        return 'array access'
    if name in ('smul', 'imul', 'sdiv', 'idiv', 'srem', 'irem'):
        return 'multiply, divide'
    if name.startswith(('if', 'goto')) or name.endswith('switch'):
        return 'branches'
    if (name.startswith(('iconst', 'iload', 'istore', 'iinc', 'bipush', 'sipush', 'iipush', 'icmp'))
            or name in ('s2i', 'i2b', 'i2s')
            or name[0] == 'i' and name[1:] in ('add', 'sub', 'neg', 'shl', 'shr', 'ushr', 'and',
                                               'or', 'xor')):
        return 'int ops'
    if name in ('new', 'newarray', 'anewarray', 'athrow', 'checkcast', 'instanceof', 'jsr', 'ret'):
        return 'other'
    return 'local and short ops'


# Native API calls, cost per call in microseconds (low, high). Assumed. The APDU
# calls exclude the transfer itself, which depends on the interface.
NATIVE_US = {
    'Util.getShort': (1, 5),
    'Util.setShort': (1, 5),
    'Util.arrayFillNonAtomic': (10, 60),
    'Util.arrayCopyNonAtomic': (10, 60),
    'Util.arrayCopy': (500, 3000),          # atomic copy: NVM write with backup
    'RandomData.generateData': (500, 5000),
    'RandomData.nextBytes': (500, 5000),
    'MessageDigest.doFinal': (300, 3000),   # SHA-256, one or two blocks
    'MessageDigest.update': (300, 3000),
    'AESKey.setKey': (100, 1000),
    'Cipher.init': (50, 500),
    'Cipher.doFinal': (100, 1000),          # AES-128, one block
    'JCSystem.beginTransaction': (100, 1000),
    'JCSystem.commitTransaction': (1000, 10000),
}
NATIVE_DEFAULT = (20, 100)


def native_us(a):
    """Cost of an API call; a one-shot object's operation costs as the plain object's
    (MessageDigest$OneShot.doFinal as MessageDigest.doFinal); open and close, the default."""
    return NATIVE_US.get(a.replace('$OneShot', ''), NATIVE_DEFAULT)

SPEEDS = [0.5e6, 1e6, 2e6]   # simple bytecodes per second, the design doc's range


# --------------------------------------------------------------------------- main

def group(method):
    cls, rest = method.split('.', 1)
    name = rest.split('(')[0]
    if cls == 'Keccak':
        return 'Keccak (SHAKE, SHA3)'
    if cls == 'Poly':
        return 'NTT and inverse NTT' if name in ('ntt', 'invNtt') else 'Poly arithmetic'
    if cls == 'Sampler':
        return 'Sampling (CBD)'
    if cls == 'Codec':
        return 'Compress and encode'
    if cls == 'MLKEM768':
        return 'MLKEM768 (A·r, glue)'
    if cls == 'Sec':
        return 'V2 checks (Sec)'
    if cls in ('Suci', 'Hmac'):
        return 'PQ-SUCI (Suci, Hmac)'
    return 'Applet'


def main():
    cap, tsv, report = sys.argv[1:4]
    z = zipfile.ZipFile(cap)
    meth = component(z, 'Method')
    dbg = parse_debug(component(z, 'Debug'))

    # Java Card instructions per (method, line): weighted cost and count per class
    jc = defaultdict(lambda: defaultdict(float))
    total_body = 0
    for m in dbg:
        if m['access'] & 0x0400:
            continue
        key = '%s.%s%s' % (m['cls'], m['name'], m['desc'])
        start = m['loc'] + m['hsize']
        code = meth[start:start + m['body']]
        total_body += m['hsize'] + m['body']
        for pc, c in decode(code):
            line = None
            for s, e, ln in m['lines']:
                if s <= pc <= e:
                    line = ln
                    break
            k = klass(OPS[c][0])
            jc[(key, line)][k] += 1

    # class-file counts per (method, line), and per (method, line, context)
    with open(tsv) as f:
        head = f.readline().rstrip('\n').split('\t')
        cols = head[5:]
        static = defaultdict(int)
        executed = defaultdict(lambda: [0] * len(cols))
        by_ctx = defaultdict(lambda: [0] * len(cols))
        targets = defaultdict(list)     # (method, line) -> methods called on that line
        api = {}
        entries = {}
        first_site = {}
        site = -1
        for row in f:
            p = row.rstrip('\n').split('\t')
            vals = [int(x) for x in p[5:]]
            if p[0] == 'api':
                api[p[2]] = vals
                continue
            if p[4] == '-':             # each instruction's first row: context 0
                site += 1
                k = (p[0], int(p[1]))
                static[k] += 1
                if p[3] and p[3] not in targets[k]:
                    targets[k].append(p[3])
                first_site.setdefault(p[0], site)
            if first_site[p[0]] == site:  # a method's first instruction runs once per call
                e = entries.setdefault(p[0], [0] * len(cols))
                for i, v in enumerate(vals):
                    e[i] += v
            k = (p[0], int(p[1]))
            ex = executed[k]
            cx = by_ctx[(p[0], int(p[1]), p[4])]
            for i, v in enumerate(vals):
                ex[i] += v
                cx[i] += v

    unmatched = [0] * len(cols)
    javac_total = [0] * len(cols)
    per_col = []
    for ci in range(len(cols)):
        cls_count = defaultdict(float)
        grp_units = defaultdict(float)
        for k, ex in executed.items():
            javac_total[ci] += ex[ci]
            if ex[ci] == 0:
                continue
            if k not in jc:
                unmatched[ci] += ex[ci]
                continue
            mean = ex[ci] / static[k]
            for c, n in jc[k].items():
                cls_count[c] += mean * n
                grp_units[group(k[0])] += mean * n * WEIGHT[c]
        units = sum(cls_count[c] * WEIGHT[c] for c in cls_count)
        meth_units = defaultdict(float)
        for k, ex in executed.items():
            if ex[ci] and k in jc:
                meth_units[k[0]] += ex[ci] / static[k] * sum(n * WEIGHT[c] for c, n in jc[k].items())
        nat_lo = sum(api[a][ci] * native_us(a)[0] for a in api) / 1e6
        nat_hi = sum(api[a][ci] * native_us(a)[1] for a in api) / 1e6
        per_col.append(dict(units=units, cls=cls_count, grp=grp_units, meth=meth_units,
                            jc=sum(cls_count.values()), nat=(nat_lo, nat_hi)))

    enc = [i for i, c in enumerate(cols) if c.startswith('encaps')]
    ver = 'V2' if any(k[0].startswith('Sec.') for k in executed) else 'V1'
    out = []
    w = out.append
    w('ML-KEM-768 applet %s: Encaps time estimate from executed bytecodes' % ver)
    w('CAP %s (%d B of method code), %d Encaps runs in jCardSim' % (cap.split('/')[-1], total_body, len(enc)))
    w('')

    def stats(vals):
        return min(vals), sum(vals) / len(vals), max(vals)

    jcs = [per_col[i]['jc'] for i in enc]
    jv = [javac_total[i] for i in enc]
    us = [per_col[i]['units'] for i in enc]
    w('Measured, one ENCAPS command (min / mean / max over the runs)')
    w('  class-file bytecodes executed     %10.0f / %10.0f / %10.0f' % stats(jv))
    w('  Java Card bytecodes executed      %10.0f / %10.0f / %10.0f' % stats(jcs))
    w('  weighted (simple-bytecode units)  %10.0f / %10.0f / %10.0f' % stats(us))
    um = max(unmatched[i] / javac_total[i] for i in enc)
    w('  class-file bytecodes on lines the CAP has no code for: %.3f %%' % (100 * um))
    w('')

    mean_col = max(enc, key=lambda i: per_col[i]['units'])  # the slowest run
    c = per_col[mean_col]
    w('Executed Java Card bytecodes by class (slowest run)')
    w('  %-26s %12s %7s %14s' % ('class', 'executed', 'weight', 'units'))
    for name, weight in CLASSES:
        n = c['cls'].get(name, 0)
        if n:
            w('  %-26s %12.0f %7.1f %14.0f' % (name, n, weight, n * weight))
    w('')
    w('Where the time goes (slowest run, weighted units)')
    for g, u in sorted(c['grp'].items(), key=lambda x: -x[1]):
        w('  %-26s %12.0f  %5.1f %%' % (g, u, 100 * u / c['units']))
    w('')
    w('Top methods (slowest run): units in the method itself, calls, units per call')
    for m, u in sorted(c['meth'].items(), key=lambda t: -t[1])[:16]:
        n = entries.get(m, [0] * len(cols))[mean_col]
        w('  %-44s %10.0f  %5.1f %%  %7d calls  %8.0f' % (m.split('(')[0], u, 100 * u / c['units'], n,
                                                         u / n if n else 0))
    w('')
    calls = c['cls'].get('invoke', 0) * WEIGHT['invoke'] + c['cls'].get('return', 0) * WEIGHT['return']
    w('Method calls (invoke + return): %.0f units, %.1f %% of the total' % (calls, 100 * calls / c['units']))
    perms = entries.get('Keccak.permute()V', [0] * len(cols))[mean_col]
    if perms:
        k = c['grp']['Keccak (SHAKE, SHA3)']
        w('Keccak: %d permutations, %.0f units each (absorb and squeeze included)' % (perms, k / perms))
    ntts = sum(entries.get(m, [0] * len(cols))[mean_col] for m in entries
               if m.startswith(('Poly.ntt(', 'Poly.invNtt(')))
    if ntts:
        w('NTT: %d forward or inverse transforms, %.0f units each (Poly arithmetic not included)'
          % (ntts, c['grp']['NTT and inverse NTT'] / ntts))
    w('')
    # phases: the line of MLKEM768.encaps or MLKEMApplet.encaps that was running
    phase = defaultdict(float)
    for (m, l, x), ex in by_ctx.items():
        if ex[mean_col] == 0 or (m, l) not in jc:
            continue
        mean = ex[mean_col] / static[(m, l)]
        phase[x] += mean * sum(n * WEIGHT[c] for c, n in jc[(m, l)].items())
    w('Encaps by call site (slowest run): the Encaps line running, what it calls, units')
    for x, u in sorted(phase.items(), key=lambda t: t[0]):
        if x == '-':
            name, what = 'outside Encaps', ''
        else:
            pm, pl = x.split(':')
            key = next((k for k in static if k[0].startswith(pm + '(') and k[1] == int(pl)), None)
            what = ', '.join(t for t in targets.get(key, []) if not t.startswith('Config'))
            name = x
        w('  %-24s %-48s %10.0f  %5.1f %%' % (name, what[:48], u, 100 * u / c['units']))
    w('')
    w('Native API calls in one ENCAPS command (assumed cost per call)')
    for a in sorted(api):
        n = api[a][mean_col]
        if n:
            lo, hi = native_us(a)
            w('  %-28s %6d calls  %6.1f to %6.1f ms' % (a, n, n * lo / 1e3, n * hi / 1e3))
    w('  %-28s %19s %6.1f to %6.1f ms' % ('total', '', 1e3 * c['nat'][0], 1e3 * c['nat'][1]))
    w('')
    w('Estimated ENCAPS command time = weighted units / speed + native calls')
    w('  %-34s %10s %10s %10s' % ('speed (simple bytecodes/s)', '0.5 M', '1 M', '2 M'))
    t = ['%9.2f s' % (c['units'] / s + (c['nat'][1] if s == SPEEDS[0] else c['nat'][0] if s == SPEEDS[-1] else sum(c['nat']) / 2)) for s in SPEEDS]
    w('  %-34s %10s %10s %10s' % ('slowest run', *t))
    w('  (native calls at their high cost for 0.5 M/s, mid for 1 M/s, low for 2 M/s)')
    w('')
    others = [(n, i) for i, n in enumerate(cols) if not n.startswith('encaps')]
    w('Other commands (Java Card bytecodes, weighted units, time at 1 M/s without transfer)')
    for n, i in others:
        p = per_col[i]
        w('  %-12s %10.0f %12.0f  %6.2f s' % (n, p['jc'], p['units'], p['units'] / 1e6 + sum(p['nat']) / 2))
    w('')
    w('Measured: the bytecode counts. Assumed: the class weights, the speed and the native')
    w('call costs; Phase 0 measures them on the target card.')
    text = '\n'.join(out) + '\n'
    sys.stdout.write(text)
    with open(report, 'w') as f:
        f.write(text)


if __name__ == '__main__':
    main()
