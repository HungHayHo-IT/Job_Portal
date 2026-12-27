import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const HOOK_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(HOOK_DIR, "..", "..");
const MAX_OUTPUT_CHARS = 4000;
const IS_WIN = process.platform === "win32";
const npm = IS_WIN ? "npm.cmd" : "npm";

function readStdinJson() {
  try {
    const raw = fs.readFileSync(0, "utf8").trim();
    return raw ? JSON.parse(raw) : {};
  } catch {
    return {};
  }
}

function respond(payload) {
  process.stdout.write(`${JSON.stringify(payload)}\n`);
}

const input = readStdinJson();
const reason = input.terminationReason;

if (reason && reason !== "NO_TOOL_CALL") {
  respond({ decision: "stop" });
  process.exit(0);
}

// Chỉ chặn tối đa 1 lần trong một lượt để tránh vòng lặp vô hạn khi lỗi chưa tự sửa hết.
if (
  input.continuationActive === true ||
  (typeof input.executionNum === "number" && input.executionNum > 0)
) {
  respond({ decision: "stop" });
  process.exit(0);
}

const targetCwd =
  typeof input.cwd === "string" && fs.existsSync(input.cwd)
    ? input.cwd
    : REPO_ROOT;

const result = spawnSync(npm, ["run", "check:quick"], {
  cwd: targetCwd,
  encoding: "utf8",
  shell: IS_WIN,
  maxBuffer: 10 * 1024 * 1024,
});

if (result.status === 0) {
  respond({ decision: "stop" });
  process.exit(0);
}

const combined = `${result.stdout || ""}\n${result.stderr || ""}`.trim();
const tail =
  combined.length > MAX_OUTPUT_CHARS
    ? combined.slice(combined.length - MAX_OUTPUT_CHARS)
    : combined;

respond({
  decision: "continue",
  reason: `npm run check:quick failed (exit ${result.status ?? 1}). Fix the errors below:\n\n${tail}`,
});
