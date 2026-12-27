# MiniSearch for Java

Tiny in-memory full-text search for Java, with prefix search, fuzzy matching,
field boosting, auto-suggest and BM25+ ranking. An unofficial port of
[MiniSearch](https://github.com/lucaong/minisearch), and its indexes are
interchangeable with it: **build a search index in Java, search it in the
browser**.

```java
MiniSearch<Map<String, Object>> search = new MiniSearch<>(Options.<Map<String, Object>>builder()
    .fields("title", "text")          // fields to index
    .storeFields("title")             // fields to return with results
    .build());
search.addAll(documents);

search.search("zen art motorcycle");                                  // best matches first
search.search("moto", SearchOptions.create().prefix(true));           // search as you type
search.search("ismael", SearchOptions.create().fuzzy(0.2));           // finds "Ishmael"
search.autoSuggest("zen ar");                                         // "zen archery art", "zen art"

Files.writeString(Path.of("search-index.json"), search.toJSON());     // MiniSearch.loadJSON() reads this
```

## Why

MiniSearch is one of the most used client-side search libraries: static
sites, documentation and single-page apps use it to search in the browser
with no search server. When the site or its data comes from a Java program
(a static site generator, a Spring Boot or Quarkus app, a build step, an
Android or desktop app), there was no way to build that index on the JVM, so
every visitor's browser had to download all the documents and index them
again. There was also no small in-memory search engine for Java with
MiniSearch's ranking and API.

- **Same results.** The tests run 20,000 random scenarios in MiniSearch 7.3.0
  (Node.js) and in Java: documents added, removed, discarded and replaced,
  vacuums, saved and reloaded indexes, and searches with random prefix,
  fuzzy, boost, BM25, filter and combination options. Every result, score,
  matched term, suggestion and warning is the same, to the last bit of every
  score.
- **Same index format.** `toJSON()` writes exactly what
  `JSON.stringify(miniSearch)` writes, byte for byte, and `loadJSON()` reads
  indexes saved in JavaScript.
- **Small.** No dependencies, Java 11 or newer, one package.

## Install

From [JitPack](https://jitpack.io/#Abdulmoueed6Alvi/minisearch-java) (no account needed). Maven:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.Abdulmoueed6Alvi</groupId>
  <artifactId>minisearch-java</artifactId>
  <version>v0.1.0</version>
</dependency>
```

Gradle: add `maven { url = uri("https://jitpack.io") }` to `repositories`, then
`implementation("com.github.Abdulmoueed6Alvi:minisearch-java:v0.1.0")`.

Maven Central (`io.github.abdulmoueed6alvi:minisearch`) is planned.

## Indexing

```java
Options<Map<String, Object>> options = Options.<Map<String, Object>>builder()
    .fields("title", "text")              // required
    .storeFields("title", "category")     // returned with each result
    .idField("id")                        // the default
    .build();
MiniSearch<Map<String, Object>> search = new MiniSearch<>(options);
search.add(Map.of("id", 1, "title", "Moby Dick", "text", "Call me Ishmael...", "category", "fiction"));
search.addAll(documents);
```

Documents can be maps or plain Java objects: the default field reader reads a
`Map`'s key, a record's component, a public field or a getter
(`getTitle()`, `isPublished()`). Pass `extractField` for anything else.
Missing and null fields are skipped. Numbers, booleans and lists are turned
into text as JavaScript does, so `1984` is found by the query `"1984"`.
IDs compare as in JavaScript: `1`, `1L` and `1.0` are the same ID, `"1"` is
another.

```java
search.remove(document);          // the document as it was added
search.discard(id);               // by ID; the index is cleaned up later (see vacuum)
search.discardAll(ids);
search.replace(updatedDocument);  // discard + add
search.removeAll();
search.has(id);
search.getStoredFields(id);
search.documentCount();
search.termCount();
```

## Searching

```java
search.search("zen art");                                             // any term ("or")
search.search("zen art", SearchOptions.create().combineWith("and"));  // every term
search.search("zen", SearchOptions.create().fields("title"));         // only some fields
search.search("zen", SearchOptions.create().boost("title", 2));       // title matches count double
search.search("moto", SearchOptions.create().prefix(true));
search.search("ismael", SearchOptions.create().fuzzy(0.2));           // 1 edit per 5 characters
search.search("zen", SearchOptions.create().filter(r -> "fiction".equals(r.get("category"))));
search.search("zen", SearchOptions.create().boostDocument((id, term, stored) -> (Integer) stored.get("rank")));
search.search(MiniSearch.wildcard());                                 // every document

// Combine queries: "java" and ("spring" or "quarkus" as prefixes). Inner
// queries inherit the outer options, as in MiniSearch.
search.search(Query.combine(SearchOptions.create().combineWith("and"),
    "java",
    Query.combine(SearchOptions.create().combineWith("or").prefix(true), "spring", "quarkus")));
```

Each result has `id()`, `score()`, `terms()` (the document terms that
matched), `queryTerms()`, `match()` (each term with the fields it matched in)
and the stored fields (`get("title")`, `storedFields()`). `toMap()` gives the
result as MiniSearch returns it in JavaScript.

All MiniSearch search options are there, with the same names and defaults:
`fields`, `filter`, `boost`, `boostTerm`, `weights` (`fuzzyWeight`,
`prefixWeight`), `boostDocument`, `prefix`, `fuzzy`, `maxFuzzy`,
`combineWith` (`or`, `and`, `and_not`), `tokenize`, `processTerm` and `bm25`.
`prefix`, `fuzzy` and `boostTerm` can be functions of the term. Defaults for
every search go in `Options.builder().searchOptions(...)`.

### Auto-suggest

```java
for (Suggestion s : search.autoSuggest("zen ar")) {
    System.out.println(s.suggestion() + " " + s.score());   // "zen archery art", "zen art"
}
```

By default every term must match and the last one is a prefix; pass search
options to change that, or set them once with `autoSuggestOptions`.

## Search in the browser

Build the index in Java and save it:

```java
Files.writeString(Path.of("search-index.json"), search.toJSON());
```

Load it in the browser with the same `fields` and `storeFields`:

```js
import MiniSearch from 'minisearch'

const json = await (await fetch('/search-index.json')).text()
const search = MiniSearch.loadJSON(json, { fields: ['title', 'text'], storeFields: ['title'] })
search.search('zen', { prefix: true })
```

`examples/BuildSearchIndex.java` and `examples/search.html` do this end to
end. The other way works too: `MiniSearch.loadJSON(json, options)` reads an
index saved with `JSON.stringify(miniSearch)` in JavaScript (format
versions 1 and 2).

## Custom text processing

```java
Options.<Map<String, Object>>builder()
    .fields("title", "text")
    .tokenize((text, field) -> Arrays.asList(text.split("[\\s-]+")))
    .processTerm((term, field) -> STOP_WORDS.contains(term) ? null : term.toLowerCase(Locale.ROOT))
    .build();
```

`processTerm` can return a string, a list of strings (all indexed), or null,
`false` or `""` to drop the term. For queries both functions get a null field
name, as in MiniSearch. The browser has to use the same functions when it
loads the index.

The defaults are MiniSearch's: split on spaces, newlines and Unicode
punctuation, then JavaScript's `toLowerCase()`. They use Unicode 17 data taken
from Node.js 22, so they give the same terms as MiniSearch whatever the Java
version (Java's own `toLowerCase` and character classes depend on the JDK's
Unicode version). `MiniSearch.defaultTokenize` and
`MiniSearch.defaultProcessTerm` expose them.

## Differences from MiniSearch

- `vacuum()` runs at once and `isVacuuming()` is always false; MiniSearch
  cleans up in timed batches in the background. Auto-vacuum (on by default,
  `Options.AutoVacuum` sets when) therefore runs during `discard`.
- No `addAllAsync` or `loadJSONAsync`: use `addAll` and `loadJSON`, on a
  background thread if needed.
- `fuzzy` values of 1 or more are whole edit distances.
- A stored field named like a result property (`id`, `score`, `terms`,
  `queryTerms`, `match`) replaces it in `toMap()`, as in JavaScript, but
  `score()` and the order of results always use the computed score.
- Not thread-safe, like most Java collections: search from many threads
  only when nothing changes the index.

Indexing 10,000 documents of 65 words takes about 0.7 s on a laptop, 1,000
prefix and fuzzy searches about 0.9 s, saving the 6.5 MB index 0.2 s.

## Development

```sh
cd src/test/js && npm ci && cd ../../..   # MiniSearch 7.3.0, for the comparison tests
mvn test
```

The comparison tests are skipped when Node.js or MiniSearch are missing;
`MINISEARCH_REQUIRE_JS=1` makes that an error, `MINISEARCH_RANDOM_CASES=4000`
runs more random scenarios and `MINISEARCH_RANDOM_START` picks the first one.
`node src/test/js/unicode.mjs` regenerates the Unicode tables.

## License

MIT. This is a port of MiniSearch by Luca Ongaro, also MIT licensed; see
`LICENSE`.
