#!/usr/bin/env python3
"""Build the personal, on-device idiom pack (SQLite) from phrases.json.

This script is a local tool: it reads a source JSON outside the repository and
writes the pack into the app's assets. The source data belongs to its owner;
do not commit the generated pack to a public branch.

Usage:
  python build_idiom_pack.py --source path/to/phrases.json --output path/to/idioms-en.sqlite

Schema:
  entries(id INTEGER PRIMARY KEY, phrase TEXT, definition TEXT, examples TEXT, payload TEXT)
  terms(term TEXT, entry_id INTEGER)
  meta(key TEXT PRIMARY KEY, value TEXT)
"""

import argparse
import hashlib
import html
import json
import re
import sqlite3
from pathlib import Path

WORD_RE = re.compile(r"[A-Za-z][A-Za-z'’-]*")
BAD = "�"


def clean_text(value: str) -> str:
    value = value.replace(BAD + BAD, "'").replace(BAD, "'")
    value = html.unescape(value)
    value = value.replace("\r", "\n")
    value = re.sub(r"[ \t]+", " ", value)
    value = re.sub(r"\n{3,}", "\n\n", value)
    return value.strip()


def normalize_word(value: str) -> str:
    value = value.lower().replace("’", "'")
    value = value.strip(" \t\n.,;:!?()[]{}\"'")
    return value


def pattern_words(pattern: str) -> list[str]:
    words = [normalize_word(word) for word in WORD_RE.findall(pattern)]
    return [word for word in words if word]


def split_definition(raw: str) -> tuple[list[str], list[str]]:
    text = clean_text(raw)
    parts = re.split(r"\s*_\s*", text)
    definitions = [part.strip() for part in parts[:1] if part.strip()]
    examples = [part.strip() for part in parts[1:] if part.strip()]
    return definitions, examples


def entry_payload(entry: dict) -> tuple[list[list[str]], dict[str, list[str]], list[str]]:
    patterns = []
    for pattern in entry.get("patterns") or []:
        words = pattern_words(pattern)
        if 1 <= len(words) <= 12 and words not in patterns:
            patterns.append(words)

    forms: dict[str, list[str]] = {}
    verbs: set[str] = set()
    runs = entry.get("runs") or []
    alts = entry.get("alt") or []
    word_forms = entry.get("word_forms") or []
    for run_index, run in enumerate(runs):
        run_words = [normalize_word(word) for word in run.split()]
        run_forms = word_forms[run_index] if run_index < len(word_forms) else []
        for word_index, word in enumerate(run_words):
            if not word:
                continue
            candidates = {word}
            if word_index < len(run_forms):
                for candidate in run_forms[word_index] or []:
                    normalized = normalize_word(candidate)
                    if normalized and len(normalized) <= 40:
                        candidates.add(normalized)
            forms.setdefault(word, [])
            for candidate in sorted(candidates):
                if candidate not in forms[word]:
                    forms[word].append(candidate)
            alt = alts[run_index] if run_index < len(alts) else ""
            if alt == "verb":
                verbs.add(word)
                forms[word] = sorted(candidates)
    return patterns, forms, sorted(verbs)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()

    raw = args.source.read_bytes()
    source_hash = hashlib.sha256(raw).hexdigest()
    data = json.loads(raw.decode("utf-8"))["dictionary"]
    if args.limit:
        data = data[: args.limit]

    args.output.parent.mkdir(parents=True, exist_ok=True)
    if args.output.exists():
        args.output.unlink()

    db = sqlite3.connect(args.output)
    try:
        db.executescript(
            """
            PRAGMA journal_mode=OFF;
            PRAGMA synchronous=OFF;
            CREATE TABLE entries(
                id INTEGER PRIMARY KEY,
                phrase TEXT NOT NULL,
                definition TEXT NOT NULL,
                examples TEXT NOT NULL,
                payload TEXT NOT NULL
            );
            CREATE TABLE terms(term TEXT NOT NULL, entry_id INTEGER NOT NULL);
            CREATE INDEX index_terms_term ON terms(term);
            CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
            """
        )
        count = 0
        for entry in data:
            patterns, forms, verbs = entry_payload(entry)
            if not patterns:
                continue
            definitions, examples = split_definition(entry.get("definition") or "")
            if not definitions:
                continue
            phrase = re.sub(r"^[\*~]+", "", clean_text(entry.get("phrase") or "")).strip()
            if not phrase:
                continue
            entry_id = int(entry.get("id", count))
            payload = json.dumps(
                {"patterns": patterns, "forms": forms, "verbs": verbs},
                ensure_ascii=False,
                separators=(",", ":"),
            )
            db.execute(
                "INSERT OR REPLACE INTO entries VALUES (?,?,?,?,?)",
                (entry_id, phrase, "\n".join(definitions), json.dumps(examples, ensure_ascii=False), payload),
            )
            terms: set[str] = set()
            for pattern in patterns:
                for word in pattern:
                    terms.add(word)
                    terms.update(forms.get(word, []))
            for verb in verbs:
                terms.add(verb)
                terms.update(forms.get(verb, []))
            db.executemany(
                "INSERT OR IGNORE INTO terms(term, entry_id) VALUES (?,?)",
                ((term, entry_id) for term in terms if term),
            )
            count += 1
            if count % 2000 == 0:
                db.commit()
                print(f"  {count} entries...", flush=True)
        db.executemany(
            "INSERT OR REPLACE INTO meta(key, value) VALUES (?,?)",
            [
                ("version", source_hash[:12] + "-" + str(count)),
                ("source_sha256", source_hash),
                ("count", str(count)),
                ("source", "personal idiom pack (local only)"),
            ],
        )
        db.commit()
        db.execute("VACUUM")
        db.commit()
    finally:
        db.close()

    size = args.output.stat().st_size
    print(f"wrote {args.output} ({size:,} bytes, {count} entries)")


if __name__ == "__main__":
    main()
