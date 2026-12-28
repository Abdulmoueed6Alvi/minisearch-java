import io.github.abdulmoueed6alvi.minisearch.MiniSearch;
import io.github.abdulmoueed6alvi.minisearch.Options;
import io.github.abdulmoueed6alvi.minisearch.SearchOptions;
import io.github.abdulmoueed6alvi.minisearch.SearchResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Builds a search index in Java and saves it as JSON for the browser:
 *
 *     mvn -q compile && java -cp target/classes examples/BuildSearchIndex.java
 *
 * Then serve the examples folder (for example with `python3 -m http.server`)
 * and open search.html: it loads MiniSearch from a CDN and searches the saved
 * index with no server code.
 */
public class BuildSearchIndex {
    public static void main(String[] args) throws Exception {
        List<Map<String, Object>> pages = List.of(
            Map.of("id", "/install", "title", "Installation",
                "text", "Add the dependency with Maven or Gradle from JitPack."),
            Map.of("id", "/search", "title", "Searching",
                "text", "Use prefix search for search-as-you-type and fuzzy search for typos."),
            Map.of("id", "/ranking", "title", "Ranking",
                "text", "Results are ranked with BM25+. Boost fields such as the title."),
            Map.of("id", "/browser", "title", "Search in the browser",
                "text", "Load the saved index with MiniSearch.loadJSON and search without a server."));

        // The browser must use the same fields and storeFields when it loads the index.
        MiniSearch<Map<String, Object>> search = new MiniSearch<>(Options.<Map<String, Object>>builder()
            .fields("title", "text").storeFields("title").build());
        search.addAll(pages);

        for (SearchResult r : search.search("serch brows", SearchOptions.create().prefix(true).fuzzy(0.2))) {
            System.out.println(r.id() + "  " + r.get("title") + "  " + r.terms());
        }

        Path out = Path.of("examples", "search-index.json");
        Files.writeString(out, search.toJSON(), StandardCharsets.UTF_8);
        System.out.println("saved " + out);
    }
}
