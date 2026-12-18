#!/usr/bin/env python3
"""Render the zorka user docs (docs/**/*.md with YAML frontmatter) to static HTML.

Usage: python3 docs/build.py [-o DIR]     (default DIR: target/html next to this script)

Standard library only. Anything not listed below fails with path:line.

Frontmatter: the first line is `---`, then flat `key: value` lines, closed by `---`. Keys:
layout (docs | docs-toc), title, short, comment (optional) as "double-quoted" strings with \\" and
\\\\ escapes, doc-level (0-3) and doc-idx-1..doc-idx-<doc-level> as integers. A .md file whose
first line is not `---` is skipped. A docs-toc page shows its subtree instead of its body.

Markdown: ATX headings; paragraphs; bullet lists (*, -, +; nested 2-4 spaces deeper; lazy
continuation lines); raw HTML blocks (a block-level tag at block start, up to a blank line);
indented code; ``` fences with at most one info word; `code`, *em*, **strong**, __strong__,
[text](url) with url http(s)://, mailto: or a relative .md path, ![alt](src) with src
/screenshots/NAME or a relative path inside docs/, and <br>.
Rejected: blockquotes, tables, ordered lists, setext headings, thematic breaks, ~~~ fences,
link reference definitions and [x][y] links, <autolinks>, link titles, `` spans, parentheses in
link destinations, tabs outside code, indented blocks inside list items, other inline HTML.
"""

import argparse
import os
import posixpath
import re
import shutil
import sys
from pathlib import Path

KEYS = ("layout", "title", "short", "comment", "doc-level", "doc-idx-1", "doc-idx-2", "doc-idx-3")
LAYOUTS = ("docs", "docs-toc")
REQUIRED = ("layout", "title", "short", "doc-level")
MAX_LEVEL = 3


class DocsError(Exception):
    """An error in a docs source file, reported as path:line: msg."""

    def __init__(self, path, line, msg):
        super().__init__(f"{path}:{line}: {msg}")
        self.path, self.line, self.msg = path, line, msg


# ---------------------------------------------------------------------------------------------- frontmatter

_KEY_LINE = re.compile(r"([a-z0-9-]+): (.*)")
_STRING = re.compile(r'"((?:[^"\\]|\\["\\])*)"')


def _parse_value(key, raw):
    """The value of `key` from its raw text, or None when the text is not a valid value."""
    raw = raw.rstrip()
    if key == "layout":
        return raw if raw in LAYOUTS else None
    if key in ("title", "short", "comment"):
        m = _STRING.fullmatch(raw)
        return re.sub(r"\\(.)", r"\1", m.group(1)) if m else None
    if re.fullmatch(r"[0-9]+", raw):
        return int(raw)
    return None


def parse_frontmatter(lines, path):
    """Parse the `---` block at the top of `lines`.

    Returns (meta, body_start) with body_start the index of the first line after the block,
    or None when the first line is not `---` (the file is not a docs page).
    """
    if not lines or lines[0].rstrip() != "---":
        return None
    meta, key_lines = {}, {}
    for i in range(1, len(lines)):
        lineno, text = i + 1, lines[i].rstrip()
        if text == "---":
            _check_keys(meta, key_lines, path, lineno)
            return meta, i + 1
        m = _KEY_LINE.fullmatch(text)
        if not m:
            raise DocsError(path, lineno, "not a 'key: value' frontmatter line")
        key, raw = m.groups()
        if key not in KEYS:
            raise DocsError(path, lineno, f"unknown key {key}")
        if key in meta:
            raise DocsError(path, lineno, f"duplicate key {key}")
        value = _parse_value(key, raw)
        if value is None or (key == "doc-level" and value > MAX_LEVEL):
            raise DocsError(path, lineno, f"bad value for {key}: {raw}")
        meta[key], key_lines[key] = value, lineno
    raise DocsError(path, 1, "missing closing --- of the frontmatter")


def _check_keys(meta, key_lines, path, close_line):
    for key in REQUIRED:
        if key not in meta:
            raise DocsError(path, close_line, f"missing key {key}")
    level = meta["doc-level"]
    for k in range(1, MAX_LEVEL + 1):
        key = f"doc-idx-{k}"
        if k <= level and key not in meta:
            raise DocsError(path, close_line, f"missing key {key}")
        if k > level and key in meta:
            raise DocsError(path, key_lines[key], f"bad value: {key} is deeper than doc-level {level}")


# ---------------------------------------------------------------------------------------------- pages and tree

class Page:
    """One docs page: `path` relative to the docs dir (posix), its frontmatter and source lines."""

    def __init__(self, path, meta, lines, body_start):
        self.path, self.meta, self.lines, self.body_start = path, meta, lines, body_start

    @property
    def level(self):
        return self.meta["doc-level"]

    @property
    def idx(self):
        return tuple(self.meta.get(f"doc-idx-{k}", 0) for k in range(1, MAX_LEVEL + 1))

    @property
    def html_path(self):
        return self.path[:-3] + ".html"

    def __repr__(self):
        return f"Page({self.path!r})"


def load_pages(docs_dir):
    """All pages under docs_dir (files without frontmatter skipped), in TOC order."""
    docs_dir = Path(docs_dir)
    pages = []
    for dirpath, dirnames, filenames in os.walk(docs_dir):
        rel_dir = Path(dirpath).relative_to(docs_dir)
        dirnames[:] = sorted(d for d in dirnames
                             if d != "__pycache__" and not (rel_dir == Path(".") and d == "target"))
        for name in sorted(filenames):
            if not name.endswith(".md"):
                continue
            rel = (rel_dir / name).as_posix()
            lines = (Path(dirpath) / name).read_text(encoding="utf-8").splitlines()
            parsed = parse_frontmatter(lines, rel)
            if parsed is not None:
                pages.append(Page(rel, parsed[0], lines, parsed[1]))
    pages.sort(key=lambda p: (p.idx, p.path))
    return pages


class Tree:
    """The TOC tree: `root` (level 0 index.md), `children[path]` in TOC order, `pages` in TOC order."""

    def __init__(self, root, children, pages):
        self.root, self.children, self.pages = root, children, pages


def build_tree(pages):
    roots = [p for p in pages if p.level == 0]
    for p in roots:
        if p.path != "index.md":
            raise DocsError(p.path, 1, "a doc-level 0 page must be index.md")
    if len(roots) != 1:
        raise DocsError("index.md", 1, "exactly one doc-level 0 page (index.md) is required")
    owners = {}
    for p in pages:
        if p.level == MAX_LEVEL:
            continue  # leaves own nothing; they may tie (ordered by path)
        key = (p.level, p.idx[:p.level])
        if key in owners:
            raise DocsError(p.path, 1, f"same doc-level and doc-idx as {owners[key].path}")
        owners[key] = p
    children = {p.path: [] for p in pages}
    for p in pages:
        if p.level == 0:
            continue
        parent = owners.get((p.level - 1, p.idx[:p.level - 1]))
        if parent is None:
            raise DocsError(p.path, 1, "no parent page with the same doc-idx at doc-level "
                            f"{p.level - 1}")
        children[parent.path].append(p)
    return Tree(roots[0], children, pages)


# ---------------------------------------------------------------------------------------------- block converter

_BLANK = re.compile(r"\s*")
_HEADING = re.compile(r" {0,3}(#{1,6})(?:[ \t]+(.*?))?[ \t]*")
_BULLET = re.compile(r"( *)[*+-](?: +(.*)|)")
_FENCE = re.compile(r" {0,3}```[ \t]*([^`\s]*)[ \t]*")
_FENCE_CLOSE = re.compile(r" {0,3}```[ \t]*")
_THEMATIC = re.compile(r" {0,3}([-*_])(?:[ \t]*\1){2,}[ \t]*")
_SETEXT = re.compile(r" {0,3}(?:=+|-+)[ \t]*")
_HTML_TAGS = ("address article aside blockquote details dialog div dl dt dd fieldset figcaption figure footer "
              "form h1 h2 h3 h4 h5 h6 header hr img li main nav ol p pre section summary table tbody td th "
              "thead tr ul").split()
_HTML_BLOCK = re.compile(r" {0,3}(?:<!--|</?(?:" + "|".join(_HTML_TAGS) + r")(?:[\s/>]|$))", re.I)


def _indent(line):
    return len(line) - len(line.lstrip(" "))


def _is_blank(line):
    return _BLANK.fullmatch(line) is not None


def escape(text):
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")


class _Blocks:
    """Line-based block scanner over the body lines of one page."""

    def __init__(self, lines, first_lineno, path, ctx):
        self.lines, self.first, self.path, self.ctx = lines, first_lineno, path, ctx

    def lineno(self, i):
        return self.first + i

    def error(self, i, msg):
        return DocsError(self.path, self.lineno(i), msg)

    def bullet(self, i):
        """(marker indent, item text) when line i is a bullet item, else None."""
        if i >= len(self.lines) or _THEMATIC.fullmatch(self.lines[i]):
            return None
        m = _BULLET.fullmatch(self.lines[i].rstrip())
        return (len(m.group(1)), m.group(2) or "") if m else None

    def check_text_line(self, i, in_paragraph):
        """Fail on constructs that are not supported in text lines."""
        line = self.lines[i]
        s = line.lstrip(" ")
        if "\t" in line:
            raise self.error(i, "tab character outside code")
        if _indent(line) < 4:
            if s.startswith(">"):
                raise self.error(i, "blockquote is not supported")
            if s.startswith("|"):
                raise self.error(i, "table is not supported")
            if s.startswith("~~~"):
                raise self.error(i, "~~~ fences are not supported (use ```)")
            if s.startswith("```"):
                raise self.error(i, "unsupported fence (use ``` with at most one info word)")
            if in_paragraph and _SETEXT.fullmatch(line):
                raise self.error(i, "setext heading is not supported (use #)")
            if _THEMATIC.fullmatch(line):
                raise self.error(i, "thematic break is not supported")
            if not in_paragraph:
                if re.match(r"[0-9]+[.)](?:\s|$)", s):
                    raise self.error(i, "ordered list is not supported")
                if re.match(r"\[[^\]]*\]:", s):
                    raise self.error(i, "link reference definition is not supported")

    def ends_paragraph(self, i):
        line = self.lines[i]
        return (_is_blank(line) or _HEADING.fullmatch(line.rstrip()) is not None
                or _FENCE.fullmatch(line.rstrip()) is not None
                or (self.bullet(i) is not None and not _SETEXT.fullmatch(line)))  # "-" alone: setext

    def inline(self, text, i):
        return inline(text, self.lineno(i), self.path, self.ctx)

    def run(self):
        out, i, n = [], 0, len(self.lines)
        while i < n:
            line = self.lines[i].rstrip()
            if _is_blank(line):
                i += 1
            elif _indent(line) >= 4:
                if i > 0 and not _is_blank(self.lines[i - 1]) and not _HEADING.fullmatch(self.lines[i - 1].rstrip()):
                    raise self.error(i, "indented line not after a blank line (indented code needs one)")
                i = self.indented_code(i, out)
            elif _FENCE.fullmatch(line):
                i = self.fenced_code(i, out)
            elif _HEADING.fullmatch(line):
                if "\t" in line:
                    raise self.error(i, "tab character outside code")
                m = _HEADING.fullmatch(line)
                level = len(m.group(1))
                out.append(f"<h{level}>{self.inline(m.group(2) or '', i)}</h{level}>")
                i += 1
            elif self.bullet(i) is not None:
                html, i = self.bullet_list(i)
                out.append(html)
            elif _HTML_BLOCK.match(line):
                start = i
                while i < n and not _is_blank(self.lines[i]):
                    i += 1
                out.append("\n".join(self.lines[start:i]))
            else:
                i = self.paragraph(i, out)
        return "\n".join(out)

    def paragraph(self, i, out):
        self.check_text_line(i, in_paragraph=False)
        start, i = i, i + 1
        while i < len(self.lines) and not self.ends_paragraph(i):
            self.check_text_line(i, in_paragraph=True)
            i += 1
        text = "\n".join(l.strip() for l in self.lines[start:i])
        out.append(f"<p>{self.inline(text, start)}</p>")
        return i

    def indented_code(self, i, out):
        n, body = len(self.lines), []
        while i < n and (_is_blank(self.lines[i]) or _indent(self.lines[i]) >= 4):
            body.append(self.lines[i][4:] if not _is_blank(self.lines[i]) else "")
            i += 1
        while body and body[-1] == "":
            body.pop()
        out.append("<pre><code>" + "".join(escape(l) + "\n" for l in body) + "</code></pre>")
        return i

    def fenced_code(self, i, out):
        start, i, n = i, i + 1, len(self.lines)
        while i < n and not _FENCE_CLOSE.fullmatch(self.lines[i].rstrip()):
            i += 1
        if i >= n:
            raise self.error(start, "unclosed ``` code block")
        out.append("<pre><code>" + "".join(escape(l) + "\n" for l in self.lines[start + 1:i]) + "</code></pre>")
        return i + 1

    def bullet_list(self, i):
        """Parse the list whose first item is line i; returns (html, next line index)."""
        n = len(self.lines)
        m = self.bullet(i)[0]
        items = []
        while True:
            # item text: the marker line plus lazy continuation lines
            ind, first = self.bullet(i)
            if "\t" in self.lines[i]:
                raise self.error(i, "tab character outside code")
            start, text, i = i, [first.strip()], i + 1
            while i < n and not self.ends_paragraph(i):
                if _indent(self.lines[i]) - ind >= 4:
                    raise self.error(i, "indented block inside a list item (item continuation) is not supported")
                self.check_text_line(i, in_paragraph=True)
                if re.match(r"[0-9]+[.)] ", self.lines[i].strip()):
                    raise self.error(i, "ordered list is not supported")
                text.append(self.lines[i].strip())
                i += 1
            parts = [self.inline("\n".join(text), start)]
            # what follows the item: nested lists, a sibling, or the end of the list
            while True:
                j = i
                while j < n and _is_blank(self.lines[j]):
                    j += 1
                b = self.bullet(j)
                if b is not None and ind + 2 <= b[0] <= ind + 4:
                    html, i = self.bullet_list(j)
                    parts.append(html)
                    continue
                break
            items.append("<li>" + "\n".join(parts) + ("\n" if len(parts) > 1 else "") + "</li>")
            if b is not None and abs(b[0] - m) <= 1:
                i = j
                continue
            if b is not None and b[0] > ind + 4 and j == i:
                raise self.error(j, "indented block inside a list item (item continuation) is not supported")
            break
        return "<ul>\n" + "\n".join(items) + "\n</ul>", i


def md_to_html(lines, first_lineno, path, ctx):
    """Convert body lines (the first is line first_lineno of path) to HTML."""
    return _Blocks([l.rstrip("\n") for l in lines], first_lineno, path, ctx).run()


# ---------------------------------------------------------------------------------------------- inline

_BR = re.compile(r"<br\b[^<>]*>", re.I)
_AUTOLINK = re.compile(r"<[A-Za-z][A-Za-z0-9+.-]*:[^\s<>]*>")
_TAG = re.compile(r"</?[A-Za-z][^<>]*>|<!--")
_EXTERNAL = re.compile(r"(?:https?:|mailto:)", re.I)
_MD_TARGET = re.compile(r"([^#?:]+\.md)(#[^\s]*)?")


def inline(text, lineno, path, ctx):
    """Convert inline markdown of one block (text may span lines, starting at lineno)."""
    return _Inline(text, lineno, path, ctx).run(0, len(text))


class _Inline:

    def __init__(self, text, lineno, path, ctx):
        self.text, self.lineno, self.path, self.ctx = text, lineno, path, ctx

    def line_at(self, pos):
        return self.lineno + self.text.count("\n", 0, pos)

    def error(self, pos, msg):
        return DocsError(self.path, self.line_at(pos), msg)

    def run(self, a, b):
        t, out, i = self.text, [], a
        while i < b:
            c = t[i]
            if c == "`":
                if t.startswith("``", i):
                    raise self.error(i, "`` code spans and inline fences are not supported (use single `)")
                j = t.find("`", i + 1, b)
                if j > 0:
                    out.append("<code>" + escape(t[i + 1:j]) + "</code>")
                    i = j + 1
                    continue
            elif t.startswith("**", i) or t.startswith("__", i):
                j = t.find(t[i:i + 2], i + 2, b)
                if j > i + 2:
                    out.append("<strong>" + self.run(i + 2, j) + "</strong>")
                    i = j + 2
                    continue
                out.append(escape(t[i:i + 2]))
                i += 2
                continue
            elif c == "*":
                j = self.find_em_close(i, b)
                if j is not None:
                    out.append("<em>" + self.run(i + 1, j) + "</em>")
                    i = j + 1
                    continue
            elif c == "[" or (c == "!" and t.startswith("![", i)):
                r = self.link(i, b)
                if r is not None:
                    out.append(r[0])
                    i = r[1]
                    continue
                if c == "!":
                    out.append("!")
                    i += 1
                    continue
            elif c == "<":
                m = _BR.match(t, i, b)
                if m:
                    out.append(m.group(0))
                    i = m.end()
                    continue
                if _AUTOLINK.match(t, i, b):
                    raise self.error(i, "autolink <...> is not supported (use [text](url))")
                if _TAG.match(t, i, b):
                    raise self.error(i, "inline HTML other than <br> is not supported")
            out.append(escape(c))
            i += 1
        return "".join(out)

    def find_em_close(self, i, b):
        t = self.text
        if i + 1 >= b or t[i + 1].isspace() or t[i + 1] == "*":
            return None
        j = i + 1
        while True:
            j = t.find("*", j, b)
            if j < 0:
                return None
            if not t[j - 1].isspace() and not t.startswith("**", j):
                return j
            j += 2 if t.startswith("**", j) else 1

    def link(self, i, b):
        """(html, end) for a link or image starting at i, or None when the brackets are just text."""
        t = self.text
        image = t[i] == "!"
        open_ = i + 2 if image else i + 1
        close = t.find("]", open_, b)
        if close < 0:
            return None
        nxt = t[close + 1:close + 2]
        if nxt == "[":
            raise self.error(i, "reference link [text][ref] is not supported (use [text](url))")
        if nxt != "(":
            return None
        end = t.find(")", close + 2, b)
        if end < 0:
            raise self.error(i, "unclosed link destination")
        target = t[close + 2:end].strip()
        if "(" in target:
            raise self.error(i, "parentheses in link destination are not supported")
        if re.search(r"\s", target):
            if re.match(r"\S+\s+[\"'(]", target):
                raise self.error(i, "link title is not supported")
            raise self.error(i, f"bad link destination: {target}")
        line = self.line_at(i)
        if image:
            src = self.ctx.image(target, line)
            return f'<img src="{escape(src)}" alt="{escape(t[open_:close])}">', end + 1
        href = self.ctx.link(target, line)
        return f'<a href="{escape(href)}">{self.run(open_, close)}</a>', end + 1


class Context:
    """Resolves links and images of one page; collects missing images and assets to copy."""

    def __init__(self, page_path, docs_dir, pages):
        self.page_path, self.docs_dir, self.pages = page_path, Path(docs_dir), pages
        self.page_dir = posixpath.dirname(page_path)
        self.missing, self.assets = [], []

    def error(self, line, msg):
        return DocsError(self.page_path, line, msg)

    def link(self, target, line):
        """The href of a link target; .md links must name a rendered page."""
        if _EXTERNAL.match(target):
            return target
        m = _MD_TARGET.fullmatch(target)
        if not m or target.startswith("/"):
            raise self.error(line, f"unsupported link target {target} (use a relative .md path or http(s)://)")
        resolved = posixpath.normpath(posixpath.join(self.page_dir, m.group(1)))
        if resolved not in self.pages:
            raise self.error(line, f"broken link: {target} (no page {resolved})")
        href = posixpath.relpath(resolved[:-3] + ".html", self.page_dir or ".")
        return href + (m.group(2) or "")

    def image(self, src, line):
        """The src of an image; a present file is recorded for copying, a missing one as missing."""
        if re.match(r"[A-Za-z][A-Za-z0-9+.-]*:|//", src):
            raise self.error(line, f"external image {src} is not supported")
        if src.startswith("/"):
            if not src.startswith("/screenshots/"):
                raise self.error(line, f"unsupported image {src} (use /screenshots/NAME or a relative path)")
            rel, name = posixpath.normpath(src[1:]), src[len("/screenshots/"):]
        else:
            rel, name = posixpath.normpath(posixpath.join(self.page_dir, src)), src
        if rel == ".." or rel.startswith("../") or posixpath.isabs(rel):
            raise self.error(line, f"image {src} is outside the docs directory")
        file = self.docs_dir / rel
        if not file.is_file():
            self.missing.append((name, line))
            return src
        self.assets.append((file, rel))
        return posixpath.relpath(rel, self.page_dir or ".")


# ---------------------------------------------------------------------------------------------- template

TEMPLATE = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title}</title>
<link rel="stylesheet" href="{css}">
</head>
<body>
<nav class="toc">
{nav}
</nav>
<main>
<h1>{title}</h1>
{content}
</main>
</body>
</html>
"""


def _href(target, from_page):
    return posixpath.relpath(target.html_path, posixpath.dirname(from_page.path) or ".")


def toc_html(tree, pages, from_page, current=None, comments=False):
    """Nested <ul> of `pages` and their subtrees, links relative to from_page."""
    if not pages:
        return ""
    items = []
    for p in pages:
        mark = ' class="current" aria-current="page"' if p is current else ""
        entry = f'<a href="{escape(_href(p, from_page))}"{mark}>{escape(p.meta["title"])}</a>'
        if comments and p.meta.get("comment"):
            entry += " &mdash; " + escape(p.meta["comment"])
        sub = toc_html(tree, tree.children[p.path], from_page, current, comments)
        items.append("<li>" + entry + ("\n" + sub + "\n" if sub else "") + "</li>")
    return "<ul>\n" + "\n".join(items) + "\n</ul>"


def render_page(page, tree, body_html):
    if page.meta["layout"] == "docs-toc":
        content = toc_html(tree, tree.children[page.path], page, comments=True)
    else:
        content = body_html
    css = posixpath.relpath("style.css", posixpath.dirname(page.path) or ".")
    return TEMPLATE.format(title=escape(page.meta["title"]), css=css, content=content,
                           nav=toc_html(tree, [tree.root], page, current=page))


# ---------------------------------------------------------------------------------------------- CLI

def build_site(docs_dir):
    """Render every page in memory: ({out path: html}, assets [(file, out path)], warnings)."""
    docs_dir = Path(docs_dir)
    tree = build_tree(load_pages(docs_dir))
    known = {p.path for p in tree.pages}
    files, assets, warnings = {}, [], []
    for page in tree.pages:
        ctx = Context(page.path, docs_dir, known)
        body = md_to_html(page.lines[page.body_start:], page.body_start + 1, page.path, ctx)
        files[page.html_path] = render_page(page, tree, body)
        assets.extend(ctx.assets)
        if ctx.missing:
            names = ", ".join(name for name, _ in ctx.missing)
            warnings.append(f"WARNING: {page.path}:{ctx.missing[0][1]}: {len(ctx.missing)} "
                            f"missing screenshot(s): {names}")
    return files, assets, warnings


def main(argv=None, docs_dir=None):
    docs_dir = Path(docs_dir) if docs_dir else Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(prog="build.py", description="Render the docs to static HTML.")
    parser.add_argument("-o", dest="out", metavar="DIR",
                        help="output directory (default: target/html next to build.py)")
    try:
        args = parser.parse_args(argv)
    except SystemExit as e:
        return e.code
    out_arg = args.out if args.out is not None else str(docs_dir / "target" / "html")
    try:
        files, assets, warnings = build_site(docs_dir)
    except DocsError as e:
        print(f"{e.path}:{e.line}: {e.msg}", file=sys.stderr)
        return 1
    out = Path(out_arg)
    for rel, html in files.items():
        (out / rel).parent.mkdir(parents=True, exist_ok=True)
        (out / rel).write_text(html, encoding="utf-8")
    shutil.copyfile(docs_dir / "style.css", out / "style.css")
    for src, rel in assets:
        (out / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, out / rel)
    for w in warnings:
        print(w, file=sys.stderr)
    print(f"rendered {len(files)} pages to {out_arg}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
