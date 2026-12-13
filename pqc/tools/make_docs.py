#!/usr/bin/env python3
"""Render the manuals in docs/*.md to PDF.

    python tools/make_docs.py                 # every docs/*.md -> docs/*.pdf
    python tools/make_docs.py docs/ci-manual.md

Needs the reportlab package (pip install reportlab). The Markdown sources are
the reference; the PDFs are generated from them and committed next to them.

Only the Markdown this project's manuals use is supported: a front-matter
block with title and subtitle, # and ## headings (### is shown as a minor
heading), paragraphs, "-" bullets (nested by three spaces), "1." numbered
lists, fenced code blocks, pipe tables, and inline `code`, **bold** and
*italic*.
"""
import argparse
import datetime
import os
import re
import subprocess
import sys

try:
    from reportlab.lib import colors
    from reportlab.lib.enums import TA_LEFT
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.lib.units import mm
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont
    from reportlab.platypus import (BaseDocTemplate, CondPageBreak, Frame, KeepTogether,
                                    ListFlowable, ListItem, PageBreak, PageTemplate,
                                    Paragraph, Preformatted, Spacer, Table, TableStyle)
    from reportlab.platypus.tableofcontents import TableOfContents
except ImportError:
    sys.exit("make_docs.py needs reportlab: pip install reportlab")

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

# ------------------------------------------------------------------- fonts
FONT_DIRS = ["/usr/share/fonts/truetype/dejavu", "/usr/share/fonts/dejavu",
             "/usr/share/fonts/TTF", os.path.expanduser("~/.fonts"),
             os.path.join(os.environ.get("WINDIR", "C:\\Windows"), "Fonts")]


def find_font(name):
    for d in FONT_DIRS:
        p = os.path.join(d, name)
        if os.path.isfile(p):
            return p
    return None


def setup_fonts():
    """DejaVu when available (full Unicode); otherwise the built-in PDF fonts."""
    want = {"Sans": "DejaVuSans.ttf", "Sans-Bold": "DejaVuSans-Bold.ttf",
            "Sans-Oblique": "DejaVuSans-Oblique.ttf", "Mono": "DejaVuSansMono.ttf",
            "Mono-Bold": "DejaVuSansMono-Bold.ttf"}
    paths = {k: find_font(v) for k, v in want.items()}
    # Some distributions ship DejaVu without the oblique face: use upright then.
    paths["Sans-Oblique"] = paths["Sans-Oblique"] or paths["Sans"]
    if all(paths.values()):
        for k, p in paths.items():
            pdfmetrics.registerFont(TTFont("D" + k, p))
        pdfmetrics.registerFontFamily("DSans", normal="DSans", bold="DSans-Bold",
                                      italic="DSans-Oblique", boldItalic="DSans-Bold")
        pdfmetrics.registerFontFamily("DMono", normal="DMono", bold="DMono-Bold",
                                      italic="DMono", boldItalic="DMono-Bold")
        return "DSans", "DSans-Bold", "DMono"
    return "Helvetica", "Helvetica-Bold", "Courier"


SANS, SANS_B, MONO = setup_fonts()

# ------------------------------------------------------------------ styles
INK = colors.HexColor("#1f2933")
ACCENT = colors.HexColor("#1d4e89")
MUTED = colors.HexColor("#616e7c")
RULE = colors.HexColor("#cbd2d9")
CODE_BG = colors.HexColor("#f3f5f7")
HEAD_BG = colors.HexColor("#e4ebf3")

ST = {
    "body": ParagraphStyle("body", fontName=SANS, fontSize=9.5, leading=13.5,
                           textColor=INK, spaceAfter=6, alignment=TA_LEFT),
    "h1": ParagraphStyle("h1", keepWithNext=1, fontName=SANS_B, fontSize=16, leading=20,
                         textColor=ACCENT, spaceBefore=4, spaceAfter=10),
    "h2": ParagraphStyle("h2", keepWithNext=1, fontName=SANS_B, fontSize=12, leading=15,
                         textColor=ACCENT, spaceBefore=10, spaceAfter=6),
    "h3": ParagraphStyle("h3", keepWithNext=1, fontName=SANS_B, fontSize=10, leading=13,
                         textColor=INK, spaceBefore=8, spaceAfter=4),
    "cell": ParagraphStyle("cell", fontName=SANS, fontSize=8.3, leading=10.8, textColor=INK),
    "cellh": ParagraphStyle("cellh", fontName=SANS_B, fontSize=8.3, leading=10.8, textColor=INK),
    "code": ParagraphStyle("code", fontName=MONO, fontSize=7.8, leading=10, textColor=INK),
    "title": ParagraphStyle("title", fontName=SANS_B, fontSize=30, leading=36, textColor=ACCENT),
    "subtitle": ParagraphStyle("subtitle", fontName=SANS, fontSize=13, leading=18, textColor=INK),
    "meta": ParagraphStyle("meta", fontName=SANS, fontSize=9, leading=13, textColor=MUTED),
    "toc1": ParagraphStyle("toc1", fontName=SANS_B, fontSize=10, leading=15, leftIndent=0),
    "toc2": ParagraphStyle("toc2", fontName=SANS, fontSize=9, leading=12.5, leftIndent=14),
}

# ------------------------------------------------------------------ inline


def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def inline(text):
    """Markdown inline markup to reportlab's paragraph markup."""
    parts = re.split(r"(`[^`]+`)", text)
    out = []
    for p in parts:
        if p.startswith("`") and p.endswith("`") and len(p) > 1:
            out.append('<font face="%s" color="#9a3412">%s</font>' % (MONO, esc(p[1:-1])))
            continue
        p = esc(p)
        p = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", p)
        p = re.sub(r"(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?![\w*])", r"<i>\1</i>", p)
        out.append(p)
    return "".join(out)

# ------------------------------------------------------------------ blocks


class Doc(BaseDocTemplate):
    def __init__(self, path, title, subtitle, **kw):
        super().__init__(path, pagesize=A4, leftMargin=20 * mm, rightMargin=20 * mm,
                         topMargin=22 * mm, bottomMargin=20 * mm, title=title,
                         subject=subtitle, author="Low-memory ML-KEM and ML-DSA project", **kw)
        self.doc_title = title
        frame = Frame(self.leftMargin, self.bottomMargin, self.width, self.height, id="f")
        self.addPageTemplates([PageTemplate("cover", [frame], onPage=self._cover),
                               PageTemplate("body", [frame], onPage=self._page)])
        self._hn = 0

    def _cover(self, c, d):
        c.saveState()
        c.setFillColor(ACCENT)
        c.rect(0, A4[1] - 18 * mm, A4[0], 18 * mm, stroke=0, fill=1)
        c.setFillColor(colors.white)
        c.setFont(SANS_B, 10)
        c.drawString(20 * mm, A4[1] - 11 * mm, "LOW-MEMORY ML-KEM AND ML-DSA IN C")
        c.restoreState()

    def _page(self, c, d):
        c.saveState()
        c.setStrokeColor(RULE)
        c.setLineWidth(0.5)
        y = A4[1] - 14 * mm
        c.line(20 * mm, y, A4[0] - 20 * mm, y)
        c.setFont(SANS, 8)
        c.setFillColor(MUTED)
        c.drawString(20 * mm, y + 2.5 * mm, "Low-memory ML-KEM and ML-DSA in C")
        c.drawRightString(A4[0] - 20 * mm, y + 2.5 * mm, self.doc_title)
        c.line(20 * mm, 13 * mm, A4[0] - 20 * mm, 13 * mm)
        c.drawRightString(A4[0] - 20 * mm, 8.5 * mm, "Page %d" % d.page)
        c.restoreState()

    def beforeDocument(self):
        self._hn = 0  # multiBuild runs several passes; keys must repeat

    def afterFlowable(self, f):
        if isinstance(f, Paragraph) and f.style.name in ("h1", "h2"):
            level = 0 if f.style.name == "h1" else 1
            text = f.getPlainText()
            key = "h%d" % self._hn
            self._hn += 1
            self.canv.bookmarkPage(key)
            self.canv.addOutlineEntry(text, key, level=level, closed=level > 0)
            self.notify("TOCEntry", (level, text, self.page, key))


def col_widths(rows, total):
    """Share the width by the text in each column, but never below the width
    of the column's longest unbreakable word, so identifiers do not split."""
    from reportlab.pdfbase.pdfmetrics import stringWidth
    n = len(rows[0])
    need, floor = [], []
    for j in range(n):
        cells = [r[j] for r in rows if j < len(r)]
        lens = [len(re.sub(r"[`*]", "", c)) for c in cells]
        longest = max(lens) if lens else 1
        avg = sum(lens) / max(len(lens), 1)
        need.append(max(4, min(60, 0.5 * longest + 0.5 * avg)))
        word = 0
        for c in cells:
            for code in re.findall(r"`([^`]+)`", c):
                for w in code.split():
                    word = max(word, stringWidth(w, MONO, 8.3))
            for w in re.sub(r"`[^`]+`", " ", c).replace("*", "").split():
                word = max(word, stringWidth(w, SANS_B, 8.3))
        floor.append(min(word + 9, total * 0.45))
    s = sum(need)
    w = [max(total * x / s, f) for x, f in zip(need, floor)]
    # take any excess back from the columns that have room above their floor
    for _ in range(8):
        excess = sum(w) - total
        if excess <= 0.5:
            break
        room = [max(0, wi - f) for wi, f in zip(w, floor)]
        r = sum(room)
        if r <= 0:
            break
        w = [wi - excess * ri / r for wi, ri in zip(w, room)]
    s = sum(w)
    return [x * total / s for x in w]


def make_table(lines, width):
    def split(l):
        l = l.strip().strip("|")
        cells, cur, code = [], "", False
        for ch in l:
            if ch == "`":
                code = not code
            if ch == "|" and not code:
                cells.append(cur.strip())
                cur = ""
            else:
                cur += ch
        cells.append(cur.strip())
        return cells
    head = split(lines[0])
    aligns = ["RIGHT" if c.strip().endswith(":") and not c.strip().startswith(":")
              else "CENTER" if c.strip().startswith(":") and c.strip().endswith(":")
              else "LEFT" for c in split(lines[1])]
    body = [split(l) for l in lines[2:]]
    rows = [head] + body
    n = len(head)
    rows = [r + [""] * (n - len(r)) for r in rows]
    widths = col_widths(rows, width)
    data = []
    for i, r in enumerate(rows):
        st = ST["cellh"] if i == 0 else ST["cell"]
        row = []
        for j, c in enumerate(r):
            s = ParagraphStyle("c%d" % j, parent=st,
                               alignment={"LEFT": 0, "CENTER": 1, "RIGHT": 2}[aligns[j]])
            row.append(Paragraph(inline(c), s))
        data.append(row)
    t = Table(data, colWidths=widths, repeatRows=1, hAlign="LEFT")
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, 0), HEAD_BG),
        ("LINEBELOW", (0, 0), (-1, 0), 0.8, ACCENT),
        ("LINEBELOW", (0, 1), (-1, -1), 0.3, RULE),
        ("VALIGN", (0, 0), (-1, -1), "TOP"),
        ("TOPPADDING", (0, 0), (-1, -1), 3),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 3),
        ("LEFTPADDING", (0, 0), (-1, -1), 4),
        ("RIGHTPADDING", (0, 0), (-1, -1), 4),
    ]))
    return t


def make_code(lines, width):
    text = "\n".join(lines)
    pre = Preformatted(text, ST["code"])
    t = Table([[pre]], colWidths=[width], hAlign="LEFT")
    t.setStyle(TableStyle([
        ("BACKGROUND", (0, 0), (-1, -1), CODE_BG),
        ("BOX", (0, 0), (-1, -1), 0.4, RULE),
        ("LEFTPADDING", (0, 0), (-1, -1), 6),
        ("RIGHTPADDING", (0, 0), (-1, -1), 6),
        ("TOPPADDING", (0, 0), (-1, -1), 5),
        ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
    ]))
    return t


def parse_list(lines, i, width):
    """Parse a list starting at lines[i]; returns (flowable, next index)."""
    m = re.match(r"^(\s*)(-|\d+\.)\s+", lines[i])
    indent = len(m.group(1))
    ordered = m.group(2) != "-"
    items = []
    while i < len(lines):
        m = re.match(r"^(\s*)(-|\d+\.)\s+(.*)$", lines[i])
        if not m or len(m.group(1)) != indent or (m.group(2) != "-") != ordered:
            break
        text = m.group(3)
        i += 1
        # continuation lines and nested blocks
        sub = []
        while i < len(lines):
            l = lines[i]
            if not l.strip():
                # a blank line ends the item unless the next line is indented
                if i + 1 < len(lines) and lines[i + 1].startswith(" " * (indent + 2)) and lines[i + 1].strip():
                    i += 1
                    continue
                break
            lead = len(l) - len(l.lstrip())
            if lead <= indent:
                break
            sub.append(l)
            i += 1
        flows = [Paragraph(inline(text), ST["body"])]
        j = 0
        while j < len(sub):
            l = sub[j]
            if re.match(r"^\s*(-|\d+\.)\s+", l):
                f, j = parse_list(sub, j, width - 14)
                flows.append(f)
            elif l.strip().startswith("```"):
                code = []
                base = len(l) - len(l.lstrip())
                j += 1
                while j < len(sub) and not sub[j].strip().startswith("```"):
                    code.append(sub[j][base:] if sub[j][:base].strip() == "" else sub[j])
                    j += 1
                j += 1
                flows.append(make_code(code, width - 14))
                flows.append(Spacer(1, 4))
            elif flows and isinstance(flows[-1], Paragraph):
                flows[-1] = Paragraph(flows[-1].text + " " + inline(l.strip()), ST["body"])
            else:
                flows.append(Paragraph(inline(l.strip()), ST["body"]))
                j += 1
        items.append(ListItem(flows, leftIndent=14))
    kw = dict(bulletType="1", bulletFormat="%s.", bulletFontName=SANS_B, bulletFontSize=9.5, bulletColor=ACCENT) if ordered else \
        dict(bulletType="bullet", start="\u2022", bulletFontSize=8, bulletColor=ACCENT)
    return ListFlowable(items, leftIndent=14, **kw), i


def render(md_path, pdf_path):
    with open(md_path, encoding="utf-8") as f:
        src = f.read().replace("\r\n", "\n")
    meta = {}
    m = re.match(r"^---\n(.*?)\n---\n", src, re.S)
    if m:
        for l in m.group(1).splitlines():
            k, _, v = l.partition(":")
            meta[k.strip()] = v.strip()
        src = src[m.end():]
    title = meta.get("title", os.path.basename(md_path))
    subtitle = meta.get("subtitle", "")

    doc = Doc(pdf_path, title, subtitle)
    width = doc.width
    story = []

    # cover
    story.append(Spacer(1, 60 * mm))
    story.append(Paragraph(esc(title), ST["title"]))
    story.append(Spacer(1, 6 * mm))
    story.append(Paragraph(esc(subtitle), ST["subtitle"]))
    story.append(Spacer(1, 70 * mm))
    story.append(Paragraph("Generated %s from <font face='%s'>%s</font>%s." % (
        datetime.date.today().isoformat(), MONO,
        esc(os.path.relpath(md_path, ROOT).replace(os.sep, "/")), revision()), ST["meta"]))
    story.append(Paragraph("Rebuild with <font face='%s'>python tools/make_docs.py</font>." % MONO,
                           ST["meta"]))

    # contents
    from reportlab.platypus.doctemplate import NextPageTemplate
    story.append(NextPageTemplate("body"))
    story.append(PageBreak())
    story.append(Paragraph("Contents", ParagraphStyle("ct", parent=ST["h1"])))
    toc = TableOfContents()
    toc.levelStyles = [ST["toc1"], ST["toc2"]]
    toc.dotsMinLevel = 0
    story.append(toc)

    lines = src.split("\n")
    i = 0
    first_h1 = True
    while i < len(lines):
        l = lines[i]
        if not l.strip():
            i += 1
            continue
        if l.startswith("# "):
            story.append(PageBreak() if first_h1 else CondPageBreak(60 * mm))
            first_h1 = False
            story.append(Paragraph(inline(l[2:].strip()), ST["h1"]))
            i += 1
        elif l.startswith("## "):
            story.append(CondPageBreak(35 * mm))
            story.append(Paragraph(inline(l[3:].strip()), ST["h2"]))
            i += 1
        elif l.startswith("### "):
            story.append(CondPageBreak(25 * mm))
            story.append(Paragraph(inline(l[4:].strip()), ST["h3"]))
            i += 1
        elif l.strip().startswith("```"):
            code = []
            i += 1
            while i < len(lines) and not lines[i].strip().startswith("```"):
                code.append(lines[i])
                i += 1
            i += 1
            blk = make_code(code, width)
            story.append(KeepTogether([blk]) if len(code) < 40 else blk)
            story.append(Spacer(1, 6))
        elif l.lstrip().startswith("|"):
            tl = []
            while i < len(lines) and lines[i].lstrip().startswith("|"):
                tl.append(lines[i])
                i += 1
            story.append(make_table(tl, width))
            story.append(Spacer(1, 8))
        elif re.match(r"^\s*(-|\d+\.)\s+", l):
            f, i = parse_list(lines, i, width)
            story.append(f)
            story.append(Spacer(1, 4))
        else:
            para = [l.strip()]
            i += 1
            while i < len(lines) and lines[i].strip() and not re.match(
                    r"^(#|```|\s*\||\s*(-|\d+\.)\s)", lines[i]):
                para.append(lines[i].strip())
                i += 1
            story.append(Paragraph(inline(" ".join(para)), ST["body"]))

    doc.multiBuild(story)


def revision():
    try:
        r = subprocess.run(["git", "-C", ROOT, "log", "-1", "--format=%h"],
                           capture_output=True, text=True, timeout=10)
        return ", commit %s" % r.stdout.strip() if r.returncode == 0 and r.stdout.strip() else ""
    except (OSError, subprocess.SubprocessError):
        return ""


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("files", nargs="*", help="Markdown files (default: docs/*.md)")
    a = ap.parse_args()
    files = a.files or sorted(os.path.join(ROOT, "docs", f)
                              for f in os.listdir(os.path.join(ROOT, "docs")) if f.endswith(".md"))
    for md in files:
        pdf = os.path.splitext(md)[0] + ".pdf"
        render(md, pdf)
        print("wrote", os.path.relpath(pdf, ROOT))


if __name__ == "__main__":
    main()
