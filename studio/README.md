# TerraSense Studio

本地结构审核工作台。它读取 `ScanWorkspace`，展示截图和硬事实 JSON，并写入动态 `vocabulary.json` 与人工 `review.json`。

## Commands

```bash
npm install
node scripts/dev.mjs --workspace ../run/terrasense_workspace/autotest/latest --port 31318
npm run build
node server.mjs --workspace ../run/terrasense_workspace/autotest/latest --port 31317
npm run test:api
```

`node scripts/dev.mjs` 的 `--port` 是前端页面端口；API 默认使用 `31317`，也可用 `--api-port` 覆盖。构建后 `node server.mjs` 会在同一个端口提供 API 和静态页面。

不要使用 `npm run dev -- --workspace ...` 传参；新版 npm 会把 `--workspace` 当成 npm 自己的 workspace 选项。
