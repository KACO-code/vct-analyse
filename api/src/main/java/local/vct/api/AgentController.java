package local.vct.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/agents")
class AgentController {
    private static final String SCOPE = """
            (:season IS NULL OR season = :season) AND (:eventId IS NULL OR event_id = :eventId)
            """;
    private final JdbcClient jdbc;

    AgentController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/usage")
    Usage usage(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) String patch) {
        var scope = new Scope(season, eventId);
        List<String> patches = scope.bind(jdbc.sql("SELECT DISTINCT patch FROM patch_map WHERE " + SCOPE))
                .query(String.class).list().stream().sorted(AgentController::comparePatches).toList();
        String mapTable = patch == null ? "map_summary" : "patch_map";
        String pickTable = patch == null ? "agent_usage" : "patch_agent";
        String patchFilter = patch == null ? "" : " AND patch = :patch";
        var mapQuery = scope.bind(jdbc.sql("SELECT map_name, SUM(complete_team_map_count) AS samples FROM "
                + mapTable + " WHERE " + SCOPE + patchFilter + " GROUP BY map_name ORDER BY map_name"));
        String wins = patch == null ? "SUM(map_wins)" : "NULL";
        var pickQuery = scope.bind(jdbc.sql("SELECT map_name, agent_key, SUM(pick_count) AS picks, " + wins
                + " AS wins FROM " + pickTable + " WHERE " + SCOPE + patchFilter + " GROUP BY map_name, agent_key"));
        if (patch != null) {
            mapQuery.param("patch", patch);
            pickQuery.param("patch", patch);
        }
        return new Usage(patches, mapQuery.query((rs, row) -> new MapSample(rs.getString(1), rs.getLong(2))).list(),
                pickQuery.query((rs, row) -> new Pick(rs.getString(1), rs.getString(2), rs.getLong(3),
                        rs.getObject(4, Long.class))).list());
    }

    @GetMapping("/trend")
    List<PatchTrend> trend(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) String mapName, @RequestParam String agent) {
        return jdbc.sql("""
                SELECT m.patch, SUM(m.complete_team_map_count), COALESCE(SUM(a.pick_count), 0)
                FROM patch_map m LEFT JOIN patch_agent a ON a.season = m.season AND a.event_id = m.event_id
                  AND a.patch = m.patch AND a.map_name = m.map_name AND a.agent_key = :agent
                WHERE (:season IS NULL OR m.season = :season) AND (:eventId IS NULL OR m.event_id = :eventId)
                  AND (:mapName IS NULL OR m.map_name = :mapName)
                GROUP BY m.patch HAVING SUM(m.complete_team_map_count) > 0
                """).param("season", season).param("eventId", eventId).param("mapName", mapName).param("agent", agent)
                .query((rs, row) -> new PatchTrend(rs.getString(1), rs.getLong(2), rs.getLong(3))).list().stream()
                .sorted((a, b) -> comparePatches(a.patch(), b.patch())).toList();
    }

    @GetMapping("/evidence")
    EvidencePage evidence(@RequestParam(required = false) Integer season, @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) String mapName, @RequestParam(required = false) String patch,
            @RequestParam String agent, @RequestParam(defaultValue = "1") int page) {
        if (page < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be positive");
        }
        int pageSize = 20;
        List<Evidence> games = jdbc.sql("""
                WITH picked_rosters AS (
                  SELECT p.match_id, p.game_id, p.team_id
                  FROM player_map_detail p
                  JOIN map_detail g ON g.match_id = p.match_id AND g.game_id = p.game_id
                  JOIN match_detail m ON m.match_id = p.match_id
                  WHERE m.valid_result = 1 AND g.winner_team_id IS NOT NULL AND p.team_id IS NOT NULL
                    AND (:season IS NULL OR p.season = :season) AND (:eventId IS NULL OR p.event_id = :eventId)
                    AND (:mapName IS NULL OR g.map_name = :mapName) AND (:patch IS NULL OR m.patch = :patch)
                  GROUP BY p.match_id, p.game_id, p.team_id
                  HAVING COUNT(*) = 5 AND COUNT(DISTINCT p.player_id) = 5 AND COUNT(DISTINCT p.agent_key) = 5
                    AND MAX(p.agent_key = :agent) = 1
                ), game_picks AS (
                  SELECT match_id, game_id, MIN(team_id) AS first_team_id, MAX(team_id) AS last_team_id
                  FROM picked_rosters GROUP BY match_id, game_id
                )
                SELECT g.match_id, g.game_id, m.event_id, g.map_name, m.utc_timestamp, m.team0_name, m.team1_name,
                       g.score0, g.score1, (m.team0_id IN (p.first_team_id, p.last_team_id)) AS team0_picked,
                       (m.team1_id IN (p.first_team_id, p.last_team_id)) AS team1_picked
                FROM game_picks p
                JOIN map_detail g ON g.match_id = p.match_id AND g.game_id = p.game_id
                JOIN match_detail m ON m.match_id = p.match_id
                ORDER BY m.utc_timestamp DESC, g.match_id, LENGTH(g.game_id), g.game_id
                LIMIT :limit OFFSET :offset
                """).param("season", season).param("eventId", eventId).param("mapName", mapName).param("patch", patch)
                .param("agent", agent).param("limit", pageSize + 1).param("offset", ((long) page - 1) * pageSize)
                .query((rs, row) -> new Evidence(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getInt(9),
                        rs.getBoolean(10), rs.getBoolean(11))).list();
        return new EvidencePage(games.subList(0, Math.min(games.size(), pageSize)), games.size() > pageSize);
    }

    static int comparePatches(String first, String second) {
        String[] firstParts = first.replace("Patch ", "").split("\\.");
        String[] secondParts = second.replace("Patch ", "").split("\\.");
        for (int index = 0; index < Math.min(firstParts.length, secondParts.length); index++) {
            String a = firstParts[index];
            String b = secondParts[index];
            int compared = a.matches("[0-9]{1,8}") && b.matches("[0-9]{1,8}")
                    ? Integer.compare(Integer.parseInt(a), Integer.parseInt(b)) : a.compareTo(b);
            if (compared != 0) {
                return compared;
            }
        }
        return first.compareTo(second);
    }

    private record Scope(Integer season, Long eventId) {
        JdbcClient.StatementSpec bind(JdbcClient.StatementSpec statement) {
            return statement.param("season", season).param("eventId", eventId);
        }
    }

    record MapSample(String mapName, long samples) {}
    record Pick(String mapName, String agent, long picks, Long wins) {}
    record Usage(List<String> patches, List<MapSample> maps, List<Pick> picks) {}
    record PatchTrend(String patch, long samples, long picks) {}
    record Evidence(String matchId, String gameId, long eventId, String mapName, String date, String team0,
                    String team1, int score0, int score1, boolean team0Picked, boolean team1Picked) {}
    record EvidencePage(List<Evidence> games, boolean hasNext) {}
}
