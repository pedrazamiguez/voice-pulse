#!/usr/bin/env python3
"""Synchronize docs/ Markdown files into a GitHub Wiki repository checkout."""

from __future__ import annotations

import argparse
import os
import re
import shutil
import sys
from dataclasses import dataclass
from pathlib import Path

RESERVED_WIKI_STEMS: frozenset[str] = frozenset({"home", "_sidebar", "_footer"})

_SCHEME_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")
_FENCE_OPEN_RE = re.compile(r"^ {0,3}(`{3,}|~{3,})")
_HEADING_RE = re.compile(r"^(#{2,3})\s+(.+?)\s*$")
_BULLET_LINK_RE = re.compile(r"^\s*[-*]\s+(\[(?:`[^`]*`|[^\]])+\]\([^)]+\))")
_TARGET_TITLE_RE = re.compile(r'^(\S+)(?:\s+(".*"|\'.*\'))?$')


@dataclass(frozen=True)
class DocPage:
    """Represents a discoverable Markdown document under docs/."""

    source_path: Path
    rel_docs_path: Path
    wiki_slug: str


@dataclass(frozen=True)
class SyncResult:
    """Summary of a Wiki synchronization run."""

    pages_written: tuple[str, ...]
    files_purged: tuple[str, ...]
    dry_run: bool


def discover_docs(docs_dir: Path) -> tuple[Path, list[DocPage]]:
    """Discover Markdown files under docs_dir and fail fast on invalid or colliding names."""
    resolved_docs = docs_dir.resolve()
    if not resolved_docs.is_dir():
        raise ValueError(f"Documentation directory does not exist: {docs_dir}")

    readme_path = resolved_docs / "README.md"
    if not readme_path.is_file():
        raise ValueError(f"Missing documentation hub: {readme_path}")

    seen_stems: dict[str, Path] = {}
    pages: list[DocPage] = []

    candidates = sorted(
        (p for p in resolved_docs.rglob("*.md") if p.is_file()),
        key=lambda p: p.relative_to(resolved_docs).as_posix(),
    )

    for md_path in candidates:
        rel_path = md_path.relative_to(resolved_docs)
        if rel_path.as_posix() == "README.md":
            continue

        if md_path.name.lower() == "readme.md":
            raise ValueError(f"Nested README.md is not allowed in docs/: {rel_path.as_posix()}")

        stem = md_path.stem
        stem_key = stem.lower()
        if stem_key in RESERVED_WIKI_STEMS:
            raise ValueError(f"Reserved Wiki filename '{stem}' is not allowed: {rel_path.as_posix()}")

        if stem_key in seen_stems:
            raise ValueError(
                f"Duplicate Wiki page stem '{stem}' between "
                f"{seen_stems[stem_key].as_posix()} and {rel_path.as_posix()}"
            )

        seen_stems[stem_key] = rel_path
        pages.append(DocPage(source_path=md_path, rel_docs_path=rel_path, wiki_slug=stem))

    return readme_path, pages


def _consume_inline_code(content: str, start: int) -> int:
    """Return index immediately after a Markdown inline code span, or start + 1 if unclosed."""
    tick_end = start
    while tick_end < len(content) and content[tick_end] == "`":
        tick_end += 1
    tick_len = tick_end - start
    fence = "`" * tick_len

    search_from = tick_end
    while True:
        close_idx = content.find(fence, search_from)
        if close_idx == -1:
            return start + 1
        after = close_idx + tick_len
        if after < len(content) and content[after] == "`":
            search_from = after
            continue
        return after


def _parse_markdown_link(content: str, bracket_start: int) -> tuple[str, str, int] | None:
    """Parse [label](inner) starting at bracket_start, supporting inline code inside label."""
    if bracket_start > 0 and content[bracket_start - 1] == "!":
        return None

    idx = bracket_start + 1
    depth = 1
    while idx < len(content) and depth > 0:
        ch = content[idx]
        if ch == "\\" and idx + 1 < len(content):
            idx += 2
            continue
        if ch == "`":
            idx = _consume_inline_code(content, idx)
            continue
        if ch == "[":
            depth += 1
        elif ch == "]":
            depth -= 1
        elif ch == "\n":
            return None
        idx += 1

    if depth != 0 or idx >= len(content) or content[idx] != "(":
        return None

    label = content[bracket_start + 1 : idx - 1]
    paren_start = idx
    idx += 1
    paren_depth = 1
    while idx < len(content) and paren_depth > 0:
        ch = content[idx]
        if ch == "\\" and idx + 1 < len(content):
            idx += 2
            continue
        if ch == "(":
            paren_depth += 1
        elif ch == ")":
            paren_depth -= 1
        elif ch == "\n":
            return None
        idx += 1

    if paren_depth != 0:
        return None

    inner = content[paren_start + 1 : idx - 1].strip()
    return label, inner, idx


def _rewrite_link_destination(
    inner: str,
    source_file: Path,
    readme_path: Path,
    repo_root: Path,
    slug_by_doc: dict[Path, str],
    repo: str,
    branch: str,
) -> str:
    """Rewrite a single Markdown link destination (preserving optional title and fragment)."""
    match = _TARGET_TITLE_RE.match(inner)
    if not match:
        return inner

    raw_target, title = match.group(1), match.group(2)
    target = raw_target[1:-1] if raw_target.startswith("<") and raw_target.endswith(">") else raw_target

    if not target or target.startswith("#") or _SCHEME_RE.match(target):
        return inner

    if "#" in target:
        path_part, frag = target.split("#", 1)
        fragment = f"#{frag}"
    else:
        path_part, fragment = target, ""

    if not path_part:
        return inner

    resolved = (source_file.parent / path_part).resolve()

    if resolved == readme_path:
        rewritten = f"Home{fragment}"
    elif resolved in slug_by_doc:
        rewritten = f"{slug_by_doc[resolved]}{fragment}"
    else:
        try:
            rel_repo = resolved.relative_to(repo_root).as_posix()
        except ValueError:
            return inner
        kind = "tree" if (resolved.is_dir() or path_part.endswith("/")) else "blob"
        rewritten = f"https://github.com/{repo}/{kind}/{branch}/{rel_repo}{fragment}"

    return f"{rewritten} {title}" if title else rewritten


def rewrite_markdown_links(
    content: str,
    source_file: Path,
    docs_dir: Path,
    repo_root: Path,
    slug_by_doc: dict[Path, str],
    repo: str,
    branch: str,
) -> str:
    """Rewrite relative Markdown links while preserving fenced code blocks and inline code."""
    resolved_readme = (docs_dir / "README.md").resolve()
    resolved_repo_root = repo_root.resolve()
    resolved_source = source_file.resolve()

    out: list[str] = []
    idx = 0
    length = len(content)
    fence_char: str | None = None
    fence_len = 0

    while idx < length:
        at_line_start = idx == 0 or content[idx - 1] == "\n"
        if at_line_start:
            line_end = content.find("\n", idx)
            if line_end == -1:
                line_end = length
            line = content[idx:line_end]

            if fence_char is not None:
                close_re = re.compile(rf"^ {{0,3}}{re.escape(fence_char)}{{{fence_len},}}\s*$")
                if close_re.match(line):
                    fence_char = None
                    fence_len = 0
                out.append(line)
                if line_end < length:
                    out.append("\n")
                    idx = line_end + 1
                else:
                    idx = line_end
                continue

            fence_match = _FENCE_OPEN_RE.match(line)
            if fence_match:
                marker = fence_match.group(1)
                fence_char = marker[0]
                fence_len = len(marker)
                out.append(line)
                if line_end < length:
                    out.append("\n")
                    idx = line_end + 1
                else:
                    idx = line_end
                continue

        ch = content[idx]
        if ch == "`":
            end_idx = _consume_inline_code(content, idx)
            out.append(content[idx:end_idx])
            idx = end_idx
            continue

        if ch == "[":
            parsed = _parse_markdown_link(content, idx)
            if parsed is not None:
                label, inner, end_idx = parsed
                rewritten_inner = _rewrite_link_destination(
                    inner=inner,
                    source_file=resolved_source,
                    readme_path=resolved_readme,
                    repo_root=resolved_repo_root,
                    slug_by_doc=slug_by_doc,
                    repo=repo,
                    branch=branch,
                )
                out.append(f"[{label}]({rewritten_inner})")
                idx = end_idx
                continue

        out.append(ch)
        idx += 1

    return "".join(out)


def build_sidebar(home_markdown: str) -> str:
    """Build deterministic _Sidebar.md navigation from rewritten Home.md sections."""
    sections: list[tuple[str, list[str]]] = []
    current_heading: str | None = None
    current_links: list[str] = []

    for line in home_markdown.splitlines():
        heading_match = _HEADING_RE.match(line)
        if heading_match:
            if current_heading is not None and current_links:
                sections.append((current_heading, current_links))
            current_heading = heading_match.group(2).strip()
            current_links = []
            continue

        link_match = _BULLET_LINK_RE.match(line)
        if link_match and current_heading is not None:
            current_links.append(f"- {link_match.group(1)}")

    if current_heading is not None and current_links:
        sections.append((current_heading, current_links))

    lines = ["### VoicePulse Wiki", "", "- [Home](Home)"]
    for heading, links in sections:
        lines.extend(["", f"### {heading}", ""])
        lines.extend(links)

    return "\n".join(lines) + "\n"


def _collect_stale_paths(wiki_dir: Path, desired_names: set[str]) -> list[Path]:
    """Return sorted relative paths in wiki_dir (excluding .git) not present in desired_names."""
    if not wiki_dir.exists():
        return []

    stale: list[Path] = []
    for entry in sorted(wiki_dir.iterdir(), key=lambda p: p.name):
        if entry.name == ".git":
            continue
        if entry.is_dir() or entry.name not in desired_names:
            stale.append(entry)
    return stale


def sync_wiki(
    docs_dir: Path,
    wiki_dir: Path,
    repo_root: Path,
    repo: str,
    branch: str = "main",
    dry_run: bool = False,
) -> SyncResult:
    """Validate, rewrite, and mirror docs/ into wiki_dir while preserving .git/."""
    readme_path, pages = discover_docs(docs_dir)
    slug_by_doc = {page.source_path: page.wiki_slug for page in pages}

    home_raw = readme_path.read_text(encoding="utf-8")
    home_rewritten = rewrite_markdown_links(
        content=home_raw,
        source_file=readme_path,
        docs_dir=docs_dir,
        repo_root=repo_root,
        slug_by_doc=slug_by_doc,
        repo=repo,
        branch=branch,
    )
    sidebar_content = build_sidebar(home_rewritten)

    desired_files: dict[str, str] = {
        "Home.md": home_rewritten,
        "_Sidebar.md": sidebar_content,
    }
    for page in pages:
        raw = page.source_path.read_text(encoding="utf-8")
        desired_files[f"{page.wiki_slug}.md"] = rewrite_markdown_links(
            content=raw,
            source_file=page.source_path,
            docs_dir=docs_dir,
            repo_root=repo_root,
            slug_by_doc=slug_by_doc,
            repo=repo,
            branch=branch,
        )

    stale_entries = _collect_stale_paths(wiki_dir, set(desired_files.keys()))
    purged_names = tuple(sorted(entry.name for entry in stale_entries))

    if not dry_run:
        wiki_dir.mkdir(parents=True, exist_ok=True)
        for entry in stale_entries:
            if entry.is_dir():
                shutil.rmtree(entry)
            else:
                entry.unlink()
        for filename, content in desired_files.items():
            (wiki_dir / filename).write_text(content, encoding="utf-8")

    return SyncResult(
        pages_written=tuple(sorted(desired_files.keys())),
        files_purged=purged_names,
        dry_run=dry_run,
    )


def _parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Mirror docs/ Markdown files to a GitHub Wiki checkout.")
    parser.add_argument("--docs-dir", type=Path, default=Path("docs"), help="Source documentation directory.")
    parser.add_argument("--wiki-dir", type=Path, default=Path(".wiki"), help="Target .wiki checkout directory.")
    parser.add_argument("--repo-root", type=Path, default=Path("."), help="Repository root directory.")
    parser.add_argument(
        "--repo",
        default=os.environ.get("GITHUB_REPOSITORY", "pedrazamiguez/voice-pulse"),
        help="GitHub owner/repo slug.",
    )
    parser.add_argument("--branch", default="main", help="GitHub branch for blob/tree links.")
    parser.add_argument("--dry-run", action="store_true", help="Validate and compute changes without writing.")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    """CLI entrypoint for Wiki synchronization."""
    args = _parse_args(argv)
    try:
        result = sync_wiki(
            docs_dir=args.docs_dir,
            wiki_dir=args.wiki_dir,
            repo_root=args.repo_root,
            repo=args.repo,
            branch=args.branch,
            dry_run=args.dry_run,
        )
    except ValueError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    mode = "DRY-RUN" if result.dry_run else "SYNCED"
    print(
        f"[{mode}] pages={len(result.pages_written)} purged={len(result.files_purged)} "
        f"target={args.wiki_dir}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
