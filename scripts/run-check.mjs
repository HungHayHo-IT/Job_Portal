import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

const ROOT = process.cwd();
const BE_DIR = path.join(ROOT, "JobPortal", "BE");
const FE_PREFIX = path.join("JobPortal", "FE");
const IS_WIN = process.platform === "win32";

function loadLocalEnv() {
  const envPath = path.join(ROOT, "JobPortal", ".env");
  const env = { ...process.env };
  if (!fs.existsSync(envPath)) {
    return env;
  }
  const lines = fs.readFileSync(envPath, "utf8").split(/\r?\n/);
  for (const line of lines) {
    const match = line.match(/^\s*([^#=]+?)\s*=\s*(.*)\s*$/);
    if (!match) {
      continue;
    }
    const key = match[1].trim();
    if (!env[key]) {
      env[key] = match[2].trim();
    }
  }
  return env;
}

function runStep(label, command, args, cwd, env) {
  console.log(`\n=== ${label} ===`);
  const result = spawnSync(command, args, {
    cwd,
    env,
    stdio: "inherit",
    shell: IS_WIN,
  });
  if (result.error) {
    console.error(`Failed to run ${label}: ${result.error.message}`);
    process.exit(1);
  }
  if (result.status !== 0) {
    console.error(`Step failed (${result.status}): ${label}`);
    process.exit(result.status ?? 1);
  }
}

const mode = process.argv[2] || "full";
const env = loadLocalEnv();
const mvn = IS_WIN ? ".\\mvnw.cmd" : "./mvnw";
const npm = IS_WIN ? "npm.cmd" : "npm";

if (mode === "format") {
  runStep("Backend format (Spotless)", mvn, ["-B", "-ntp", "spotless:apply"], BE_DIR, env);
  runStep("Frontend format (Prettier)", npm, ["--prefix", FE_PREFIX, "run", "format"], ROOT, env);
  process.exit(0);
}

if (mode !== "quick" && mode !== "full") {
  console.error(`Unknown mode: ${mode}. Expected "full", "quick", or "format".`);
  process.exit(1);
}

runStep("Secret scan (gitleaks)", "gitleaks", ["dir", ".", "--redact", "--no-banner"], ROOT, env);

if (mode === "quick") {
  runStep(
    "Backend format, checkstyle, compile & unit tests",
    mvn,
    ["-B", "-ntp", "spotless:check", "checkstyle:check", "test", "-Dgroups=!integration"],
    BE_DIR,
    env
  );
} else {
  runStep(
    "Backend format, checkstyle, compile, all tests & JaCoCo >= 80%",
    mvn,
    ["-B", "-ntp", "spotless:check", "checkstyle:check", "verify"],
    BE_DIR,
    env
  );
}

runStep("Frontend format check (Prettier)", npm, ["--prefix", FE_PREFIX, "run", "format:check"], ROOT, env);
runStep("Frontend lint, a11y & complexity (ESLint)", npm, ["--prefix", FE_PREFIX, "run", "lint"], ROOT, env);
runStep("Frontend build check (Vite)", npm, ["--prefix", FE_PREFIX, "run", "build"], ROOT, env);
console.log(`\n=== ALL CHECKS PASSED (${mode}) ===`);
