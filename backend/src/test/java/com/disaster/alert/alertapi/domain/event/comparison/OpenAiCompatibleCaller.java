package com.disaster.alert.alertapi.domain.event.comparison;

import com.disaster.alert.alertapi.domain.event.comparison.CandidateModels.Model;
import com.disaster.alert.alertapi.domain.event.comparison.CandidateModels.Style;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/** OpenAI 와 llama-server 의 {@code /v1/chat/completions}. 429·5xx 만 다시 시도하고 그 밖의 오류는 바로 멈춘다. */
public class OpenAiCompatibleCaller implements ModelCaller {

    private static final int ATTEMPTS = 8; // 2초씩 늘려 합계 56초. 분당 토큰 한도의 1분 창을 넘긴다
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = client(System.getenv("HTTPS_PROXY"));
    private final Model model;
    private final URI endpoint;
    private final String apiKey;
    private final long retryBaseMillis;
    // 새 모델이 temperature 를 거부하면 이후 요청에서 뺀다. 결과에 남겨 어떤 조건이었는지 알 수 있게 한다.
    private boolean omitTemperature;

    public OpenAiCompatibleCaller(Model model, String baseUrl, String apiKey) {
        this(model, baseUrl, apiKey, 2000);
    }

    OpenAiCompatibleCaller(Model model, String baseUrl, String apiKey, long retryBaseMillis) {
        this.model = model;
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/v1/chat/completions");
        this.apiKey = apiKey;
        this.retryBaseMillis = retryBaseMillis;
    }

    /**
     * 프록시 주소를 해석한다. 원인 예외에는 비밀번호가 든 입력 전체가 실려 있어 붙이지 않는다.
     * <p>예: "http://u:p^w@host" → "HTTPS_PROXY 형식이 잘못됐습니다"
     */
    private static URI proxyUri(String proxy) {
        try {
            return URI.create(proxy);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("HTTPS_PROXY 형식이 잘못됐습니다");
        }
    }

    /**
     * HTTPS_PROXY 가 있으면 그 프록시로 나가는 클라이언트를 만든다. localhost 는 프록시를 타지 않는다.
     * <p>예: "http://user:pass@localhost:3128" → localhost:3128 로 연결
     */
    private static HttpClient client(String proxy) {
        HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10));
        if (proxy == null || proxy.isBlank()) {
            return builder.build();
        }
        URI uri = proxyUri(proxy);
        ProxySelector selector = ProxySelector.of(new InetSocketAddress(uri.getHost(), uri.getPort()));
        builder.proxy(new ProxySelector() {
            @Override
            public List<Proxy> select(URI target) {
                return "https".equals(target.getScheme()) ? selector.select(target) : List.of(Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI target, SocketAddress address, IOException e) {
                selector.connectFailed(target, address, e);
            }
        });
        return builder.build();
    }

    /**
     * 프록시 주소의 user:pass 를 Proxy-Authorization 값으로 바꾼다. Authenticator 를 쓰면 JDK 17 이 Authorization 헤더를 빠뜨려 401 이 된다.
     * <p>예: "http://a:b@localhost:3128" → "Basic YTpi", "http://localhost:3128" → null
     */
    private static String proxyAuthorization(String proxy) {
        String userInfo = proxy == null || proxy.isBlank() ? null : proxyUri(proxy).getUserInfo();
        return userInfo == null ? null : "Basic " + Base64.getEncoder().encodeToString(userInfo.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Reply call(String prompt, int maxTokens) throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofMinutes(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body(prompt, maxTokens))));
            String proxyAuth = proxyAuthorization(System.getenv("HTTPS_PROXY"));
            if (proxyAuth != null && "https".equals(endpoint.getScheme())) {
                request.header("Proxy-Authorization", proxyAuth);
            }
            if (apiKey != null) {
                request.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 200) {
                return reply(MAPPER.readTree(response.body()));
            }
            if (status == 400 && !omitTemperature && model.style() == Style.REASONING_OFF
                    && response.body().contains("temperature")) {
                omitTemperature = true;
                continue;
            }
            // insufficient_quota 는 429 지만 다시 보내도 풀리지 않는다
            boolean retryable = (status == 429 && !response.body().contains("insufficient_quota")) || status >= 500;
            if (!retryable || attempt >= ATTEMPTS) {
                throw new IOException(model.id() + " 호출 실패 HTTP " + status + ": " + response.body());
            }
            Thread.sleep(retryBaseMillis * attempt);
        }
    }

    ObjectNode body(String prompt, int maxTokens) {
        ObjectNode body = MAPPER.createObjectNode();
        body.put("model", model.id());
        body.putArray("messages").addObject().put("role", "user").put("content", prompt);
        if (!omitTemperature) {
            body.put("temperature", 0.0);
        }
        if (model.style() == Style.REASONING_OFF) {
            body.put("reasoning_effort", "none");
            body.put("max_completion_tokens", maxTokens);
        } else {
            body.put("max_tokens", maxTokens);
        }
        if (model.style() == Style.LLAMA) {
            body.putObject("chat_template_kwargs").put("enable_thinking", false);
        }
        return body;
    }

    private Reply reply(JsonNode response) throws IOException {
        // 답이나 usage 가 없는 200 을 저장하면 형식 실패·0원으로 영구히 남는다
        if (!response.path("choices").path(0).has("message") || !response.path("usage").has("prompt_tokens")) {
            throw new IOException(model.id() + " 응답에 choices 나 usage 가 없습니다: " + response);
        }
        JsonNode content = response.path("choices").path(0).path("message").path("content");
        JsonNode usage = response.path("usage");
        return new Reply(content.asText(""), usage.path("prompt_tokens").asLong(),
                usage.path("completion_tokens").asLong(), omitTemperature);
    }
}
