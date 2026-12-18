package local.vct.api;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/players")
class PlayerController {
    private static final Set<String> REGIONS = Set.of("Americas", "EMEA", "Pacific", "China");
    private static final String TEAM_REGIONS = """
            WITH team_regions AS (
                SELECT t.season, t.team_id, MIN(e.event_region) AS region
                FROM team_summary t JOIN event_summary e ON e.event_id = t.event_id
                WHERE e.event_region IN ('Americas', 'EMEA', 'Pacific', 'China')
                GROUP BY t.season, t.team_id HAVING COUNT(DISTINCT e.event_region) = 1
            )
            """;
    private final JdbcClient jdbc;

    PlayerController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    PlayerPage players(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) String region, @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "1") int page) {
        q = q.strip();
        if (page < 1 || q.length() > 100 || (region != null && !REGIONS.contains(region))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid player filters");
        }
        String filtered = """
                FROM player_map_detail p LEFT JOIN team_regions r ON r.season = p.season AND r.team_id = p.team_id
                WHERE (:season IS NULL OR p.season = :season) AND (:eventId IS NULL OR p.event_id = :eventId)
                  AND (:region IS NULL OR r.region = :region)
                  AND p.player_name IS NOT NULL AND p.player_name <> ''
                  AND LOCATE(LOWER(:q), LOWER(p.player_name)) > 0
                """;
        long total = bindCatalog(jdbc.sql(TEAM_REGIONS + "SELECT COUNT(DISTINCT p.player_id) " + filtered),
                season, eventId, region, q).query(Long.class).single();
        int pageSize = 24;
        List<Player> players = bindCatalog(jdbc.sql(TEAM_REGIONS + """
                SELECT p.player_id, MIN(p.player_name), COUNT(*) AS maps, COUNT(DISTINCT p.event_id),
                       GROUP_CONCAT(DISTINCT r.region ORDER BY r.region) AS regions
                """ + filtered + """
                GROUP BY p.player_id ORDER BY maps DESC, p.player_id LIMIT :limit OFFSET :offset
                """), season, eventId, region, q).param("limit", pageSize).param("offset", ((long) page - 1) * pageSize)
                .query((row, index) -> new Player(row.getLong(1), row.getString(2), row.getLong(3), row.getLong(4), values(row.getString(5))))
                .list();
        return new PlayerPage(players, total, page, pageSize);
    }

    @GetMapping("/{playerId}")
    Profile profile(@PathVariable long playerId) {
        String name = jdbc.sql("SELECT MIN(player_name) FROM player_map_detail WHERE player_id = :playerId")
                .param("playerId", playerId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Player not found"));
        List<Appearance> events = jdbc.sql(TEAM_REGIONS + """
                SELECT e.event_id, e.season, e.event_name, e.event_region, COUNT(*) AS maps,
                       GROUP_CONCAT(DISTINCT r.region ORDER BY r.region) AS regions,
                       GROUP_CONCAT(DISTINCT t.team_name ORDER BY t.team_name SEPARATOR ' / ') AS teams
                FROM player_map_detail p JOIN event_summary e ON e.event_id = p.event_id
                LEFT JOIN team_summary t ON t.season = p.season AND t.event_id = p.event_id AND t.team_id = p.team_id
                LEFT JOIN team_regions r ON r.season = p.season AND r.team_id = p.team_id
                WHERE p.player_id = :playerId
                GROUP BY e.event_id, e.season, e.event_name, e.event_region, e.first_match_utc
                ORDER BY e.season DESC, e.first_match_utc DESC, e.event_id DESC
                """).param("playerId", playerId).query((row, index) -> new Appearance(row.getLong("event_id"),
                    row.getInt("season"), EventNames.displayName(row.getString("event_name"), row.getInt("season"),
                        row.getString("event_region")), row.getLong("maps"), values(row.getString("regions")), row.getString("teams"))).list();
        List<AgentUse> agents = jdbc.sql("""
                SELECT event_id, agent_key, COUNT(*) AS maps
                FROM player_map_detail WHERE player_id = :playerId AND agent_key IS NOT NULL
                GROUP BY event_id, agent_key ORDER BY maps DESC, agent_key
                """).param("playerId", playerId).query((row, index) -> new AgentUse(row.getLong(1), row.getString(2), row.getLong(3))).list();
        return new Profile(playerId, name, events, agents);
    }

    @GetMapping("/compare")
    List<Performance> compare(@RequestParam long eventId, @RequestParam(required = false) String mapName) {
        return jdbc.sql(TEAM_REGIONS + """
                SELECT p.player_id, MIN(p.player_name) AS name, SUM(p.maps_played) AS maps, SUM(p.played_rounds) AS rounds,
                       SUM(p.kills) AS kills, SUM(p.deaths) AS deaths, SUM(p.assists) AS assists,
                       SUM(p.rating_weighted) / NULLIF(SUM(p.rating_rounds), 0) AS rating,
                       SUM(p.acs_weighted) / NULLIF(SUM(p.acs_rounds), 0) AS acs,
                       SUM(p.adr_weighted) / NULLIF(SUM(p.adr_rounds), 0) AS adr,
                       SUM(p.kast_weighted) / NULLIF(SUM(p.kast_rounds), 0) AS kast,
                       SUM(p.rating_rounds) AS rating_rounds, SUM(p.acs_rounds) AS acs_rounds,
                       SUM(p.adr_rounds) AS adr_rounds, SUM(p.kast_rounds) AS kast_rounds,
                       GROUP_CONCAT(DISTINCT r.region ORDER BY r.region) AS regions,
                       GROUP_CONCAT(DISTINCT t.team_name ORDER BY t.team_name SEPARATOR ' / ') AS teams
                FROM player_summary p
                LEFT JOIN team_summary t ON t.season = p.season AND t.event_id = p.event_id AND t.team_id = p.team_id
                LEFT JOIN team_regions r ON r.season = p.season AND r.team_id = p.team_id
                WHERE p.event_id = :eventId AND (:mapName IS NULL OR p.map_name = :mapName)
                GROUP BY p.player_id ORDER BY name, p.player_id
                """).param("eventId", eventId).param("mapName", mapName).query((row, index) -> new Performance(
                    row.getLong("player_id"), row.getString("name"), values(row.getString("regions")), row.getString("teams"),
                    row.getLong("maps"), row.getLong("rounds"), row.getLong("kills"), row.getLong("deaths"), row.getLong("assists"),
                    metric(row, "rating"), metric(row, "acs"), metric(row, "adr"), metric(row, "kast"))).list();
    }

    private static JdbcClient.StatementSpec bindCatalog(JdbcClient.StatementSpec stmt,
            Integer season, Long eventId, String region, String q) {
        return stmt.param("season", season).param("eventId", eventId).param("region", region).param("q", q);
    }

    private static List<String> values(String value) {
        return value == null ? List.of() : List.of(value.split(","));
    }

    private static Metric metric(ResultSet row, String key) throws SQLException {
        return new Metric(row.getObject(key, Double.class), row.getLong(key + "_rounds"));
    }

    record Player(long id, String name, long maps, long events, List<String> regions) {}
    record PlayerPage(List<Player> items, long total, int page, int pageSize) {}
    record Appearance(long eventId, int season, String eventName, long maps, List<String> regions, String teams) {}
    record AgentUse(long eventId, String agent, long maps) {}
    record Profile(long id, String name, List<Appearance> events, List<AgentUse> agents) {}
    record Metric(Double value, long rounds) {}
    record Performance(long id, String name, List<String> regions, String teams, long maps, long rounds,
                       long kills, long deaths, long assists, Metric rating, Metric acs, Metric adr, Metric kast) {}
}
