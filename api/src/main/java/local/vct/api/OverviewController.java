package local.vct.api;

import java.util.List;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class OverviewController {
    static final int MIN_ACS_ROUNDS = 100;
    private final JdbcClient jdbc;
    private final CatalogController catalog;

    OverviewController(JdbcClient jdbc, CatalogController catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @GetMapping("/overview")
    Overview overview(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId) {
        Scope scope = scope(season, eventId);
        var events = catalog.events(scope.season(), null, "").stream()
                .filter(event -> scope.event() == null || event.id() == scope.event().id()).toList();
        long players = bind(jdbc.sql("""
                SELECT COUNT(DISTINCT player_id) FROM player_map_detail
                WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                """), scope).query(Long.class).single();
        return new Overview(catalog.health(), events.size(), events.stream().mapToLong(CatalogController.Event::matches).sum(),
                events.stream().mapToLong(CatalogController.Event::maps).sum(), players, MIN_ACS_ROUNDS,
                rankings(scope), patches(scope), agents(scope));
    }

    @GetMapping("/quality")
    Quality quality(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId) {
        Scope scope = scope(season, eventId);
        var rows = bind(jdbc.sql("""
                SELECT q.season, q.event_id, e.event_name, e.event_region, q.match_count, q.missing_patch,
                       q.map_count, q.missing_round_detail, q.mismatched_round_detail, q.missing_economy
                FROM quality_summary q JOIN event_summary e ON e.season = q.season AND e.event_id = q.event_id
                WHERE (:season IS NULL OR q.season = :season) AND (:eventId IS NULL OR q.event_id = :eventId)
                ORDER BY q.season DESC, e.first_match_utc DESC, q.event_id DESC
                """), scope).query((rs, row) -> new QualityRow(rs.getLong("event_id"),
                        rs.getInt("season"), EventNames.displayName(rs.getString("event_name"),
                        rs.getInt("season"), rs.getString("event_region")),
                        rs.getLong("match_count"), rs.getLong("missing_patch"), rs.getLong("map_count"),
                        rs.getLong("missing_round_detail"), rs.getLong("mismatched_round_detail"),
                        rs.getLong("missing_economy"))).list();
        return new Quality(catalog.health(), rows);
    }

    Scope scope(Integer season, Long eventId) {
        if (season != null && (season < 2024 || season > 2026)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown season");
        }
        var event = eventId == null ? null : catalog.event(eventId);
        if (event != null && season != null && !Objects.equals(season, event.season())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event and season do not match");
        }
        return new Scope(event == null ? season : Integer.valueOf(event.season()), event);
    }

    private List<Ranking> rankings(Scope scope) {
        return bind(jdbc.sql("""
                SELECT player_id, MAX(player_name) AS name, SUM(maps_played) AS maps,
                       SUM(acs_rounds) AS acs_rounds, SUM(acs_weighted) / NULLIF(SUM(acs_rounds), 0) AS acs
                FROM player_summary
                WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                GROUP BY player_id HAVING SUM(acs_rounds) >= :minRounds
                ORDER BY acs DESC, acs_rounds DESC, player_id LIMIT 50
                """), scope).param("minRounds", MIN_ACS_ROUNDS)
                .query((rs, row) -> new Ranking(rs.getLong(1), rs.getString(2), rs.getLong(3),
                        rs.getLong(4), rs.getDouble(5))).list();
    }

    private List<AgentRanking> agents(Scope scope) {
        return bind(jdbc.sql("""
                WITH roster AS (
                    SELECT DISTINCT agent_key FROM agent_usage
                ), samples AS (
                    SELECT COALESCE(SUM(complete_team_map_count), 0) AS samples FROM map_summary
                    WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                ), picks AS (
                    SELECT agent_key, SUM(pick_count) AS picks FROM agent_usage
                    WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                    GROUP BY agent_key
                )
                SELECT r.agent_key, COALESCE(p.picks, 0) AS picks, s.samples
                FROM roster r CROSS JOIN samples s LEFT JOIN picks p ON p.agent_key = r.agent_key
                ORDER BY picks DESC, r.agent_key
                """), scope).query((rs, row) -> new AgentRanking(rs.getString(1), rs.getLong(2), rs.getLong(3))).list();
    }

    private List<Patch> patches(Scope scope) {
        return bind(jdbc.sql("""
                WITH samples AS (
                    SELECT patch, SUM(complete_team_map_count) AS samples FROM patch_map
                    WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                    GROUP BY patch HAVING SUM(complete_team_map_count) > 0
                ), picks AS (
                    SELECT patch, agent_key, SUM(pick_count) AS picks,
                           ROW_NUMBER() OVER (PARTITION BY patch ORDER BY SUM(pick_count) DESC, agent_key) AS choice
                    FROM patch_agent
                    WHERE (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
                    GROUP BY patch, agent_key
                )
                SELECT s.patch, s.samples, p.agent_key, p.picks
                FROM samples s LEFT JOIN picks p ON p.patch = s.patch AND p.choice = 1
                """), scope).query((rs, row) -> new Patch(rs.getString(1), rs.getLong(2),
                        rs.getString(3), rs.getLong(4))).list().stream()
                .sorted((a, b) -> AgentController.comparePatches(b.patch(), a.patch())).limit(6).toList();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec query, Scope scope) {
        return query.param("season", scope.season()).param("eventId", scope.event() == null ? null : scope.event().id());
    }

    record Scope(Integer season, CatalogController.Event event) {}
    record Overview(CatalogController.Health snapshot, int events, long matches, long maps, long players,
                    int minAcsRounds, List<Ranking> rankings, List<Patch> patches, List<AgentRanking> agents) {}
    record Ranking(long id, String name, long maps, long rounds, double acs) {}
    record AgentRanking(String agent, long picks, long samples) {}
    record Patch(String patch, long samples, String agent, long picks) {}
    record Quality(CatalogController.Health snapshot, List<QualityRow> events) {}
    record QualityRow(long id, int season, String name, long matches, long missingPatch, long maps, long missingRounds,
                      long mismatchedRounds, long missingEconomy) {}
}
