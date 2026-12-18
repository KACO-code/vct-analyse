package local.vct.api;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Component
class KacoOfficialNews {
    private static final String NEWS = "https://valorantesports.com/en-US/news";
    private static final String SITE_MAP = "https://playvalorant.com/en-us/sitemap_loc.xml";
    private static final Pattern VCT_LINK = Pattern.compile("href=\"/news/([a-z0-9][a-z0-9-]{0,149})\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RIOT_LINK = Pattern.compile(
            "<loc>(https://playvalorant\\.com/en-us/news/esports/[a-z0-9][a-z0-9-]{0,149}/?)</loc>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BLOCKS = Pattern.compile(
            "(?is)<(?:p|h[1-5]|li|td|th)(?:\\s[^>]*|)>(.*?)</(?:p|h[1-5]|li|td|th)\\s*>");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private volatile Index index = new Index(List.of(), false, Instant.EPOCH);

    Search search(String query) {
        var terms = List.of(query.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")).stream()
                .filter(term -> term.length() >= 2).distinct().limit(12).toList();
        if (terms.isEmpty()) return new Search("use_english_search_terms", List.of());
        var catalog = index();
        if (catalog.urls().isEmpty()) return new Search("official_catalog_unavailable", List.of());
        var URLs = catalog.urls().stream().map(url -> new Hit(url, score(slug(url), terms)))
                .filter(item -> item.score() > 0)
                .sorted(Comparator.comparingInt(Hit::score).reversed())
                .limit(4).toList();
        var pending = URLs.stream().map(item -> fetch(item.url(), 800_000)
                .thenApply(html -> article(item.url(), html, terms))).toList();
        var articles = pending.stream().map(CompletableFuture::join).filter(a -> a != null).toList();
        String status = articles.isEmpty() ? (URLs.isEmpty() ? "no_official_results" : "official_pages_unavailable")
                : catalog.complete() && articles.size() == URLs.size() ? "ok" : "partial_official_results";
        return new Search(status, articles);
    }

    private synchronized Index index() {
        if (index.expires().isAfter(Instant.now())) return index;
        var news = fetch(NEWS, 1_250_000);
        var sitemap = fetch(SITE_MAP, 1_250_000);
        var urls = new ArrayList<String>();
        VCT_LINK.matcher(news.join()).results().map(m -> NEWS + "/" + m.group(1)).distinct().forEach(urls::add);
        RIOT_LINK.matcher(sitemap.join()).results().map(m -> m.group(1)).distinct().forEach(urls::add);
        boolean complete = !news.join().isBlank() && !sitemap.join().isBlank();
        if (urls.isEmpty() && !index.urls().isEmpty()) {
            index = new Index(index.urls(), false, Instant.now().plusSeconds(45));
        } else {
            index = new Index(List.copyOf(urls), complete, Instant.now().plusSeconds(complete ? 1200 : 45));
        }
        return index;
    }

    private CompletableFuture<String> fetch(String url, int maxBytes) {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5))
                .header("User-Agent", "Mozilla/5.0 (compatible; KACO VCT Analyst)")
                .header("Accept", "text/html,application/xml").GET().build();
        var body = new ByteArrayOutputStream();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArrayConsumer(chunk -> chunk.ifPresent(bytes -> {
            int available = Math.min(bytes.length, maxBytes - body.size());
            if (available > 0) body.write(bytes, 0, available);
        }))).orTimeout(6, TimeUnit.SECONDS)
                .thenApply(response -> response.statusCode() == 200 ? body.toString(StandardCharsets.UTF_8) : "")
                .exceptionally(error -> "");
    }

    private static Article article(String url, String html, List<String> terms) {
        if (html.isBlank()) return null;
        var titleMatch = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        String title = titleMatch.find() ? plain(titleMatch.group(1)) : slug(url).replace('-', ' ');
        var blocks = new LinkedHashMap<String, Integer>();
        String clean = html.replaceAll("(?is)<(?:script|style)\\b[^>]*>.*?</(?:script|style)\\s*>", " ");
        BLOCKS.matcher(clean).results().map(m -> plain(m.group(1))).filter(str -> str.length() >= 8 && str.length() <= 1600)
                .limit(160).forEach(line -> blocks.putIfAbsent(line, score(line.toLowerCase(Locale.ROOT), terms)));
        String excerpt = blocks.entrySet().stream().sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(12).map(java.util.Map.Entry::getKey).reduce((first, second) -> first + "\n" + second).orElse("");
        if (excerpt.isBlank()) return null;
        return new Article(url, trim(title, 150), trim(excerpt, 2100));
    }

    private static String plain(String html) {
        return HtmlUtils.htmlUnescape(html.replaceAll("<[^>]*>", " ")).replaceAll("\\s+", " ").strip();
    }

    private static String slug(String url) {
        String clean = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        return clean.substring(clean.lastIndexOf('/') + 1);
    }

    private static int score(String value, List<String> terms) {
        return terms.stream().filter(value::contains).mapToInt(term ->
                switch (term) {
                    case "the", "of", "for", "valorant", "vct", "masters", "champions" -> 1;
                    default -> 4;
                }).sum();
    }

    private static String trim(String value, int limit) {
        return value.substring(0, Math.min(value.length(), limit));
    }

    private record Hit(String url, int score) {}
    private record Index(List<String> urls, boolean complete, Instant expires) {}
    record Article(String url, String title, String text) {}
    record Search(String status, List<Article> articles) {}
}
