import { spawn } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { normalizeOptions } from "../server.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const studioRoot = path.resolve(__dirname, "..");
const args = parseArgs(process.argv.slice(2));
const apiConfig = normalizeOptions({
  workspaceRoot: args.workspaceRoot,
  projectRoot: args.projectRoot,
  port: args.apiPort || 31317,
  host: args.host || "127.0.0.1"
});
const vitePort = Number(args.port || args.vitePort || 31318);
const nodeBin = process.execPath;

const children = [];

const api = spawn(nodeBin, [
  path.join(studioRoot, "server.mjs"),
  "--workspace", apiConfig.workspaceRoot,
  "--project-root", apiConfig.projectRoot,
  "--port", String(apiConfig.port),
  "--host", apiConfig.host
], {
  cwd: studioRoot,
  stdio: "inherit"
});
children.push(api);

const vite = spawn(nodeBin, [
  path.join(studioRoot, "node_modules", "vite", "bin", "vite.js"),
  "--host", "127.0.0.1",
  "--port", String(vitePort)
], {
  cwd: studioRoot,
  stdio: "inherit",
  env: {
    ...process.env,
    TERRASENSE_STUDIO_API: `http://${apiConfig.host}:${apiConfig.port}`,
    TERRASENSE_STUDIO_API_PORT: String(apiConfig.port)
  }
});
children.push(vite);

console.log(JSON.stringify({
  event: "terrasense_studio_dev_started",
  appUrl: `http://127.0.0.1:${vitePort}`,
  apiUrl: `http://${apiConfig.host}:${apiConfig.port}`,
  workspaceRoot: apiConfig.workspaceRoot
}));

for (const child of children) {
  child.on("exit", (code, signal) => {
    if (code && code !== 0) {
      console.error(`[terrasense-studio] child exited code=${code} signal=${signal || ""}`);
    }
    shutdown();
  });
}

process.on("SIGINT", shutdown);
process.on("SIGTERM", shutdown);

function shutdown() {
  for (const child of children) {
    if (child.exitCode === null) child.kill("SIGTERM");
  }
  setTimeout(() => process.exit(0), 50);
}

function parseArgs(argv) {
  const out = {};
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--workspace") out.workspaceRoot = argv[++index];
    else if (arg === "--project-root") out.projectRoot = argv[++index];
    else if (arg === "--port") out.port = Number(argv[++index]);
    else if (arg === "--api-port") out.apiPort = Number(argv[++index]);
    else if (arg === "--vite-port") out.vitePort = Number(argv[++index]);
    else if (arg === "--host") out.host = argv[++index];
  }
  return out;
}
