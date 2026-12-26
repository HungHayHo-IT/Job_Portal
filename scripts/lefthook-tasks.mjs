import { spawnSync } from "node:child_process";
import path from "node:path";

const ROOT = process.cwd();
const BE_DIR = path.join(ROOT, "JobPortal", "BE");
const FE_DIR = path.join(ROOT, "JobPortal", "FE");
const IS_WIN = process.platform === "win32";
const mvn = IS_WIN ? ".\\mvnw.cmd" : "./mvnw";
const npm = IS_WIN ? "npm.cmd" : "npm";
const npx = IS_WIN ? "npx.cmd" : "npx";

const task = process.argv[2];
const rawFiles = process.argv.slice(3);

function normalize(filePath) {
  return filePath.replace(/\\/g, "/");
}

function escapeRegex(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function run(command, args, cwd) {
  const result = spawnSync(command, args, {
    cwd,
    stdio: "inherit",
    shell: IS_WIN,
  });
  if (result.error) {
    console.error(`Failed to execute ${command}: ${result.error.message}`);
    process.exit(1);
  }
  if (result.status !== 0) {
    process.exit(result.status ?? 1);
  }
}

function quoteForShell(arg) {
  if (!IS_WIN) return arg;
  if (/[\s"&|<>^()]/.test(arg)) {
    return `"${arg.replace(/"/g, '\\"')}"`;
  }
  return arg;
}

if (task === "fe-format") {
  const feFiles = rawFiles
    .map(normalize)
    .filter((f) => f.startsWith("JobPortal/FE/"))
    .map((f) => f.slice("JobPortal/FE/".length))
    .map(quoteForShell);
  if (feFiles.length > 0) {
    run(npx, ["prettier", "--write", ...feFiles], FE_DIR);
  }
} else if (task === "fe-lint") {
  const feFiles = rawFiles
    .map(normalize)
    .filter((f) => f.startsWith("JobPortal/FE/") && /\.(js|jsx)$/i.test(f))
    .map((f) => f.slice("JobPortal/FE/".length))
    .map(quoteForShell);
  if (feFiles.length > 0) {
    run(npx, ["eslint", "--max-warnings=0", ...feFiles], FE_DIR);
  }
} else if (task === "fe-build") {
  run(npm, ["run", "build"], FE_DIR);
} else if (task === "be-format") {
  const beFiles = rawFiles
    .map(normalize)
    .filter((f) => f.startsWith("JobPortal/BE/") && f.endsWith(".java"))
    .map((f) => f.slice("JobPortal/BE/".length));
  if (beFiles.length > 0) {
    const pattern = beFiles
      .map((f) => `.*${escapeRegex(f).replace(/\//g, "[\\\\/]")}`)
      .join(",");
    const args = ["-B", "-ntp", "spotless:apply"];
    // Tránh vượt giới hạn độ dài dòng lệnh Windows (8191 ký tự) khi stage nhiều file Java cùng lúc.
    if (pattern.length <= 4000) {
      args.push(quoteForShell(`-DspotlessFiles=${pattern}`));
    }
    run(mvn, args, BE_DIR);
  }
} else if (task === "be-check") {
  run(mvn, ["-B", "-ntp", "checkstyle:check", "test-compile"], BE_DIR);
} else {
  console.error(`Unknown lefthook task: ${task}`);
  process.exit(1);
}
