package local.vct.api;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Component
class KacoWebSearch {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    Search search(String query, String scope) {
        String terms = URLEncoder.encode(query, StandardCharsets.UTF_8);
        boolean chinese = query.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
        String edition = chinese ? "hl=zh-CN&gl=CN&ceid=CN:zh-Hans" : "hl=en-US&gl=US&ceid=US:en";
        var requests = new ArrayList<CompletableFuture<Feed>>();
        if (!"news".equals(scope)) {
            String market = chinese ? "cn.bing.com" : "www.bing.com";
            requests.add(fetch("https://" + market + "/search?format=rss&q=" + terms, false));
        }
        if (!"web".equals(scope)) {
            requests.add(fetch("https://news.google.com/rss/search?" + edition + "&q=" + terms, true));
        }
        var feeds = requests.stream().map(CompletableFuture::join).toList();
        var news = feeds.stream().filter(Feed::news).flatMap(feed -> feed.results().stream()).toList();
        var web = feeds.stream().filter(feed -> !feed.news()).flatMap(feed -> feed.results().stream()).toList();
        var results = new LinkedHashMap<String, Result>();
        for (int index = 0; index < 5; index++) {
            if (index < news.size()) add(results, news.get(index));
            if (index < web.size()) add(results, web.get(index));
        }
        long available = feeds.stream().filter(Feed::available).count();
        String status = available == 0 ? "search_unavailable"
                : results.isEmpty() ? "no_results" : available == feeds.size() ? "ok" : "partial_results";
        return new Search(status, List.copyOf(results.values()));
    }

    private static void add(LinkedHashMap<String, Result> results, Result result) {
        results.putIfAbsent(result.url(), result);
    }

    private CompletableFuture<Feed> fetch(String url, boolean news) {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6))
                .header("User-Agent", "Mozilla/5.0").header("Accept", "application/rss+xml, application/xml").GET().build();
        var body = new ByteArrayOutputStream();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArrayConsumer(chunk -> chunk.ifPresent(bytes -> {
            int size = Math.min(bytes.length, 300_000 - body.size());
            if (size > 0) body.write(bytes, 0, size);
        }))).orTimeout(7, TimeUnit.SECONDS)
                .thenApply(response -> response.statusCode() == 200 ? parse(body.toString(StandardCharsets.UTF_8), news)
                        : new Feed(news, false, List.of()))
                .exceptionally(error -> new Feed(news, false, List.of()));
    }

    static Feed parse(String xml, boolean news) {
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var results = new ArrayList<Result>();
        boolean isRss = false;
        try {
            var reader = factory.createXMLStreamReader(new StringReader(xml));
            try {
                while (reader.hasNext() && results.size() < 8) {
                    if (reader.next() != XMLStreamConstants.START_ELEMENT) continue;
                    String name = reader.getLocalName();
                    if ("rss".equals(name)) isRss = true;
                    if (!isRss || !"item".equals(name)) continue;
                    String title = "", url = "", snippet = "", publisher = "";
                    while (reader.hasNext()) {
                        int next = reader.next();
                        if (next == XMLStreamConstants.END_ELEMENT && "item".equals(reader.getLocalName())) break;
                        if (next != XMLStreamConstants.START_ELEMENT) continue;
                        switch (reader.getLocalName()) {
                            case "title" -> title = clean(reader.getElementText(), 250);
                            case "link" -> url = reader.getElementText().strip();
                            case "description" -> snippet = clean(reader.getElementText(), 600);
                            case "source" -> publisher = clean(reader.getElementText(), 80);
                            default -> { }
                        }
                    }
                    URI link = link(url);
                    if (link == null || title.isBlank()) continue;
                    if (news && (!"news.google.com".equalsIgnoreCase(link.getHost())
                            || !link.getPath().startsWith("/rss/articles/"))) continue;
                    if (publisher.isBlank()) publisher = link.getHost();
                    // Google News RSS repeats the headline in its description, so expose it as a headline.
                    results.add(new Result(url, title, publisher, news ? "" : snippet, news ? "news_headline" : "web_snippet"));
                }
            } finally {
                reader.close();
            }
            return new Feed(news, isRss, List.copyOf(results));
        } catch (XMLStreamException error) {
            return new Feed(news, false, List.of());
        }
    }

    private static URI link(String url) {
        try {
            if (url.length() > 2000) return null;
            var uri = URI.create(url);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String clean(String value, int limit) {
        String text = HtmlUtils.htmlUnescape(value.replaceAll("<[^>]*>", " ")).replaceAll("\\s+", " ").strip();
        return text.substring(0, Math.min(text.length(), limit));
    }

    record Feed(boolean news, boolean available, List<Result> results) {}
    record Result(String url, String title, String publisher, String snippet, String evidenceType) {}
    record Search(String status, List<Result> results) {}
}
