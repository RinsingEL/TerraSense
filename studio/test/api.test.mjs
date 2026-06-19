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
  assert.equal(structures.length, 3);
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
  assert.equal(detail.ai_suggestion.inputs.source_semantics.path, "shipwreck/test_house");
  assert.ok(detail.ai_suggestion.inputs.source_semantics.tokens.includes("shipwreck"));
  assert.equal(detail.review.review_state, "pending");
});

test("mock AI suggestion understands jigsaw assembly samples", async () => {
  const workspaceRoot = makeWorkspace();
  const result = await writeAiSuggestion(workspaceRoot, "jigsaw_assembly__minecraft__village_plains_town_centers", { mode: "mock" });

  assert.equal(result.ai_suggestion.mode, "mock");
  assert.ok(result.ai_suggestion.suggested_curation.usage.some((item) => item.label === "拼图系统成品"));
  assert.ok(result.ai_suggestion.suggested_curation.template_role.some((item) => item.label === "系统根样本"));

  const detail = readStructureDetail(workspaceRoot, "jigsaw_assembly__minecraft__village_plains_town_centers");
  assert.equal(detail.manifest_entry.sample_type, "jigsaw_assembly");
  assert.equal(detail.data.placement_kind, "minecraft_place_jigsaw");
  assert.equal(detail.ai_suggestion.inputs.source_semantics.start_pool, "minecraft:village/plains/town_centers");
  assert.equal(detail.ai_suggestion.inputs.source_semantics.placement_command, "place jigsaw minecraft:village/plains/town_centers minecraft:town_centers 7");
  assert.ok(detail.ai_suggestion.inputs.source_semantics.tokens.includes("town"));
});

test("mock AI suggestion understands place structure assembly samples", async () => {
  const workspaceRoot = makeWorkspace();
  const result = await writeAiSuggestion(workspaceRoot, "structure_assembly__trek__village_plains", { mode: "mock" });

  assert.equal(result.ai_suggestion.mode, "mock");
  assert.ok(result.ai_suggestion.suggested_curation.usage.some((item) => item.label === "完整结构成品"));

  const detail = readStructureDetail(workspaceRoot, "structure_assembly__trek__village_plains");
  assert.equal(detail.manifest_entry.sample_type, "structure_assembly");
  assert.equal(detail.data.placement_kind, "minecraft_place_structure");
  assert.equal(detail.ai_suggestion.inputs.source_semantics.structure, "trek:village/plains");
  assert.equal(detail.ai_suggestion.inputs.source_semantics.placement_command, "place structure trek:village/plains");
  assert.ok(detail.ai_suggestion.inputs.source_semantics.tokens.includes("structure"));
});

test("batch AI suggestion job processes all structures", async () => {
  const workspaceRoot = makeWorkspace();
  const job = await runAiSuggestionBatch(workspaceRoot, { mode: "mock", target: "all", concurrency: 1 });
  assert.equal(job.status, "completed");
  assert.equal(job.completed_count, 3);
  assert.equal(job.failed_count, 0);

  const asyncJob = createAiSuggestionJob(workspaceRoot, { mode: "mock", target: "missing", concurrency: 1 });
  const finished = await waitForJob(asyncJob.job_id);
  assert.equal(finished.status, "completed");
  assert.equal(finished.total, 0);
});

test("kimi vision mode reports missing API key clearly", async () => {
  const workspaceRoot = makeWorkspace();
  const previousKey = process.env.MOONSHOT_API_KEY;
  const previousLookupFlag = process.env.TERRASENSE_DISABLE_WINDOWS_ENV_LOOKUP;
  delete process.env.MOONSHOT_API_KEY;
  process.env.TERRASENSE_DISABLE_WINDOWS_ENV_LOOKUP = "1";
  await assert.rejects(
    () => writeAiSuggestion(workspaceRoot, "minecraft__test_house", { mode: "kimi_vision" }),
    /MOONSHOT_API_KEY/
  );
  if (previousKey) process.env.MOONSHOT_API_KEY = previousKey;
  else delete process.env.MOONSHOT_API_KEY;
  if (previousLookupFlag) process.env.TERRASENSE_DISABLE_WINDOWS_ENV_LOOKUP = previousLookupFlag;
  else delete process.env.TERRASENSE_DISABLE_WINDOWS_ENV_LOOKUP;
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
  for (const fileName of ["front.png", "right.png", "top.png", "iso_45.png"]) {
    fs.writeFileSync(path.join(screenshotDir, fileName), Buffer.from([137, 80, 78, 71]));
  }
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
          screenshots: [
            "structures/minecraft__test_house/screenshots/front.png",
            "structures/minecraft__test_house/screenshots/right.png",
            "structures/minecraft__test_house/screenshots/top.png",
            "structures/minecraft__test_house/screenshots/iso_45.png"
          ],
          ai_suggestion: "structures/minecraft__test_house/ai_suggestion.json",
          review: "structures/minecraft__test_house/review.json"
        }
      },
      {
        structure_id: "minecraft:village/plains/town_centers",
        safe_structure_id: "jigsaw_assembly__minecraft__village_plains_town_centers",
        sample_type: "jigsaw_assembly",
        state: "scanned",
        placement_command: "place jigsaw minecraft:village/plains/town_centers minecraft:town_centers 7",
        paths: {
          data: "structures/jigsaw_assembly__minecraft__village_plains_town_centers/data.json",
          scan_config: "structures/jigsaw_assembly__minecraft__village_plains_town_centers/scan_config.json",
          screenshots: [
            "structures/jigsaw_assembly__minecraft__village_plains_town_centers/screenshots/front.png",
            "structures/jigsaw_assembly__minecraft__village_plains_town_centers/screenshots/right.png",
            "structures/jigsaw_assembly__minecraft__village_plains_town_centers/screenshots/top.png",
            "structures/jigsaw_assembly__minecraft__village_plains_town_centers/screenshots/iso_45.png"
          ],
          ai_suggestion: "structures/jigsaw_assembly__minecraft__village_plains_town_centers/ai_suggestion.json",
          review: "structures/jigsaw_assembly__minecraft__village_plains_town_centers/review.json"
        }
      },
      {
        structure_id: "trek:village/plains",
        safe_structure_id: "structure_assembly__trek__village_plains",
        sample_type: "structure_assembly",
        state: "scanned",
        placement_command: "place structure trek:village/plains",
        paths: {
          data: "structures/structure_assembly__trek__village_plains/data.json",
          scan_config: "structures/structure_assembly__trek__village_plains/scan_config.json",
          screenshots: [
            "structures/structure_assembly__trek__village_plains/screenshots/front.png",
            "structures/structure_assembly__trek__village_plains/screenshots/right.png",
            "structures/structure_assembly__trek__village_plains/screenshots/top.png",
            "structures/structure_assembly__trek__village_plains/screenshots/iso_45.png"
          ],
          ai_suggestion: "structures/structure_assembly__trek__village_plains/ai_suggestion.json",
          review: "structures/structure_assembly__trek__village_plains/review.json"
        }
      }
    ]
  }, null, 2));
  fs.writeFileSync(path.join(structureDir, "data.json"), JSON.stringify({
    structure_id: "minecraft:shipwreck/test_house",
    source: {
      namespace: "minecraft",
      path: "shipwreck/test_house",
      mod_hint: "minecraft"
    },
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
  fs.writeFileSync(path.join(structureDir, "scan_config.json"), JSON.stringify(makeScanConfig("single")));
  const assemblyDir = path.join(root, "structures", "jigsaw_assembly__minecraft__village_plains_town_centers");
  const assemblyScreenshotDir = path.join(assemblyDir, "screenshots");
  fs.mkdirSync(assemblyScreenshotDir, { recursive: true });
  for (const fileName of ["front.png", "right.png", "top.png", "iso_45.png"]) {
    fs.writeFileSync(path.join(assemblyScreenshotDir, fileName), Buffer.from([137, 80, 78, 71]));
  }
  fs.writeFileSync(path.join(assemblyDir, "data.json"), JSON.stringify({
    structure_id: "minecraft:village/plains/town_centers",
    sample_type: "jigsaw_assembly",
    profile_type: "jigsaw_system",
    independent_semantic_unit: true,
    placement_kind: "minecraft_place_jigsaw",
    placement_command: "place jigsaw minecraft:village/plains/town_centers minecraft:town_centers 7",
    source: {
      namespace: "minecraft",
      path: "village/plains/town_centers",
      mod_hint: "minecraft"
    },
    size: { width: 80, height: 18, depth: 74 },
    palette: {
      "block.minecraft.oak_planks": 120,
      "block.minecraft.cobblestone": 50
    },
    jigsaw_points: [],
    connectors: [],
    footprint: {
      origin_offset: { x: -30, y: 0, z: -22 },
      width: 80,
      depth: 74
    },
    assembly: {
      start_pool: "minecraft:village/plains/town_centers",
      placement_command: "place jigsaw minecraft:village/plains/town_centers minecraft:town_centers 7"
    }
  }));
  fs.writeFileSync(path.join(assemblyDir, "scan_config.json"), JSON.stringify({
    ...makeScanConfig("jigsaw_assembly"),
    placement: {
      command: "place jigsaw minecraft:village/plains/town_centers minecraft:town_centers 7"
    }
  }));
  const structureAssemblyDir = path.join(root, "structures", "structure_assembly__trek__village_plains");
  const structureAssemblyScreenshotDir = path.join(structureAssemblyDir, "screenshots");
  fs.mkdirSync(structureAssemblyScreenshotDir, { recursive: true });
  for (const fileName of ["front.png", "right.png", "top.png", "iso_45.png"]) {
    fs.writeFileSync(path.join(structureAssemblyScreenshotDir, fileName), Buffer.from([137, 80, 78, 71]));
  }
  fs.writeFileSync(path.join(structureAssemblyDir, "data.json"), JSON.stringify({
    structure_id: "trek:village/plains",
    sample_type: "structure_assembly",
    profile_type: "jigsaw_system",
    independent_semantic_unit: true,
    placement_kind: "minecraft_place_structure",
    placement_command: "place structure trek:village/plains",
    source: {
      namespace: "trek",
      path: "village/plains",
      mod_hint: "trek"
    },
    size: { width: 96, height: 24, depth: 88 },
    palette: {
      "block.minecraft.oak_planks": 320,
      "block.minecraft.cobblestone": 180
    },
    jigsaw_points: [],
    connectors: [],
    footprint: {
      origin_offset: { x: -42, y: 0, z: -38 },
      width: 96,
      depth: 88
    },
    assembly: {
      structure: "trek:village/plains",
      placement_command: "place structure trek:village/plains"
    }
  }));
  fs.writeFileSync(path.join(structureAssemblyDir, "scan_config.json"), JSON.stringify({
    ...makeScanConfig("structure_assembly"),
    placement: {
      command: "place structure trek:village/plains"
    }
  }));
  return root;
}

function makeScanConfig(sampleType) {
  return {
    sample_type: sampleType,
    camera: {
      angles: [
        { id: "front", label: "Front", file: "screenshots/front.png", yaw: 0, pitch: 8 },
        { id: "right", label: "Right", file: "screenshots/right.png", yaw: 90, pitch: 8 },
        { id: "top", label: "Top", file: "screenshots/top.png", yaw: 0, pitch: 82 },
        { id: "iso_45", label: "45 Degree", file: "screenshots/iso_45.png", yaw: 45, pitch: 35 }
      ]
    },
    screenshot_files: [
      "screenshots/front.png",
      "screenshots/right.png",
      "screenshots/top.png",
      "screenshots/iso_45.png"
    ]
  };
}

async function waitForJob(jobId) {
  for (let attempt = 0; attempt < 20; attempt += 1) {
    const job = getAiSuggestionJob(jobId);
    if (["completed", "completed_with_errors", "failed", "cancelled"].includes(job.status)) return job;
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  return getAiSuggestionJob(jobId);
}
