#!/usr/bin/env node

const fs = require("fs");
const path = require("path");
const os = require("os");
const { pathToFileURL } = require("url");
const { spawn } = require("child_process");

let currentProcess = null;
let currentRun = null;
let currentStudioProcess = null;
let currentStudioRun = null;
let currentAiTagRun = null;

const TOOLS = [
  {
    name: "terrasense_autotest_v1_start",
    description: "Start TerraSense Forge client autotest v1 and prepare the ScanWorkspace.",
    inputSchema: {
      type: "object",
      properties: {
        projectRoot: { type: "string", description: "TerraSense repository root. Defaults to parent of mcp-server." },
        worldPath: { type: "string", description: "Singleplayer save directory. Defaults to run/saves/新的世界." },
        workspacePath: { type: "string", description: "Workspace output directory. Defaults to run/terrasense_workspace/autotest/latest." },
        gradleArgs: { type: "array", items: { type: "string" }, description: "Extra Gradle args after runClient." }
      }
    }
  },
  {
    name: "terrasense_autotest_v1_status",
    description: "Return TerraSense autotest v1 process and ScanWorkspace manifest status.",
    inputSchema: {
      type: "object",
      properties: {
        workspacePath: { type: "string", description: "Workspace output directory. Defaults to last started workspace." }
      }
    }
  },
  {
    name: "terrasense_autotest_v1_stop",
    description: "Stop the current TerraSense autotest v1 client process.",
    inputSchema: { type: "object", properties: {} }
  },
  {
    name: "terrasense_assembly_scan_start",
    description: "Start TerraSense Forge client and scan one command-generated jigsaw assembly sample.",
    inputSchema: {
      type: "object",
      properties: {
        projectRoot: { type: "string", description: "TerraSense repository root. Defaults to parent of mcp-server." },
        worldPath: { type: "string", description: "Singleplayer save directory. Defaults to run/saves/新的世界." },
        workspacePath: { type: "string", description: "Workspace output directory. Defaults to run/terrasense_workspace/assembly/latest." },
        startPool: { type: "string", description: "Jigsaw start pool id, e.g. minecraft:village/plains/town_centers." },
        target: { type: "string", description: "Jigsaw target id. Defaults to minecraft:town_centers." },
        maxDepth: { type: "number", description: "Jigsaw max depth. Defaults to 7." },
        gradleArgs: { type: "array", items: { type: "string" }, description: "Extra Gradle args after runClient." }
      },
      required: ["startPool"]
    }
  },
  {
    name: "terrasense_structure_assembly_scan_start",
    description: "Start TerraSense Forge client and scan one command-generated structure assembly sample using Minecraft place structure.",
    inputSchema: {
      type: "object",
      properties: {
        projectRoot: { type: "string", description: "TerraSense repository root. Defaults to parent of mcp-server." },
        worldPath: { type: "string", description: "Singleplayer save directory. Defaults to run/saves/新的世界." },
        workspacePath: { type: "string", description: "Workspace output directory. Defaults to run/terrasense_workspace/structure_assembly/latest." },
        structureId: { type: "string", description: "Worldgen structure id, e.g. minecraft:village_plains or trek:village/plains." },
        gradleArgs: { type: "array", items: { type: "string" }, description: "Extra Gradle args after runClient." }
      },
      required: ["structureId"]
    }
  },
  {
    name: "terrasense_studio_v2_start",
    description: "Start TerraSense Studio v2 for a ScanWorkspace.",
    inputSchema: {
      type: "object",
      properties: {
        projectRoot: { type: "string", description: "TerraSense repository root. Defaults to parent of mcp-server." },
        workspacePath: { type: "string", description: "ScanWorkspace directory. Defaults to run/terrasense_workspace/autotest/latest." },
        port: { type: "number", description: "Studio API/static port. Defaults to 31317." },
        nodePath: { type: "string", description: "Node executable. Defaults to process.execPath." }
      }
    }
  },
  {
    name: "terrasense_studio_v2_status",
    description: "Return TerraSense Studio v2 process and workspace status.",
    inputSchema: {
      type: "object",
      properties: {
        workspacePath: { type: "string", description: "ScanWorkspace directory. Defaults to last started Studio workspace." }
      }
    }
  },
  {
    name: "terrasense_studio_v2_stop",
    description: "Stop the current TerraSense Studio v2 process.",
    inputSchema: { type: "object", properties: {} }
  },
  {
    name: "terrasense_ai_tag_v3_start",
    description: "Start TerraSense v3 AI suggestion batch tagging for a ScanWorkspace.",
    inputSchema: {
      type: "object",
      properties: {
        projectRoot: { type: "string", description: "TerraSense repository root. Defaults to parent of mcp-server." },
        workspacePath: { type: "string", description: "ScanWorkspace directory. Defaults to run/terrasense_workspace/autotest/latest." },
        mode: { type: "string", enum: ["mock", "kimi_vision"], description: "AI provider mode. Defaults to mock." },
        target: { type: "string", enum: ["all", "missing", "selected"], description: "Structures to process. Defaults to all." },
        safeStructureIds: { type: "array", items: { type: "string" }, description: "Selected safe structure ids when target=selected." },
        concurrency: { type: "number", description: "Batch concurrency. Defaults to 1." }
      }
    }
  },
  {
    name: "terrasense_ai_tag_v3_status",
    description: "Return TerraSense v3 AI suggestion batch status.",
    inputSchema: {
      type: "object",
      properties: {
        jobId: { type: "string", description: "Job id. Defaults to last v3 AI tag job." },
        workspacePath: { type: "string", description: "ScanWorkspace directory. Defaults to last v3 AI tag workspace." }
      }
    }
  },
  {
    name: "terrasense_ai_tag_v3_stop",
    description: "Cancel the current TerraSense v3 AI suggestion batch job.",
    inputSchema: { type: "object", properties: { jobId: { type: "string" } } }
  }
];

let buffer = Buffer.alloc(0);
process.stdin.on("data", (chunk) => {
  buffer = Buffer.concat([buffer, chunk]);
  while (true) {
    const message = readMessage();
    if (!message) break;
    handleMessage(message).catch((error) => respondError(null, -32603, error.message));
  }
});

async function handleMessage(message) {
  let request;
  try {
    request = JSON.parse(message);
  } catch (error) {
    respondError(null, -32700, "Parse error");
    return;
  }

  if (!request.method) return;

  if (request.method === "initialize") {
    respond(request.id, {
      protocolVersion: "2024-11-05",
      capabilities: { tools: {} },
      serverInfo: { name: "terrasense-autotest", version: "1.0.0" }
    });
    return;
  }

  if (request.method === "notifications/initialized") {
    return;
  }

  if (request.method === "tools/list") {
    respond(request.id, { tools: TOOLS });
    return;
  }

  if (request.method === "tools/call") {
    const { name, arguments: args = {} } = request.params || {};
    try {
      const result = await callTool(name, args);
      respond(request.id, result);
    } catch (error) {
      respond(request.id, textResult(`Error: ${error.message}`, true));
    }
    return;
  }

  respondError(request.id, -32601, `Unknown method: ${request.method}`);
}

async function callTool(name, args) {
  switch (name) {
    case "terrasense_autotest_v1_start":
      return start(args);
    case "terrasense_autotest_v1_status":
      return status(args);
    case "terrasense_autotest_v1_stop":
      return stop();
    case "terrasense_assembly_scan_start":
      return startAssemblyScan(args);
    case "terrasense_structure_assembly_scan_start":
      return startStructureAssemblyScan(args);
    case "terrasense_studio_v2_start":
      return startStudio(args);
    case "terrasense_studio_v2_status":
      return studioStatus(args);
    case "terrasense_studio_v2_stop":
      return stopStudio();
    case "terrasense_ai_tag_v3_start":
      return startAiTag(args);
    case "terrasense_ai_tag_v3_status":
      return aiTagStatus(args);
    case "terrasense_ai_tag_v3_stop":
      return stopAiTag(args);
    default:
      throw new Error(`Unknown tool: ${name}`);
  }
}

function start(args) {
  if (currentProcess && currentProcess.exitCode === null) {
    throw new Error(`Autotest already running with pid ${currentProcess.pid}`);
  }

  const projectRoot = resolveProjectRoot(args.projectRoot);
  const runDir = path.join(projectRoot, "run");
  const worldPath = path.resolve(projectRoot, args.worldPath || process.env.TERRASENSE_TEST_WORLD || path.join(runDir, "saves", "新的世界"));
  const workspacePath = path.resolve(projectRoot, args.workspacePath || process.env.TERRASENSE_WORKSPACE_DIR || path.join(runDir, "terrasense_workspace", "autotest", "latest"));
  const logPath = path.join(workspacePath, "runClient.log");

  if (!fs.existsSync(worldPath) || !fs.statSync(worldPath).isDirectory()) {
    throw new Error(`Test world not found: ${worldPath}`);
  }

  rmrf(workspacePath);
  fs.mkdirSync(workspacePath, { recursive: true });

  const gradle = process.platform === "win32" ? "gradlew.bat" : "bash";
  const gradleScript = process.platform === "win32" ? [] : ["./gradlew"];
  const gradleArgs = ["runClient", `--args=--quickPlaySingleplayer ${path.basename(worldPath)}`, ...(args.gradleArgs || [])];
  const logStream = fs.createWriteStream(logPath, { flags: "a" });
  const child = spawn(gradle, [...gradleScript, ...gradleArgs], {
    cwd: projectRoot,
    shell: process.platform === "win32",
    env: {
      ...process.env,
      TERRASENSE_AUTOTEST_V1: "1",
      TERRASENSE_WORKSPACE_DIR: workspacePath,
      TERRASENSE_TEST_WORLD: worldPath
    },
    stdio: ["ignore", "pipe", "pipe"]
  });

  child.stdout.pipe(logStream);
  child.stderr.pipe(logStream);
  child.on("exit", (code, signal) => {
    logStream.write(`\n[terrasense-mcp] runClient exited code=${code} signal=${signal || ""}\n`);
    logStream.end();
  });

  currentProcess = child;
  currentRun = { projectRoot, worldPath, workspacePath, logPath, startedAt: new Date().toISOString() };

  return jsonResult({
    pid: child.pid,
    projectRoot,
    worldPath,
    workspacePath,
    logPath,
    command: `${gradle} ${[...gradleScript, ...gradleArgs].join(" ")}`
  });
}

function startAssemblyScan(args) {
  if (currentProcess && currentProcess.exitCode === null) {
    throw new Error(`Autotest already running with pid ${currentProcess.pid}`);
  }

  const projectRoot = resolveProjectRoot(args.projectRoot);
  const runDir = path.join(projectRoot, "run");
  const worldPath = path.resolve(projectRoot, args.worldPath || process.env.TERRASENSE_TEST_WORLD || path.join(runDir, "saves", "新的世界"));
  const workspacePath = path.resolve(projectRoot, args.workspacePath || process.env.TERRASENSE_WORKSPACE_DIR || path.join(runDir, "terrasense_workspace", "assembly", "latest"));
  const logPath = path.join(workspacePath, "runClient.log");
  const startPool = cleanRequiredString(args.startPool, "startPool");
  const target = cleanOptionalString(args.target) || "minecraft:town_centers";
  const maxDepth = String(Number.isFinite(Number(args.maxDepth)) ? Number(args.maxDepth) : 7);

  if (!fs.existsSync(worldPath) || !fs.statSync(worldPath).isDirectory()) {
    throw new Error(`Test world not found: ${worldPath}`);
  }

  rmrf(workspacePath);
  fs.mkdirSync(workspacePath, { recursive: true });

  const gradle = process.platform === "win32" ? "gradlew.bat" : "bash";
  const gradleScript = process.platform === "win32" ? [] : ["./gradlew"];
  const gradleArgs = ["runClient", `--args=--quickPlaySingleplayer ${path.basename(worldPath)}`, ...(args.gradleArgs || [])];
  const logStream = fs.createWriteStream(logPath, { flags: "a" });
  const child = spawn(gradle, [...gradleScript, ...gradleArgs], {
    cwd: projectRoot,
    shell: process.platform === "win32",
    env: {
      ...process.env,
      TERRASENSE_WORKSPACE_DIR: workspacePath,
      TERRASENSE_TEST_WORLD: worldPath,
      TERRASENSE_ASSEMBLY_START_POOL: startPool,
      TERRASENSE_ASSEMBLY_TARGET: target,
      TERRASENSE_ASSEMBLY_MAX_DEPTH: maxDepth
    },
    stdio: ["ignore", "pipe", "pipe"]
  });

  child.stdout.pipe(logStream);
  child.stderr.pipe(logStream);
  child.on("exit", (code, signal) => {
    logStream.write(`\n[terrasense-mcp] assembly runClient exited code=${code} signal=${signal || ""}\n`);
    logStream.end();
  });

  currentProcess = child;
  currentRun = {
    projectRoot,
    worldPath,
    workspacePath,
    logPath,
    startPool,
    target,
    maxDepth: Number(maxDepth),
    startedAt: new Date().toISOString()
  };

  return jsonResult({
    pid: child.pid,
    projectRoot,
    worldPath,
    workspacePath,
    logPath,
    startPool,
    target,
    maxDepth: Number(maxDepth),
    command: `${gradle} ${[...gradleScript, ...gradleArgs].join(" ")}`
  });
}

function startStructureAssemblyScan(args) {
  if (currentProcess && currentProcess.exitCode === null) {
    throw new Error(`Autotest already running with pid ${currentProcess.pid}`);
  }

  const projectRoot = resolveProjectRoot(args.projectRoot);
  const runDir = path.join(projectRoot, "run");
  const worldPath = path.resolve(projectRoot, args.worldPath || process.env.TERRASENSE_TEST_WORLD || path.join(runDir, "saves", "新的世界"));
  const workspacePath = path.resolve(projectRoot, args.workspacePath || process.env.TERRASENSE_WORKSPACE_DIR || path.join(runDir, "terrasense_workspace", "structure_assembly", "latest"));
  const logPath = path.join(workspacePath, "runClient.log");
  const structureId = cleanRequiredString(args.structureId, "structureId");

  if (!fs.existsSync(worldPath) || !fs.statSync(worldPath).isDirectory()) {
    throw new Error(`Test world not found: ${worldPath}`);
  }

  rmrf(workspacePath);
  fs.mkdirSync(workspacePath, { recursive: true });

  const gradle = process.platform === "win32" ? "gradlew.bat" : "bash";
  const gradleScript = process.platform === "win32" ? [] : ["./gradlew"];
  const gradleArgs = ["runClient", `--args=--quickPlaySingleplayer ${path.basename(worldPath)}`, ...(args.gradleArgs || [])];
  const logStream = fs.createWriteStream(logPath, { flags: "a" });
  const child = spawn(gradle, [...gradleScript, ...gradleArgs], {
    cwd: projectRoot,
    shell: process.platform === "win32",
    env: {
      ...process.env,
      TERRASENSE_WORKSPACE_DIR: workspacePath,
      TERRASENSE_TEST_WORLD: worldPath,
      TERRASENSE_STRUCTURE_ASSEMBLY_ID: structureId
    },
    stdio: ["ignore", "pipe", "pipe"]
  });

  child.stdout.pipe(logStream);
  child.stderr.pipe(logStream);
  child.on("exit", (code, signal) => {
    logStream.write(`\n[terrasense-mcp] structure assembly runClient exited code=${code} signal=${signal || ""}\n`);
    logStream.end();
  });

  currentProcess = child;
  currentRun = {
    projectRoot,
    worldPath,
    workspacePath,
    logPath,
    structureId,
    startedAt: new Date().toISOString()
  };

  return jsonResult({
    pid: child.pid,
    projectRoot,
    worldPath,
    workspacePath,
    logPath,
    structureId,
    command: `${gradle} ${[...gradleScript, ...gradleArgs].join(" ")}`
  });
}

function status(args = {}) {
  const workspacePath = path.resolve(args.workspacePath || currentRun?.workspacePath || defaultWorkspacePath());
  const manifestPath = path.join(workspacePath, "scan_manifest.json");
  const manifest = readJsonIfExists(manifestPath);
  const proc = currentProcess ? {
    pid: currentProcess.pid,
    running: currentProcess.exitCode === null,
    exitCode: currentProcess.exitCode,
    signalCode: currentProcess.signalCode || null
  } : null;

  return jsonResult({
    process: proc,
    workspacePath,
    manifestPath,
    manifestExists: !!manifest,
    manifest
  });
}

function stop() {
  if (!currentProcess || currentProcess.exitCode !== null) {
    return jsonResult({ stopped: false, message: "No running TerraSense autotest process." });
  }

  const pid = currentProcess.pid;
  currentProcess.kill(process.platform === "win32" ? undefined : "SIGTERM");
  return jsonResult({ stopped: true, pid });
}

function startStudio(args) {
  if (currentStudioProcess && currentStudioProcess.exitCode === null) {
    throw new Error(`Studio already running with pid ${currentStudioProcess.pid}`);
  }

  const projectRoot = resolveProjectRoot(args.projectRoot);
  const workspacePath = path.resolve(projectRoot, args.workspacePath || process.env.TERRASENSE_STUDIO_WORKSPACE || defaultWorkspacePath(projectRoot));
  const studioRoot = path.join(projectRoot, "studio");
  const serverPath = path.join(studioRoot, "server.mjs");
  const logPath = path.join(workspacePath, "studio.log");
  const port = Number(args.port || process.env.TERRASENSE_STUDIO_PORT || 31317);
  const host = "127.0.0.1";
  const nodePath = args.nodePath || process.env.TERRASENSE_NODE || process.execPath;

  if (!fs.existsSync(workspacePath) || !fs.statSync(workspacePath).isDirectory()) {
    throw new Error(`ScanWorkspace not found: ${workspacePath}`);
  }
  if (!fs.existsSync(path.join(workspacePath, "scan_manifest.json"))) {
    throw new Error(`scan_manifest.json not found in workspace: ${workspacePath}`);
  }
  if (!fs.existsSync(serverPath)) {
    throw new Error(`Studio server not found: ${serverPath}`);
  }

  const logStream = fs.createWriteStream(logPath, { flags: "a" });
  const child = spawn(nodePath, [
    serverPath,
    "--workspace", workspacePath,
    "--project-root", projectRoot,
    "--port", String(port),
    "--host", host
  ], {
    cwd: studioRoot,
    env: {
      ...process.env,
      TERRASENSE_STUDIO_WORKSPACE: workspacePath,
      TERRASENSE_STUDIO_PORT: String(port)
    },
    stdio: ["ignore", "pipe", "pipe"]
  });

  child.stdout.pipe(logStream);
  child.stderr.pipe(logStream);
  child.on("exit", (code, signal) => {
    logStream.write(`\n[terrasense-mcp] studio exited code=${code} signal=${signal || ""}\n`);
    logStream.end();
  });

  currentStudioProcess = child;
  currentStudioRun = {
    projectRoot,
    workspacePath,
    studioRoot,
    logPath,
    port,
    url: `http://${host}:${port}`,
    startedAt: new Date().toISOString()
  };

  return jsonResult({
    pid: child.pid,
    projectRoot,
    workspacePath,
    studioRoot,
    logPath,
    port,
    url: currentStudioRun.url,
    command: `${nodePath} ${serverPath} --workspace ${workspacePath} --project-root ${projectRoot} --port ${port} --host ${host}`
  });
}

function studioStatus(args = {}) {
  const workspacePath = path.resolve(args.workspacePath || currentStudioRun?.workspacePath || defaultWorkspacePath());
  const manifestPath = path.join(workspacePath, "scan_manifest.json");
  const vocabularyPath = path.join(workspacePath, "vocabulary.json");
  const manifest = readJsonIfExists(manifestPath);
  const vocabulary = readJsonIfExists(vocabularyPath);
  const proc = currentStudioProcess ? {
    pid: currentStudioProcess.pid,
    running: currentStudioProcess.exitCode === null,
    exitCode: currentStudioProcess.exitCode,
    signalCode: currentStudioProcess.signalCode || null
  } : null;

  return jsonResult({
    process: proc,
    workspacePath,
    manifestPath,
    manifestExists: !!manifest,
    vocabularyPath,
    vocabularyExists: !!vocabulary,
    vocabularyTermCount: vocabulary?.terms?.length || 0,
    url: currentStudioRun?.url || null,
    manifest
  });
}

function stopStudio() {
  if (!currentStudioProcess || currentStudioProcess.exitCode !== null) {
    return jsonResult({ stopped: false, message: "No running TerraSense Studio process." });
  }

  const pid = currentStudioProcess.pid;
  currentStudioProcess.kill(process.platform === "win32" ? undefined : "SIGTERM");
  return jsonResult({ stopped: true, pid });
}

async function startAiTag(args = {}) {
  const projectRoot = resolveProjectRoot(args.projectRoot);
  const workspacePath = path.resolve(projectRoot, args.workspacePath || process.env.TERRASENSE_STUDIO_WORKSPACE || defaultWorkspacePath(projectRoot));
  if (!fs.existsSync(workspacePath) || !fs.statSync(workspacePath).isDirectory()) {
    throw new Error(`ScanWorkspace not found: ${workspacePath}`);
  }
  if (!fs.existsSync(path.join(workspacePath, "scan_manifest.json"))) {
    throw new Error(`scan_manifest.json not found in workspace: ${workspacePath}`);
  }

  const studio = await importStudioServer(projectRoot);
  const job = studio.createAiSuggestionJob(workspacePath, {
    mode: args.mode || "mock",
    target: args.target || "all",
    safeStructureIds: args.safeStructureIds || [],
    concurrency: args.concurrency || 1
  });
  currentAiTagRun = {
    projectRoot,
    workspacePath,
    jobId: job.job_id,
    mode: job.mode,
    target: job.target,
    startedAt: new Date().toISOString()
  };
  return jsonResult({
    jobId: job.job_id,
    status: job.status,
    mode: job.mode,
    target: job.target,
    total: job.total,
    workspacePath
  });
}

async function aiTagStatus(args = {}) {
  const projectRoot = resolveProjectRoot(args.projectRoot);
  const workspacePath = path.resolve(args.workspacePath || currentAiTagRun?.workspacePath || defaultWorkspacePath(projectRoot));
  const jobId = args.jobId || currentAiTagRun?.jobId;
  const manifestPath = path.join(workspacePath, "scan_manifest.json");
  const manifest = readJsonIfExists(manifestPath);
  let job = null;
  if (jobId) {
    const studio = await importStudioServer(currentAiTagRun?.projectRoot || projectRoot);
    job = studio.getAiSuggestionJob(jobId);
  }
  return jsonResult({
    job,
    workspacePath,
    manifestPath,
    manifestExists: !!manifest,
    aiSuggestionCount: countAiSuggestions(workspacePath, manifest),
    manifest
  });
}

async function stopAiTag(args = {}) {
  const jobId = args.jobId || currentAiTagRun?.jobId;
  if (!jobId) {
    return jsonResult({ stopped: false, message: "No TerraSense v3 AI tag job has been started." });
  }
  const projectRoot = currentAiTagRun?.projectRoot || resolveProjectRoot(args.projectRoot);
  const studio = await importStudioServer(projectRoot);
  const job = studio.cancelAiSuggestionJob(jobId);
  return jsonResult({ stopped: true, job });
}

function resolveProjectRoot(input) {
  if (input) return path.resolve(input);
  return path.resolve(__dirname, "..");
}

function defaultWorkspacePath(projectRoot = resolveProjectRoot()) {
  return path.join(projectRoot, "run", "terrasense_workspace", "autotest", "latest");
}

function rmrf(target) {
  fs.rmSync(target, { recursive: true, force: true });
}

function cleanRequiredString(value, label) {
  const text = cleanOptionalString(value);
  if (!text) throw new Error(`${label} is required`);
  return text;
}

function cleanOptionalString(value) {
  return typeof value === "string" ? value.trim() : "";
}

function readJsonIfExists(file) {
  if (!fs.existsSync(file)) return null;
  return JSON.parse(fs.readFileSync(file, "utf8"));
}

async function importStudioServer(projectRoot) {
  const serverPath = path.join(projectRoot, "studio", "server.mjs");
  if (!fs.existsSync(serverPath)) throw new Error(`Studio server not found: ${serverPath}`);
  return import(pathToFileURL(serverPath).href);
}

function countAiSuggestions(workspacePath, manifest) {
  if (!manifest?.structures) return 0;
  let count = 0;
  for (const entry of manifest.structures) {
    const aiPath = entry.paths?.ai_suggestion || path.join("structures", entry.safe_structure_id, "ai_suggestion.json");
    if (fs.existsSync(path.join(workspacePath, aiPath))) count += 1;
  }
  return count;
}

function jsonResult(value) {
  return textResult(JSON.stringify(value, null, 2), false);
}

function textResult(text, isError = false) {
  return { content: [{ type: "text", text }], isError };
}

function respond(id, result) {
  write({ jsonrpc: "2.0", id, result });
}

function respondError(id, code, message) {
  write({ jsonrpc: "2.0", id, error: { code, message } });
}

function write(message) {
  const payload = Buffer.from(JSON.stringify(message), "utf8");
  process.stdout.write(`Content-Length: ${payload.length}\r\n\r\n`);
  process.stdout.write(payload);
}

function readMessage() {
  const headerEnd = buffer.indexOf("\r\n\r\n");
  if (headerEnd < 0) return null;

  const header = buffer.slice(0, headerEnd).toString("utf8");
  const lengthMatch = header.match(/Content-Length:\s*(\d+)/i);
  if (!lengthMatch) {
    buffer = buffer.slice(headerEnd + 4);
    return null;
  }

  const length = Number.parseInt(lengthMatch[1], 10);
  const bodyStart = headerEnd + 4;
  const bodyEnd = bodyStart + length;
  if (buffer.length < bodyEnd) return null;

  const body = buffer.slice(bodyStart, bodyEnd).toString("utf8");
  buffer = buffer.slice(bodyEnd);
  return body;
}
