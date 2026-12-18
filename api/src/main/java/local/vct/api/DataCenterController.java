package local.vct.api;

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
@RequestMapping("/api/data-center")
class DataCenterController {
    private static final Set<String> REGIONS = Set.of("Americas", "EMEA", "Pacific", "China", "International");
    private static final String SCOPE = """
            WITH scoped AS (
                SELECT event_id FROM event_summary
                WHERE (:season IS NULL OR season = :season)
                  AND (:region IS NULL OR event_region = :region)
                  AND (:eventId IS NULL OR event_id = :eventId)
            )
            """;
    // The snapshot stores ISO UTC strings. Use a fixed UTC+08:00 offset for Beijing time.
    private static final String LOCAL_START = "DATE_ADD(STR_TO_DATE(LEFT(m.utc_timestamp, 19), '%Y-%m-%dT%H:%i:%s'), INTERVAL 8 HOUR)";
    private final JdbcClient jdbc;
    private final CatalogController catalog;

    DataCenterController(JdbcClient jdbc, CatalogController catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @GetMapping
    Dashboard dashboard(@RequestParam(required = false) Integer season,
            @RequestParam(required = false) String region, @RequestParam(required = false) Long eventId) {
        if ((season != null && (season < 2024 || season > 2026)) || (region != null && !REGIONS.contains(region))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid dashboard filters");
        }
        var scope = new Scope(season, region, eventId);
        var events = catalog.events(season, region, "").stream()
                .filter(event -> eventId == null || event.id() == eventId).toList();
        long players = query(scope, """
                SELECT COUNT(DISTINCT p.player_id) FROM player_map_detail p JOIN scoped s USING (event_id)
                """).query(Long.class).single();
        var matches = query(scope, """
                SELECT DATE_FORMAT(%1$s, '%%Y-%%m') AS month, HOUR(%1$s) AS hour,
                       e.event_region, UPPER(m.format) AS format,
                       GREATEST(m.score0, m.score1) AS winner_score, LEAST(m.score0, m.score1) AS loser_score,
                       COUNT(*) AS series_count
                FROM match_detail m JOIN scoped s USING (event_id) JOIN event_summary e USING (event_id)
                WHERE m.valid_result = 1 AND m.winner_team_id IS NOT NULL
                GROUP BY month, hour, e.event_region, format, winner_score, loser_score ORDER BY month, hour
                """.formatted(LOCAL_START)).query((r, i) -> new MatchSlice(r.getString(1), r.getObject(2, Integer.class),
                        r.getString(3), r.getString(4), r.getObject(5, Integer.class), r.getObject(6, Integer.class),
                        r.getLong(7))).list();
        var veto = query(scope, """
                SELECT v.map_name, v.veto_action, SUM(v.action_count)
                FROM veto_summary v JOIN scoped s USING (event_id)
                WHERE v.veto_action IN ('pick', 'ban', 'remains') GROUP BY v.map_name, v.veto_action
                """).query((r, i) -> new Veto(r.getString(1), r.getString(2), r.getLong(3))).list();
        var rounds = query(scope, """
                SELECT g.map_name, g.total_rounds, COUNT(*)
                FROM map_detail g JOIN scoped s USING (event_id) JOIN match_detail m USING (match_id)
                WHERE m.valid_result = 1 AND g.winner_team_id IS NOT NULL AND g.total_rounds > 0
                GROUP BY g.map_name, g.total_rounds ORDER BY g.map_name, g.total_rounds
                """).query((r, i) -> new RoundBin(r.getString(1), r.getInt(2), r.getLong(3))).list();
        var economy = query(scope, """
                SELECT e.map_name, e.loadout_diff_band, SUM(e.sample_rounds), SUM(e.higher_loadout_wins)
                FROM economy_summary e JOIN scoped s USING (event_id)
                GROUP BY e.map_name, e.loadout_diff_band HAVING SUM(e.sample_rounds) > 0
                """).query((r, i) -> new Economy(r.getString(1), r.getString(2), r.getLong(3), r.getLong(4))).list();
        var teams = query(scope, """
                SELECT t.team_id, MAX(t.team_name), SUM(t.series_played), SUM(t.series_wins),
                       SUM(t.maps_played), SUM(t.map_wins)
                FROM team_summary t JOIN scoped s USING (event_id)
                GROUP BY t.team_id HAVING SUM(t.series_played) > 0 AND SUM(t.maps_played) > 0
                ORDER BY SUM(t.maps_played) DESC, t.team_id
                """).query((r, i) -> new Team(r.getLong(1), r.getString(2), r.getLong(3), r.getLong(4),
                        r.getLong(5), r.getLong(6))).list();
        var agents = query(scope, """
                , complete_rosters AS (
                    SELECT p.match_id, p.game_id, p.team_id, DATE_FORMAT(%s, '%%Y-%%m') AS month
                    FROM player_map_detail p
                    JOIN scoped s ON s.event_id = p.event_id
                    JOIN match_detail m ON m.match_id = p.match_id
                    JOIN map_detail g ON g.match_id = p.match_id AND g.game_id = p.game_id
                    WHERE m.valid_result = 1 AND g.winner_team_id IS NOT NULL AND p.team_id IS NOT NULL
                    GROUP BY p.match_id, p.game_id, p.team_id, month
                    HAVING COUNT(*) = 5 AND COUNT(DISTINCT p.player_id) = 5 AND COUNT(DISTINCT p.agent_key) = 5
                ), monthly_samples AS (
                    SELECT month, COUNT(*) AS samples FROM complete_rosters WHERE month IS NOT NULL GROUP BY month
                )
                SELECT c.month, p.agent_key, COUNT(*) AS picks, ms.samples
                FROM complete_rosters c JOIN monthly_samples ms ON ms.month = c.month
                JOIN player_map_detail p ON p.match_id = c.match_id AND p.game_id = c.game_id AND p.team_id = c.team_id
                GROUP BY c.month, p.agent_key, ms.samples ORDER BY c.month, p.agent_key
                """.formatted(LOCAL_START)).query((r, i) -> new AgentMonth(r.getString(1), r.getString(2),
                        r.getLong(3), r.getLong(4))).list();
        return new Dashboard(catalog.health(), events, players, matches, veto, rounds, economy, teams, agents);
    }

    private JdbcClient.StatementSpec query(Scope scope, String sql) {
        return jdbc.sql(SCOPE + sql).param("season", scope.season()).param("region", scope.region())
                .param("eventId", scope.eventId());
    }

    private record Scope(Integer season, String region, Long eventId) {}
    record Dashboard(CatalogController.Health snapshot, List<CatalogController.Event> events, long players,
                     List<MatchSlice> matches, List<Veto> veto, List<RoundBin> rounds, List<Economy> economy,
                     List<Team> teams, List<AgentMonth> agents) {}
    record MatchSlice(String month, Integer hour, String region, String format, Integer winnerScore,
                      Integer loserScore, long count) {}
    record Veto(String map, String action, long count) {}
    record RoundBin(String map, int rounds, long count) {}
    record Economy(String map, String band, long rounds, long wins) {}
    record Team(long id, String name, long seriesPlayed, long seriesWins, long mapsPlayed, long mapWins) {}
    record AgentMonth(String month, String agent, long picks, long samples) {}
}
