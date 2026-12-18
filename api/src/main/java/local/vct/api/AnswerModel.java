package local.vct.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Component
class AnswerModel {
    private static final Logger log = LoggerFactory.getLogger(AnswerModel.class);
    private final String endpoint;
    private final String key;
    private final String model;
    private final RestClient client;
    private final RestClient agentClient;

    AnswerModel(@Value("${vct.assistant.endpoint:}") String endpoint, @Value("${vct.assistant.key:}") String key,
                @Value("${vct.assistant.model:}") String model) {
        this.endpoint = endpoint;
        this.key = key;
        this.model = model;
        client = client(Duration.ofSeconds(8));
        agentClient = client(Duration.ofSeconds(18));
    }

    private static RestClient client(Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(factory).build();
    }

    boolean configured() {
        return !endpoint.isBlank() && !key.isBlank() && !model.isBlank();
    }

    Optional<String> explain(String facts) {
        return complete("""
                用简体中文给出 2–3 条有实际信息的解读，每条单独一行。优先解释差值、样本和比较的适用范围。
                在有逐图证据时指出具体地图。只有数据支持时才写结论，避免重复摘要或猜测原因。
                仅使用提供的数据。不要输出链接、Markdown 标题或代码块。
                """, facts);
    }

    Optional<String> complete(String instructions, String content) {
        var payload = Map.of("model", model, "messages", List.of(
                Map.of("role", "system", "content", instructions),
                Map.of("role", "user", "content", content)), "stream", false);
        return request(client, payload)
                .map(message -> message.path("content").asText().strip())
                .filter(message -> !message.isEmpty() && message.length() <= 1600);
    }

    Optional<JsonNode> agentTurn(List<?> messages, List<?> tools) {
        var payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("model", model);
        payload.put("messages", messages);
        payload.put("stream", false);
        payload.put("max_tokens", 4500);
        if (!tools.isEmpty()) {
            payload.put("tools", tools);
            payload.put("tool_choice", "auto");
        }
        return request(agentClient, payload);
    }

    private Optional<JsonNode> request(RestClient transport, Map<String, ?> payload) {
        if (!configured()) return Optional.empty();
        try {
            URI target = URI.create(endpoint);
            if (!"https".equals(target.getScheme()) || target.getHost() == null || target.getUserInfo() != null) {
                return Optional.empty();
            }
            JsonNode reply = null;
            for (int attempt = 0; attempt < 2 && reply == null; attempt++) {
                long started = System.nanoTime();
                try {
                    reply = transport.post().uri(target).headers(headers -> {
                        headers.setBearerAuth(key);
                        headers.set("User-Agent", "Java/" + Runtime.version().feature() + ".0");
                    }).body(payload).retrieve().body(JsonNode.class);
                } catch (org.springframework.web.client.ResourceAccessException transientFailure) {
                    if (transport != agentClient || attempt == 1
                            || System.nanoTime() - started > TimeUnit.SECONDS.toNanos(3)) throw transientFailure;
                    Thread.sleep(250);
                }
            }
            if (reply == null) return Optional.empty();
            var choice = reply.path("choices").path(0);
            var message = choice.path("message");
            if (transport == agentClient) {
                log.info("KACO model stop={}, tool calls={}, answer length={}", choice.path("finish_reason").asText(),
                        message.path("tool_calls").size(), message.path("content").asText().length());
            }
            return Optional.of(message).filter(JsonNode::isObject);
        } catch (RestClientResponseException failure) {
            if (transport == agentClient) log.warn("KACO model returned HTTP {}", failure.getStatusCode().value());
            return Optional.empty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (RuntimeException failure) {
            if (transport == agentClient) {
                log.warn("KACO model request failed ({})", org.springframework.core.NestedExceptionUtils
                        .getMostSpecificCause(failure).getClass().getSimpleName());
            }
            return Optional.empty();
        }
    }
}
