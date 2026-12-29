package cn.jnoasa.creatorapplication;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import run.halo.app.plugin.ReactiveSettingFetcher;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class CreatorApplicationFeishuNotifier {
    private static final String SETTINGS_GROUP = "feishu";
    private static final String DEFAULT_TITLE = "新的创作者申请";
    private static final String DEFAULT_MSG_TYPE = "interactive";
    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(DISPLAY_ZONE);
    private static final JsonMapper JSON_MAPPER = JsonMapper.shared();
    private static final WebClient WEB_CLIENT = WebClient.builder()
        .defaultHeader("User-Agent", "Halo-Creator-Application-Feishu/0.5.0")
        .build();

    private final ReactiveSettingFetcher settingFetcher;

    public Mono<Void> notifySubmitted(CreatorApplication application) {
        return settingFetcher.fetch(SETTINGS_GROUP, FeishuSettings.class)
            .defaultIfEmpty(FeishuSettings.disabled())
            .flatMap(settings -> {
                if (!settings.isUsable()) {
                    return Mono.empty();
                }
                return send(application, settings);
            })
            .retryWhen(Retry.backoff(2, Duration.ofSeconds(1)).maxBackoff(Duration.ofSeconds(5)))
            .onErrorResume(error -> {
                log.warn("Failed to send creator application Feishu notification for {}",
                    application.getMetadata().getName(), error);
                return Mono.empty();
            });
    }

    private Mono<Void> send(CreatorApplication application, FeishuSettings settings) {
        return Mono.fromCallable(() -> buildRequestBody(application, settings))
            .flatMap(body -> WEB_CLIENT.post()
                .uri(settings.webhookUrl().trim())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(String.class)
                .defaultIfEmpty("")
                .doOnNext(CreatorApplicationFeishuNotifier::verifyFeishuResponse))
            .then();
    }

    String buildRequestBody(CreatorApplication application, FeishuSettings settings)
        throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();

        String secret = settings.secret();
        if (secret != null && !secret.isBlank()) {
            String timestamp = Long.toString(Instant.now().getEpochSecond());
            payload.put("timestamp", timestamp);
            payload.put("sign", sign(secret.trim(), timestamp));
        }

        String msgType = settings.resolvedMsgType();
        if ("text".equals(msgType)) {
            payload.put("msg_type", "text");
            payload.put("content", Map.of("text", buildTextContent(application, settings)));
        } else {
            payload.put("msg_type", "interactive");
            payload.put("card", buildCardContent(application, settings));
        }

        return JSON_MAPPER.writeValueAsString(payload);
    }

    private static Map<String, Object> buildCardContent(CreatorApplication application,
                                                        FeishuSettings settings) {
        var spec = application.getSpec();
        String username = safeText(spec.getUsername(), "未知");
        String displayName = safeText(spec.getDisplayName(), username);
        String stageLabel = formatStage(spec.getStage());
        String title = safeText(settings.title(), DEFAULT_TITLE);
        String template = spec.getStage() == CreatorApplication.Stage.AUTHOR
            ? "turquoise" : "blue";

        List<Map<String, Object>> elements = new ArrayList<>();

        List<Map<String, Object>> fields = new ArrayList<>();
        fields.add(markdownField("**申请人**\n" + escapeLarkMd(displayName)
            + "（@" + escapeLarkMd(username) + "）"));
        fields.add(markdownField("**申请阶段**\n" + stageLabel));
        elements.add(Map.of("tag", "div", "fields", fields));

        String detailLabel = spec.getStage() == CreatorApplication.Stage.CONTRIBUTOR
            ? "申请理由" : "文章名称";
        String detailValue = spec.getStage() == CreatorApplication.Stage.CONTRIBUTOR
            ? safeText(spec.getReason(), "未填写")
            : safeText(spec.getArticleTitle(), "未填写");
        elements.add(Map.of(
            "tag", "div",
            "text", Map.of(
                "tag", "lark_md",
                "content", "**" + detailLabel + "**\n" + escapeLarkMd(detailValue)
            )
        ));

        if (spec.getSubmittedAt() != null) {
            elements.add(Map.of(
                "tag", "div",
                "text", Map.of(
                    "tag", "lark_md",
                    "content", "**提交时间**\n" + TIME_FORMATTER.format(spec.getSubmittedAt())
                )
            ));
        }

        if (Boolean.TRUE.equals(settings.atAll())) {
            elements.add(Map.of(
                "tag", "div",
                "text", Map.of(
                    "tag", "lark_md",
                    "content", "<at id=all></at> 请管理员及时审核"
                )
            ));
        }

        String reviewUrl = safeText(settings.reviewUrl(), "");
        if (!reviewUrl.isEmpty()) {
            elements.add(Map.of("tag", "hr"));
            Map<String, Object> button = new LinkedHashMap<>();
            button.put("tag", "button");
            button.put("text", Map.of("tag", "plain_text", "content", "前往审核"));
            button.put("type", "primary");
            button.put("url", reviewUrl);
            elements.add(Map.of("tag", "action", "actions", List.of(button)));
        }

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("config", Map.of("wide_screen_mode", true));
        card.put("header", Map.of(
            "title", Map.of("tag", "plain_text", "content", title),
            "template", template
        ));
        card.put("elements", elements);
        return card;
    }

    private static String buildTextContent(CreatorApplication application,
                                           FeishuSettings settings) {
        var spec = application.getSpec();
        String username = safeText(spec.getUsername(), "未知");
        String displayName = safeText(spec.getDisplayName(), username);
        String stageLabel = formatStage(spec.getStage());
        String title = safeText(settings.title(), DEFAULT_TITLE);

        StringBuilder sb = new StringBuilder();
        if (Boolean.TRUE.equals(settings.atAll())) {
            sb.append("<at user_id=\"all\">所有人</at> ");
        }
        sb.append(title).append("\n\n");
        sb.append("申请人：").append(displayName).append("（@").append(username).append("）\n");
        sb.append("申请阶段：").append(stageLabel).append("\n");
        if (spec.getStage() == CreatorApplication.Stage.CONTRIBUTOR) {
            sb.append("申请理由：").append(safeText(spec.getReason(), "未填写")).append("\n");
        } else {
            sb.append("文章名称：").append(safeText(spec.getArticleTitle(), "未填写")).append("\n");
        }
        if (spec.getSubmittedAt() != null) {
            sb.append("提交时间：").append(TIME_FORMATTER.format(spec.getSubmittedAt())).append("\n");
        }
        String reviewUrl = safeText(settings.reviewUrl(), "");
        if (!reviewUrl.isEmpty()) {
            sb.append("\n审核入口：").append(reviewUrl);
        }
        return sb.toString();
    }

    static String sign(String secret, String timestamp) throws GeneralSecurityException {
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(stringToSign.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] signData = mac.doFinal(new byte[0]);
        return Base64.getEncoder().encodeToString(signData);
    }

    static void verifyFeishuResponse(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return;
        }
        JsonNode root = JSON_MAPPER.readTree(responseBody);
        if (root.has("code")) {
            int code = root.get("code").asInt(-1);
            if (code != 0) {
                String msg = root.has("msg") ? root.get("msg").asString("unknown") : "unknown";
                throw new IllegalStateException(
                    "Feishu webhook returned code=" + code + ", msg=" + msg);
            }
            return;
        }
        if (root.has("StatusCode")) {
            int statusCode = root.get("StatusCode").asInt(-1);
            if (statusCode != 0) {
                String msg = root.has("StatusMessage")
                    ? root.get("StatusMessage").asString("unknown") : "unknown";
                throw new IllegalStateException(
                    "Feishu webhook returned StatusCode=" + statusCode + ", msg=" + msg);
            }
        }
    }

    private static Map<String, Object> markdownField(String content) {
        return Map.of(
            "is_short", true,
            "text", Map.of("tag", "lark_md", "content", content)
        );
    }

    private static String formatStage(CreatorApplication.Stage stage) {
        if (stage == CreatorApplication.Stage.CONTRIBUTOR) {
            return "第一阶段 · 贡献者";
        }
        if (stage == CreatorApplication.Stage.AUTHOR) {
            return "第二阶段 · 创作者";
        }
        return "未知阶段";
    }

    private static String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String escapeLarkMd(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    public record FeishuSettings(Boolean enabled, String webhookUrl, String secret,
                                 String reviewUrl, String title, Boolean atAll,
                                 String msgType) {
        static FeishuSettings disabled() {
            return new FeishuSettings(false, null, null, null, DEFAULT_TITLE, false,
                DEFAULT_MSG_TYPE);
        }

        boolean isUsable() {
            if (!Boolean.TRUE.equals(enabled) || webhookUrl == null || webhookUrl.isBlank()) {
                return false;
            }
            String trimmed = webhookUrl.trim();
            return trimmed.startsWith("https://") || trimmed.startsWith("http://");
        }

        String resolvedMsgType() {
            if (msgType != null && "text".equalsIgnoreCase(msgType.trim())) {
                return "text";
            }
            return DEFAULT_MSG_TYPE;
        }
    }
}
