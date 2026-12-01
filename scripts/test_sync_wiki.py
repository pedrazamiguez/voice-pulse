"""Unit and smoke tests for scripts/sync_wiki.py."""

from __future__ import annotations

import os
import re
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import sync_wiki  # noqa: E402


REPO_ROOT = SCRIPTS_DIR.parent


class SyncWikiDiscoveryAndValidationTests(unittest.TestCase):
    """Tests deterministic discovery, validation, and fail-fast atomicity."""

    def setUp(self) -> None:
        self._tmpdir = tempfile.TemporaryDirectory()
        self.root = Path(self._tmpdir.name)
        self.docs_dir = self.root / "docs"
        self.wiki_dir = self.root / ".wiki"
        self.docs_dir.mkdir()
        self.wiki_dir.mkdir()

    def tearDown(self) -> None:
        self._tmpdir.cleanup()

    def _write(self, rel_path: str, content: str = "# Doc\n") -> Path:
        target = self.root / rel_path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        return target

    def test_discover_docs_sorted_across_subdirectories(self) -> None:
        self._write("docs/README.md", "# Hub\n")
        self._write("docs/rfcs/RFC-0001.md", "# RFC 1\n")
        self._write("docs/architecture/c4.md", "# C4\n")
        self._write("docs/domain/state.md", "# State\n")

        readme, pages = sync_wiki.discover_docs(self.docs_dir)

        self.assertEqual(readme, self.docs_dir.resolve() / "README.md")
        self.assertEqual(
            [p.rel_docs_path.as_posix() for p in pages],
            ["architecture/c4.md", "domain/state.md", "rfcs/RFC-0001.md"],
        )
        self.assertEqual([p.wiki_slug for p in pages], ["c4", "state", "RFC-0001"])

    def test_missing_docs_readme_raises_value_error(self) -> None:
        self._write("docs/architecture/c4.md", "# C4\n")
        with self.assertRaises(ValueError):
            sync_wiki.discover_docs(self.docs_dir)

    def test_duplicate_stem_exact_and_case_insensitive_fail_fast(self) -> None:
        self._write("docs/README.md", "# Hub\n")
        self._write("docs/architecture/overview.md", "# Arch\n")
        self._write("docs/domain/Overview.md", "# Domain\n")

        with self.assertRaises(ValueError):
            sync_wiki.discover_docs(self.docs_dir)

    def test_reserved_stems_fail_fast(self) -> None:
        for reserved in ("Home.md", "home.md", "_Sidebar.md", "_sidebar.md", "_Footer.md"):
            with self.subTest(reserved=reserved):
                with tempfile.TemporaryDirectory() as tmp:
                    root = Path(tmp)
                    docs = root / "docs"
                    (docs / "sub").mkdir(parents=True)
                    (docs / "README.md").write_text("# Hub\n", encoding="utf-8")
                    (docs / "sub" / reserved).write_text("# Bad\n", encoding="utf-8")

                    with self.assertRaises(ValueError):
                        sync_wiki.discover_docs(docs)

    def test_nested_readme_fails_fast(self) -> None:
        self._write("docs/README.md", "# Hub\n")
        self._write("docs/architecture/README.md", "# Nested\n")

        with self.assertRaises(ValueError):
            sync_wiki.discover_docs(self.docs_dir)

    def test_atomicity_wiki_untouched_when_validation_fails(self) -> None:
        self._write("docs/README.md", "# Hub\n")
        self._write("docs/a/dup.md", "# A\n")
        self._write("docs/b/dup.md", "# B\n")
        existing = self.wiki_dir / "Existing-Page.md"
        existing.write_text("keep me", encoding="utf-8")

        with self.assertRaises(ValueError):
            sync_wiki.sync_wiki(
                docs_dir=self.docs_dir,
                wiki_dir=self.wiki_dir,
                repo_root=self.root,
                repo="owner/repo",
            )

        self.assertTrue(existing.exists())
        self.assertEqual(existing.read_text(encoding="utf-8"), "keep me")


class SyncWikiLinkRewritingTests(unittest.TestCase):
    """Tests Markdown link rewriting and code block/span preservation."""

    def setUp(self) -> None:
        self._tmpdir = tempfile.TemporaryDirectory()
        self.root = Path(self._tmpdir.name).resolve()
        self.docs_dir = self.root / "docs"
        self.docs_dir.mkdir()
        (self.docs_dir / "README.md").write_text("# Hub\n", encoding="utf-8")
        (self.docs_dir / "architecture").mkdir()
        (self.docs_dir / "rfcs").mkdir()
        (self.docs_dir / "engineering").mkdir()
        (self.root / "AGENTS.md").write_text("# Agents\n", encoding="utf-8")
        (self.root / ".agents" / "rules").mkdir(parents=True)

        self.arch_file = self.docs_dir / "architecture" / "c4-architecture.md"
        self.arch_file.write_text("# C4\n", encoding="utf-8")
        self.rfc_file = self.docs_dir / "rfcs" / "RFC-0001-VOICEPULSE.md"
        self.rfc_file.write_text("# RFC 1\n", encoding="utf-8")
        self.eng_file = self.docs_dir / "engineering" / "release-pipeline.md"
        self.eng_file.write_text("# Release\n", encoding="utf-8")

        self.slug_by_doc = {
            self.arch_file.resolve(): "c4-architecture",
            self.rfc_file.resolve(): "RFC-0001-VOICEPULSE",
            self.eng_file.resolve(): "release-pipeline",
        }

    def tearDown(self) -> None:
        self._tmpdir.cleanup()

    def _rewrite(self, text: str, source: Path | None = None) -> str:
        return sync_wiki.rewrite_markdown_links(
            content=text,
            source_file=source or self.eng_file,
            docs_dir=self.docs_dir,
            repo_root=self.root,
            slug_by_doc=self.slug_by_doc,
            repo="pedrazamiguez/voice-pulse",
            branch="main",
        )

    def test_internal_doc_links_rewritten_with_fragments_and_titles(self) -> None:
        src = (
            "See [C4](../architecture/c4-architecture.md#containers) and "
            '[RFC](../../docs/rfcs/RFC-0001-VOICEPULSE.md#sec "RFC Title") and '
            "[Hub](../README.md#rfcs).\n"
        )
        out = self._rewrite(src)
        self.assertEqual(
            out,
            "See [C4](c4-architecture#containers) and "
            '[RFC](RFC-0001-VOICEPULSE#sec "RFC Title") and '
            "[Hub](Home#rfcs).\n",
        )

    def test_sibling_link_rewritten(self) -> None:
        sibling = self.docs_dir / "engineering" / "quality-gates.md"
        sibling.write_text("# QG\n", encoding="utf-8")
        self.slug_by_doc[sibling.resolve()] = "quality-gates"

        out = self._rewrite("Check [Gates](quality-gates.md).")
        self.assertEqual(out, "Check [Gates](quality-gates).")

    def test_inline_code_label_link_rewritten(self) -> None:
        wf = self.root / ".github" / "workflows"
        wf.mkdir(parents=True)
        (wf / "update-changelog.yml").write_text("name: test\n", encoding="utf-8")

        src = "Workflow: [`.github/workflows/update-changelog.yml`](../../.github/workflows/update-changelog.yml)."
        out = self._rewrite(src)
        self.assertEqual(
            out,
            "Workflow: [`.github/workflows/update-changelog.yml`](https://github.com/pedrazamiguez/voice-pulse/blob/main/.github/workflows/update-changelog.yml).",
        )

    def test_non_wiki_file_and_directory_links_rewritten(self) -> None:
        src = (
            "Rules in [AGENTS](../../AGENTS.md#section) and "
            "dir [rules](../../.agents/rules/)."
        )
        out = self._rewrite(src)
        self.assertEqual(
            out,
            "Rules in [AGENTS](https://github.com/pedrazamiguez/voice-pulse/blob/main/AGENTS.md#section) and "
            "dir [rules](https://github.com/pedrazamiguez/voice-pulse/tree/main/.agents/rules).",
        )

    def test_external_urls_and_same_page_anchors_unchanged(self) -> None:
        src = (
            "Visit [GH](https://github.com/example), "
            "[Mail](mailto:test@example.com), and [Top](#overview)."
        )
        self.assertEqual(self._rewrite(src), src)

    def test_fenced_and_inline_code_preserved_verbatim(self) -> None:
        src = (
            "Inline `[x](../architecture/c4-architecture.md)` and ``[y](../../AGENTS.md)``.\n\n"
            "```markdown\n"
            "[#123](../architecture/c4-architecture.md)\n"
            "```\n\n"
            "~~~~\n"
            "[tilde](../../AGENTS.md)\n"
            "~~~~\n\n"
            "````\n"
            "```nested```\n"
            "[multi](../README.md)\n"
            "````\n"
        )
        self.assertEqual(self._rewrite(src), src)


class SyncWikiMirrorAndSidebarTests(unittest.TestCase):
    """Tests Home.md, _Sidebar.md generation, purging, .git preservation, and dry-run."""

    def setUp(self) -> None:
        self._tmpdir = tempfile.TemporaryDirectory()
        self.root = Path(self._tmpdir.name)
        self.docs_dir = self.root / "docs"
        self.wiki_dir = self.root / ".wiki"
        self.docs_dir.mkdir()
        self.wiki_dir.mkdir()
        (self.root / "AGENTS.md").write_text("# Agents\n", encoding="utf-8")

        (self.docs_dir / "README.md").write_text(
            "# VoicePulse Docs\n\n"
            "## Architecture\n\n"
            "- [C4 Diagram](architecture/c4.md) — System context.\n\n"
            "## Governance\n\n"
            "- [AGENTS.md](../AGENTS.md) — Core rules.\n",
            encoding="utf-8",
        )
        (self.docs_dir / "architecture").mkdir()
        (self.docs_dir / "architecture" / "c4.md").write_text(
            "# C4\n\nBack to [Hub](../README.md).\n", encoding="utf-8"
        )

    def tearDown(self) -> None:
        self._tmpdir.cleanup()

    def test_mirror_writes_home_sidebar_pages_and_purges_stale_while_keeping_git(self) -> None:
        git_dir = self.wiki_dir / ".git"
        git_dir.mkdir()
        (git_dir / "HEAD").write_text("ref: refs/heads/main\n", encoding="utf-8")
        stale_file = self.wiki_dir / "Old-Page.md"
        stale_file.write_text("stale", encoding="utf-8")
        stale_subdir = self.wiki_dir / "old-dir"
        stale_subdir.mkdir()
        (stale_subdir / "nested.md").write_text("nested stale", encoding="utf-8")

        result = sync_wiki.sync_wiki(
            docs_dir=self.docs_dir,
            wiki_dir=self.wiki_dir,
            repo_root=self.root,
            repo="pedrazamiguez/voice-pulse",
            branch="main",
        )

        self.assertFalse(result.dry_run)
        self.assertEqual(result.pages_written, ("Home.md", "_Sidebar.md", "c4.md"))
        self.assertIn("Old-Page.md", result.files_purged)
        self.assertFalse(stale_file.exists())
        self.assertFalse(stale_subdir.exists())
        self.assertTrue((git_dir / "HEAD").exists())

        home_text = (self.wiki_dir / "Home.md").read_text(encoding="utf-8")
        self.assertIn("[C4 Diagram](c4)", home_text)
        self.assertIn(
            "[AGENTS.md](https://github.com/pedrazamiguez/voice-pulse/blob/main/AGENTS.md)",
            home_text,
        )

        sidebar_text = (self.wiki_dir / "_Sidebar.md").read_text(encoding="utf-8")
        self.assertTrue(sidebar_text.startswith("### VoicePulse Wiki\n\n- [Home](Home)\n"))
        self.assertIn("### Architecture\n\n- [C4 Diagram](c4)\n", sidebar_text)
        self.assertNotIn("System context.", sidebar_text)
        self.assertIn(
            "### Governance\n\n- [AGENTS.md](https://github.com/pedrazamiguez/voice-pulse/blob/main/AGENTS.md)\n",
            sidebar_text,
        )

    def test_dry_run_makes_zero_filesystem_mutations(self) -> None:
        stale_file = self.wiki_dir / "Old-Page.md"
        stale_file.write_text("stale", encoding="utf-8")

        result = sync_wiki.sync_wiki(
            docs_dir=self.docs_dir,
            wiki_dir=self.wiki_dir,
            repo_root=self.root,
            repo="pedrazamiguez/voice-pulse",
            dry_run=True,
        )

        self.assertTrue(result.dry_run)
        self.assertEqual(result.pages_written, ("Home.md", "_Sidebar.md", "c4.md"))
        self.assertEqual(result.files_purged, ("Old-Page.md",))
        self.assertTrue(stale_file.exists())
        self.assertFalse((self.wiki_dir / "Home.md").exists())


class RealRepositorySmokeTest(unittest.TestCase):
    """Validates live docs/ against sync_wiki without modifying the repo."""

    def test_live_docs_sync_cleanly_with_no_orphans_or_unrewritten_links(self) -> None:
        docs_dir = REPO_ROOT / "docs"
        with tempfile.TemporaryDirectory() as tmp:
            wiki_dir = Path(tmp) / ".wiki"
            result = sync_wiki.sync_wiki(
                docs_dir=docs_dir,
                wiki_dir=wiki_dir,
                repo_root=REPO_ROOT,
                repo=os.environ.get("GITHUB_REPOSITORY", "pedrazamiguez/voice-pulse"),
                branch="main",
            )

            _, pages = sync_wiki.discover_docs(docs_dir)
            self.assertGreaterEqual(len(pages), 23)
            self.assertIn("Home.md", result.pages_written)
            self.assertIn("_Sidebar.md", result.pages_written)

            home_content = (wiki_dir / "Home.md").read_text(encoding="utf-8")
            for page in pages:
                self.assertIn(
                    f"({page.wiki_slug})",
                    home_content,
                    f"Orphaned doc not indexed in docs/README.md: {page.rel_docs_path}",
                )

            fenced_pattern = re.compile(r"(^```[\s\S]*?^```|^~~~[\s\S]*?^~~~)", re.MULTILINE)
            inline_pattern = re.compile(r"`[^`\n]+`")
            rel_link_pattern = re.compile(r"\]\((?:\.\.?/[^)]+|[^):/#]+\.md(?:#[^)]*)?)\)")

            for md_file in wiki_dir.glob("*.md"):
                raw = md_file.read_text(encoding="utf-8")
                stripped = fenced_pattern.sub("", raw)
                stripped = inline_pattern.sub("", stripped)
                matches = rel_link_pattern.findall(stripped)
                self.assertEqual(
                    matches,
                    [],
                    f"Unrewritten relative .md or ../ links in {md_file.name}: {matches}",
                )


if __name__ == "__main__":
    unittest.main()
