package local.vct.api;

import java.util.Map;

final class EventNames {
    private static final Map<String, String> REGIONS = Map.of(
            "Americas", "美洲联赛", "EMEA", "EMEA 联赛", "Pacific", "太平洋联赛", "China", "CN 联赛");
    private static final Map<String, String> STAGES = Map.of(
            "Kickoff", "启点赛", "Stage 1", "第一赛段", "Stage 2", "第二赛段");
    private static final Map<String, String> MASTERS = Map.of(
            "London", "伦敦", "Santiago", "圣地亚哥", "Toronto", "多伦多",
            "Bangkok", "曼谷", "Shanghai", "上海", "Madrid", "马德里");

    private EventNames() {}

    static String displayName(String original, int season, String region) {
        if (original.startsWith("Valorant Champions ")) {
            return season + " 无畏契约全球冠军赛";
        }
        for (var city : MASTERS.entrySet()) {
            if (original.contains("Masters " + city.getKey())) {
                return season + " " + city.getValue() + "大师赛";
            }
        }
        String league = REGIONS.get(region);
        if (league != null) {
            for (var stage : STAGES.entrySet()) {
                if (original.endsWith(stage.getKey())) {
                    return "VCT " + season + " " + league + " " + stage.getValue();
                }
            }
        }
        return original;
    }
}
