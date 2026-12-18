package local.vct.api;

import java.util.List;
import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequestMapping("/api/assistant")
class AssistantController {
    private final OverviewController overview;
    private final CatalogController catalog;
    private final CompetitionController competition;
    private final PlayerController players;
    private final AgentController agents;
    private final AnswerModel model;

    AssistantController(OverviewController overview, CatalogController catalog, CompetitionController competition,
                        PlayerController players, AgentController agents, AnswerModel model) {
        this.overview = overview;
        this.catalog = catalog;
        this.competition = competition;
        this.players = players;
        this.agents = agents;
        this.model = model;
    }

    @PostMapping("/ask")
    Answer ask(@RequestBody Ask request) {
        if (request.question() == null || request.question().isBlank() || request.question().length() > 200) {
            throw bad("请输入 1–200 字的问题。");
        }
        var scope = overview.scope(request.season(), request.eventId());
        String intent = intent(request);
        Facts facts = switch (intent) {
            case "event" -> event(scope);
            case "players" -> players(scope, request);
            case "agent" -> agent(scope, request);
            case "team" -> team(scope, request);
            default -> throw bad("请选择一个支持的分析类型。");
        };
        String explanation = request.useModel() && facts.samples() > 0
                ? model.explain(String.join("\n", facts.text(), facts.metric(), facts.detail())).orElse(null) : null;
        String mode = explanation != null ? "model" : request.useModel() && model.configured() && facts.samples() > 0
                ? "fallback" : "snapshot";
        return new Answer(intent, facts.text(), facts.metric(), facts.samples(), facts.unit(), facts.evidence(),
                catalog.health(), explanation, mode);
    }

    private String intent(Ask request) {
        if (request.intent() != null && !request.intent().equals("auto")) return request.intent();
        String question = request.question().toLowerCase(Locale.ROOT);
        if (question.contains("特工") || question.contains("登场率") || question.contains("选用率")) return "agent";
        if (question.contains("选手") && (question.contains("对比") || question.contains("比较"))) return "players";
        if (question.contains("战队") && (request.teamId() != null || question.contains("胜率") || question.contains("战绩"))) return "team";
        if (question.contains("赛事") || question.contains("系列赛") || question.contains("总览")) return "event";
        throw bad("请选择赛事概览、选手对比、特工登场率或战队战绩。");
    }

    private Facts event(OverviewController.Scope scope) {
        var event = scope.event();
        if (event != null) {
            return new Facts("%s收录 %d 场系列赛、%d 张比赛地图。".formatted(event.displayName(), event.matches(), event.maps()),
                    "按赛事快照中的系列赛与地图计数。", event.matches(), "场系列赛",
                    new Evidence("打开赛事与赛程", "/events/" + event.id()));
        }
        var summary = overview.overview(scope.season(), null);
        String name = scope.season() == null ? "2024–2026 快照" : scope.season() + " 赛季";
        return new Facts("%s收录 %d 项赛事、%d 场系列赛、%d 张比赛地图和 %d 位选手。"
                .formatted(name, summary.events(), summary.matches(), summary.maps(), summary.players()),
                "选手按 ID 去重。系列赛与地图按快照计数。", summary.matches(), "场系列赛",
                new Evidence("打开赛事列表", path("/events", "season", scope.season())));
    }

    private Facts players(OverviewController.Scope scope, Ask request) {
        var event = scope.event();
        if (event == null) throw bad("请为选手对比选择一项赛事。");
        var ids = request.playerIds();
        if (ids == null || ids.size() != 2 || ids.contains(null) || Objects.equals(ids.get(0), ids.get(1))) {
            throw bad("请选择两位不同的参赛选手。");
        }
        String map = shortValue(request.map());
        var cohort = players.compare(event.id(), map);
        var first = cohort.stream().filter(p -> p.id() == ids.get(0)).findFirst();
        var second = cohort.stream().filter(p -> p.id() == ids.get(1)).findFirst();
        var evidence = new Evidence("打开对比图和数据", path("/players/compare", "eventId", event.id(),
                "players", ids.get(0) + "," + ids.get(1), "map", map));
        String metric = "ACS 按有效回合加权。样本量为两位选手的出场地图数之和。";
        if (first.isEmpty() || second.isEmpty()) return new Facts("所选范围缺少其中一位选手的出场样本。", metric, 0, "次选手出场", evidence);
        var a = first.get();
        var b = second.get();
        String detail = request.useModel() && model.configured() ? comparisonDetail(event.id(), map, a, b) : "";
        return new Facts("%s中，%s 的 ACS 为 %s（%d 张地图），%s 的 ACS 为 %s（%d 张地图）。"
                .formatted(event.displayName(), a.name(), number(a.acs().value()), a.maps(), b.name(), number(b.acs().value()), b.maps()),
                metric, a.maps() + b.maps(), "次选手出场", evidence, detail);
    }

    private String comparisonDetail(long eventId, String map, PlayerController.Performance a, PlayerController.Performance b) {
        var lines = new ArrayList<String>();
        lines.add(playerMetrics(a));
        lines.add(playerMetrics(b));
        lines.add("KAST 表示有击杀、助攻、存活或完成补枪的回合占比。ACS 不等同于队伍贡献的全部。");
        if (a.acs().value() != null && b.acs().value() != null) {
            var delta = new BigDecimal(number(a.acs().value())).subtract(new BigDecimal(number(b.acs().value())));
            lines.add("ACS 差值（%s 减 %s）为 %s。".formatted(a.name(), b.name(), delta.toPlainString()));
        }
        if (map == null) {
            for (var item : agents.usage(null, eventId, null).maps()) {
                var cohort = players.compare(eventId, item.mapName());
                var left = cohort.stream().filter(p -> p.id() == a.id()).findFirst();
                var right = cohort.stream().filter(p -> p.id() == b.id()).findFirst();
                if (left.isPresent() && right.isPresent() && left.get().acs().value() != null && right.get().acs().value() != null) {
                    lines.add("%s：%s ACS %s（%d 张），%s ACS %s（%d 张）。".formatted(item.mapName(), a.name(),
                            number(left.get().acs().value()), left.get().maps(), b.name(), number(right.get().acs().value()), right.get().maps()));
                }
            }
        }
        return String.join("\n", lines);
    }

    private static String playerMetrics(PlayerController.Performance p) {
        return "%s：ACS 有效回合 %d，ADR %s（%d 个有效回合），KAST %s（%d 个有效回合）。"
                .formatted(p.name(), p.acs().rounds(), number(p.adr().value()), p.adr().rounds(),
                        number(p.kast().value()), p.kast().rounds());
    }

    private Facts agent(OverviewController.Scope scope, Ask request) {
        String agent = shortValue(request.agent());
        String map = shortValue(request.map());
        String patch = shortValue(request.patch());
        if (agent == null || !agent.matches("[a-z0-9_-]{1,40}")) throw bad("请选择要分析的特工。");
        Long eventId = scope.event() == null ? null : scope.event().id();
        var usage = agents.usage(scope.season(), eventId, patch);
        long samples = usage.maps().stream().filter(m -> map == null || map.equals(m.mapName()))
                .mapToLong(AgentController.MapSample::samples).sum();
        long picks = usage.picks().stream().filter(p -> agent.equals(p.agent()) && (map == null || map.equals(p.mapName())))
                .mapToLong(AgentController.Pick::picks).sum();
        return new Facts(samples == 0 ? "所选范围没有可计算登场率的有效阵容。" : String.format(Locale.ROOT,
                    "所选范围中，特工 %s 登场 %d 次，有效阵容 %d 套，登场率 %.1f%%。", agent, picks, samples, 100.0 * picks / samples),
                "登场率为登场次数除以有效阵容数。每队在每张地图上计一套阵容。",
                samples, "套有效阵容", new Evidence("打开特工趋势和逐图证据", path("/agents", "season", scope.season(),
                        "eventId", eventId, "agent", agent, "map", map, "patch", patch)));
    }

    private Facts team(OverviewController.Scope scope, Ask request) {
        if (request.teamId() == null) throw bad("请选择要分析的战队。");
        Long eventId = scope.event() == null ? null : scope.event().id();
        var detail = competition.team(request.teamId(), eventId, scope.season());
        long series = detail.history().stream().mapToLong(row -> row.stats().seriesPlayed()).sum();
        long wins = detail.history().stream().mapToLong(row -> row.stats().seriesWins()).sum();
        long maps = detail.history().stream().mapToLong(row -> row.stats().mapsPlayed()).sum();
        long mapWins = detail.history().stream().mapToLong(row -> row.stats().mapWins()).sum();
        return new Facts(series == 0 ? "所选范围没有 " + detail.name() + " 的系列赛样本。" : String.format(Locale.ROOT,
                "%s 在所选范围赢下 %d/%d 场系列赛（%.1f%%），赢下 %d/%d 张地图。", detail.name(), wins, series, 100.0 * wins / series, mapWins, maps),
                "系列赛胜率为系列赛胜场除以有效系列赛场数。", series, "场系列赛",
                new Evidence("打开战队战绩和赛程", path("/teams/" + detail.id(), "season", scope.season(), "eventId", eventId)));
    }

    private static String path(String path, Object... query) {
        var builder = UriComponentsBuilder.fromPath(path);
        for (int i = 0; i < query.length; i += 2) {
            if (query[i + 1] != null) builder.queryParam((String) query[i], query[i + 1]);
        }
        return builder.build().encode().toUriString();
    }

    private static String shortValue(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.length() > 120) throw bad("筛选值超出长度限制。");
        return value.strip();
    }

    private static String number(Double value) {
        return value == null ? "缺失" : String.format(Locale.ROOT, "%.1f", value);
    }

    @ExceptionHandler(ResponseStatusException.class)
    org.springframework.http.ResponseEntity<MapError> error(ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(new MapError(e.getReason()));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    record Ask(String question, String intent, Integer season, Long eventId, List<Long> playerIds, Long teamId,
               String agent, String map, String patch, boolean useModel) {}
    record Answer(String intent, String conclusion, String metric, long samples, String sampleUnit, Evidence evidence,
                  CatalogController.Health snapshot, String explanation, String mode) {}
    record Facts(String text, String metric, long samples, String unit, Evidence evidence, String detail) {
        Facts(String text, String metric, long samples, String unit, Evidence evidence) {
            this(text, metric, samples, unit, evidence, "");
        }
    }
    record Evidence(String label, String path) {}
    record MapError(String message) {}
}
