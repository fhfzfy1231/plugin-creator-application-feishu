# Halo 创作者申请插件（飞书直连版）

基于 [`fhfzfy1231/plugin-creator-application`](https://github.com/fhfzfy1231/plugin-creator-application)（`v0.4.0`）二次开发的新插件，**直接对接飞书群自定义机器人 Webhook**，无需再经过 AstrBot 转发；同时保留原 AstrBot Webhook 通知分组作为兼容可选项。

## 与原版差异

- 插件名：`PluginCreatorApplicationFeishu`（`v0.5.0`），显示名称「创作者申请（飞书通知）」。
- 新增 **飞书通知** 设置分组（`feishu`）：
  - 支持 **交互式卡片**（默认，含申请人、申请阶段、申请理由/文章名称、提交时间与「前往审核」跳转按钮）和 **纯文本** 两种消息格式。
  - 支持飞书机器人 **签名校验**（`timestamp` + `sign`，`HmacSHA256` Base64，留空则不加签）。
  - 支持可选 **`@所有人`** 提醒与自定义通知标题。
  - 校验飞书响应体中的 `code` / `StatusCode`，非 `0` 时记录明确告警并按退避策略重试 2 次。
  - 与原版一致，绝不外发 QQ 群截图 Base64 数据。
- 保留原 **AstrBot 通知** 设置分组（`webhook`），可根据需要单独开启或与飞书双推。
- 复用原自定义模型 GVK（`creator.jnoasa.cn/v1alpha1 CreatorApplication`）及 API 路由（`api.creator.jnoasa.cn/v1alpha1`），便于无缝继承历史申请记录。

## 部署切换说明

> 请勿同时启用 `PluginCreatorApplication` 和 `PluginCreatorApplicationFeishu`（两者共享同一套 CRD 模型和 API 路由）。

1. 在 Halo 控制台先**停用**旧插件 `PluginCreatorApplication`。
2. 上传本插件构建产物 `build/libs/plugin-creator-application-feishu-0.5.0.jar` 并**启用**。
3. 进入插件详情 →「设置」→「飞书通知」，勾选启用并填入：
   - 飞书群自定义机器人 Webhook 地址（`https://open.feishu.cn/open-apis/bot/v2/hook/...`）
   - （可选）飞书签名校验密钥
   - 审核页面完整地址（默认 `https://jnoasa.cn/console/creator-applications/review`）
4. 保存即可生效，原有申请记录与权限组无需重新迁移。

## 构建

环境要求：JDK 21、Node.js 20+、pnpm 9+。

```bash
./gradlew clean build
```

推送到 `main` 分支后，GitHub Actions（`.github/workflows/ci.yaml`）会自动执行构建并上传可下载的 `.jar` 产物。
