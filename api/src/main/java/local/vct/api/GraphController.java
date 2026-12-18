package local.vct.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/graph")
class GraphController {
    private static final Set<String> REGIONS = Set.of("Americas", "EMEA", "Pacific", "China", "International");
    private final CatalogController catalog;
    private final CompetitionController competition;
    private final PlayerController players;
    private final JdbcClient jdbc;

    GraphController(CatalogController catalog, CompetitionController competition, PlayerController players, JdbcClient jdbc) {
        this.catalog = catalog;
        this.competition = competition;
        this.players = players;
        this.jdbc = jdbc;
    }

    @GetMapping
    Network network(@RequestParam String type, @RequestParam String id,
            @RequestParam(required = false) Long eventId, @RequestParam(required = false) Integer season,
            @RequestParam(required = false) String region, @RequestParam(required = false) String matchId) {
        return switch (type) {
            case "season" -> seasonNetwork(numeric(id), region);
            case "region" -> regionNetwork(id, season);
            case "event" -> eventNetwork(numeric(id));
            case "team" -> teamNetwork(numeric(id), eventId, season);
            case "player" -> playerNetwork(numeric(id), eventId, season);
            case "match" -> matchNetwork(id);
            case "map" -> mapNetwork(id, matchId);
            default -> throw badRequest();
        };
    }

    private Network seasonNetwork(long year, String region) {
        if (year < 2024 || year > 2026 || (region != null && !REGIONS.contains(region))) {
            throw badRequest();
        }
        var root = seasonNode((int) year);
        var events = catalog.events((int) year, region, "");
        var relations = new ArrayList<Connection>();
        events.stream().map(CatalogController.Event::region).distinct().sorted()
                .forEach(code -> relations.add(new Connection("赛季赛区", regionNode(code, (int) year))));
        events.forEach(event -> relations.add(new Connection("举办赛事", eventNode(event))));
        return new Network(root, relations);
    }

    private Network regionNetwork(String region, Integer season) {
        if (!REGIONS.contains(region) || season == null || season < 2024 || season > 2026) throw badRequest();
        var relations = new ArrayList<Connection>();
        relations.add(new Connection("所属赛季", seasonNode(season)));
        catalog.events(season, region, "").forEach(event -> relations.add(new Connection("赛区赛事", eventNode(event))));
        return new Network(regionNode(region, season), relations);
    }

    private Network eventNetwork(long id) {
        var event = catalog.event(id);
        var teams = jdbc.sql("""
                SELECT t.team_id, t.team_name,
                       CASE WHEN COUNT(DISTINCT r.event_region) = 1 THEN MIN(r.event_region) END AS region
                FROM team_summary t
                LEFT JOIN team_summary s ON s.season = t.season AND s.team_id = t.team_id
                LEFT JOIN event_summary r ON r.event_id = s.event_id AND r.event_region <> 'International'
                WHERE t.event_id = :eventId
                GROUP BY t.team_id, t.team_name ORDER BY t.team_name, t.team_id
                """).param("eventId", id).query((row, index) -> new Node("team", String.valueOf(row.getLong(1)),
                    row.getString(2), row.getString(3), id, event.season(), null, null)).list();
        var relations = new ArrayList<Connection>();
        relations.add(new Connection("所属赛季", seasonNode(event.season())));
        relations.add(new Connection("所属赛区", regionNode(event.region(), event.season())));
        teams.forEach(team -> relations.add(new Connection("参赛战队", team)));
        competition.matches(id, null, null, null, null).stream().limit(12)
                .forEach(match -> relations.add(new Connection("最近系列赛", matchNode(match))));
        return new Network(eventNode(event), relations);
    }

    private Network teamNetwork(long id, Long eventId, Integer season) {
        Integer year = eventId == null ? season : Integer.valueOf(catalog.event(eventId).season());
        var team = competition.team(id, eventId, year);
        var events = eventNodes(year);
        var relations = new ArrayList<Connection>();
        team.history().forEach(event -> relations.add(new Connection("参加赛事",
                eventNode(events.get(event.eventId())))));
        team.roster().stream().limit(16).forEach(player -> relations.add(new Connection("出场选手",
                new Node("player", String.valueOf(player.id()), player.name(), null, eventId, year, null, player.maps() + " 张地图"))));
        return new Network(new Node("team", String.valueOf(id), team.name(), null, eventId, year, null, null), relations);
    }

    private Network playerNetwork(long id, Long eventId, Integer season) {
        var player = players.profile(id);
        Integer year = eventId == null ? season : Integer.valueOf(catalog.event(eventId).season());
        var events = eventNodes(year);
        var relations = new ArrayList<Connection>();
        var appearances = player.events().stream()
                .filter(item -> (year == null || item.season() == year) && (eventId == null || item.eventId() == eventId))
                .toList();
        appearances.forEach(event -> relations.add(new Connection("参加赛事",
                eventNode(events.get(event.eventId()), event.maps() + " 张地图"))));
        var teams = jdbc.sql("""
                SELECT p.team_id, MAX(t.team_name) AS name, COUNT(*) AS maps
                FROM player_map_detail p JOIN team_summary t ON t.event_id = p.event_id AND t.season = p.season AND t.team_id = p.team_id
                WHERE p.player_id = :playerId AND (:eventId IS NULL OR p.event_id = :eventId)
                  AND (:season IS NULL OR p.season = :season)
                GROUP BY p.team_id ORDER BY maps DESC, p.team_id
                """).param("playerId", id).param("eventId", eventId).param("season", year)
                .query((row, index) -> new Node("team", String.valueOf(row.getLong(1)), row.getString(2), null,
                    eventId, year, null, row.getLong(3) + " 张地图")).list();
        teams.forEach(team -> relations.add(new Connection("代表战队", team)));
        competition.matches(eventId, year, null, null, id).stream().limit(12)
                .forEach(match -> relations.add(new Connection("最近系列赛", matchNode(match))));
        var regions = appearances.stream().flatMap(item -> item.regions().stream()).distinct().toList();
        return new Network(new Node("player", String.valueOf(id), player.name(),
                regions.size() == 1 ? regions.get(0) : null, eventId, year, null, null), relations);
    }

    private java.util.Map<Long, CatalogController.Event> eventNodes(Integer season) {
        var events = new java.util.HashMap<Long, CatalogController.Event>();
        catalog.events(season, null, "").forEach(event -> events.put(event.id(), event));
        return events;
    }

    private Network matchNetwork(String id) {
        var match = competition.match(id);
        var relations = new ArrayList<Connection>();
        relations.add(new Connection("所属赛事", eventNode(catalog.event(match.series().eventId()))));
        relations.add(new Connection("对阵战队", teamNode(match.series().team0Id(), match.series().team0(), match.series())));
        relations.add(new Connection("对阵战队", teamNode(match.series().team1Id(), match.series().team1(), match.series())));
        match.maps().forEach(game -> relations.add(new Connection("比赛地图", gameNode(game, match.series()))));
        return new Network(matchNode(match.series()), relations);
    }

    private Network mapNetwork(String id, String matchId) {
        if (matchId == null) throw badRequest();
        var match = competition.match(matchId);
        var game = match.maps().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Map not found"));
        var relations = new ArrayList<Connection>();
        relations.add(new Connection("所属系列赛", matchNode(match.series())));
        game.players().forEach(player -> relations.add(new Connection("该图出场",
                new Node("player", String.valueOf(player.id()), player.name(), null, match.series().eventId(),
                        match.series().season(), null, player.agent()))));
        return new Network(gameNode(game, match.series()), relations);
    }

    private static long numeric(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw badRequest();
        }
    }

    private static ResponseStatusException badRequest() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid graph node");
    }

    private static Node eventNode(CatalogController.Event event) {
        return eventNode(event, event.matches() + " 场系列赛 · " + event.maps() + " 张地图");
    }

    private static Node eventNode(CatalogController.Event event, String summary) {
        return new Node("event", String.valueOf(event.id()), event.displayName(), event.region(), event.id(),
                event.season(), null, summary);
    }

    private static Node seasonNode(int season) {
        return new Node("season", String.valueOf(season), season + " 赛季", null, null, season, null, null);
    }

    private static Node regionNode(String region, int season) {
        String name = switch (region) {
            case "Americas" -> "美洲赛区";
            case "EMEA" -> "EMEA 赛区";
            case "Pacific" -> "太平洋赛区";
            case "China" -> "CN 赛区";
            default -> "国际赛事";
        };
        return new Node("region", region, name, region, null, season, null, season + " 赛季");
    }

    private static Node teamNode(long id, String name, CompetitionController.Series match) {
        return new Node("team", String.valueOf(id), name, null, match.eventId(), match.season(), null, null);
    }

    private static Node matchNode(CompetitionController.Series match) {
        return new Node("match", match.id(), match.team0() + " vs " + match.team1(), null, match.eventId(), match.season(), null,
                match.score0() + " : " + match.score1());
    }

    private static Node gameNode(CompetitionController.Game game, CompetitionController.Series match) {
        return new Node("map", game.id(), game.mapName(), null, match.eventId(), match.season(), match.id(),
                game.score0() + " : " + game.score1());
    }

    record Node(String type, String id, String name, String region, Long eventId, Integer season, String matchId, String summary) {}
    record Connection(String relation, Node node) {}
    record Network(Node root, List<Connection> relations) {}
}
