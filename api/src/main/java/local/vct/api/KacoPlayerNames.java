package local.vct.api;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class KacoPlayerNames {
    private static final Map<String, String> ALIASES = Map.of(
            "康康", "zmjjkk", "kk", "zmjjkk", "球球", "chichoo", "simon", "s1mon");
    private static final Pattern IDENTITY = Pattern.compile(
            "^(?:请问[，,\\s]*)?(?:(?:谁是|介绍(?:一下)?|who is\\s+)\\s*([^？?！!。]+)|"
                    + "([^？?！!。]+?)\\s*(?:是谁|是哪个选手))[？?！!。\\s]*$",
            Pattern.CASE_INSENSITIVE);

    private KacoPlayerNames() {}

    static String canonical(String name) {
        String normalized = normalize(name).strip();
        return ALIASES.getOrDefault(normalized, normalized);
    }

    static String identityName(String question) {
        var match = IDENTITY.matcher(normalize(question).strip());
        if (!match.matches()) return null;
        String name = (match.group(1) != null ? match.group(1) : match.group(2)).strip();
        return name.matches("[\\p{L}\\p{N}_. /'&-]{1,32}") ? name : null;
    }

    static List<PlayerController.Player> search(PlayerController players, Long eventId, String name) {
        String wanted = canonical(name);
        var matches = players.players(null, eventId, null, wanted, 1).items();
        var exact = matches.stream().filter(player -> canonical(player.name()).equals(wanted)).toList();
        return exact.isEmpty() ? matches : exact;
    }

    static boolean mentions(String question, String name) {
        String normalized = normalize(question);
        String wanted = canonical(name);
        if (containsName(normalized, normalize(name))) return true;
        return ALIASES.entrySet().stream().anyMatch(alias ->
                alias.getValue().equals(wanted) && containsName(normalized, alias.getKey()));
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    private static boolean containsName(String question, String name) {
        if (name.isBlank()) return false;
        if (name.codePoints().allMatch(code -> Character.UnicodeScript.of(code) == Character.UnicodeScript.HAN)) {
            return question.contains(name);
        }
        return Pattern.compile("(?<![a-z0-9_])" + Pattern.quote(name) + "(?![a-z0-9_])").matcher(question).find();
    }
}
