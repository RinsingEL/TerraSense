import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { randomUUID } from "node:crypto";
import { execFileSync } from "node:child_process";

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const VOCAB_TYPES = ["function", "style", "placement", "usage", "template_role", "quality"];
const TERM_STATUSES = ["proposed", "approved", "deprecated", "merged"];
const REVIEW_STATES = ["pending", "approved", "rejected", "needs_review"];
const AI_MODES = ["mock", "kimi_vision"];
const DEFAULT_KIMI_MODEL = "moonshot-v1-8k-vision-preview";
const HORIZONTAL_FACINGS = new Set(["north", "south", "east", "west"]);
const aiJobs = new Map();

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
  term("usage", "jigsaw_assembly", "拼图系统成品", ["assembly", "整村", "整套"], "由 MC place jigsaw 命令展开后的拼图组合样本。"),
  term("usage", "structure_assembly", "完整结构成品", ["place structure", "configured structure", "整村"], "由 MC place structure 命令生成的完整结构入口样本。"),
  term("template_role", "start", "起始模板", ["start"], "适合作为一组模板的入口或生成起点。"),
  term("template_role", "connector", "连接模板", ["connector", "路口"], "主要承担连接或转向作用。"),
  term("template_role", "system_root", "系统根样本", ["system", "root", "整村入口"], "代表一套 jigsaw 系统的整体生成结果。"),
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

  const aiSuggestionMatch = url.pathname.match(/^\/api\/structures\/([^/]+)\/ai-suggestion$/);
  if (aiSuggestionMatch && req.method === "POST") {
    const body = await readRequestJson(req);
    sendJson(res, 200, await writeAiSuggestion(state.workspaceRoot, decodeURIComponent(aiSuggestionMatch[1]), body));
    return;
  }

  if (req.method === "POST" && url.pathname === "/api/ai-suggestions/batch") {
    const body = await readRequestJson(req);
    sendJson(res, 202, createAiSuggestionJob(state.workspaceRoot, body));
    return;
  }

  const aiJobMatch = url.pathname.match(/^\/api\/ai-suggestions\/jobs\/([^/]+)$/);
  if (aiJobMatch && req.method === "GET") {
    sendJson(res, 200, getAiSuggestionJob(decodeURIComponent(aiJobMatch[1])));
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
    const aiSuggestion = readJsonIfExists(workspaceRoot, entry.paths?.ai_suggestion || path.join("structures", safeId, "ai_suggestion.json"));
    return {
      structure_id: entry.structure_id,
      safe_structure_id: safeId,
      sample_type: entry.sample_type,
      state: entry.state,
      paths: entry.paths,
      review_state: review?.review_state || "pending",
      ai_suggestion_mode: aiSuggestion?.mode || null,
      ai_suggestion_updated_at: aiSuggestion?.created_at || null,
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
  const aiSuggestion = readJsonIfExists(workspaceRoot, entry.paths?.ai_suggestion || path.join("structures", safeId, "ai_suggestion.json"));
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
    ai_suggestion: aiSuggestion,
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

export async function writeAiSuggestion(workspaceRoot, safeId, body = {}) {
  assertSafeSegment(safeId, "safe structure id");
  const mode = normalizeAiMode(body.mode);
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  const entry = (manifest.structures || []).find((item) => item.safe_structure_id === safeId);
  if (!entry) throw httpError(404, `Structure not found: ${safeId}`);

  const context = readAiInputContext(workspaceRoot, entry);
  const vocabulary = ensureVocabulary(workspaceRoot);
  const rawSuggestion = mode === "mock"
    ? buildMockRawSuggestion(context, body)
    : await requestKimiVisionSuggestion(context, vocabulary, body);
  const aiSuggestion = materializeAiSuggestion(workspaceRoot, context, vocabulary, rawSuggestion, mode);
  const aiPath = entry.paths?.ai_suggestion || path.join("structures", safeId, "ai_suggestion.json");
  atomicWriteJson(resolveInside(workspaceRoot, aiPath), aiSuggestion);

  return {
    ai_suggestion: aiSuggestion,
    path: aiPath,
    vocabulary_summary: vocabularySummary(ensureVocabulary(workspaceRoot))
  };
}

export function createAiSuggestionJob(workspaceRoot, options = {}) {
  const job = {
    job_id: randomUUID(),
    status: "queued",
    mode: normalizeAiMode(options.mode),
    target: normalizeAiTarget(options.target),
    workspace_path: path.resolve(workspaceRoot),
    total: 0,
    completed: [],
    failed: [],
    errors: [],
    current: null,
    created_at: now(),
    started_at: null,
    completed_at: null,
    cancel_requested: false
  };
  job.total = selectAiSuggestionTargets(workspaceRoot, options).length;
  aiJobs.set(job.job_id, job);
  queueMicrotask(() => {
    runAiSuggestionBatch(workspaceRoot, options, job).catch((error) => {
      job.status = "failed";
      job.errors.push(error.message);
      job.completed_at = now();
    });
  });
  return serializeAiJob(job);
}

export function getAiSuggestionJob(jobId) {
  const job = aiJobs.get(jobId);
  if (!job) throw httpError(404, `AI suggestion job not found: ${jobId}`);
  return serializeAiJob(job);
}

export function cancelAiSuggestionJob(jobId) {
  const job = aiJobs.get(jobId);
  if (!job) throw httpError(404, `AI suggestion job not found: ${jobId}`);
  if (job.status === "queued" || job.status === "running") {
    job.cancel_requested = true;
    job.status = "cancelling";
  }
  return serializeAiJob(job);
}

export async function runAiSuggestionBatch(workspaceRoot, options = {}, job = null) {
  const batchJob = job || {
    job_id: randomUUID(),
    status: "queued",
    mode: normalizeAiMode(options.mode),
    target: normalizeAiTarget(options.target),
    workspace_path: path.resolve(workspaceRoot),
    total: 0,
    completed: [],
    failed: [],
    errors: [],
    current: null,
    created_at: now(),
    started_at: null,
    completed_at: null,
    cancel_requested: false
  };
  if (!aiJobs.has(batchJob.job_id)) aiJobs.set(batchJob.job_id, batchJob);

  const safeIds = selectAiSuggestionTargets(workspaceRoot, options);
  const concurrency = Math.max(1, Math.min(Number(options.concurrency || 1), safeIds.length || 1));
  let cursor = 0;

  batchJob.mode = normalizeAiMode(options.mode);
  batchJob.target = normalizeAiTarget(options.target);
  batchJob.total = safeIds.length;
  batchJob.status = "running";
  batchJob.started_at = batchJob.started_at || now();

  const workers = Array.from({ length: concurrency }, async () => {
    while (cursor < safeIds.length && !batchJob.cancel_requested) {
      const safeId = safeIds[cursor];
      cursor += 1;
      batchJob.current = safeId;
      try {
        const result = await writeAiSuggestion(workspaceRoot, safeId, options);
        batchJob.completed.push({
          safe_structure_id: safeId,
          path: result.path,
          created_at: result.ai_suggestion.created_at
        });
      } catch (error) {
        const failure = {
          safe_structure_id: safeId,
          error: error.message
        };
        batchJob.failed.push(failure);
        batchJob.errors.push(`${safeId}: ${error.message}`);
      }
    }
  });

  await Promise.all(workers);
  batchJob.current = null;
  batchJob.completed_at = now();
  if (batchJob.cancel_requested) batchJob.status = "cancelled";
  else if (batchJob.failed.length > 0) batchJob.status = "completed_with_errors";
  else batchJob.status = "completed";
  return serializeAiJob(batchJob);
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

function readAiInputContext(workspaceRoot, entry) {
  const data = readJsonIfExists(workspaceRoot, entry.paths?.data) || {};
  const scanConfig = readJsonIfExists(workspaceRoot, entry.paths?.scan_config) || {};
  const screenshots = (entry.paths?.screenshots || []).filter((shotPath) => fs.existsSync(resolveInside(workspaceRoot, shotPath)));
  const sourceSemantics = buildSourceSemantics(entry, data, scanConfig);
  return {
    workspaceRoot,
    entry,
    safeId: entry.safe_structure_id,
    structureId: entry.structure_id,
    sampleType: entry.sample_type || scanConfig.sample_type || "single",
    sourceSemantics,
    data,
    scanConfig,
    screenshots
  };
}

function buildSourceSemantics(entry, data, scanConfig) {
  const structureId = cleanString(entry.structure_id || data?.structure_id);
  const parsedId = parseResourceId(structureId);
  const source = data?.source || {};
  const namespace = cleanString(source.namespace) || parsedId.namespace;
  const sourcePath = cleanString(source.path) || parsedId.path;
  const placementCommand = cleanString(entry.placement_command || data?.placement_command || scanConfig?.placement?.command);
  const assembly = data?.assembly || {};
  const startPool = cleanString(assembly.start_pool);
  const structure = cleanString(assembly.structure || data?.structure_id || entry.structure_id);
  const commandTokens = placementCommand ? splitSemanticTokens(placementCommand) : [];
  const pathSegments = splitPathSegments(sourcePath);
  const tokens = uniqueStrings([
    namespace,
    ...pathSegments.flatMap(splitSemanticTokens),
    ...splitSemanticTokens(structureId),
    ...commandTokens
  ]);

  return {
    structure_id: structureId,
    namespace,
    path: sourcePath,
    path_segments: pathSegments,
    tokens,
    sample_type: cleanString(entry.sample_type || data?.sample_type || scanConfig?.sample_type),
    placement_command: placementCommand || null,
    start_pool: startPool || null,
    structure: structure || null,
    confidence: "low",
    usage_note: "Source path and command names are semantic hints only; visual evidence, hard facts, and manual review take precedence.",
    search_text: uniqueStrings([structureId, namespace, sourcePath, placementCommand, startPool, structure, ...tokens]).join(" ")
  };
}

function parseResourceId(value) {
  const text = cleanString(value);
  const separator = text.indexOf(":");
  if (separator < 0) return { namespace: "", path: text };
  return {
    namespace: text.slice(0, separator),
    path: text.slice(separator + 1)
  };
}

function splitPathSegments(value) {
  return cleanString(value).split(/[\\/]+/).map(cleanString).filter(Boolean);
}

function splitSemanticTokens(value) {
  return cleanString(value)
    .split(/[^A-Za-z0-9\u4e00-\u9fff]+/)
    .map((item) => item.trim().toLowerCase())
    .filter(Boolean);
}

function buildMockRawSuggestion(context) {
  const pathHint = String(context.sourceSemantics?.search_text || context.structureId || "").toLowerCase();
  const palette = context.data?.palette || {};
  const jigsaws = Array.isArray(context.data?.jigsaw_points) ? context.data.jigsaw_points : [];
  const connectors = Array.isArray(context.data?.connectors) ? context.data.connectors : [];
  const hasHorizontalConnector = connectors.some((item) => HORIZONTAL_FACINGS.has(cleanString(item?.facing).toLowerCase()));
  const paletteText = Object.keys(palette).join(" ").toLowerCase();
  const isWoodStone = /oak|wood|planks|log|cobblestone|stone/.test(paletteText);

  const suggestions = makeTypeRecord();
  const warnings = [];
  const evidenceItems = [
    evidence("hard_fact", `sample_type=${context.sampleType}`),
    evidence("hard_fact", `size=${formatSize(context.data?.size)}`),
    evidence("source_semantics", `path=${context.sourceSemantics?.path || context.structureId}`),
    evidence("jigsaw", `${jigsaws.length} jigsaw points, ${connectors.length} horizontal connectors`)
  ];

  if (context.sampleType === "jigsaw_assembly" || context.sampleType === "structure_assembly") {
    const isStructureAssembly = context.sampleType === "structure_assembly";
    suggestions.function.push(rawTerm(pathHint.includes("village") ? "交通" : "地标", 0.72, "整套命令样本通常包含道路、中心与多类建筑。"));
    suggestions.usage.push(rawTerm(isStructureAssembly ? "完整结构成品" : "拼图系统成品", 0.92, `sample_type=${context.sampleType}，代表命令展开后的整体组合样本。`));
    suggestions.template_role.push(rawTerm("系统根样本", 0.86, "该样本用于描述整套 jigsaw 系统，而不是单个模板碎片。"));
    suggestions.placement.push(rawTerm("贴地放置", 0.7, "整套 assembly 需要按 MC 命令锚点和地表条件整体落地。"));
    suggestions.quality.push(rawTerm("需要复核", 0.72, "整套系统需要人工确认是否适合后续作为整体落地资产。"));
    evidenceItems.push(evidence("assembly", `placement_command=${context.data?.placement_command || context.data?.assembly?.placement_command || "unknown"}`));
  } else if (context.sampleType === "template") {
    suggestions.function.push(rawTerm("交通", 0.76, "模板样本且通常承担道路或连接片段用途。"));
    suggestions.usage.push(rawTerm("拼图模板", 0.9, "sample_type=template。"));
    suggestions.template_role.push(rawTerm(hasHorizontalConnector ? "连接模板" : "拼图过渡片段", hasHorizontalConnector ? 0.82 : 0.58, "由 connector / jigsaw 信息推断模板角色。"));
    suggestions.placement.push(rawTerm("街道边缘", 0.72, "道路类模板适合贴近街道或广场边缘。"));
    suggestions.quality.push(rawTerm("需要复核", 0.66, "模板片段需要人工确认其在 pool 中的实际角色。"));
  } else if (context.sampleType === "single_template") {
    suggestions.function.push(rawTerm(pathHint.includes("house") ? "居住" : "功能设施", 0.78, "结构名与 palette 暗示可作为完整功能建筑。"));
    suggestions.style.push(rawTerm(isWoodStone ? "木石混合" : "原版平原", 0.72, "palette 中主要材质指向该视觉风格。"));
    suggestions.placement.push(rawTerm(hasHorizontalConnector ? "街道边缘" : "贴地放置", hasHorizontalConnector ? 0.76 : 0.65, "存在水平入口时更适合沿街布置。"));
    suggestions.usage.push(rawTerm("单体结构", 0.72, "single_template 可作为完整结构审核。"));
    suggestions.usage.push(rawTerm("拼图模板", 0.68, "single_template 仍保留 jigsaw 模板属性。"));
    suggestions.template_role.push(rawTerm(hasHorizontalConnector ? "起始模板" : "拼图过渡片段", hasHorizontalConnector ? 0.62 : 0.55, "兼具单体与模板属性，需要人工确认入口职责。"));
    suggestions.quality.push(rawTerm("可作为基准", 0.61, "体量完整，可作为 Studio 审核样本。"));
  } else {
    suggestions.function.push(rawTerm(pathHint.includes("shipwreck") ? "海难遗迹" : "地标", pathHint.includes("shipwreck") ? 0.71 : 0.64, "单体结构可作为区域视觉或探索目标。"));
    suggestions.style.push(rawTerm(isWoodStone ? "木石混合" : "原版平原", 0.69, "palette 主材质给出视觉风格线索。"));
    suggestions.placement.push(rawTerm("贴地放置", 0.63, "单体结构默认按地表或平台放置复核。"));
    suggestions.usage.push(rawTerm("单体结构", 0.88, "sample_type=single。"));
    suggestions.quality.push(rawTerm("需要复核", 0.7, "单体用途仍需人工判断是否进入绑定流程。"));
  }

  if (!hasHorizontalConnector && jigsaws.length > 0) {
    warnings.push("存在 jigsaw 点但没有水平 connector，可能是垂直或内部拼接点。");
  }
  if (context.screenshots.length === 0) {
    warnings.push("未找到截图，mock 初标只依据硬事实数据。");
  }

  return {
    model: "terrasense-mock-v3",
    suggestions,
    evidence: evidenceItems,
    warnings
  };
}

async function requestKimiVisionSuggestion(context, vocabulary, options = {}) {
  const apiKey = resolveMoonshotApiKey();
  if (!apiKey) throw httpError(400, "MOONSHOT_API_KEY is required for kimi_vision mode");
  const { default: OpenAI } = await import("openai");
  const client = new OpenAI({
    apiKey,
    baseURL: process.env.MOONSHOT_BASE_URL || "https://api.moonshot.cn/v1"
  });
  const model = options.model || process.env.AI_MODEL || DEFAULT_KIMI_MODEL;
  const imageParts = await Promise.all(context.screenshots.slice(0, 4).map(async (shotPath) => {
    const absolutePath = resolveInside(context.workspaceRoot, shotPath);
    return {
      type: "image_url",
      image_url: {
        url: `data:${contentType(path.extname(absolutePath))};base64,${fs.readFileSync(absolutePath).toString("base64")}`
      }
    };
  }));
  if (imageParts.length === 0) throw httpError(400, `No screenshots found for ${context.safeId}`);

  const prompt = {
    structure_id: context.structureId,
    sample_type: context.sampleType,
    source_semantics: context.sourceSemantics,
    data: context.data,
    scan_config: context.scanConfig,
    vocabulary: vocabulary.terms.map((item) => ({
      term_id: item.term_id,
      vocab_type: item.vocab_type,
      label: item.label,
      aliases: item.aliases,
      status: item.status
    }))
  };
  const completion = await client.chat.completions.create({
    model,
    temperature: 0.2,
    messages: [
      {
        role: "system",
        content: "You label Minecraft structure screenshots for TerraSense Studio. Return strict JSON only."
      },
      {
        role: "user",
        content: [
          {
            type: "text",
            text: [
              "根据截图和硬事实数据给出结构初标。输出 JSON：",
              '{"suggestions":{"function":[{"label":"","confidence":0.0,"reason":""}],"style":[],"placement":[],"usage":[],"template_role":[],"quality":[]},"evidence":[{"type":"vision","text":""}],"warnings":[]}',
              "只能使用这些 vocab_type：function/style/placement/usage/template_role/quality。",
              "可使用现有词表 label/alias；没有合适词时给出新的短 label。",
              "structure_id/source_semantics 是低置信语义提示，可辅助判断，但不得覆盖截图、硬事实和人工审核。",
              "不要推断看不见的内饰；室内功能和质量由人工审核确认。",
              JSON.stringify(prompt)
            ].join("\n")
          },
          ...imageParts
        ]
      }
    ]
  });
  const rawText = completion.choices?.[0]?.message?.content || "";
  const parsed = parseJsonFromModel(rawText);
  return {
    model,
    suggestions: normalizeRawSuggestions(parsed.suggestions),
    evidence: normalizeEvidence(parsed.evidence, rawText),
    warnings: uniqueStrings(parsed.warnings || [])
  };
}

function resolveMoonshotApiKey() {
  const direct = cleanString(process.env.MOONSHOT_API_KEY);
  if (direct) return direct;
  if (process.env.TERRASENSE_DISABLE_WINDOWS_ENV_LOOKUP === "1") return "";
  if (process.platform !== "win32") return "";
  return readWindowsEnvironmentVariable("MOONSHOT_API_KEY", "User")
      || readWindowsEnvironmentVariable("MOONSHOT_API_KEY", "Machine");
}

function readWindowsEnvironmentVariable(name, target) {
  try {
    return cleanString(execFileSync(
      "powershell.exe",
      ["-NoProfile", "-Command", `[Environment]::GetEnvironmentVariable('${name}', '${target}')`],
      {
        encoding: "utf8",
        windowsHide: true,
        timeout: 2000
      }
    ));
  } catch {
    return "";
  }
}

function materializeAiSuggestion(workspaceRoot, context, vocabulary, rawSuggestion, mode) {
  const suggestedCuration = makeTypeRecord();
  const confidence = {};
  const warnings = uniqueStrings(rawSuggestion.warnings || []);

  for (const type of VOCAB_TYPES) {
    for (const item of rawSuggestion.suggestions?.[type] || []) {
      const resolved = resolveSuggestedTerm(workspaceRoot, vocabulary, type, item.label, item.reason);
      suggestedCuration[type].push({
        term_id: resolved.term.term_id,
        label: resolved.term.label,
        status: resolved.term.status,
        confidence: clampConfidence(item.confidence),
        evidence: cleanString(item.reason),
        source_label: cleanString(item.label)
      });
      if (resolved.created) warnings.push(`已创建 proposed 词条：${resolved.term.term_id}`);
    }
    confidence[type] = averageConfidence(suggestedCuration[type]);
  }
  confidence.overall = averageConfidence(Object.values(suggestedCuration).flat());

  return {
    mode,
    model: rawSuggestion.model || (mode === "mock" ? "terrasense-mock-v3" : process.env.AI_MODEL || DEFAULT_KIMI_MODEL),
    created_at: now(),
    inputs: {
      structure_id: context.structureId,
      safe_structure_id: context.safeId,
      sample_type: context.sampleType,
      source_semantics: context.sourceSemantics,
      data: context.entry.paths?.data || null,
      scan_config: context.entry.paths?.scan_config || null,
      screenshots: context.screenshots,
      vocabulary_version: vocabulary.version,
      vocabulary_term_count: vocabulary.terms.length
    },
    suggested_curation: suggestedCuration,
    confidence,
    evidence: normalizeEvidence(rawSuggestion.evidence),
    warnings
  };
}

function resolveSuggestedTerm(workspaceRoot, vocabulary, vocabType, label, description = "") {
  const needle = normalizeAliasKey(label);
  if (!needle) {
    throw httpError(400, `AI suggestion label is empty for ${vocabType}`);
  }
  const latestVocabulary = ensureVocabulary(workspaceRoot);
  const existing = latestVocabulary.terms.find((termValue) => {
    if (termValue.vocab_type !== vocabType) return false;
    return normalizeAliasKey(termValue.term_id) === needle
      || normalizeAliasKey(termValue.label) === needle
      || (termValue.aliases || []).some((alias) => normalizeAliasKey(alias) === needle);
  });
  if (existing) return { term: existing, created: false };

  const baseId = buildTermId(vocabType, label);
  let termId = baseId;
  let suffix = 2;
  while (latestVocabulary.terms.some((termValue) => termValue.term_id === termId)) {
    termId = `${baseId}_${suffix}`;
    suffix += 1;
  }
  const termValue = normalizeTerm({
    term_id: termId,
    vocab_type: vocabType,
    label,
    aliases: [],
    status: "proposed",
    description: cleanString(description) || "AI 初标自动创建，等待人工确认。",
    merge_into: null
  }, latestVocabulary);
  latestVocabulary.terms.push(termValue);
  latestVocabulary.updated_at = now();
  atomicWriteJson(resolveInside(workspaceRoot, "vocabulary.json"), latestVocabulary);
  vocabulary.version = latestVocabulary.version;
  vocabulary.terms = latestVocabulary.terms;
  vocabulary.updated_at = latestVocabulary.updated_at;
  return { term: termValue, created: true };
}

function selectAiSuggestionTargets(workspaceRoot, options = {}) {
  const manifest = readRequiredJson(workspaceRoot, "scan_manifest.json");
  const target = normalizeAiTarget(options.target);
  const selected = new Set(uniqueStrings(options.safeStructureIds || options.safe_structure_ids || []));
  return (manifest.structures || [])
    .filter((entry) => {
      if (target === "selected") return selected.has(entry.safe_structure_id);
      if (target === "missing") {
        const aiPath = entry.paths?.ai_suggestion || path.join("structures", entry.safe_structure_id, "ai_suggestion.json");
        return !fs.existsSync(resolveInside(workspaceRoot, aiPath));
      }
      return true;
    })
    .map((entry) => entry.safe_structure_id);
}

function normalizeAiMode(mode = "mock") {
  const value = cleanString(mode) || "mock";
  if (!AI_MODES.includes(value)) throw httpError(400, `Invalid AI suggestion mode: ${value}`);
  return value;
}

function normalizeAiTarget(target = "all") {
  const value = cleanString(target) || "all";
  if (!["all", "missing", "selected"].includes(value)) throw httpError(400, `Invalid AI suggestion target: ${value}`);
  return value;
}

function serializeAiJob(job) {
  return {
    job_id: job.job_id,
    status: job.status,
    mode: job.mode,
    target: job.target,
    workspace_path: job.workspace_path,
    total: job.total,
    completed_count: job.completed.length,
    failed_count: job.failed.length,
    completed: job.completed,
    failed: job.failed,
    current: job.current,
    errors: job.errors,
    created_at: job.created_at,
    started_at: job.started_at,
    completed_at: job.completed_at
  };
}

function normalizeRawSuggestions(input = {}) {
  const suggestions = makeTypeRecord();
  for (const type of VOCAB_TYPES) {
    suggestions[type] = (Array.isArray(input?.[type]) ? input[type] : [])
      .map((item) => rawTerm(item.label, item.confidence, item.reason || item.evidence))
      .filter((item) => item.label);
  }
  return suggestions;
}

function normalizeEvidence(input = [], fallbackText = "") {
  const values = Array.isArray(input) ? input : [];
  const evidenceItems = values.map((item) => {
    if (typeof item === "string") return evidence("model", item);
    return evidence(item?.type || "model", item?.text || item?.reason || "");
  }).filter((item) => item.text);
  if (evidenceItems.length > 0) return evidenceItems;
  return fallbackText ? [evidence("model_raw", fallbackText.slice(0, 500))] : [];
}

function parseJsonFromModel(rawText) {
  const text = cleanString(rawText);
  if (!text) throw httpError(502, "Vision model returned empty content");
  try {
    return JSON.parse(text);
  } catch {
    const match = text.match(/\{[\s\S]*\}/);
    if (match) {
      try {
        return JSON.parse(match[0]);
      } catch {
        // fall through
      }
    }
  }
  throw httpError(502, "Vision model response is not valid JSON");
}

function rawTerm(label, confidence, reason = "") {
  return {
    label: cleanString(label),
    confidence: clampConfidence(confidence),
    reason: cleanString(reason)
  };
}

function evidence(type, text) {
  return {
    type: cleanString(type) || "model",
    text: cleanString(text)
  };
}

function vocabularySummary(vocabulary) {
  return {
    version: vocabulary.version,
    term_count: vocabulary.terms.length,
    updated_at: vocabulary.updated_at
  };
}

function formatSize(size) {
  if (!size || typeof size !== "object") return "unknown";
  return `${size.width || "?"}x${size.height || "?"}x${size.depth || "?"}`;
}

function averageConfidence(items) {
  if (!items.length) return 0;
  const value = items.reduce((sum, item) => sum + clampConfidence(item.confidence), 0) / items.length;
  return Number(value.toFixed(3));
}

function clampConfidence(value) {
  const numberValue = Number(value);
  if (!Number.isFinite(numberValue)) return 0.5;
  return Number(Math.max(0, Math.min(1, numberValue)).toFixed(3));
}

function normalizeAliasKey(value) {
  return cleanString(value).toLowerCase().replace(/\s+/g, "");
}

function makeTypeRecord() {
  return Object.fromEntries(VOCAB_TYPES.map((type) => [type, []]));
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
