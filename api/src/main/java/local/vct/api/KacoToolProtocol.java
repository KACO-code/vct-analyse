package local.vct.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.util.function.Predicate;
import java.util.regex.Pattern;

final class KacoToolProtocol {
    private static final String PIPE = "[|｜]";
    private static final String TOKEN = "\\s*" + PIPE + "\\s*DSML\\s*" + PIPE + "\\s*";
    private static final Pattern MARKER = Pattern.compile("</?" + TOKEN, Pattern.CASE_INSENSITIVE);
    private static final Pattern WRAPPER = Pattern.compile(
            "(?s)\\s*<" + TOKEN + "calls\\s*>(.*?)</" + TOKEN + "calls\\s*>\\s*");
    private static final Pattern INVOCATION = Pattern.compile(
            "(?s)<" + TOKEN + "invoke\\s+name=\"([a-z_][a-z0-9_]{0,60})\"\\s*>(.*?)</" + TOKEN + "invoke\\s*>");
    private static final Pattern PARAMETER = Pattern.compile(
            "(?s)<" + TOKEN + "parameter\\s+name=\"([a-z_][a-z0-9_]{0,60})\"\\s+string=\"(true|false)\"\\s*>(.*?)</"
                    + TOKEN + "parameter\\s*>");

    private KacoToolProtocol() {}

    static boolean containsMarkup(String value) {
        return MARKER.matcher(value).find();
    }

    static ArrayNode decode(String content, ObjectMapper json, Predicate<String> allowed) {
        var result = json.createArrayNode();
        if (content.length() > 12_000) return result;
        var wrapper = WRAPPER.matcher(content);
        if (!wrapper.matches()) return result;
        String body = wrapper.group(1);
        var calls = INVOCATION.matcher(body);
        int end = 0;
        while (calls.find()) {
            if (!body.substring(end, calls.start()).isBlank() || !allowed.test(calls.group(1)) || result.size() >= 8) {
                return json.createArrayNode();
            }
            String parameters = calls.group(2);
            var matcher = PARAMETER.matcher(parameters);
            var fields = json.createObjectNode();
            int parameterEnd = 0;
            while (matcher.find()) {
                if (!parameters.substring(parameterEnd, matcher.start()).isBlank() || fields.has(matcher.group(1))) {
                    return json.createArrayNode();
                }
                String value = matcher.group(3).strip();
                if (containsMarkup(value)) return json.createArrayNode();
                try {
                    JsonNode node = matcher.group(2).equals("true") ? json.getNodeFactory().textNode(value)
                            : json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                                    .readTree(value);
                    if (node == null || node.isMissingNode()) return json.createArrayNode();
                    fields.set(matcher.group(1), node);
                } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                    return json.createArrayNode();
                }
                parameterEnd = matcher.end();
            }
            if (!parameters.substring(parameterEnd).isBlank() || fields.toString().length() > 3000) return json.createArrayNode();
            var call = result.addObject();
            call.put("id", "call_kaco_" + result.size());
            call.put("type", "function");
            call.putObject("function").put("name", calls.group(1)).put("arguments", fields.toString());
            end = calls.end();
        }
        return body.substring(end).isBlank() ? result : json.createArrayNode();
    }
}
