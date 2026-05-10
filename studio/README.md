# TerraSense Studio

本地结构审核工作台。它读取 `ScanWorkspace`，展示截图和硬事实 JSON，并写入动态 `vocabulary.json` 与人工 `review.json`。

## Commands

```bash
npm install
npm run dev -- --workspace ../run/terrasense_workspace/autotest/latest --port 31318
npm run build
npm run server -- --workspace ../run/terrasense_workspace/autotest/latest --port 31317
npm run test:api
```

`npm run dev` 的 `--port` 是前端页面端口；API 默认使用 `31317`，也可用 `--api-port` 覆盖。构建后 `npm run server` 会在同一个端口提供 API 和静态页面。
