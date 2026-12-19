"""Tests of docs/build.py (run: python3 -I -B -m unittest discover -s docs -p 'test_*.py')."""

import contextlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import build  # noqa: E402


def fm(**keys):
    """Frontmatter text with the given keys (underscores become dashes), in the given order."""
    out = ["---"]
    for k, v in keys.items():
        out.append(f"{k.replace('_', '-')}: {v}")
    out.append("---")
    return "\n".join(out) + "\n"


LEAF = dict(layout="docs", title='"Leaf"', short='"L"', doc_level=3, doc_idx_1=10, doc_idx_2=10, doc_idx_3=10)


def write_tree(root, files):
    for rel, text in files.items():
        p = Path(root, rel)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text)


class FrontmatterTest(unittest.TestCase):

    def parse(self, text):
        return build.parse_frontmatter(text.splitlines(), "p.md")

    def test_string_keyword_and_number_values(self):
        meta, body_start = self.parse(
            '---\nlayout: docs-toc\ntitle: "A \\"quoted\\" \\\\ title"\nshort: "A"\n'
            'comment: "c"\ndoc-level: 1\ndoc-idx-1: 20\n---\nbody\n')
        self.assertEqual(meta, {"layout": "docs-toc", "title": 'A "quoted" \\ title', "short": "A",
                                "comment": "c", "doc-level": 1, "doc-idx-1": 20})
        self.assertEqual(body_start, 8)

    def test_no_frontmatter_returns_none(self):
        self.assertIsNone(self.parse("# Raw\n\ntext\n"))
        self.assertIsNone(self.parse(""))

    def assertError(self, text, line, fragment):
        with self.assertRaises(build.DocsError) as cm:
            self.parse(text)
        self.assertEqual((cm.exception.path, cm.exception.line), ("p.md", line))
        self.assertIn(fragment, cm.exception.msg)

    def test_unknown_key_is_an_error_at_its_line(self):
        self.assertError('---\nlayout: docs\ncolor: "red"\n---\n', 3, "unknown key")

    def test_duplicate_key_is_an_error(self):
        self.assertError('---\nlayout: docs\nlayout: docs\n---\n', 3, "duplicate key")

    def test_bad_values_are_errors_at_their_line(self):
        self.assertError('---\nlayout: page\n---\n', 2, "bad value")
        self.assertError('---\nlayout: docs\ntitle: unquoted\n---\n', 3, "bad value")
        self.assertError('---\nlayout: docs\ntitle: "T"\nshort: "S"\ndoc-level: x\n---\n', 5, "bad value")
        self.assertError('---\nlayout: docs\ntitle: "T"\nshort: "S"\ndoc-level: 4\n---\n', 5, "bad value")
        self.assertError('---\nlayout: docs\ntitle: "a"b"\n---\n', 3, "bad value")

    def test_missing_closing_marker(self):
        self.assertError('---\nlayout: docs\n', 1, "missing closing ---")

    def test_non_key_line_is_an_error(self):
        self.assertError('---\nlayout: docs\n\n# Heading\n', 3, "frontmatter")

    def test_required_keys(self):
        self.assertError('---\nlayout: docs\ntitle: "T"\ndoc-level: 0\n---\n', 5, "missing key short")

    def test_idx_keys_required_exactly_up_to_level(self):
        self.assertError(fm(layout="docs", title='"T"', short='"S"', doc_level=2, doc_idx_1=1), 7,
                         "missing key doc-idx-2")
        self.assertError(fm(layout="docs", title='"T"', short='"S"', doc_level=1, doc_idx_1=1, doc_idx_2=2), 7,
                         "bad value")


class LoadPagesTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_order_by_indexes_with_ties_by_path(self):
        write_tree(self.root, {
            "index.md": fm(layout="docs-toc", title='"Docs"', short='"D"', doc_level=0),
            "b.md": fm(layout="docs-toc", title='"B"', short='"B"', doc_level=1, doc_idx_1=20),
            "a.md": fm(layout="docs-toc", title='"A"', short='"A"', doc_level=1, doc_idx_1=10),
            "a/g.md": fm(layout="docs-toc", title='"G"', short='"G"', doc_level=2, doc_idx_1=10, doc_idx_2=5),
            "a/g/zipkin.md": fm(**{**LEAF, "doc_idx_2": 5, "doc_idx_3": 70}),
            "a/g/collector.md": fm(**{**LEAF, "doc_idx_2": 5, "doc_idx_3": 70}),
            "a/g/zico2.md": fm(**{**LEAF, "doc_idx_2": 5, "doc_idx_3": 60}),
        })
        pages = build.load_pages(self.root)
        self.assertEqual([p.path for p in pages],
                         ["index.md", "a.md", "a/g.md", "a/g/zico2.md", "a/g/collector.md", "a/g/zipkin.md", "b.md"])

    def test_skips_files_without_frontmatter_and_the_target_dir(self):
        write_tree(self.root, {
            "index.md": fm(layout="docs-toc", title='"Docs"', short='"D"', doc_level=0),
            "dev/files-format.md": "# Raw\n\n| a |\n",
            "target/html/x.md": "---\nbroken\n",
            "__pycache__/y.md": "---\nbroken\n",
        })
        self.assertEqual([p.path for p in build.load_pages(self.root)], ["index.md"])

    def test_page_without_parent_is_an_error_at_line_1(self):
        write_tree(self.root, {
            "index.md": fm(layout="docs-toc", title='"Docs"', short='"D"', doc_level=0),
            "a.md": fm(layout="docs-toc", title='"A"', short='"A"', doc_level=1, doc_idx_1=10),
            "a/x/leaf.md": fm(**LEAF),
        })
        with self.assertRaises(build.DocsError) as cm:
            build.build_tree(build.load_pages(self.root))
        self.assertEqual((cm.exception.path, cm.exception.line), ("a/x/leaf.md", 1))
        self.assertIn("parent", cm.exception.msg)

    def test_tree_owns_children_by_indexes(self):
        write_tree(self.root, {
            "index.md": fm(layout="docs-toc", title='"Docs"', short='"D"', doc_level=0),
            "a.md": fm(layout="docs-toc", title='"A"', short='"A"', doc_level=1, doc_idx_1=10),
            "a/g.md": fm(layout="docs-toc", title='"G"', short='"G"', doc_level=2, doc_idx_1=10, doc_idx_2=10),
            "a/g/leaf.md": fm(**LEAF),
        })
        tree = build.build_tree(build.load_pages(self.root))
        self.assertEqual(tree.root.path, "index.md")
        self.assertEqual([c.path for c in tree.children["index.md"]], ["a.md"])
        self.assertEqual([c.path for c in tree.children["a.md"]], ["a/g.md"])
        self.assertEqual([c.path for c in tree.children["a/g.md"]], ["a/g/leaf.md"])
        self.assertEqual(tree.children["a/g/leaf.md"], [])

    def test_exactly_one_level_0_index(self):
        write_tree(self.root, {"a.md": fm(layout="docs-toc", title='"A"', short='"A"', doc_level=0)})
        with self.assertRaises(build.DocsError) as cm:
            build.build_tree(build.load_pages(self.root))
        self.assertEqual((cm.exception.path, cm.exception.line), ("a.md", 1))


def md(lines, first=1, path="p.md", pages=("p.md",)):
    ctx = build.Context(path, Path("/nonexistent-docs"), set(pages))
    return build.md_to_html(lines, first, path, ctx)


class BlockTest(unittest.TestCase):

    def test_atx_headings(self):
        self.assertEqual(md(["# One", "", "###### Six `x`"]), "<h1>One</h1>\n<h6>Six <code>x</code></h6>")

    def test_paragraph_joins_lines_and_drops_trailing_spaces(self):
        self.assertEqual(md(["first  ", "second", "", "third"]), "<p>first\nsecond</p>\n<p>third</p>")

    def test_bullet_list_tight_and_loose_without_p(self):
        self.assertEqual(md(["* a", "- b", "", "", "+ c"]),
                         "<ul>\n<li>a</li>\n<li>b</li>\n<li>c</li>\n</ul>")

    def test_marker_indent_1_and_lazy_continuation(self):
        self.assertEqual(md([" * a", " wrapped", "", " * b", "lazy"]),
                         "<ul>\n<li>a\nwrapped</li>\n<li>b\nlazy</li>\n</ul>")

    def test_nested_list(self):
        self.assertEqual(md(["* a", "  * a1", "", "    * a1x", "* b", "    * b1"]),
                         "<ul>\n<li>a\n<ul>\n<li>a1\n<ul>\n<li>a1x</li>\n</ul>\n</li>\n</ul>\n</li>\n"
                         "<li>b\n<ul>\n<li>b1</li>\n</ul>\n</li>\n</ul>")

    def test_blank_line_then_text_ends_the_list(self):
        self.assertEqual(md(["* a", "", "text"]), "<ul>\n<li>a</li>\n</ul>\n<p>text</p>")

    def test_indented_code_across_blank_lines_escaped(self):
        self.assertEqual(md(["## H", "    <a href=\"x\">&", "", "      deeper", "", "after"]),
                         "<h2>H</h2>\n<pre><code>&lt;a href=&quot;x&quot;&gt;&amp;\n\n  deeper\n</code></pre>\n"
                         "<p>after</p>")

    def test_indented_code_at_start(self):
        self.assertEqual(md(["    code"]), "<pre><code>code\n</code></pre>")

    def test_code_after_list_item_ends_the_list(self):
        self.assertEqual(md(["* a", "", "", "     x=1", "", "* b"]),
                         "<ul>\n<li>a</li>\n</ul>\n<pre><code> x=1\n</code></pre>\n<ul>\n<li>b</li>\n</ul>")

    def test_fenced_code_with_info_after_list_item(self):
        self.assertEqual(md(["* a", "", "```clojure", "(** x)", "", "```", "text"]),
                         "<ul>\n<li>a</li>\n</ul>\n<pre><code>(** x)\n\n</code></pre>\n<p>text</p>")

    def test_tab_inside_code_is_kept(self):
        self.assertEqual(md(["```", "a\tb", "```"]), "<pre><code>a\tb\n</code></pre>")

    def test_raw_html_block_passes_through_until_blank_line(self):
        self.assertEqual(md(["<div class=\"x\">", "*raw* & <b>", "</div>", "", "text"]),
                         "<div class=\"x\">\n*raw* & <b>\n</div>\n<p>text</p>")
        self.assertEqual(md(["<!-- note -->"]), "<!-- note -->")

    def test_digit_dot_inside_paragraph_is_text(self):
        self.assertEqual(md(["start at", "0. Note"]), "<p>start at\n0. Note</p>")

    def assertError(self, lines, line, fragment):
        with self.assertRaises(build.DocsError) as cm:
            md(lines, first=10)
        self.assertEqual((cm.exception.path, cm.exception.line), ("p.md", line))
        self.assertIn(fragment, cm.exception.msg)

    def test_unsupported_blocks_fail_with_their_line(self):
        self.assertError(["text", "", "> quote"], 12, "blockquote")
        self.assertError(["text", "", "| a | b |"], 12, "table")
        self.assertError(["text", "|---|"], 11, "table")
        self.assertError(["text", "", "1. one"], 12, "ordered list")
        self.assertError(["Title", "====="], 11, "setext")
        self.assertError(["Title", "---"], 11, "setext")
        self.assertError(["Title", "-"], 11, "setext")
        self.assertError(["text", "", "***"], 12, "thematic break")
        self.assertError(["text", "", "[x]: http://x"], 12, "link reference definition")
        self.assertError(["text", "", "~~~", "code", "~~~"], 12, "~~~")
        self.assertError(["text", "", "```", "code"], 12, "unclosed")
        self.assertError(["text", "a\tb"], 11, "tab")
        self.assertError(["* item", "    continued"], 11, "continuation")
        self.assertError(["```java title", "x", "```"], 10, "unsupported fence")
        self.assertError(["text", "", "````", "x", "````"], 12, "unsupported fence")
        self.assertError(["* a", "  1. b"], 11, "ordered list")


class InlineTest(unittest.TestCase):

    def test_code_span_is_escaped_and_unmatched_backtick_is_literal(self):
        self.assertEqual(md(["`<a> & **b**` and ` alone"]),
                         "<p><code>&lt;a&gt; &amp; **b**</code> and ` alone</p>")

    def test_emphasis_may_span_lines(self):
        self.assertEqual(md(["*Agent Programming", "Interface* rather"]),
                         "<p><em>Agent Programming\nInterface</em> rather</p>")

    def test_strong_with_both_delimiters(self):
        self.assertEqual(md(["__Note:__ and **this** `__x__`"]),
                         "<p><strong>Note:</strong> and <strong>this</strong> <code>__x__</code></p>")

    def test_unmatched_star_is_literal(self):
        self.assertEqual(md(["#### zorka.log*()"]), "<h4>zorka.log*()</h4>")

    def test_br_tag_passes_through_and_text_is_escaped(self):
        self.assertEqual(md(["### General <br class=small-screen /> JVM"]),
                         "<h3>General <br class=small-screen /> JVM</h3>")
        self.assertEqual(md(['effects. >Collector & "x"']), "<p>effects. &gt;Collector &amp; &quot;x&quot;</p>")

    def test_md_link_becomes_relative_html_link(self):
        pages = ("a/b/p.md", "a/common/ldap.md")
        self.assertEqual(md(["[LDAP](../common/ldap.md) and [`x`](../common/ldap.md#sec)"],
                            path="a/b/p.md", pages=pages),
                         '<p><a href="../common/ldap.html">LDAP</a> and '
                         '<a href="../common/ldap.html#sec"><code>x</code></a></p>')

    def test_external_links_are_kept(self):
        self.assertEqual(md(["[r](https://github.com/jitlogic/zorka/releases) [m](mailto:a@b.c)"]),
                         '<p><a href="https://github.com/jitlogic/zorka/releases">r</a> '
                         '<a href="mailto:a@b.c">m</a></p>')

    def test_brackets_without_link_are_literal(self):
        self.assertEqual(md(["see [x] here"]), "<p>see [x] here</p>")

    def assertError(self, lines, line, fragment, **kw):
        with self.assertRaises(build.DocsError) as cm:
            md(lines, first=10, **kw)
        self.assertEqual(cm.exception.line, line)
        self.assertIn(fragment, cm.exception.msg)

    def test_broken_and_unsupported_link_targets_fail(self):
        self.assertError(["text", "[t](../../appsrc/tomcat.md)"], 11, "broken link")
        self.assertError(["[t](/#downloads)"], 10, "link target")
        self.assertError(["[t](../common/ldap)"], 10, "link target")

    def test_unsupported_inline_constructs_fail_with_their_line(self):
        self.assertError(["a", "[x][y]"], 11, "reference link")
        self.assertError(["a <http://x.org>"], 10, "autolink")
        self.assertError(["a", "b [t](p.md \"title\")"], 11, "link title")
        self.assertError(["a", "", "b <b>bold</b>"], 12, "inline HTML")
        self.assertError(["a", "b ``code`` c"], 11, "``")
        self.assertError(["a", "[w](https://en.wikipedia.org/wiki/A_(b))"], 11, "parentheses")

    def test_missing_screenshot_keeps_src_and_is_collected(self):
        ctx = build.Context("a/p.md", Path("/nonexistent-docs"), {"a/p.md"})
        html = build.md_to_html(["text", "![Trace list](/screenshots/TRACE_LIST.png)", "",
                                 "![x](/screenshots/B.png)"], 5, "a/p.md", ctx)
        self.assertEqual(html, '<p>text\n<img src="/screenshots/TRACE_LIST.png" alt="Trace list"></p>\n'
                               '<p><img src="/screenshots/B.png" alt="x"></p>')
        self.assertEqual(ctx.missing, [("TRACE_LIST.png", 6), ("B.png", 8)])

    def test_present_screenshot_is_copied_and_made_relative(self):
        with tempfile.TemporaryDirectory() as tmp:
            write_tree(tmp, {"screenshots/A.png": "png"})
            ctx = build.Context("a/p.md", Path(tmp), {"a/p.md"})
            html = build.md_to_html(["![a](/screenshots/A.png)"], 1, "a/p.md", ctx)
            self.assertEqual(html, '<p><img src="../screenshots/A.png" alt="a"></p>')
            self.assertEqual(ctx.missing, [])
            self.assertEqual(ctx.assets, [(Path(tmp, "screenshots/A.png"), "screenshots/A.png")])

    def test_external_image_fails(self):
        self.assertError(["![a](https://x.org/a.png)"], 10, "image")

    def test_image_outside_the_docs_dir_fails(self):
        self.assertError(["a", "![x](../../secret.png)"], 11, "outside", path="a/p.md", pages=("a/p.md",))
        self.assertError(["![x](/screenshots/../../secret.png)"], 10, "outside")


TREE = {
    "index.md": fm(layout="docs-toc", title='"Documentation"', short='"Docs"', comment='"documentation"',
                   doc_level=0) + "\n",
    "a.md": fm(layout="docs-toc", title='"Install"', short='"I"', doc_level=1, doc_idx_1=10)
            + "\nContent of this page will be autogenerated.\n",
    "a/g.md": fm(layout="docs-toc", title='"Group"', short='"G"', comment='"the group"', doc_level=2,
                 doc_idx_1=10, doc_idx_2=10),
    "a/g/leaf.md": fm(**{**LEAF, "title": '"Leaf & co"', "comment": '"leaf comment"'})
                   + "\nSee [group](../g.md).\n\n![a](/screenshots/A.png)\n![b](/screenshots/B.png)\n",
    "dev/raw.md": "# Raw\n\n| a |\n",
}


class MainTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.docs = Path(self.tmp.name, "docs")
        self.out = Path(self.tmp.name, "out")
        write_tree(self.docs, TREE)
        shutil.copyfile(Path(build.__file__).parent / "style.css", self.docs / "style.css")

    def tearDown(self):
        self.tmp.cleanup()

    def run_main(self, argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = build.main(argv, docs_dir=self.docs)
        return code, out.getvalue(), err.getvalue()

    def read(self, rel):
        return (self.out / rel).read_text()

    def test_renders_pages_and_style_and_reports(self):
        code, out, err = self.run_main(["-o", str(self.out)])
        self.assertEqual(code, 0)
        self.assertEqual(out, f"rendered 4 pages to {self.out}\n")
        self.assertEqual(err, "WARNING: a/g/leaf.md:14: 2 missing screenshot(s): A.png, B.png\n")
        for rel in ("index.html", "a.html", "a/g.html", "a/g/leaf.html", "style.css"):
            self.assertTrue((self.out / rel).is_file(), rel)
        self.assertFalse((self.out / "dev").exists())

    def test_present_images_are_copied_into_the_output_dir(self):
        write_tree(self.docs, {"screenshots/A.png": "png-a", "a/g/pic.png": "png-pic",
                               "a/g/leaf.md": TREE["a/g/leaf.md"] + "![p](pic.png)\n"})
        code, _, err = self.run_main(["-o", str(self.out)])
        self.assertEqual((code, err), (0, "WARNING: a/g/leaf.md:15: 1 missing screenshot(s): B.png\n"))
        self.assertEqual(self.read("screenshots/A.png"), "png-a")
        self.assertEqual(self.read("a/g/pic.png"), "png-pic")
        self.assertIn('<img src="../../screenshots/A.png" alt="a">', self.read("a/g/leaf.html"))

    def test_page_template(self):
        self.run_main(["-o", str(self.out)])
        leaf = self.read("a/g/leaf.html")
        self.assertTrue(leaf.startswith("<!DOCTYPE html>\n<html lang=\"en\">"))
        self.assertIn('<meta charset="utf-8">', leaf)
        self.assertIn('<meta name="viewport"', leaf)
        self.assertIn("<title>Leaf &amp; co</title>", leaf)
        self.assertIn('<link rel="stylesheet" href="../../style.css">', leaf)
        self.assertIn('<h1>Leaf &amp; co</h1>\n<p>See <a href="../g.html">group</a>.</p>', leaf)
        self.assertNotIn("<script", leaf)

    def test_nav_links_every_page_and_marks_the_current_one(self):
        self.run_main(["-o", str(self.out)])
        leaf = self.read("a/g/leaf.html")
        nav = leaf[leaf.index('<nav class="toc">'):leaf.index("</nav>")]
        self.assertEqual(nav.count("<a "), 4)
        self.assertIn('<a href="../../index.html">Documentation</a>', nav)
        self.assertIn('<a href="leaf.html" class="current" aria-current="page">Leaf &amp; co</a>', nav)
        self.assertLess(nav.index("../../a.html"), nav.index("../g.html"))

    def test_docs_toc_page_lists_its_subtree_instead_of_its_body(self):
        self.run_main(["-o", str(self.out)])
        a = self.read("a.html")
        main = a[a.index("<main>"):]
        self.assertNotIn("autogenerated", main)
        self.assertIn('<a href="a/g.html">Group</a> &mdash; the group', main)
        self.assertIn('<a href="a/g/leaf.html">Leaf &amp; co</a> &mdash; leaf comment', main)
        self.assertNotIn("index.html", main)

    def test_error_exits_1_with_path_and_line(self):
        write_tree(self.docs, {"a/g/leaf.md": fm(**LEAF) + "\ntext\n\n> quote\n"})
        code, out, err = self.run_main(["-o", str(self.out)])
        self.assertEqual((code, out), (1, ""))
        self.assertTrue(err.startswith("a/g/leaf.md:13: "), err)
        self.assertFalse(self.out.exists())

    def test_docs_toc_body_is_still_checked(self):
        write_tree(self.docs, {"a.md": TREE["a.md"] + "\n| a |\n"})
        code, _, err = self.run_main(["-o", str(self.out)])
        self.assertEqual(code, 1)
        self.assertTrue(err.startswith("a.md:"), err)

    def test_usage_error_exits_2(self):
        code, _, err = self.run_main(["--bogus"])
        self.assertEqual(code, 2)
        self.assertIn("usage:", err)

    def test_output_is_deterministic_across_processes(self):
        # the real docs, built by two processes with different hash seeds into fresh dirs:
        # catches set/hash-order output and stale files
        build_py = Path(build.__file__).resolve()
        snapshots = []
        for seed in ("1", "2"):
            out = self.out / seed
            proc = subprocess.run([sys.executable, "-B", "-s", str(build_py), "-o", str(out)],
                                  env={"PYTHONHASHSEED": seed}, capture_output=True, text=True)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            snapshots.append({p.relative_to(out): p.read_bytes() for p in out.rglob("*") if p.is_file()})
        a, b = snapshots
        self.assertGreater(len(a), 1)
        self.assertEqual(sorted(a), sorted(b))
        self.assertEqual([str(p) for p in sorted(a) if a[p] != b[p]], [])


class ProbeGroupTemplateTest(unittest.TestCase):
    """The Probe Group page template is a page once its first line is deleted."""

    TEMPLATE_LINE_1 = ("<!-- Probe Group page template: copy to docs/install/probes/{group}.md"
                       " and delete this line. -->")
    SECTIONS = ["Key and default", "Libraries and Boot lines", "Probes", "Trace Types and attributes",
                "Metrics", "Template", "Limits"]

    def run_main(self, docs, out):
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(buf):
            return build.main(["-o", str(out)], docs_dir=docs), buf.getvalue()

    def test_probe_group_template_builds_as_a_page(self):
        real = Path(build.__file__).resolve().parent
        with tempfile.TemporaryDirectory() as tmp:
            docs = Path(tmp, "docs")
            shutil.copytree(real, docs, ignore=shutil.ignore_patterns("target", "__pycache__"))
            lines = (docs / "dev" / "probe-group-template.md").read_text().splitlines(keepends=True)
            self.assertEqual(lines[0].rstrip("\n"), self.TEMPLATE_LINE_1)
            self.assertEqual(lines[1].rstrip("\n"), "---")
            self.assertEqual([ln[3:].rstrip("\n") for ln in lines if ln.startswith("## ")], self.SECTIONS)

            code, log = self.run_main(docs, Path(tmp, "out1"))
            self.assertEqual(code, 0, log)
            self.assertFalse(Path(tmp, "out1", "dev", "probe-group-template.html").exists())

            (docs / "install" / "probes").mkdir(exist_ok=True)
            (docs / "install" / "probes" / "example.md").write_text("".join(lines[1:]))
            code, log = self.run_main(docs, Path(tmp, "out2"))
            self.assertEqual(code, 0, log)
            self.assertTrue(Path(tmp, "out2", "install", "probes", "example.html").is_file())
            self.assertIn('href="probes/example.html"', Path(tmp, "out2", "install", "probes.html").read_text())


if __name__ == "__main__":
    unittest.main()
