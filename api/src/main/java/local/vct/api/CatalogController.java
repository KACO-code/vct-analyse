package local.vct.api;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.dao.DataAccessException;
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
class CatalogController {
    private static final Set<String> REGIONS = Set.of("Americas", "EMEA", "Pacific", "China", "International");
    private final JdbcClient jdbc;

    CatalogController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/health")
    Health health() {
        try {
            return jdbc.sql("""
                    SELECT snapshot_sha, published_at_utc, source_rows
                    FROM publish_info ORDER BY published_at_utc DESC, snapshot_sha LIMIT 1
                    """).query((rs, row) -> new Health(
                        "UP", rs.getString(1), rs.getObject(2, LocalDateTime.class).toInstant(ZoneOffset.UTC).toString(),
                        rs.getLong(3)))
                    .optional()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Snapshot unavailable"));
        } catch (DataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Database unavailable", exception);
        }
    }

    @GetMapping("/events")
    List<Event> events(@RequestParam(required = false) Integer season,
            @RequestParam(required = false) String region, @RequestParam(defaultValue = "") String q) {
        if (region != null && !REGIONS.contains(region)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown region");
        }
        String search = searchText(q).toLowerCase(Locale.ROOT);
        return jdbc.sql("""
                SELECT event_id, season, event_name, event_region, match_count, map_count,
                       first_match_utc, last_match_utc
                FROM event_summary
                WHERE (:season IS NULL OR season = :season)
                  AND (:region IS NULL OR event_region = :region)
                ORDER BY season DESC, first_match_utc DESC, event_id DESC
                """)
                .param("season", season).param("region", region)
                .query((rs, row) -> readEvent(rs)).list().stream()
                .filter(event -> event.name().toLowerCase(Locale.ROOT).contains(search)
                        || event.displayName().toLowerCase(Locale.ROOT).contains(search))
                .toList();
    }

    @GetMapping("/events/{eventId}")
    Event event(@PathVariable long eventId) {
        return jdbc.sql("""
                SELECT event_id, season, event_name, event_region, match_count, map_count,
                       first_match_utc, last_match_utc
                FROM event_summary WHERE event_id = :eventId
                """).param("eventId", eventId).query((rs, row) -> readEvent(rs)).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
    }

    private static Event readEvent(ResultSet rs) throws SQLException {
        String name = rs.getString("event_name");
        int season = rs.getInt("season");
        String region = rs.getString("event_region");
        return new Event(rs.getLong("event_id"), season, name, region, rs.getLong("match_count"),
                rs.getLong("map_count"), rs.getObject("first_match_utc", LocalDateTime.class).toLocalDate().toString(),
                rs.getObject("last_match_utc", LocalDateTime.class).toLocalDate().toString(),
                EventNames.displayName(name, season, region));
    }

    private String searchText(String text) {
        String query = text.strip();
        if (query.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search must be at most 100 characters");
        }
        return query;
    }

    record Health(String status, String snapshotSha, String publishedAtUtc, long sourceRows) {}
    record Event(long id, int season, String name, String region, long matches, long maps,
                 String firstDate, String lastDate, String displayName) {}
}
