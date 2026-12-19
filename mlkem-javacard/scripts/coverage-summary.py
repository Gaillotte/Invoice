#!/usr/bin/env python3
"""Coverage of the card and host code by the test suites, V1 and V2 merged.

Usage: coverage-summary.py REPORT_DIR PROJECT_DIR

Inputs, all written by `gradle coverage` into REPORT_DIR:
  exec-v1.tsv, exec-v2.tsv  every instruction of the card classes with its execution count
                            and, for a conditional jump, its fall-through count (the whole
                            suite run under the counting agent, src/prof, coverage mode)
  card-v1.xml, card-v2.xml  JaCoCo reports of the same suites (cross-check, HTML views)
  host.xml                  JaCoCo report of the host code (src/host, src/oracle)

Output: REPORT_DIR/coverage-summary.txt and coverage-card.csv (one row per class and build).

Why two tools: JaCoCo records a line when the probe after it runs, so a line whose last
action throws (every ISOException.throwIt, Sec.attack, and GET IDENTITY, which always ends
with 61xx) shows as missed although it ran. The agent counts each instruction before it
runs, so its figures are exact; JaCoCo's are a lower bound. Branches: each conditional jump
has two outcomes, taken and fall-through; a switch is counted by the lines of its cases.
"""
import csv
import os
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

COND = set(range(153, 167)) | {198, 199}


def load_exec(path, skip):
    """{class: {'lines': {line: executed}, 'ins': [c, t], 'br': [c, t], 'meth': {m: entered},
    'onesided': {line: text}}}"""
    out = {}
    first = {}
    with open(path, encoding='utf-8') as f:
        r = csv.DictReader(f, delimiter='\t')
        for row in r:
            meth = row['method']
            cls = meth.split('.')[0]
            if cls in skip:
                continue
            c = out.setdefault(cls, dict(lines={}, ins=[0, 0], br=[0, 0], meth={}, onesided={}))
            line, n, fall = int(row['line']), int(row['count']), int(row['fall'])
            c['lines'][line] = c['lines'].get(line, False) or n > 0
            c['ins'][1] += 1
            c['ins'][0] += n > 0
            if meth not in first:
                first[meth] = True
                c['meth'][meth] = n > 0          # the first instruction runs on every call
            if fall >= 0:
                taken, through = n - fall, fall
                c['br'][1] += 2
                c['br'][0] += (taken > 0) + (through > 0)
                if n > 0 and (taken == 0 or through == 0):
                    c['onesided'][line] = 'never taken' if taken == 0 else 'never falls through'
    return out


def load_jacoco(path):
    root = ET.parse(path).getroot()
    res = {}
    for cl in root.iter('class'):
        name = cl.get('name').split('/')[-1]
        res[name] = {c.get('type'): (int(c.get('covered')), int(c.get('missed')))
                     for c in cl.findall('counter')}
    return res


def pct(c, t):
    return '%5.1f %%' % (100.0 * c / t) if t else '   –   '


def ft(c, t):
    return '%5d/%-5d %s' % (c, t, pct(c, t))


def source(proj, cls, v2):
    # a class both trees define (Config, and the stand-ins Sec and Debug) is read from the
    # tree of the build it was measured in: V2 if V2 has it, else V1
    for d in ('src/main/java',) + (('src/v2/java', 'src/v1/java') if v2 else ('src/v1/java', 'src/v2/java')):
        p = os.path.join(proj, d, 'org/pqc/mlkem', cls + '.java')
        if os.path.exists(p):
            return d + '/org/pqc/mlkem/' + cls + '.java', open(p, encoding='utf-8').read().split('\n')
    return cls, []


def main():
    rep, proj = sys.argv[1], sys.argv[2]
    # the stand-ins, V1 Sec and V2 Debug, are not in the CAPs
    ex = {'V1': load_exec(os.path.join(rep, 'exec-v1.tsv'), {'Sec'}),
          'V2': load_exec(os.path.join(rep, 'exec-v2.tsv'), {'Debug'})}
    jc = {'V1': load_jacoco(os.path.join(rep, 'card-v1.xml')), 'V2': load_jacoco(os.path.join(rep, 'card-v2.xml'))}
    jc['V1'].pop('Sec', None)
    jc['V2'].pop('Debug', None)
    host = load_jacoco(os.path.join(rep, 'host.xml'))

    out = []
    w = out.append
    rows = []
    w('Code coverage of the ML-KEM-768 Java Card project, measured in jCardSim')
    w('')
    w('1. Card code, exact (counting agent): executed / total')
    for v in ('V1', 'V2'):
        w('')
        w('  %-12s %-20s %-20s %-20s %-20s' % ('class ' + v, 'lines', 'instructions', 'branch outcomes', 'methods'))
        tot = [0] * 8
        for cls in sorted(ex[v]):
            c = ex[v][cls]
            lc, lt = sum(c['lines'].values()), len(c['lines'])
            mc, mt = sum(c['meth'].values()), len(c['meth'])
            vals = [lc, lt, c['ins'][0], c['ins'][1], c['br'][0], c['br'][1], mc, mt]
            tot = [a + b for a, b in zip(tot, vals)]
            rows.append([v, cls] + vals)
            w('  %-12s %-20s %-20s %-20s %-20s' % (cls, ft(lc, lt), ft(*c['ins']), ft(*c['br']), ft(mc, mt)))
        rows.append([v, 'total'] + tot)
        w('  %-12s %-20s %-20s %-20s %-20s' % ('total', ft(tot[0], tot[1]), ft(tot[2], tot[3]),
                                             ft(tot[4], tot[5]), ft(tot[6], tot[7])))

    # merged over the source files
    w('')
    w('2. Card sources, V1 and V2 merged: a line is code if either build compiles it,')
    w('   executed if either build runs it')
    w('')
    w('  %-18s %6s %9s %8s %9s   %s' % ('file', 'code', 'executed', 'missed', 'coverage', 'V2-only lines'))
    merged = {}
    allc = allm = 0
    for cls in sorted(set(ex['V1']) | set(ex['V2'])):
        a = ex['V1'].get(cls, {'lines': {}})['lines']
        b = ex['V2'].get(cls, {'lines': {}})['lines']
        m = {ln: (a.get(ln, False) or b.get(ln, False), ln not in a, ln not in b) for ln in set(a) | set(b)}
        merged[cls] = m
        e = sum(1 for x in m.values() if x[0])
        v2only = sum(1 for x in m.values() if x[1])
        allc += len(m)
        allm += len(m) - e
        w('  %-18s %6d %9d %8d %9s   %d' % (cls + '.java', len(m), e, len(m) - e, pct(e, len(m)), v2only))
    w('  %-18s %6d %9d %8d %9s' % ('all card code', allc, allc - allm, allm, pct(allc - allm, allc)))
    rows.append(['merged', 'all', allc - allm, allc, '', '', '', '', '', ''])

    w('')
    w('3. Cross-check with JaCoCo (same suites): lines covered or partly covered / total')
    w('   JaCoCo misses lines whose last action throws, so it reads lower; the HTML reports')
    w('   card-v1/, card-v2/ show the source coloured line by line.')
    w('')
    for v in ('V1', 'V2'):
        lc = lt = bc = bt = 0
        for cls, cnt in jc[v].items():
            c, m = cnt.get('LINE', (0, 0))
            lc, lt = lc + c, lt + c + m
            c, m = cnt.get('BRANCH', (0, 0))
            bc, bt = bc + c, bt + c + m
        el = sum(sum(c['lines'].values()) for c in ex[v].values())
        et = sum(len(c['lines']) for c in ex[v].values())
        w('  %s  JaCoCo lines %s, branches %s   agent lines %s' % (v, ft(lc, lt), ft(bc, bt), ft(el, et)))

    w('')
    w('4. Host code (src/host, src/oracle), both suites, JaCoCo')
    w('')
    w('  %-22s %-20s %-20s %-20s' % ('class', 'lines', 'branches', 'methods'))
    t = defaultdict(lambda: [0, 0])
    for name in sorted(host):
        cnt = host[name]
        cells = []
        for k in ('LINE', 'BRANCH', 'METHOD'):
            c, m = cnt.get(k, (0, 0))
            t[k][0] += c
            t[k][1] += c + m
            cells.append(ft(c, c + m))
        w('  %-22s %-20s %-20s %-20s' % (name, *cells))
        rows.append(['host', name, cnt.get('LINE', (0, 0))[0], sum(cnt.get('LINE', (0, 0))), '', '',
                     cnt.get('BRANCH', (0, 0))[0], sum(cnt.get('BRANCH', (0, 0))), '', ''])
    w('  %-22s %-20s %-20s %-20s' % ('host total', ft(*t['LINE']), ft(*t['BRANCH']), ft(*t['METHOD'])))

    w('')
    w('5. Card lines no test executes in either build, and one-sided branches')
    w('   M = never executed; B = executed, but a condition on the line was always true or always false')
    w('   (build in brackets when the line exists in one build only)')
    for cls in sorted(merged):
        m = merged[cls]
        one = {}
        for v in ('V1', 'V2'):
            for ln, why in ex[v].get(cls, {'onesided': {}})['onesided'].items():
                one.setdefault(ln, []).append('%s %s' % (v, why))
        bad = sorted(set(ln for ln, x in m.items() if not x[0]) | set(one))
        if not bad:
            continue
        path, text = source(proj, cls, cls in ex['V2'])
        w('')
        w('  %s' % path)
        for ln in bad:
            run, v2only, v1only = m[ln]
            tag = '(V2)' if v2only else ('(V1)' if v1only else '')
            code = text[ln - 1].strip() if 0 < ln <= len(text) else ''
            if not run:
                w('    %5d M %-5s %s' % (ln, tag, code[:88]))
            else:
                w('    %5d B %-5s %s   [%s]' % (ln, tag, code[:70], '; '.join(one[ln])))

    w('')
    w('HTML: card-v1/index.html, card-v2/index.html, host/index.html (JaCoCo)')
    text = '\n'.join(out) + '\n'
    with open(os.path.join(rep, 'coverage-summary.txt'), 'w', encoding='utf-8') as fh:
        fh.write(text)
    with open(os.path.join(rep, 'coverage-card.csv'), 'w', newline='', encoding='utf-8') as fh:
        cw = csv.writer(fh)
        cw.writerow(['build', 'class', 'lines_run', 'lines', 'ins_run', 'ins', 'branch_outcomes_seen',
                     'branch_outcomes', 'methods_run', 'methods'])
        cw.writerows(rows)
    sys.stdout.write(text.split('\n5. ')[0] + '\nFull report: ' + os.path.join(rep, 'coverage-summary.txt') + '\n')


if __name__ == '__main__':
    main()
