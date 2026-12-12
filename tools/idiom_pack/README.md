# Personal idiom pack

This folder builds the on-device idiom pack used by Jerreader's personal
Android branch. It is not part of an upstream release.

## Source and licence

The source `phrases.json` comes from the personal `englishidioms` checkout
outside this repository. Its README states that the entries are derived from
the McGraw-Hill Dictionary of American Idioms and Phrasal Verbs and are for
personal, non-commercial use. Keep the source and the generated pack out of
public branches and public APK builds.

## Build

```bash
python tools/idiom_pack/build_idiom_pack.py \
  --source /path/to/englishidioms/englishidioms/phrases.json \
  --output androidApp/src/main/assets/idioms/idioms-en.sqlite
```

The script writes:

- `entries(id, phrase, definition, examples, payload)`
- `terms(term, entry_id)` — the inverted index used to narrow candidates
- `meta(key, value)` — count, source hash and version

It prints the new pack version. Update
`androidApp/src/main/assets/idioms/idioms-en.version` with that value; the app
copies the new asset on the next launch and refreshes saved idioms.

## Replacing the definitions with Chinese

Keep `id`, `phrase`, `patterns`, `word_forms` and `alt`/`runs` unchanged; only
replace `definition`. The script splits the gloss from examples at `_`, so keep
that marker if the source uses it. Rerun the build, update the version file and
rebuild the APK. Saved idioms resolve by their stable `id`, so the review card
shows the new definitions without re-adding them.

## Test data

Unit tests use small in-memory entries (`IdiomMatcherTest`) and never read this
pack. `IdiomLookupServiceTest` (instrumented) reads the real bundled pack.
