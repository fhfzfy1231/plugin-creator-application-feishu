package cn.jnoasa.creatorapplication;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import run.halo.app.extension.Metadata;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CreatorApplicationFeishuNotifierTest {
    private static final JsonMapper MAPPER = JsonMapper.shared();

    @Test
    void buildInteractiveCardWithSignature() throws Exception {
        var notifier = new CreatorApplicationFeishuNotifier(null);
        var app = sampleApplication(CreatorApplication.Stage.CONTRIBUTOR);
        var settings = new CreatorApplicationFeishuNotifier.FeishuSettings(
            true,
            "https://open.feishu.cn/open-apis/bot/v2/hook/test-hook",
            "test-secret",
            "https://jnoasa.cn/console/creator-applications/review",
            "新的创作者申请",
            true,
            "interactive"
        );

        String body = notifier.buildRequestBody(app, settings);
        JsonNode root = MAPPER.readTree(body);

        assertEquals("interactive", root.get("msg_type").asString());
        assertNotNull(root.get("timestamp"));
        assertNotNull(root.get("sign"));
        assertEquals(
            CreatorApplicationFeishuNotifier.sign("test-secret", root.get("timestamp").asString()),
            root.get("sign").asString()
        );
        assertEquals("新的创作者申请", root.get("card").get("header").get("title").get("content").asString());
        assertTrue(body.contains("前往审核"));
        assertTrue(body.contains("<at id=all></at>"));
        assertFalse(body.contains("base64"));
    }

    @Test
    void buildTextMessageWithoutSignature() throws Exception {
        var notifier = new CreatorApplicationFeishuNotifier(null);
        var app = sampleApplication(CreatorApplication.Stage.AUTHOR);
        var settings = new CreatorApplicationFeishuNotifier.FeishuSettings(
            true,
            "https://open.feishu.cn/open-apis/bot/v2/hook/test-hook",
            "",
            "https://jnoasa.cn/console/creator-applications/review",
            "创作者投稿申请",
            false,
            "text"
        );

        String body = notifier.buildRequestBody(app, settings);
        JsonNode root = MAPPER.readTree(body);

        assertEquals("text", root.get("msg_type").asString());
        assertFalse(root.has("timestamp"));
        assertFalse(root.has("sign"));
        String text = root.get("content").get("text").asString();
        assertTrue(text.contains("第二阶段 · 创作者"));
        assertTrue(text.contains("我的测试文章"));
        assertTrue(text.contains("https://jnoasa.cn/console/creator-applications/review"));
    }

    @Test
    void verifyFeishuResponseHandlesCodes() {
        assertDoesNotThrow(() -> CreatorApplicationFeishuNotifier.verifyFeishuResponse(
            "{\"code\":0,\"msg\":\"success\"}"));
        assertDoesNotThrow(() -> CreatorApplicationFeishuNotifier.verifyFeishuResponse(
            "{\"StatusCode\":0,\"StatusMessage\":\"success\"}"));
        assertThrows(IllegalStateException.class,
            () -> CreatorApplicationFeishuNotifier.verifyFeishuResponse(
                "{\"code\":19021,\"msg\":\"sign match fail\"}"));
        assertThrows(IllegalStateException.class,
            () -> CreatorApplicationFeishuNotifier.verifyFeishuResponse(
                "{\"StatusCode\":19024,\"StatusMessage\":\"Key Words Not Found\"}"));
    }

    private static CreatorApplication sampleApplication(CreatorApplication.Stage stage) {
        var app = new CreatorApplication();
        var metadata = new Metadata();
        metadata.setName("creator-application-test1");
        app.setMetadata(metadata);

        var spec = new CreatorApplication.Spec();
        spec.setUsername("tester");
        spec.setDisplayName("测试用户");
        spec.setStage(stage);
        spec.setStatus(CreatorApplication.Status.PENDING);
        spec.setReason("想加入创作者");
        spec.setArticleTitle("我的测试文章");
        spec.setQqScreenshot("data:image/png;base64,iVBORw0KGgo=");
        spec.setSubmittedAt(Instant.parse("2026-12-29T07:00:00Z"));
        app.setSpec(spec);
        return app;
    }
}
