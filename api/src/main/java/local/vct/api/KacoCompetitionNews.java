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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Component
class KacoCompetitionNews {
    private static final String ORIGIN = "https://www.vlr.gg";
    private static final Pattern EVENT_ARTICLE = Pattern.compile(
            "(?is)<a\\b[^>]*href=\"(/[0-9]{4,}/[a-z0-9-]+)\"[^>]*class=\"wf-module-item[^\\\"]*\"[^>]*title=\"([^\"]+)\"[^>]*>\\s*<div[^>]*>\\s*(\\d{4}/\\d{2}/\\d{2})");
    private static final Pattern PARAGRAPH = Pattern.compile("(?is)<p(?:\\s[^>]*)?>(.*?)</p>");
    private static final String MVP = "(?:\\bf?mvp\\b|\\bmost valuable player\\b)";
    private static final Pattern AWARD = Pattern.compile(MVP, Pattern.CASE_INSENSITIVE);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final CompetitionController competition;

    KacoCompetitionNews(CompetitionController competition) {
        this.competition = competition;
    }

    Research research(CatalogController.Event event) {
        var finals = competition.matches(event.id(), null, null, null, null).stream()
                .filter(KacoCompetitionNews::isGrandFinal).toList();
        var finalMatch = finals.size() == 1 ? finals.get(0) : null;
        var directory = fetch(ORIGIN + "/event/news/" + event.id() + "/", 450_000).join();
        if (directory.isBlank()) return new Research(false, finalMatch, List.of(), Optional.empty());
        var finalDay = finalMatch == null ? null : LocalDate.parse(finalMatch.date().substring(0, 10));
        var candidates = EVENT_ARTICLE.matcher(directory).results()
                .map(match -> new Candidate(match.group(1), HtmlUtils.htmlUnescape(match.group(2)),
                        LocalDate.parse(match.group(3), DateTimeFormatter.ofPattern("uuuu/MM/dd"))))
                .distinct()
                .sorted(Comparator.comparingInt((Candidate item) -> priority(item, finalMatch, finalDay)).reversed())
                .limit(4).toList();
        var pending = candidates.stream().map(candidate -> fetch(ORIGIN + candidate.path(), 850_000)
                .thenApply(page -> parse(candidate, page))).toList();
        var articles = pending.stream().map(CompletableFuture::join).filter(Objects::nonNull).toList();
        if (finalMatch == null || articles.isEmpty()) {
            return new Research(true, finalMatch, articles, Optional.empty());
        }

        var winners = competition.match(finalMatch.id()).maps().stream().flatMap(map -> map.players().stream())
                .filter(player -> player.teamId() == finalMatch.winnerId())
                .map(player -> new Player(player.id(), player.name())).distinct().toList();
        var awards = articles.stream().filter(article -> priority(article.candidate(), finalMatch, finalDay) >= 6)
                .flatMap(article -> winners.stream().flatMap(player -> article.paragraphs().stream()
                        .filter(line -> namesAwardWinner(line, player.name()))
                        .map(line -> new Award(player, article, line))))
                .toList();
        var award = awards.stream().map(value -> value.player().id()).distinct().count() == 1
                ? awards.stream().findFirst() : Optional.<Award>empty();
        return new Research(true, finalMatch, articles, award);
    }

    static boolean isGrandFinal(CompetitionController.Series row) {
        return row.sourceUrl() != null && row.sourceUrl().matches("(?i)^https://www\\.vlr\\.gg/[0-9]+/[a-z0-9-]+-gf/?$")
                && row.winnerId() != null && row.score0() != null && row.score1() != null;
    }

    private static int priority(Candidate article, CompetitionController.Series series, LocalDate date) {
        if (series == null || article.date().isBefore(date.minusDays(1)) || article.date().isAfter(date.plusDays(3))) return 0;
        String title = article.title().toLowerCase(Locale.ROOT);
        int score = 3;
        if (title.contains(series.team0().toLowerCase(Locale.ROOT))) score += 2;
        if (title.contains(series.team1().toLowerCase(Locale.ROOT))) score += 2;
        if (title.matches(".*\\b(?:wins?|won|conquers?|claims?|champions?|grand final|mvp|defeats?)\\b.*")) score += 3;
        if (title.matches(".*\\b(?:preview|viewer|guide|upcoming|advance|books)\\b.*")) score -= 4;
        return score;
    }

    static boolean namesAwardWinner(String paragraph, String player) {
        String name = "(?<![\\p{L}\\p{N}_])" + Pattern.quote(player) + "(?![\\p{L}\\p{N}_])";
        String verb = "(?:named|crowned|awarded|voted|wins?|won|earns?|earned|receives?|received)";
        String title = "(?:the\\s+)?(?:(?:first ever|official|grand[- ]finals?|tournament|champions)\\s+){0,5}" + MVP;
        String direct = name + "(?:\\s*,[^.!?]{0,200},)?\\s+(?:(?:was|is)\\s+)?" + verb
                + "(?:\\s+\\([^)]{1,40}\\))?\\s+" + title;
        String reversed = MVP + "\\s+(?:(?:award|honors?)\\s+)?(?:was\\s+(?:(?:awarded|given)\\s+to\\s+)?|went\\s+to\\s+|:\\s*)" + name;
        // Also handle a paragraph whose opening subject is crowned in its closing clause.
        String closes = "^" + name + "[^.!?]{0,400}\\band\\s+was\\s+(?:named|crowned|awarded)\\s+" + title;
        return Pattern.compile(direct + "|" + reversed + "|" + closes, Pattern.CASE_INSENSITIVE).matcher(paragraph).find();
    }

    private CompletableFuture<String> fetch(String url, int maxBytes) {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5))
                .header("User-Agent", "KACO VCT Research").header("Accept", "text/html").GET().build();
        var body = new ByteArrayOutputStream();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArrayConsumer(chunk -> chunk.ifPresent(bytes -> {
            int size = Math.min(bytes.length, maxBytes - body.size());
            if (size > 0) body.write(bytes, 0, size);
        }))).orTimeout(6, TimeUnit.SECONDS)
                .thenApply(response -> response.statusCode() == 200 ? body.toString(StandardCharsets.UTF_8) : "")
                .exceptionally(error -> "");
    }

    static Article parse(Candidate candidate, String html) {
        int start = html.indexOf("class=\"article-body\"");
        int end = start < 0 ? -1 : html.indexOf("id=\"comments\"", start);
        if (end < 0) return null;
        String body = html.substring(start, end);
        // VLR embeds hover cards inside paragraphs. Strip their nested spans before extracting visible text.
        body = stripReferenceCards(body);
        var paragraphs = PARAGRAPH.matcher(body).results().map(result -> clean(result.group(1)))
                .filter(line -> !line.isBlank()).toList();
        return paragraphs.isEmpty() ? null : new Article(ORIGIN + candidate.path(), candidate.title(), candidate, paragraphs);
    }

    private static String stripReferenceCards(String body) {
        var tags = Pattern.compile("(?is)</?span\\b[^>]*>").matcher(body);
        int depth = 0;
        int start = 0;
        int from = 0;
        var result = new StringBuilder();
        while (tags.find()) {
            String tag = tags.group();
            if (depth == 0 && tag.contains("article-ref-card") && !tag.startsWith("</")) {
                start = tags.start();
                depth = 1;
            } else if (depth > 0) {
                depth += tag.startsWith("</") ? -1 : 1;
                if (depth == 0) {
                    result.append(body, from, start);
                    from = tags.end();
                }
            }
        }
        return result.append(body.substring(from)).toString();
    }

    private static String clean(String html) {
        return HtmlUtils.htmlUnescape(html.replaceAll("(?is)<!--.*?-->|<[^>]*>", " "))
                .replaceAll("[\\s\\u00a0]+", " ").strip();
    }

    record Candidate(String path, String title, LocalDate date) {}
    record Article(String url, String title, Candidate candidate, List<String> paragraphs) {
        List<String> excerpts() {
            return paragraphs.stream().filter(line -> AWARD.matcher(line).find()).limit(4).toList();
        }
        String summary() {
            String text = String.join("\n", paragraphs.stream().limit(3).toList());
            return text.substring(0, Math.min(1200, text.length()));
        }
    }
    record Player(long id, String name) {}
    record Award(Player player, Article article, String excerpt) {
        String label() {
            if (excerpt.matches("(?is).*(?:\\bfmvp\\b|grand[- ]finals?\\s+mvp|finals?\\s+mvp).*")) return "总决赛 MVP";
            return "赛事 MVP";
        }
    }
    record Research(boolean available, CompetitionController.Series finalMatch, List<Article> articles, Optional<Award> award) {}
}
