import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import {
  createStudioServer,
  createVocabularyTerm,
  ensureVocabulary,
  readStructureDetail,
  readStructures,
  updateVocabularyTerm,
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
        structure_id: "minecraft:test_house",
        safe_structure_id: "minecraft__test_house",
        sample_type: "single",
        state: "scanned",
        paths: {
          data: "structures/minecraft__test_house/data.json",
          scan_config: "structures/minecraft__test_house/scan_config.json",
          screenshots: ["structures/minecraft__test_house/screenshots/angle_01.png"],
          review: "structures/minecraft__test_house/review.json"
        }
      }
    ]
  }, null, 2));
  fs.writeFileSync(path.join(structureDir, "data.json"), JSON.stringify({ structure_id: "minecraft:test_house" }));
  fs.writeFileSync(path.join(structureDir, "scan_config.json"), JSON.stringify({ sample_type: "single" }));
  return root;
}
