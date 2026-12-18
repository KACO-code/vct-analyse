package local.vct.api;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class CompetitionController {
    private static final String MATCH_COLUMNS = """
            m.match_id, m.event_id, m.season, m.utc_timestamp, m.series_stage, m.format, m.patch,
            m.team0_id, m.team0_name, m.score0, m.team1_id, m.team1_name, m.score1, m.winner_team_id, m.url
            """;
    private final JdbcClient jdbc;

    CompetitionController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/matches")
    List<Series> matches(@RequestParam(required = false) Long eventId, @RequestParam(required = false) Integer season,
            @RequestParam(required = false) Long teamId, @RequestParam(required = false) String stage,
            @RequestParam(required = false) Long playerId) {
        if (eventId == null && teamId == null && playerId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an event, team or player");
        }
        return jdbc.sql("SELECT " + MATCH_COLUMNS + """
                FROM match_detail m
                WHERE m.valid_result = 1
                  AND (:eventId IS NULL OR m.event_id = :eventId)
                  AND (:season IS NULL OR m.season = :season)
                  AND (:teamId IS NULL OR m.team0_id = :teamId OR m.team1_id = :teamId)
                  AND (:stage IS NULL OR m.series_stage = :stage)
                  AND (:playerId IS NULL OR EXISTS (
                      SELECT 1 FROM player_map_detail p WHERE p.match_id = m.match_id AND p.player_id = :playerId
                  ))
                ORDER BY m.utc_timestamp DESC, m.match_id DESC
                """).param("eventId", eventId).param("season", season).param("teamId", teamId).param("stage", stage)
                .param("playerId", playerId)
                .query(CompetitionController::readSeries).list();
    }

    @GetMapping("/matches/{matchId}")
    MatchDetail match(@PathVariable String matchId) {
        Series series = jdbc.sql("SELECT " + MATCH_COLUMNS + """
                FROM match_detail m WHERE m.match_id = :matchId AND m.valid_result = 1
                """).param("matchId", matchId).query(CompetitionController::readSeries).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        Map<String, List<PlayerStat>> players = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT game_id, player_id, player_name, team_id, agent_key,
                       kills_all, deaths_all, assists_all, acs_all, adr_all, kast_all
                FROM player_map_detail WHERE match_id = :matchId
                ORDER BY game_id, team_idx, acs_all DESC, player_id
                """).param("matchId", matchId).query((row, index) -> {
                    players.computeIfAbsent(row.getString("game_id"), key -> new ArrayList<>()).add(new PlayerStat(
                            row.getLong("player_id"), row.getString("player_name"), row.getLong("team_id"),
                            row.getString("agent_key"), integer(row, "kills_all"), integer(row, "deaths_all"),
                            integer(row, "assists_all"), integer(row, "acs_all"), integer(row, "adr_all"),
                            integer(row, "kast_all")));
                    return row.getString("game_id");
                }).list();
        List<Game> games = jdbc.sql("""
                SELECT game_id, map_name, score0, score1, winner_team_id, total_rounds,
                       round_detail_status, picked_by_team
                FROM map_detail WHERE match_id = :matchId ORDER BY LENGTH(game_id), game_id
                """).param("matchId", matchId).query((row, index) -> new Game(row.getString("game_id"),
                    row.getString("map_name"), integer(row, "score0"), integer(row, "score1"),
                    row.getObject("winner_team_id", Long.class), integer(row, "total_rounds"),
                    row.getString("round_detail_status"), integer(row, "picked_by_team"),
                    players.getOrDefault(row.getString("game_id"), List.of()))).list();
        return new MatchDetail(series, games);
    }

    @GetMapping("/teams")
    List<Team> teams(@RequestParam(required = false) Long eventId, @RequestParam(required = false) Integer season) {
        return jdbc.sql("""
                SELECT team_id, MAX(team_name) AS team_name, SUM(series_played) AS series_played,
                       SUM(series_wins) AS series_wins, SUM(maps_played) AS maps_played, SUM(map_wins) AS map_wins
                FROM team_summary
                WHERE (:eventId IS NULL OR event_id = :eventId) AND (:season IS NULL OR season = :season)
                GROUP BY team_id ORDER BY SUM(series_wins) DESC, SUM(series_played - series_wins), MAX(team_name), team_id
                """).param("eventId", eventId).param("season", season).query((row, index) -> readTeam(row)).list();
    }

    @GetMapping("/teams/{teamId}")
    TeamDetail team(@PathVariable long teamId, @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) Integer season) {
        String name = jdbc.sql("SELECT MAX(team_name) FROM team_summary WHERE team_id = :teamId")
                .param("teamId", teamId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Team not found"));
        List<TeamEvent> history = jdbc.sql("""
                SELECT t.event_id, e.season, e.event_name, e.event_region, t.team_id, t.team_name,
                       t.series_played, t.series_wins, t.maps_played, t.map_wins
                FROM team_summary t JOIN event_summary e ON e.event_id = t.event_id
                WHERE t.team_id = :teamId AND (:eventId IS NULL OR t.event_id = :eventId)
                  AND (:season IS NULL OR t.season = :season)
                ORDER BY e.season DESC, e.first_match_utc DESC, e.event_id DESC
                """).param("teamId", teamId).param("eventId", eventId).param("season", season).query((row, index) ->
                        new TeamEvent(row.getLong("event_id"), EventNames.displayName(row.getString("event_name"),
                                row.getInt("season"), row.getString("event_region")), readTeam(row))).list();
        List<RosterPlayer> roster = jdbc.sql("""
                SELECT player_id, MAX(player_name) AS name, COUNT(*) AS maps
                FROM player_map_detail
                WHERE team_id = :teamId AND (:eventId IS NULL OR event_id = :eventId)
                  AND (:season IS NULL OR season = :season)
                GROUP BY player_id ORDER BY maps DESC, name, player_id
                """).param("teamId", teamId).param("eventId", eventId).param("season", season).query((row, index) ->
                        new RosterPlayer(row.getLong(1), row.getString(2), row.getLong(3))).list();
        return new TeamDetail(teamId, name, history, roster);
    }

    private static Series readSeries(ResultSet row, int index) throws SQLException {
        return new Series(row.getString("match_id"), row.getLong("event_id"), row.getInt("season"),
                row.getString("utc_timestamp"), row.getString("series_stage"), row.getString("format"), row.getString("patch"),
                row.getLong("team0_id"), row.getString("team0_name"), integer(row, "score0"), row.getLong("team1_id"),
                row.getString("team1_name"), integer(row, "score1"), row.getObject("winner_team_id", Long.class), row.getString("url"));
    }

    private static Team readTeam(ResultSet row) throws SQLException {
        return new Team(row.getLong("team_id"), row.getString("team_name"), row.getLong("series_played"),
                row.getLong("series_wins"), row.getLong("maps_played"), row.getLong("map_wins"));
    }

    private static Integer integer(ResultSet row, String name) throws SQLException {
        return row.getObject(name, Integer.class);
    }

    record Series(String id, long eventId, int season, String date, String stage, String format, String patch,
                  long team0Id, String team0, Integer score0, long team1Id, String team1, Integer score1, Long winnerId, String sourceUrl) {}
    record PlayerStat(long id, String name, long teamId, String agent, Integer kills, Integer deaths,
                      Integer assists, Integer acs, Integer adr, Integer kast) {}
    record Game(String id, String mapName, Integer score0, Integer score1, Long winnerId, Integer rounds,
                String roundStatus, Integer pickedByTeam, List<PlayerStat> players) {}
    record MatchDetail(Series series, List<Game> maps) {}
    record Team(long id, String name, long seriesPlayed, long seriesWins, long mapsPlayed, long mapWins) {}
    record TeamEvent(long eventId, String eventName, Team stats) {}
    record RosterPlayer(long id, String name, long maps) {}
    record TeamDetail(long id, String name, List<TeamEvent> history, List<RosterPlayer> roster) {}
}
