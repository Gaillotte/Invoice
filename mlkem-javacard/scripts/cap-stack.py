#!/usr/bin/env python3
"""Worst-case Java Card stack use of the applet, from a CAP file built with -debug.

Usage: cap-stack.py CAP CLASSES_DIR REPORT

Frame sizes come from the CAP itself: each method header in the Method component
gives max_stack, nargs and max_locals in 16-bit words, as the card's VM reserves
them. The Debug component names each method. The call graph comes from the class
files (javap), which have the same methods and calls as the CAP.

A frame is counted as (nargs + max_locals + max_stack) words of 2 bytes. Real VMs
add a fixed overhead per frame (return address, frame pointer: typically 4 to 8
bytes) and may overlap the caller's arguments with the callee's parameters; both
are reported so the figure can be adjusted to a given platform. Calls into the
Java Card API (MessageDigest, Cipher, Util...) run in native code and are not
counted.
"""
import os
import re
import subprocess
import sys
import zipfile
from functools import lru_cache


def u1(b, o):
    return b[o]


def u2(b, o):
    return (b[o] << 8) | b[o + 1]


def component(z, name):
    for n in z.namelist():
        if n.endswith('/' + name + '.cap'):
            data = z.read(n)
            return data[3:]  # skip tag and size: offsets are relative to the info item
    raise SystemExit('no %s component: was the CAP built with -debug?' % name)


def parse_debug(info):
    o = 0
    count = u2(info, o); o += 2
    strings = []
    for _ in range(count):
        ln = u2(info, o); o += 2
        strings.append(info[o:o + ln].decode('utf-8')); o += ln
    o += 2  # package name
    classes = u2(info, o); o += 2
    methods = []
    for _ in range(classes):
        cname = strings[u2(info, o)]
        o += 2 + 2 + 2 + 2 + 2  # name, access, location, superclass, source file
        icount = u1(info, o); o += 1
        fcount = u2(info, o); o += 2
        mcount = u2(info, o); o += 2
        o += 2 * icount
        o += fcount * (2 + 2 + 2 + 4)
        for _ in range(mcount):
            name = strings[u2(info, o)]
            desc = strings[u2(info, o + 2)]
            access = u2(info, o + 4)
            loc = u2(info, o + 6)
            hsize = u1(info, o + 8)
            body = u2(info, o + 9)
            vcount = u2(info, o + 11)
            lcount = u2(info, o + 13)
            o += 15 + vcount * 9 + lcount * 6
            methods.append((cname, name, desc, access, loc, hsize, body))
    return methods


def header(method_info, loc, hsize):
    b0, b1 = method_info[loc], method_info[loc + 1]
    if b0 & 0x80:  # ACC_EXTENDED (flags are the high nibble)
        assert hsize == 4, 'extended header expected'
        return method_info[loc + 1], method_info[loc + 2], method_info[loc + 3]
    assert hsize == 2, 'compact header expected'
    return b0 & 0x0F, b1 >> 4, b1 & 0x0F  # max_stack, nargs, max_locals


CLASSES = ['MLKEMApplet', 'MLKEM768', 'Keccak', 'Poly', 'Codec', 'Sampler', 'Sec', 'Config', 'Suci', 'Hmac', 'Debug']


def javap_methods(classes_dir):
    """Map (class, name, descriptor) -> set of callees, using javap -c -s -p."""
    present = []
    for c in CLASSES:
        if os.path.exists(os.path.join(classes_dir, 'org/pqc/mlkem', c + '.class')):
            present.append('org.pqc.mlkem.' + c)
    out = subprocess.run(['javap', '-c', '-s', '-p', '-cp', classes_dir] + present,
                         capture_output=True, text=True, check=True).stdout
    graph = {}
    cls = None
    pending_name = None
    cur = None
    for line in out.splitlines():
        if line.startswith('Compiled from'):
            continue
        m = re.match(r'^\S.*\bclass ([\w.$]+)', line)
        if m:
            cls = m.group(1).replace('.', '/')
            continue
        s = line.strip()
        if line.startswith('  ') and not line.startswith('    ') and s.endswith(';'):
            if '(' in s:
                head = s.split('(')[0].split()
                name = head[-1]
                if name.replace('/', '.') == cls.replace('/', '.'):
                    name = '<init>'
                pending_name = name
            elif s == 'static {};':
                pending_name = '<clinit>'
            else:
                pending_name = None
            continue
        if s.startswith('descriptor:') and pending_name:
            cur = (cls, pending_name, s.split(':', 1)[1].strip())
            graph.setdefault(cur, set())
            continue
        m = re.search(r'invoke(?:static|virtual|special|interface)\s+#\d+(?:,\s*\d+)?\s+// '
                      r'(?:Interface)?Method (?:([\w/$]+)\.)?("?[\w<>$]+"?):(\(\S*)', s)
        if m and cur:
            owner = m.group(1) or cls
            if owner.startswith('org/pqc/mlkem/'):
                graph[cur].add((owner, m.group(2).strip('"'), m.group(3)))
    return graph


def main():
    cap, classes_dir, report = sys.argv[1:4]
    z = zipfile.ZipFile(cap)
    dbg = parse_debug(component(z, 'Debug'))
    meth = component(z, 'Method')
    frames = {}
    for cname, name, desc, access, loc, hsize, body in dbg:
        if access & 0x0400:  # abstract
            continue
        ms, na, ml = header(meth, loc, hsize)
        frames[(cname, name, desc)] = (ms, na, ml, body)
    graph = javap_methods(classes_dir)

    # static initialisers become StaticField data in the CAP: no code, no frame
    missing = [k for k in graph if k not in frames and k[1] != '<clinit>']
    if missing:
        raise SystemExit('methods in the class files but not in the CAP: %s' % missing[:5])

    def words(k):
        ms, na, ml, _ = frames[k]
        return na + ml + ms

    @lru_cache(maxsize=None)
    def deepest(k, depth=0):
        if depth > 64:
            raise SystemExit('recursion through %s' % (k,))
        best = (0, ())
        for c in graph.get(k, ()):
            if c not in frames:
                continue
            w, path = deepest(c, depth + 1)
            if w > best[0]:
                best = (w, path)
        return words(k) + best[0], (k,) + best[1]

    def short(k):
        return '%s.%s' % (k[0].split('/')[-1], k[1])

    lines = []
    ver = 'V2' if any(k[0].endswith('/Sec') for k in frames) else 'V1'
    lines.append('ML-KEM-768 applet %s: worst-case Java Card stack, from %s' % (ver, cap.split('/')[-1]))
    lines.append('')
    results = {}
    for entry in [('process', '(Ljavacard/framework/APDU;)V'), ('deselect', '()V'),
                  ('install', '([BSB)V')]:
        k = ('org/pqc/mlkem/MLKEMApplet',) + entry
        if k not in frames:
            continue
        w, path = deepest(k)
        results[entry[0]] = (w, path)
        lines.append('Entry %s: %d words = %d bytes in %d frames' % (entry[0], w, 2 * w, len(path)))
        for p in path:
            ms, na, ml, _ = frames[p]
            lines.append('    %-28s nargs %2d  locals %2d  stack %2d  = %3d B'
                         % (short(p), na, ml, ms, 2 * (na + ml + ms)))
        lines.append('')
    w, path = results['process']
    lines.append('Worst case during APDU processing: %d B of frames, %d frames deep.' % (2 * w, len(path)))
    lines.append('With 6 B of VM overhead per frame: about %d B.' % (2 * w + 6 * len(path)))
    lines.append('Not counted: native API code (SHA-256, AES, RNG), the APDU buffer.')
    text = '\n'.join(lines) + '\n'
    sys.stdout.write(text)
    with open(report, 'w') as f:
        f.write(text)


if __name__ == '__main__':
    main()
