#!/usr/bin/env python3
"""Generates Keccak.permute() for the Java Card Keccak class.

Usage: gen-keccak.py src/main/java/org/pqc/mlkem/Keccak.java
Rewrites the code between the BEGIN GENERATED and END GENERATED markers.

The state is a short[100]: lane L = x + 5y is st[4L .. 4L+3], word 0 the least
significant 16 bits. The generated round uses only 16-bit operations (no int, no
method call) so that it maps onto short bytecodes on the card:
  - theta's column parities C[x] stay in 20 short locals. After the first round they
    are accumulated while chi writes the state, so the state is read twice per round
    instead of three times;
  - theta's D[x] is applied while rho and pi move the lanes along the pi cycle, with
    the rotation amounts fixed in the code (word swaps plus a 16-bit shift);
  - chi runs row by row, unrolled, five lanes in 20 locals; iota follows.
A logical 16-bit right shift is (w >> s) & mask, which stays within short.
"""
import re
import sys

ROTC = [1, 3, 6, 10, 15, 21, 28, 36, 45, 55, 2, 14, 27, 41, 56, 8, 25, 43, 62, 18, 39, 61, 20, 44]
PILN = [10, 7, 11, 17, 18, 3, 5, 16, 8, 21, 24, 4, 15, 23, 19, 13, 12, 2, 20, 14, 22, 9, 6, 1]


def rot_word(src, n, k):
    """Word k of rotl64(lane held in locals src[0..3], n), as a Java short expression."""
    q, r = n >> 4, n & 15
    a = src[(k - q) & 3]
    if r == 0:
        return a
    b = src[(k - q - 1) & 3]
    return '(short) ((%s << %d) | ((%s >> %d) & 0x%X))' % (a, r, b, 16 - r, (1 << r) - 1)


def gen():
    o = []
    w = o.append
    I = ' ' * 8
    w('    void permute() {')
    w(I + 'final short[] s = st;')
    # initial column parities
    for x in range(5):
        for k in range(4):
            terms = ' ^ '.join('s[%d]' % (4 * (x + 5 * y) + k) for y in range(5))
            w(I + 'short c%d%d = (short) (%s);' % (x, k, terms))
    w(I + 'for (short round = 0; round < (short) 96; round += 4) {')
    J = I + '    '
    # D[x] = C[x-1] ^ rotl1(C[x+1])
    for x in range(5):
        cm, cp = (x - 1) % 5, (x + 1) % 5
        src = ['c%d%d' % (cp, k) for k in range(4)]
        for k in range(4):
            w(J + 'short d%d%d = (short) (c%d%d ^ %s);' % (x, k, cm, k, rot_word(src, 1, k)))
    # lane 0: theta, no rotation, stays in place
    for k in range(4):
        w(J + 's[%d] ^= d0%d;' % (k, k))
    # rho and pi along the cycle, theta applied on the way
    # two sets of four locals take turns as "lane in hand" and "lane read next",
    # so no copies are needed between the steps of the cycle
    sets = ['t', 'b']
    for k in range(4):
        w(J + 'short t%d = (short) (s[%d] ^ d1%d);' % (k, 4 + k, k))
    for i in range(24):
        j = PILN[i]
        cur, nxt = sets[i % 2], sets[(i + 1) % 2]
        if i < 23:
            for k in range(4):
                w(J + '%s%s%d = (short) (s[%d] ^ d%d%d);' % ('short ' if i == 0 else '', nxt, k, 4 * j + k, j % 5, k))
        src = ['%s%d' % (cur, k) for k in range(4)]
        for k in range(4):
            w(J + 's[%d] = %s;' % (4 * j + k, rot_word(src, ROTC[i], k)))
    # chi row by row, unrolled; the new column parities are accumulated on the way
    for y in range(5):
        for x in range(5):
            for k in range(4):
                w(J + '%sa%d%d = s[%d];' % ('short ' if y == 0 else '', x, k, 20 * y + 4 * x + k))
        for x in range(5):
            for k in range(4):
                v = '(short) (a%d%d ^ (~a%d%d & a%d%d))' % (x, k, (x + 1) % 5, k, (x + 2) % 5, k)
                if y == 0:
                    w(J + 'short v%d%d = %s;' % (x, k, v))
                    w(J + 's[%d] = v%d%d;' % (4 * x + k, x, k))
                    w(J + 'c%d%d = v%d%d;' % (x, k, x, k))
                else:
                    w(J + 'v%d%d = %s;' % (x, k, v))
                    w(J + 's[%d] = v%d%d;' % (20 * y + 4 * x + k, x, k))
                    w(J + 'c%d%d ^= v%d%d;' % (x, k, x, k))
    # iota on lane 0, and on its column parity
    for k in range(4):
        w(J + 'short r%d = RC[(short) (round + %d)];' % (k, k))
        w(J + 's[%d] ^= r%d;' % (k, k))
        w(J + 'c0%d ^= r%d;' % (k, k))
    w(I + '}')
    w('    }')
    return '\n'.join(o)


def rc_words():
    """Round constants as 4 shorts each, least significant word first."""
    rc, out = [], []
    r = 1
    for _ in range(24):
        c = 0
        for j in range(7):
            r = ((r << 1) ^ ((r >> 7) * 0x71)) % 256
            if r & 2:
                c ^= 1 << ((1 << j) - 1)
        rc.append(c)
    for c in rc:
        for k in range(4):
            v = (c >> (16 * k)) & 0xFFFF
            out.append('(short) 0x%04X' % v)
    return rc, out


def main():
    path = sys.argv[1]
    src = open(path).read()
    rc, words = rc_words()
    assert rc[0] == 1 and rc[1] == 0x8082 and rc[23] == 0x8000000080008008
    table = '    /** Round constants, 4 words of 16 bits per round, least significant first. */\n'
    table += '    private static final short[] RC = {\n'
    for i in range(0, 96, 8):
        table += '        ' + ', '.join(words[i:i + 8]) + (',\n' if i < 88 else ' };\n')
    body = table + '\n' + gen() + '\n'
    new, n = re.subn(r'(    // BEGIN GENERATED by scripts/gen-keccak\.py\n).*?(    // END GENERATED\n)',
                     lambda m: m.group(1) + body + m.group(2), src, flags=re.S)
    if n != 1:
        raise SystemExit('markers not found in %s' % path)
    open(path, 'w').write(new)


if __name__ == '__main__':
    main()
