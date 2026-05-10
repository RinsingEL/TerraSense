import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { randomUUID } from "node:crypto";

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const VOCAB_TYPES = ["function", "style", "placement", "usage", "template_role", "quality"];
const TERM_STATUSES = ["proposed", "approved", "deprecated", "merged"];
const REVIEW_STATES = ["pending", "approved", "rejected", "needs_review"];

const DEFAULT_TERMS = [
  term("function", "residential", "居住", ["住宅", "房屋", "house"], "可供 NPC 或玩家居住的结构。"),
  term("function", "transport", "交通", ["道路", "街道", "street"], "承担道路、桥梁、码头等通行功能。"),
  term("function", "utility", "功能设施", ["设施", "生产", "storage"], "承担生产、储藏或公共服务。"),
  term("function", "landmark", "地标", ["核心", "中心", "marker"], "适合作为区域视觉锚点或剧情节点。"),
  term("style", "vanilla_plains", "原版平原", ["plains", "平原村庄"], "接近原版平原村庄的材质与体量。"),
  term("style", "wood_stone", "木石混合", ["木头", "石头"], "以木材和石材为主要视觉材质。"),
  term("placement", "grounded", "贴地放置", ["地面", "ground"], "应放置在常规地表高度。"),
  term("placement", "street_edge", "街道边缘", ["路边", "entrance"], "适合沿道路或广场边缘布置。"),
  term("usage", "single_structure", "单体结构", ["single"], "可独立作为完整结构使用。"),
  term("usage", "pool_template", "拼图模板", ["template", "jigsaw"], "主要作为 jigsaw pool 的拼图片段。"),
  term("template_role", "start", "起始模板", ["start"], "适合作为一组模板的入口或生成起点。"),
  term("template_role", "connector", "连接模板", ["connector", "路口"], "主要承担连接或转向作用。"),
  term("quality", "approved_baseline", "可作为基准", ["好样本", "baseline"], "质量足以进入后续绑定流程。"),
  term("quality", "needs_manual_review", "需要复核", ["存疑", "needs review"], "需要人工再次确认用途或质量。")
];

export function createStudioServer(options = {}) {
  const config = normalizeOptions(options);
  const state = {
    workspaceRoot: config.workspaceRoot,
    projectRoot: config.projectRoot,
    distDir: config.distDir,
    startedAt: new Date().toISOString()
  };

  const server = http.createServer(async (req, res) => {
    try {
      await routeRequest(req, res, state);
    } catch (error) {
      sendJson(res, statusFromError(error), { error: error.message });
    }
  });

  return { server, state };
}

export function normalizeOptions(options = {}) {
  const projectRoot = path.resolve(options.projectRoot || path.join(__dirname, ".."));
  const workspaceRoot = path.resolve(options.workspaceRoot || process.env.TERRASENSE_STUDIO_WORKSPACE || path.join(projectRoot, "run", "terrasense_workspace", "autotest", "latest"));
  return {
    projectRoot,
    workspaceRoot,
    distDir: path.resolve(options.distDir || path.join(__dirname, "dist")),
    port: Number(options.port || process.env.TERRASENSE_STUDIO_PORT || 31317),
    host: options.host || process.env.TERRASENSE_STUDIO_HOST || "127.0.0.1"
  };
}

export async function routeRequest(req, res, state) {
  const url = new URL(req.url || "/", "http://127.0.0.1");

  if (req.method === "OPTIONS") {
    sendEmpty(res, 204);
    return;
  }

  if (req.method === "GET" && url.pathname === "/api/health") {
    sendJson(res, 200, {
      ok: true,
      started_at: state.startedAt,
      workspace_root: state.workspaceRoot,
      workspace_exists: fs.existsSync(state.workspaceRoot)
    });
    return;
  }

  if (req.method === "GET" && url.pathname === "/api/workspace") {
    sendJson(res, 200, readWorkspaceSummary(state.workspaceRoot));
    return;
  }

  if (req.method === "GET" && url.pathname === "/api/structures") {
    sendJson(res, 200, { structures: readStructures(state.workspaceRoot) });
    return;
  }

  const structureMatch = url.pathname.match(/^\/api\/structures\/([^/]+)$/);
  if (structureMatch && req.method === "GET") {
    sendJson(res, 200, readStructureDetail(state.workspaceRoot, decodeURIComponent(structureMatch[1])));
    return;
  }

  if (structureMatch && req.method === "PUT") {
    const body = await readRequestJson(req);
    sendJson(res, 200, writeStructureReview(state.workspaceRoot, decodeURIComponent(structureMatch[1]), body));
    return;
  }

  if (req.method === "GET" && url.pathname === "/api/vocabulary") {
    sendJson(res, 200, ensureVocabulary(state.workspaceRoot));
    return;
  }

  if (req.method === "POST" && url.pathname === "/api/vocabulary/terms") {
    const body = await readRequestJson(req);
    sendJson(res, 201, createVocabularyTerm(state.workspaceRoot, body));
    return;
  }

  const termMatch = url.pathname.match(/^\/api\/vocabulary\/terms\/([^/]+)$/);
  if (termMatch && req.method === "PATCH") {
    const body = await readRequestJson(req);
    sendJson(res, 200, updateVocabularyTerm(state.workspaceRoot, decodeURIComponent(termMatch[1]), body));
    return;
  }

  if (req.method === "GET" && url.pathname.startsWith("/files/")) {
    serveWorkspaceFile(req, res, state.workspaceRoot, decodeURIComponent(url.pathname.slice("/files/".length)));
    return;
  }

  if (req.method === "GET" || req.method === "HEAD") {
    serveStatic(res, state.distDir, url.pathname);
    return;
  }

  throw httpError(404, `Unknown route: ${req.method} ${url.pathname}`);
}

export function readWorkspaceSummary(workspaceRoot) {
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  const vocabulary = ensureVocabulary(workspaceRoot);
  return {
    workspace_root: workspaceRoot,
    manifest,
    vocabulary_summary: {
      version: vocabulary.version,
      term_count: vocabulary.terms.length,
      updated_at: vocabulary.updated_at
    }
  };
}

export function readStructures(workspaceRoot) {
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  return (manifest.structures || []).map((entry) => {
    const safeId = entry.safe_structure_id;
    const review = readJsonIfExists(workspaceRoot, entry.paths?.review || path.join("structures", safeId, "review.json"));
    return {
      structure_id: entry.structure_id,
      safe_structure_id: safeId,
      sample_type: entry.sample_type,
      state: entry.state,
      paths: entry.paths,
      review_state: review?.review_state || "pending",
      updated_at: review?.updated_at || null,
      error: entry.error || null
    };
  });
}

export function readStructureDetail(workspaceRoot, safeId) {
  assertSafeSegment(safeId, "safe structure id");
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  const entry = (manifest.structures || []).find((item) => item.safe_structure_id === safeId);
  if (!entry) throw httpError(404, `Structure not found: ${safeId}`);

  const data = readJsonIfExists(workspaceRoot, entry.paths?.data);
  const scanConfig = readJsonIfExists(workspaceRoot, entry.paths?.scan_config);
  const review = readJsonIfExists(workspaceRoot, entry.paths?.review) || defaultReview();
  const screenshots = (entry.paths?.screenshots || []).map((shotPath) => ({
    path: shotPath,
    url: `/files/${encodePath(shotPath)}`,
    exists: fs.existsSync(resolveInside(workspaceRoot, shotPath))
  }));

  return {
    manifest_entry: entry,
    data,
    scan_config: scanConfig,
    review,
    screenshots
  };
}

export function writeStructureReview(workspaceRoot, safeId, body) {
  assertSafeSegment(safeId, "safe structure id");
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  const entry = (manifest.structures || []).find((item) => item.safe_structure_id === safeId);
  if (!entry) throw httpError(404, `Structure not found: ${safeId}`);

  const vocabulary = ensureVocabulary(workspaceRoot);
  const review = normalizeReview(body, vocabulary);
  const reviewPath = entry.paths?.review || path.join("structures", safeId, "review.json");
  atomicWriteJson(resolveInside(workspaceRoot, reviewPath), review);
  return { review };
}

export function ensureVocabulary(workspaceRoot) {
  const vocabPath = resolveInside(workspaceRoot, "vocabulary.json");
  if (!fs.existsSync(vocabPath)) {
    const vocabulary = {
      version: 1,
      updated_at: now(),
      terms: DEFAULT_TERMS
    };
    atomicWriteJson(vocabPath, vocabulary);
    return vocabulary;
  }

  const vocabulary = JSON.parse(fs.readFileSync(vocabPath, "utf8"));
  return normalizeVocabulary(vocabulary);
}

export function createVocabularyTerm(workspaceRoot, body) {
  const vocabulary = ensureVocabulary(workspaceRoot);
  const newTerm = normalizeTerm({
    ...body,
    term_id: body.term_id || buildTermId(body.vocab_type, body.label),
    status: body.status || "proposed"
  }, vocabulary);
  vocabulary.terms.push(newTerm);
  vocabulary.updated_at = now();
  atomicWriteJson(resolveInside(workspaceRoot, "vocabulary.json"), vocabulary);
  return { term: newTerm, vocabulary };
}

export function updateVocabularyTerm(workspaceRoot, termId, body) {
  const vocabulary = ensureVocabulary(workspaceRoot);
  const index = vocabulary.terms.findIndex((item) => item.term_id === termId);
  if (index < 0) throw httpError(404, `Vocabulary term not found: ${termId}`);

  const merged = normalizeTerm({ ...vocabulary.terms[index], ...body, term_id: termId }, vocabulary, termId);
  vocabulary.terms[index] = merged;
  vocabulary.updated_at = now();
  atomicWriteJson(resolveInside(workspaceRoot, "vocabulary.json"), vocabulary);
  return { term: merged, vocabulary };
}

export function normalizeReview(input = {}, vocabulary = { terms: [] }) {
  const reviewState = input.review_state || "pending";
  if (!REVIEW_STATES.includes(reviewState)) throw httpError(400, `Invalid review_state: ${reviewState}`);

  const curation = {};
  for (const type of VOCAB_TYPES) {
    curation[type] = uniqueStrings(input.curation?.[type] || []);
  }

  const knownTerms = new Map(vocabulary.terms.map((item) => [item.term_id, item]));
  for (const ids of Object.values(curation)) {
    for (const id of ids) {
      if (!knownTerms.has(id)) throw httpError(400, `Unknown vocabulary term: ${id}`);
    }
  }

  const vocabularyRefs = [];
  for (const type of VOCAB_TYPES) {
    for (const id of curation[type]) {
      const termValue = knownTerms.get(id);
      vocabularyRefs.push({
        vocab_type: type,
        term_id: id,
        label: termValue?.label || id,
        status: termValue?.status || "proposed"
      });
    }
  }

  return {
    review_state: reviewState,
    reviewer: cleanString(input.reviewer) || "local_reviewer",
    manual_override: true,
    curation,
    vocabulary_refs: vocabularyRefs,
    manual_notes: cleanString(input.manual_notes),
    updated_at: now()
  };
}

function normalizeVocabulary(vocabulary) {
  return {
    version: Number(vocabulary.version || 1),
    updated_at: vocabulary.updated_at || now(),
    terms: Array.isArray(vocabulary.terms) ? vocabulary.terms.map((item) => normalizeTerm(item, vocabulary, item.term_id)) : []
  };
}

function normalizeTerm(input, vocabulary, existingId = null) {
  if (!VOCAB_TYPES.includes(input.vocab_type)) throw httpError(400, `Invalid vocab_type: ${input.vocab_type}`);
  if (!TERM_STATUSES.includes(input.status)) throw httpError(400, `Invalid term status: ${input.status}`);
  const termId = cleanId(input.term_id);
  if (!termId) throw httpError(400, "term_id is required");
  if (!cleanString(input.label)) throw httpError(400, "label is required");
  if (!existingId && vocabulary.terms?.some((item) => item.term_id === termId)) {
    throw httpError(409, `Vocabulary term already exists: ${termId}`);
  }

  return {
    term_id: termId,
    vocab_type: input.vocab_type,
    label: cleanString(input.label),
    aliases: uniqueStrings(input.aliases || []),
    status: input.status,
    description: cleanString(input.description),
    merge_into: input.merge_into ? cleanId(input.merge_into) : null,
    updated_at: now()
  };
}

function term(vocabType, id, label, aliases, description) {
  return {
    term_id: `${vocabType}.${id}`,
    vocab_type: vocabType,
    label,
    aliases,
    status: "approved",
    description,
    merge_into: null,
    updated_at: now()
  };
}

function buildTermId(vocabType, label) {
  if (!VOCAB_TYPES.includes(vocabType)) throw httpError(400, `Invalid vocab_type: ${vocabType}`);
  const slug = cleanString(label)
    .toLowerCase()
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[^a-z0-9\u4e00-\u9fa5]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 40);
  return `${vocabType}.${slug || randomUUID().slice(0, 8)}`;
}

function defaultReview() {
  return {
    review_state: "pending",
    reviewer: "local_reviewer",
    manual_override: true,
    curation: Object.fromEntries(VOCAB_TYPES.map((type) => [type, []])),
    vocabulary_refs: [],
    manual_notes: "",
    updated_at: null
  };
}

function serveWorkspaceFile(req, res, workspaceRoot, relativePath) {
  const filePath = resolveInside(workspaceRoot, relativePath);
  const extension = path.extname(filePath).toLowerCase();
  const allowed = new Set([".png", ".jpg", ".jpeg", ".webp"]);
  if (!allowed.has(extension)) throw httpError(403, `File type is not served: ${extension}`);
  if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) throw httpError(404, `File not found: ${relativePath}`);
  res.writeHead(200, { "Content-Type": contentType(extension), "Cache-Control": "no-store" });
  fs.createReadStream(filePath).pipe(res);
}

function serveStatic(res, distDir, pathname) {
  const staticPath = pathname === "/" ? "index.html" : pathname.slice(1);
  const filePath = resolveInside(distDir, staticPath);
  const finalPath = fs.existsSync(filePath) && fs.statSync(filePath).isFile() ? filePath : path.join(distDir, "index.html");
  if (!fs.existsSync(finalPath)) throw httpError(404, "Studio frontend is not built. Run npm run build or npm run dev.");
  res.writeHead(200, { "Content-Type": contentType(path.extname(finalPath)), "Cache-Control": "no-store" });
  fs.createReadStream(finalPath).pipe(res);
}

function readRequiredJson(workspaceRoot, relativePath) {
  const value = readJsonIfExists(workspaceRoot, relativePath);
  if (!value) throw httpError(404, `Required file not found: ${relativePath}`);
  return value;
}

function readJsonIfExists(workspaceRoot, relativePath) {
  if (!relativePath) return null;
  const filePath = resolveInside(workspaceRoot, relativePath);
  if (!fs.existsSync(filePath)) return null;
  return JSON.parse(fs.readFileSync(filePath, "utf8"));
}

function resolveInside(root, relativePath) {
  const resolvedRoot = path.resolve(root);
  const resolvedPath = path.resolve(resolvedRoot, relativePath || ".");
  if (resolvedPath !== resolvedRoot && !resolvedPath.startsWith(`${resolvedRoot}${path.sep}`)) {
    throw httpError(403, `Path escapes workspace root: ${relativePath}`);
  }
  return resolvedPath;
}

function atomicWriteJson(filePath, value) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  const tmpPath = `${filePath}.${process.pid}.${Date.now()}.tmp`;
  fs.writeFileSync(tmpPath, `${JSON.stringify(value, null, 2)}\n`, "utf8");
  fs.renameSync(tmpPath, filePath);
}

function readRequestJson(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > 1024 * 1024) {
        reject(httpError(413, "Request body is too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      const raw = Buffer.concat(chunks).toString("utf8");
      if (!raw.trim()) {
        resolve({});
        return;
      }
      try {
        resolve(JSON.parse(raw));
      } catch {
        reject(httpError(400, "Request body must be JSON"));
      }
    });
    req.on("error", reject);
  });
}

function sendJson(res, statusCode, value) {
  const payload = Buffer.from(`${JSON.stringify(value, null, 2)}\n`, "utf8");
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": payload.length,
    "Cache-Control": "no-store",
    ...corsHeaders()
  });
  res.end(payload);
}

function sendEmpty(res, statusCode) {
  res.writeHead(statusCode, corsHeaders());
  res.end();
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET,POST,PATCH,PUT,OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type"
  };
}

function httpError(statusCode, message) {
  const error = new Error(message);
  error.statusCode = statusCode;
  return error;
}

function statusFromError(error) {
  return Number(error.statusCode || 500);
}

function contentType(extension) {
  switch (extension.toLowerCase()) {
    case ".html":
      return "text/html; charset=utf-8";
    case ".js":
      return "text/javascript; charset=utf-8";
    case ".css":
      return "text/css; charset=utf-8";
    case ".png":
      return "image/png";
    case ".jpg":
    case ".jpeg":
      return "image/jpeg";
    case ".webp":
      return "image/webp";
    case ".svg":
      return "image/svg+xml";
    default:
      return "application/octet-stream";
  }
}

function encodePath(relativePath) {
  return relativePath.split(/[\\/]+/).map(encodeURIComponent).join("/");
}

function assertSafeSegment(value, label) {
  if (!value || value.includes("/") || value.includes("\\") || value.includes("..")) {
    throw httpError(400, `Invalid ${label}: ${value}`);
  }
}

function cleanString(value) {
  return typeof value === "string" ? value.trim() : "";
}

function cleanId(value) {
  return cleanString(value).replace(/[^\p{L}\p{N}._:-]/gu, "_").slice(0, 120);
}

function uniqueStrings(values) {
  return [...new Set((Array.isArray(values) ? values : []).map(cleanString).filter(Boolean))];
}

function now() {
  return new Date().toISOString();
}

function parseArgs(argv) {
  const out = {};
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === "--workspace") out.workspaceRoot = argv[++index];
    else if (arg === "--project-root") out.projectRoot = argv[++index];
    else if (arg === "--port") out.port = Number(argv[++index]);
    else if (arg === "--host") out.host = argv[++index];
    else if (arg === "--dist") out.distDir = argv[++index];
  }
  return out;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const config = normalizeOptions(parseArgs(process.argv.slice(2)));
  const { server } = createStudioServer(config);
  server.listen(config.port, config.host, () => {
    console.log(JSON.stringify({
      event: "terrasense_studio_started",
      url: `http://${config.host}:${config.port}`,
      workspaceRoot: config.workspaceRoot
    }));
  });
}
