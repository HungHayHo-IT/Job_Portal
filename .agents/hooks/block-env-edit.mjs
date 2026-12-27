import fs from "node:fs";
import path from "node:path";

const READ_ONLY_TOOLS = new Set([
  "read_file",
  "view_file",
  "list_dir",
  "find_by_name",
  "grep_search",
  "update_steps",
  "ask_question",
]);

const WRITE_TOOL_PATH_KEYS = new Set([
  "Path",
  "path",
  "TargetFile",
  "targetFile",
  "filePath",
  "FilePath",
  "Destination",
  "destination",
  "AbsolutePath",
]);

const SHELL_MUTATION_PATTERN =
  /(?:^|[\s;|&(])(set-content|add-content|out-file|clear-content|move-item|copy-item|remove-item|rename-item|new-item|tee|sed\s+-i|rm|mv|cp|touch|truncate)\b|>>?|\bwritefilesync\b|\bappendfilesync\b|\bopen\([^)]*['"][wax+]/i;

const ENV_TOKEN_PATTERN =
  /(?:^|[\s"'=/\\:])(\.env(?:\.[A-Za-z0-9._-]+)?)(?=$|[\s"'/\\:;|&,)])/gi;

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

function isProtectedEnvFileName(name) {
  if (!name) return false;
  const lower = name.toLowerCase();
  if (lower === ".env.example") return false;
  return /^\.env(\..+)?$/i.test(lower);
}

function isProtectedEnvPath(rawPath) {
  if (typeof rawPath !== "string" || !rawPath.trim()) return false;
  const normalized = rawPath.trim().replace(/\\/g, "/");
  return isProtectedEnvFileName(path.posix.basename(normalized));
}

function commandMutatesProtectedEnv(commandLine) {
  if (typeof commandLine !== "string" || !commandLine.trim()) return false;
  if (!SHELL_MUTATION_PATTERN.test(commandLine)) return false;

  const matches = commandLine.matchAll(ENV_TOKEN_PATTERN);
  for (const match of matches) {
    if (isProtectedEnvFileName(match[1])) {
      return true;
    }
  }
  return false;
}

const input = readStdinJson();
const toolName = input?.toolCall?.name || "";
const args = input?.toolCall?.args || {};

if (!toolName || READ_ONLY_TOOLS.has(toolName)) {
  respond({ decision: "allow" });
  process.exit(0);
}

if (toolName === "run_command") {
  if (commandMutatesProtectedEnv(args.CommandLine)) {
    respond({
      decision: "deny",
      reason:
        "Modifying .env files via shell command is blocked by workspace PreToolUse hook.",
    });
    process.exit(0);
  }
  respond({ decision: "allow" });
  process.exit(0);
}

for (const [key, value] of Object.entries(args)) {
  if (WRITE_TOOL_PATH_KEYS.has(key) && isProtectedEnvPath(value)) {
    respond({
      decision: "deny",
      reason:
        "Editing .env files is blocked by workspace PreToolUse hook.",
    });
    process.exit(0);
  }
}

respond({ decision: "allow" });
