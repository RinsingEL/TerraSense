import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import {
  createAiSuggestionJob,
  createStudioServer,
  createVocabularyTerm,
  ensureVocabulary,
  getAiSuggestionJob,
  readStructureDetail,
  readStructures,
  runAiSuggestionBatch,
  updateVocabularyTerm,
  writeAiSuggestion,
  writeStructureReview
} from "../server.mjs";

test("reads structures, writes vocabulary, and saves review", () => {
  const workspaceRoot = makeWorkspace();
  const structures = readStructures(workspaceRoot);
  assert.equal(structures.length, 1);
  assert.equal(structures[0].review_state, "pending");

  const vocabulary = ensureVocabulary(workspaceRoot);
  assert.ok(vocabulary.terms.length > 0);

  const created = createVocabularyTerm(workspaceRoot, {
    vocab_type: "function",
    label: "钟楼",
    aliases: ["clock"],
    description: "测试用新词条"
  });
  assert.equal(created.term.status, "proposed");
  assert.equal(created.term.term_id, "function.钟楼");

  const updated = updateVocabularyTerm(workspaceRoot, created.term.term_id, { status: "approved" });
  assert.equal(updated.term.status, "approved");

  const result = writeStructureReview(workspaceRoot, "minecraft__test_house", {
    review_state: "approved",
    reviewer: "tester",
    curation: {
      function: [created.term.term_id],
      style: [],
      placement: [],
      usage: [],
      template_role: [],
      quality: []
    },
    manual_notes: "ok"
  });
  assert.equal(result.review.manual_override, true);
  assert.equal(result.review.vocabulary_refs[0].term_id, created.term.term_id);

  const detail = readStructureDetail(workspaceRoot, "minecraft__test_house");
  assert.equal(detail.review.review_state, "approved");
});

test("mock AI suggestion writes ai_suggestion and proposed terms without touching review", async () => {
  const workspaceRoot = makeWorkspace();
  const result = await writeAiSuggestion(workspaceRoot, "minecraft__test_house", { mode: "mock" });

  assert.equal(result.ai_suggestion.mode, "mock");
  assert.ok(result.ai_suggestion.suggested_curation.function.length > 0);
  assert.ok(fs.existsSync(path.join(workspaceRoot, "structures", "minecraft__test_house", "ai_suggestion.json")));

  const vocabulary = ensureVocabulary(workspaceRoot);
  assert.ok(vocabulary.terms.some((term) => term.status === "proposed"));
  assert.equal(fs.existsSync(path.join(workspaceRoot, "structures", "minecraft__test_house", "review.json")), false);

  const detail = readStructureDetail(workspaceRoot, "minecraft__test_house");
  assert.equal(detail.ai_suggestion.mode, "mock");
  assert.equal(detail.review.review_state, "pending");
});

test("batch AI suggestion job processes all structures", async () => {
  const workspaceRoot = makeWorkspace();
  const job = await runAiSuggestionBatch(workspaceRoot, { mode: "mock", target: "all", concurrency: 1 });
  assert.equal(job.status, "completed");
  assert.equal(job.completed_count, 1);
  assert.equal(job.failed_count, 0);

  const asyncJob = createAiSuggestionJob(workspaceRoot, { mode: "mock", target: "missing", concurrency: 1 });
  const finished = await waitForJob(asyncJob.job_id);
  assert.equal(finished.status, "completed");
  assert.equal(finished.total, 0);
});

test("kimi vision mode reports missing API key clearly", async () => {
  const workspaceRoot = makeWorkspace();
  const previousKey = process.env.MOONSHOT_API_KEY;
  delete process.env.MOONSHOT_API_KEY;
  await assert.rejects(
    () => writeAiSuggestion(workspaceRoot, "minecraft__test_house", { mode: "kimi_vision" }),
    /MOONSHOT_API_KEY/
  );
  if (previousKey) process.env.MOONSHOT_API_KEY = previousKey;
});

test("rejects path traversal through file server", async () => {
  const workspaceRoot = makeWorkspace();
  const { server } = createStudioServer({ workspaceRoot, distDir: workspaceRoot });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = server.address().port;
  const response = await fetch(`http://127.0.0.1:${port}/files/..%2Fscan_manifest.json`);
  assert.equal(response.status, 403);
  await new Promise((resolve) => server.close(resolve));
});

function makeWorkspace() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "terrasense-studio-test-"));
  const structureDir = path.join(root, "structures", "minecraft__test_house");
  const screenshotDir = path.join(structureDir, "screenshots");
  fs.mkdirSync(screenshotDir, { recursive: true });
  fs.writeFileSync(path.join(screenshotDir, "angle_01.png"), Buffer.from([137, 80, 78, 71]));
  fs.writeFileSync(path.join(root, "scan_manifest.json"), JSON.stringify({
    workspace_version: 1,
    status: "completed",
    structures: [
      {
        structure_id: "minecraft:shipwreck/test_house",
        safe_structure_id: "minecraft__test_house",
        sample_type: "single",
        state: "scanned",
        paths: {
          data: "structures/minecraft__test_house/data.json",
          scan_config: "structures/minecraft__test_house/scan_config.json",
          screenshots: ["structures/minecraft__test_house/screenshots/angle_01.png"],
          ai_suggestion: "structures/minecraft__test_house/ai_suggestion.json",
          review: "structures/minecraft__test_house/review.json"
        }
      }
    ]
  }, null, 2));
  fs.writeFileSync(path.join(structureDir, "data.json"), JSON.stringify({
    structure_id: "minecraft:shipwreck/test_house",
    size: { width: 7, height: 5, depth: 7 },
    palette: {
      "block.minecraft.oak_planks": 12,
      "block.minecraft.cobblestone": 5
    },
    jigsaw_points: [
      {
        front: "west",
        name: "minecraft:building_entrance",
        target: "minecraft:building_entrance",
        pool: "minecraft:village/plains/streets"
      }
    ],
    connectors: [
      {
        facing: "west",
        name: "minecraft:building_entrance"
      }
    ]
  }));
  fs.writeFileSync(path.join(structureDir, "scan_config.json"), JSON.stringify({ sample_type: "single" }));
  return root;
}

async function waitForJob(jobId) {
  for (let attempt = 0; attempt < 20; attempt += 1) {
    const job = getAiSuggestionJob(jobId);
    if (["completed", "completed_with_errors", "failed", "cancelled"].includes(job.status)) return job;
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  return getAiSuggestionJob(jobId);
}
