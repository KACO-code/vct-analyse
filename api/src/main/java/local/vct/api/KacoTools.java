package local.vct.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
class KacoTools {
    private static final Map<String, String> REGIONS = Map.of("美洲", "Americas", "cn", "China", "中国", "China",
            "太平洋", "Pacific", "欧洲", "EMEA", "国际赛", "International");
    private static final Map<String, String> MAPS = Map.ofEntries(
            Map.entry("幽邃地窟","Abyss"), Map.entry("亚海悬城","Ascent"), Map.entry("源工重镇","Bind"),
            Map.entry("微风岛屿","Breeze"), Map.entry("盐海矿镇","Corrode"), Map.entry("裂变峡谷","Fracture"),
            Map.entry("隐世修所","Haven"), Map.entry("森寒冬港","Icebox"), Map.entry("莲华古城","Lotus"),
            Map.entry("深海明珠","Pearl"), Map.entry("霓虹町","Split"), Map.entry("日落之城","Sunset"));
    private static final List<Tool> TOOLS = List.of(
            new Tool("find_events", "Search snapshot events by short name/city, season and region. Examples of query: 曼谷, Champions, EMEA Stage 2. Omit query to list. Use before querying a newly named event.",
                    Map.of("query", string(), "season", integer(), "region", string()), List.of()),
            new Tool("find_entities", "Resolve player nicknames and team names/acronyms to IDs. Supply multiple names in one call. Use event_id to restrict to participants.",
                    Map.of("names", strings(), "event_id", integer()), List.of("names")),
            new Tool("player_profile", "Verify who a player is, their team at a given event, and their event appearances. Use find_entities to obtain the ID. Optional event_id focuses the profile on that event.",
                    Map.of("player_id", integer(), "event_id", integer()), List.of("player_id")),
            new Tool("player_stats", "Compare or rank players within one event. Supply player IDs or names (Chinese aliases supported). Leave both empty for highest-ranked players, optionally choose metric and minimum maps. Returns sample sizes, event team names/IDs and raw values. Optional map filters stats to one map.",
                    Map.of("event_id", integer(), "player_ids", integers(), "names", strings(), "map", string(),
                            "rank_by", Map.of("type", "string", "enum", List.of("acs", "adr", "kast", "rating", "kd", "kills")),
                            "min_maps", integer(), "limit", integer()), List.of("event_id")),
            new Tool("find_matches", "Find completed series in an event. Filter by BOTH player IDs to get direct player head-to-head (opposing teams), or by both team IDs. grand_final=true identifies the grand final. Results include scores and IDs. Use match_maps for lineups and map evidence.",
                    Map.of("event_id", integer(), "player_ids", integers(), "team_ids", integers(),
                            "grand_final", Map.of("type", "boolean"), "limit", integer()), List.of("event_id")),
            new Tool("match_maps", "Read map scores and player lines from up to six series in one call. Filter by player IDs if comparing their best maps. Also use to verify the winning lineup. Player ACS/ADR/KAST may be null.",
                    Map.of("match_ids", strings(), "player_ids", integers()), List.of("match_ids")),
            new Tool("agent_usage", "Rank agent picks and calculate pick rate from complete team-map samples. Supports event or season, and optional map, agent (English key), patch. With a specific agent it returns individual match/map evidence.",
                    Map.of("event_id", integer(), "season", integer(), "map", string(), "agent", string(), "patch", string()), List.of()),
            new Tool("search_web", "Search public webpages and news in Chinese or English. Use for information outside the snapshot, recent facts, or source requests. Use concise independent keywords and rewrite the query if results are weak. Results are headlines or snippets, not full articles.",
                    Map.of("query", string(), "scope", Map.of("type", "string", "enum", List.of("all", "news", "web"))), List.of("query")),
            new Tool("search_official_news", "Read articles from Riot's official VALORANT news index. Supply short English terms. Use search_web first for historical coverage beyond this index.",
                    Map.of("query", string()), List.of("query")),
            new Tool("event_report", "Read VLR.gg editorial reports for a snapshot event. Use this before general web search for VCT award and match-report questions. A verified event MVP does not establish a separate finals-only award.",
                    Map.of("event_id", integer()), List.of("event_id"))
    );
    private final CatalogController catalog;
    private final PlayerController players;
    private final CompetitionController competition;
    private final AgentController agents;
    private final KacoOfficialNews news;
    private final KacoWebSearch web;
    private final KacoCompetitionNews competitionNews;

    KacoTools(CatalogController catalog, PlayerController players, CompetitionController competition,
              AgentController agents, KacoOfficialNews news, KacoWebSearch web,
              KacoCompetitionNews competitionNews) {
        this.catalog = catalog;
        this.players = players;
        this.competition = competition;
        this.agents = agents;
        this.news = news;
        this.web = web;
        this.competitionNews = competitionNews;
    }

    List<Map<String, ?>> definitions() {
        return TOOLS.stream().map(Tool::definition).toList();
    }

    boolean recognizes(String name) {
        return TOOLS.stream().anyMatch(tool -> tool.name().equals(name));
    }

    Object execute(String name, JsonNode args, Evidence evidence) {
        return switch (name) {
            case "find_events" -> events(args, evidence);
            case "find_entities" -> entities(args, evidence);
            case "player_profile" -> profile(args, evidence);
            case "player_stats" -> stats(args, evidence);
            case "find_matches" -> matches(args, evidence);
            case "match_maps" -> maps(args, evidence);
            case "agent_usage" -> usage(args, evidence);
            case "search_official_news" -> officialNews(args, evidence);
            case "search_web" -> webSearch(args, evidence);
            case "event_report" -> eventReport(args, evidence);
            default -> throw new IllegalArgumentException("Unknown tool");
        };
    }

    private Object events(JsonNode args, Evidence evidence) {
        var season = season(args);
        String region = text(args, "region");
        if (region != null) {
            String value = region;
            region = REGIONS.getOrDefault(fold(value), List.of("Americas", "EMEA", "Pacific", "China", "International")
                    .stream().filter(item -> item.equalsIgnoreCase(value)).findFirst().orElse(value));
        }
        String query = text(args, "query");
        var tokens = query == null ? List.<String>of() : Arrays.stream(query.strip().split("\\s+"))
                .map(KacoTools::fold).filter(token -> !token.isBlank()).toList();
        var found = catalog.events(season, region, "").stream().filter(event -> {
            String haystack = fold(event.name() + event.displayName());
            return tokens.stream().allMatch(haystack::contains);
        }).toList();
        var page = found.stream().limit(16).toList();
        page.forEach(evidence::eventCandidate);
        return Map.of("total", found.size(), "events", page);
    }

    private Object entities(JsonNode args, Evidence evidence) {
        Long eventId = id(args, "event_id");
        if (eventId != null) evidence.use(catalog.event(eventId));
        List<String> names = names(args, "names", 6);
        if (names.isEmpty()) throw new IllegalArgumentException("Supply at least one name");
        var teams = competition.teams(eventId, null);
        var results = new ArrayList<Map<String, ?>>();
        for (String name : names) {
            var playerMatches = KacoPlayerNames.search(players, eventId, name).stream().limit(5).toList();
            var teamMatches = teams.stream().filter(team -> fold(team.name()).contains(fold(name))
                    || acronym(team.name()).equalsIgnoreCase(name)).limit(5).toList();
            results.add(Map.of("query", name, "players", playerMatches, "teams", teamMatches));
            playerMatches.forEach(player -> evidence.add("player", Long.toString(player.id()), player.name(), eventId, null, null));
            teamMatches.forEach(team -> evidence.add("team", Long.toString(team.id()), team.name(), eventId, null, null));
        }
        return results;
    }

    private Object profile(JsonNode args, Evidence evidence) {
        var player = players.profile(requiredId(args, "player_id"));
        Long eventId = id(args, "event_id");
        if (eventId != null) evidence.use(catalog.event(eventId));
        var appearances = player.events().stream()
                .filter(row -> eventId == null || row.eventId() == eventId).limit(8).toList();
        evidence.add("player", Long.toString(player.id()), player.name(),
                appearances.isEmpty() ? null : eventId, null, null);
        return Map.of("id", player.id(), "name", player.name(), "appearances", appearances,
                "total_events", player.events().size());
    }

    private Object stats(JsonNode args, Evidence evidence) {
        long eventId = requiredId(args, "event_id");
        var event = catalog.event(eventId);
        evidence.use(event);
        var mapName = mapName(args);
        var playersInScope = players.compare(eventId, mapName);
        var ids = ids(args, "player_ids", 8);
        var names = names(args, "names", 8).stream().map(KacoPlayerNames::canonical).distinct().toList();
        String rankBy = Objects.requireNonNullElse(text(args, "rank_by"), "acs");
        int minimum = number(args, "min_maps", 1, 1, 100);
        int limit = number(args, "limit", 8, 1, 12);
        boolean specific = !ids.isEmpty() || !names.isEmpty();
        var selected = playersInScope.stream().filter(p -> specific
                ? ids.contains(p.id()) || names.contains(KacoPlayerNames.canonical(p.name()))
                : p.maps() >= minimum && metric(p, rankBy) != null)
                .sorted(Comparator.comparing((PlayerController.Performance p) -> metric(p, rankBy),
                        Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(PlayerController.Performance::name))
                .limit(limit).toList();
        var teams = competition.teams(eventId, null);
        var rows = selected.stream().map(player -> {
            evidence.add("player", Long.toString(player.id()), player.name(), eventId, null, null);
            var teamNames = player.teams() == null ? List.<String>of() : List.of(player.teams().split(" / "));
            var memberships = teams.stream().filter(team -> teamNames.contains(team.name()))
                    .map(team -> {
                        evidence.add("team", Long.toString(team.id()), team.name(), eventId, null, null);
                        return Map.of("id", team.id(), "name", team.name());
                    }).toList();
            var row = new LinkedHashMap<String, Object>();
            row.put("player", player);
            row.put("kd", metric(player, "kd"));
            row.put("teams", memberships);
            return row;
        }).toList();
        var result = new LinkedHashMap<String, Object>();
        result.put("event", event);
        result.put("map", mapName);
        result.put("eligible_players", playersInScope.size());
        result.put("rank_by", rankBy);
        result.put("stats", rows);
        if (specific && selected.size() < names.size() + ids.size()) {
            result.put("note", "Requested names or IDs without a matching row in scope have no stats here.");
        }
        return result;
    }

    private Object matches(JsonNode args, Evidence evidence) {
        long eventId = requiredId(args, "event_id");
        var event = catalog.event(eventId);
        evidence.use(event);
        var teams = ids(args, "team_ids", 2);
        var playerIds = ids(args, "player_ids", 2);
        boolean grandFinal = args.path("grand_final").asBoolean(false);
        var found = competition.matches(eventId, null, teams.isEmpty() ? null : teams.get(0), null,
                playerIds.isEmpty() ? null : playerIds.get(0)).stream()
                .filter(row -> !grandFinal || grandFinal(row))
                .filter(row -> teams.size() < 2 || row.team0Id() == teams.get(1) || row.team1Id() == teams.get(1)).toList();
        if (playerIds.size() == 2) {
            var second = competition.matches(eventId, null, null, null, playerIds.get(1)).stream()
                    .map(CompetitionController.Series::id).collect(Collectors.toSet());
            found = found.stream().filter(row -> second.contains(row.id()))
                    .filter(row -> competition.match(row.id()).maps().stream().anyMatch(game -> opposing(game, playerIds))).toList();
        }
        int limit = number(args, "limit", 10, 1, 20);
        var page = found.stream().limit(limit).toList();
        page.forEach(row -> matchEvidence(row, evidence));
        return Map.of("event", event, "total", found.size(), "matches", page);
    }

    private static boolean opposing(CompetitionController.Game game, List<Long> playerIds) {
        var onMap = game.players().stream().filter(p -> playerIds.contains(p.id())).toList();
        return onMap.size() == 2 && onMap.get(0).teamId() != onMap.get(1).teamId();
    }

    private Object maps(JsonNode args, Evidence evidence) {
        var matches = names(args, "match_ids", 6);
        var playerIds = ids(args, "player_ids", 8);
        if (matches.isEmpty()) throw new IllegalArgumentException("Supply match IDs");
        var result = new ArrayList<Map<String, ?>>();
        for (String matchId : matches) {
            if (!matchId.matches("[0-9]{1,18}")) throw new IllegalArgumentException("Invalid match ID");
            var detail = competition.match(matchId);
            var series = detail.series();
            evidence.use(catalog.event(series.eventId()));
            matchEvidence(series, evidence);
            var games = new ArrayList<Map<String, ?>>();
            for (var game : detail.maps()) {
                var rows = game.players().stream().filter(p -> playerIds.isEmpty() || playerIds.contains(p.id())).toList();
                rows.forEach(p -> evidence.add("player", Long.toString(p.id()), p.name(), series.eventId(), null, null));
                String source = evidence.add("match", series.id(), game.mapName() + " · " + series.team0() + " vs " + series.team1(),
                        series.eventId(), game.id(), null);
                var gameData = new LinkedHashMap<String, Object>();
                gameData.put("map", game.mapName());
                gameData.put("game_id", game.id());
                gameData.put("score0", game.score0());
                gameData.put("score1", game.score1());
                gameData.put("rounds", game.rounds());
                gameData.put("players", rows);
                gameData.put("source_id", source);
                games.add(gameData);
            }
            result.add(Map.of("series", series, "maps", games));
        }
        return result;
    }

    private Object usage(JsonNode args, Evidence evidence) {
        Long eventId = id(args, "event_id");
        Integer season = season(args);
        if (eventId == null && season == null) throw new IllegalArgumentException("Supply an event or season");
        if (eventId != null) evidence.use(catalog.event(eventId));
        String map = mapName(args);
        String agent = text(args, "agent");
        String patch = text(args, "patch");
        if (patch != null && patch.matches("[0-9.]+")) patch = "Patch " + patch;
        var usage = agents.usage(season, eventId, patch);
        var samples = usage.maps().stream().filter(row -> map == null || map.equalsIgnoreCase(row.mapName())).toList();
        long sampleCount = samples.stream().mapToLong(AgentController.MapSample::samples).sum();
        Set<String> availableMaps = samples.stream().map(AgentController.MapSample::mapName).collect(Collectors.toSet());
        var totals = usage.picks().stream().filter(row -> availableMaps.contains(row.mapName()))
                .collect(Collectors.groupingBy(AgentController.Pick::agent, Collectors.summingLong(AgentController.Pick::picks)));
        var ranking = totals.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey())).limit(10)
                .map(row -> pick(row.getKey(), row.getValue(), sampleCount)).toList();
        var result = new LinkedHashMap<String, Object>();
        result.put("complete_team_map_samples", sampleCount);
        result.put("map_samples", samples);
        result.put("top_picks", ranking);
        result.put("available_patches", usage.patches());
        if (agent != null) {
            String key = agent.toLowerCase(Locale.ROOT);
            if (!key.matches("[a-z0-9_-]{1,30}")) throw new IllegalArgumentException("Use the English agent key");
            result.put("requested_agent", pick(key, totals.getOrDefault(key, 0L), sampleCount));
            var games = agents.evidence(season, eventId, map, patch, key, 1).games().stream().limit(4).toList();
            games.forEach(row -> evidence.add("match", row.matchId(), row.mapName() + " · " + row.team0() + " vs " + row.team1(),
                    row.eventId(), row.gameId(), null));
            result.put("evidence_games", games);
        }
        return result;
    }

    private Object webSearch(JsonNode args, Evidence evidence) {
        String query = text(args, "query");
        if (query == null) throw new IllegalArgumentException("Supply search terms");
        String scope = Objects.requireNonNullElse(text(args, "scope"), "all");
        if (!List.of("all", "news", "web").contains(scope)) throw new IllegalArgumentException("Invalid search scope");
        var found = web.search(query, scope);
        return Map.of("status", found.status(), "results", found.results().stream().map(result -> {
            String source = evidence.addWeb(result.url(), result.publisher() + " · " + result.title());
            return Map.of("source_id", source, "publisher", result.publisher(), "title", result.title(),
                    "snippet", result.snippet(), "evidence_type", result.evidenceType());
        }).toList());
    }

    private Object eventReport(JsonNode args, Evidence evidence) {
        var event = catalog.event(requiredId(args, "event_id"));
        evidence.use(event);
        var research = competitionNews.research(event);
        if (research.finalMatch() != null) matchEvidence(research.finalMatch(), evidence);
        var reports = research.articles().stream().map(article -> {
            String source = evidence.addWeb(article.url(), article.title());
            return Map.of("source_id", source, "title", article.title(), "date", article.candidate().date().toString(),
                    "award_excerpts", article.excerpts(), "excerpt", article.summary());
        }).toList();
        var result = new LinkedHashMap<String, Object>();
        result.put("event", event);
        result.put("grand_final", research.finalMatch());
        research.award().ifPresent(award -> {
            String player = evidence.add("player", Long.toString(award.player().id()), award.player().name(),
                    event.id(), null, null);
            String source = evidence.addWeb(award.article().url(), award.article().title());
            result.put("verified_award", Map.of("player", award.player().name(), "player_link", player,
                    "source_id", source, "excerpt", award.excerpt(), "award_label", award.label()));
        });
        result.put("search_available", research.available());
        result.put("reports", reports);
        return result;
    }

    private Object officialNews(JsonNode args, Evidence evidence) {
        String query = text(args, "query");
        if (query == null) throw new IllegalArgumentException("Supply search terms");
        var found = news.search(query);
        return Map.of("status", found.status(), "articles", found.articles().stream().map(article -> {
            String sourceId = evidence.addWeb(article.url(), article.title());
            return Map.of("source_id", sourceId, "url", article.url(), "title", article.title(), "text", article.text());
        }).toList());
    }

    private static Map<String, Object> pick(String key, long chosen, long samples) {
        var row = new LinkedHashMap<String, Object>();
        row.put("agent", key);
        row.put("picks", chosen);
        row.put("pick_rate_pct", samples == 0 ? null : Math.round(1000.0 * chosen / samples) / 10.0);
        return row;
    }

    private static void matchEvidence(CompetitionController.Series row, Evidence evidence) {
        evidence.add("match", row.id(), row.team0() + " " + row.score0() + ":" + row.score1() + " " + row.team1(),
                row.eventId(), null, null);
        evidence.add("team", Long.toString(row.team0Id()), row.team0(), row.eventId(), null, null);
        evidence.add("team", Long.toString(row.team1Id()), row.team1(), row.eventId(), null, null);
    }

    private static boolean grandFinal(CompetitionController.Series row) {
        return KacoCompetitionNews.isGrandFinal(row);
    }

    private static Double metric(PlayerController.Performance p, String key) {
        return switch (key) {
            case "rating" -> p.rating().value();
            case "adr" -> p.adr().value();
            case "kast" -> p.kast().value();
            case "kd" -> p.deaths() == 0 ? null : (double) p.kills() / p.deaths();
            case "kills" -> (double) p.kills();
            default -> p.acs().value();
        };
    }

    private static String acronym(String value) {
        return Arrays.stream(value.replaceAll("([a-z])([A-Z])", "$1 $2").split("[^\\p{L}\\d]+"))
                .filter(part -> !part.isBlank()).map(part -> part.substring(0, 1)).collect(Collectors.joining());
    }

    private static String fold(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[\\s:：._-]", "");
    }

    private static String text(JsonNode data, String key) {
        var field = data.path(key);
        if (field.isNull() || field.isMissingNode()) return null;
        if (!field.isTextual() || field.asText().length() > 160) throw new IllegalArgumentException("Invalid " + key);
        return field.asText().isBlank() ? null : field.asText().strip();
    }

    private static String mapName(JsonNode data) {
        String name = text(data, "map");
        return name == null ? null : MAPS.getOrDefault(name, name);
    }

    private static Integer season(JsonNode data) {
        Long value = id(data, "season");
        if (value == null) return null;
        if (value < 2000 || value > 2100) throw new IllegalArgumentException("Invalid season");
        return value.intValue();
    }

    private static long requiredId(JsonNode data, String key) {
        Long value = id(data, key);
        if (value == null) throw new IllegalArgumentException("Missing " + key);
        return value;
    }

    private static int number(JsonNode data, String key, int defaultValue, int min, int max) {
        Long value = id(data, key);
        if (value == null) return defaultValue;
        if (value < min || value > max) throw new IllegalArgumentException(key + " out of range");
        return value.intValue();
    }

    private static Long id(JsonNode data, String key) {
        var node = data.path(key);
        return node.isMissingNode() || node.isNull() ? null : positiveId(node);
    }

    private static long positiveId(JsonNode node) {
        if (node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0) return node.longValue();
        if (node.isTextual() && node.asText().matches("[1-9][0-9]{0,17}")) return Long.parseLong(node.asText());
        throw new IllegalArgumentException("Expected a positive integer");
    }

    private static List<Long> ids(JsonNode data, String key, int max) {
        var array = array(data, key, max);
        var result = new ArrayList<Long>();
        array.forEach(node -> result.add(positiveId(node)));
        return result.stream().distinct().toList();
    }

    private static List<String> names(JsonNode data, String key, int max) {
        var array = array(data, key, max);
        var result = new ArrayList<String>();
        array.forEach(node -> {
            if ((!node.isTextual() && !node.isIntegralNumber()) || node.asText().isBlank() || node.asText().length() > 80) {
                throw new IllegalArgumentException("Invalid item in " + key);
            }
            result.add(node.asText().strip());
        });
        return result.stream().distinct().toList();
    }

    private static JsonNode array(JsonNode data, String key, int max) {
        var node = data.path(key);
        if (!node.isMissingNode() && !node.isNull() && (!node.isArray() || node.size() > max)) {
            throw new IllegalArgumentException("Invalid array " + key + " (max " + max + " items)");
        }
        return node;
    }

    private static Map<String, Object> string() { return Map.of("type", "string"); }
    private static Map<String, Object> integer() { return Map.of("type", "integer"); }
    private static Map<String, Object> strings() { return Map.of("type", "array", "items", string()); }
    private static Map<String, Object> integers() { return Map.of("type", "array", "items", integer()); }

    private record Tool(String name, String description, Map<String, ?> properties, List<String> required) {
        Map<String, ?> definition() {
            return Map.of("type", "function", "function", Map.of("name", name, "description", description,
                    "parameters", Map.of("type", "object", "properties", properties, "required", required,
                            "additionalProperties", false)));
        }
    }

    static class Evidence {
        final Map<String, KacoController.Link> links = new LinkedHashMap<>();
        final Map<Long, KacoController.EventOption> candidates = new LinkedHashMap<>();
        final Map<Long, KacoController.EventOption> usedEvents = new LinkedHashMap<>();
        private final Map<String, String> webSources = new LinkedHashMap<>();

        String addWeb(String url, String title) {
            return webSources.computeIfAbsent(url, key ->
                    add("web", Integer.toString(webSources.size() + 1), title, null, null, key));
        }

        void eventCandidate(CatalogController.Event event) {
            candidates.put(event.id(), option(event));
        }

        void use(CatalogController.Event event) {
            usedEvents.put(event.id(), option(event));
            add("event", Long.toString(event.id()), event.displayName(), event.id(), null, null);
        }

        String add(String type, String id, String label, Long eventId, String gameId, String url) {
            String source = type + ":" + id + (gameId == null ? "" : ":" + gameId);
            var link = new KacoController.Link(type, id, label, eventId, gameId, url);
            links.merge(source, link, (previous, next) ->
                    previous.eventId() == null && next.eventId() != null ? next : previous);
            return source;
        }

        List<KacoController.Link> preferredLinks() {
            return links.values().stream()
                    .sorted(Comparator.comparing(link -> link.gameId() != null || link.url() != null ? 0 : 1))
                    .limit(10).toList();
        }

        private static KacoController.EventOption option(CatalogController.Event event) {
            return new KacoController.EventOption(event.id(), event.displayName());
        }
    }
}
