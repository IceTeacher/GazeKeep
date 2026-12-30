import { readFileSync } from "node:fs";
import { join, relative, sep } from "node:path";
import { ANDROID_MODULE_DEPS } from "./android-modules.ts";
import { cli, context, isMain, report, walk } from "./common.ts";

const ALLOWED = ANDROID_MODULE_DEPS;
const FORBIDDEN: Record<string, string[]> = {
  core: ["android.", "androidx."],
  shared: ["android.", "cn.rainafter.app.gazekeep.engine.", "cn.rainafter.app.gazekeep.backend."],
  engine: [
    "cn.rainafter.app.gazekeep.backend.",
    "cn.rainafter.app.gazekeep.ui.",
    "cn.rainafter.app.gazekeep.runtime.",
    "cn.rainafter.app.gazekeep.service.",
  ],
  xposed: [
    "kotlinx.coroutines.",
    "androidx.datastore.",
    "androidx.compose.",
    "androidx.camera.",
    "com.google.mlkit.",
    "java.io.",
    "java.nio.file.",
    "cn.rainafter.app.gazekeep.core.",
    "cn.rainafter.app.gazekeep.engine.",
  ],
  "bridge:protocol": [
    "kotlinx.coroutines.",
    "androidx.",
    "com.google.mlkit.",
    "cn.rainafter.app.gazekeep.core.",
    "cn.rainafter.app.gazekeep.engine.",
  ],
  "backend:lsposed": [
    "cn.rainafter.app.gazekeep.xposed.power.",
    "cn.rainafter.app.gazekeep.xposed.hook.",
    "cn.rainafter.app.gazekeep.xposed.entry.",
  ],
};
// App 主进程仅允许在已登记且受 debugLogEnabled 门控的运行日志文件中调用 Log.d，防止绕过隐私策略写入系统 logcat。
const DEBUG_LOG_ALLOWED_FILES = new Set([
  "apps/app/android/src/main/kotlin/cn/rainafter/app/gazekeep/runtime/BackendSession.kt",
  "apps/app/engine/src/main/kotlin/cn/rainafter/app/gazekeep/engine/runtime/DefaultEngineEffectRunner.kt",
]);
const ANDROID_LOG_USAGE = /\bandroid\s*\.\s*util\s*\.\s*Log\b|\bLog\s*\.\s*(?:v|d|i|w|e|wtf|println)\s*\(/;
const ANDROID_LOG_ALIAS = /\bimport\s+android\s*\.\s*util\s*\.\s*Log\s+as\b/;
const ANDROID_LOG_MEMBER_IMPORT = /\bimport\s+android\s*\.\s*util\s*\.\s*Log\s*\.\s*(?:\*|[A-Za-z_]\w*)/;
const ANDROID_LOG_REF = /\b(?:android\s*\.\s*util\s*\.\s*)?Log\s*::/;
const NON_DEBUG_LOG_CALL = /\bLog\s*\.\s*(?!d\b)[A-Za-z_]\w*\s*\(/;
const ROBOLECTRIC_RUNNER = /\bRobolectricTestRunner\b/;
const LIFECYCLE_TEST_SIGNAL = /\b(?:buildActivity|ActivityScenario)\b|\.\s*destroy\s*\(/;
const UNCONFINED_DISPATCHER = /\bDispatchers\s*\.\s*Unconfined\b/;
const UNCONFINED_OPT_OUT = /\/\/\s*unconfined-ok\s*:/;

/** 剥离 Kotlin 注释与字符串字面量文本，保留 `${...}` 模板内可执行代码及换行符数以保持行号精确。 */
function stripKotlinCommentsAndStrings(content: string): string {
  const out: string[] = [];
  let i = 0;

  function matchesInterpolation(dollarCount: number): boolean {
    if (i + dollarCount >= content.length || content[i + dollarCount] !== "{") return false;
    for (let k = 0; k < dollarCount; k++) if (content[i + k] !== "$") return false;
    return true;
  }

  function stripStringTemplate(raw: boolean, dollarCount: number) {
    if (raw) {
      out.push('"', '"', '"');
      i += 3;
      while (i < content.length) {
        if (content[i] === '"' && content[i + 1] === '"' && content[i + 2] === '"') {
          let quoteRun = 0;
          while (content[i + quoteRun] === '"') quoteRun++;
          for (let q = 0; q < quoteRun - 3; q++) out.push(" ");
          out.push('"', '"', '"');
          i += quoteRun;
          return;
        }
        if (matchesInterpolation(dollarCount)) {
          for (let k = 0; k < dollarCount; k++) out.push(" ");
          out.push("(");
          i += dollarCount + 1;
          stripCode(true);
          continue;
        }
        out.push(content[i] === "\n" ? "\n" : " ");
        i++;
      }
      return;
    }
    out.push('"');
    i++;
    while (i < content.length) {
      if (content[i] === "\\" && i + 1 < content.length) {
        out.push(" ", content[i + 1] === "\n" ? "\n" : " ");
        i += 2;
        continue;
      }
      if (content[i] === '"') {
        out.push('"');
        i++;
        return;
      }
      if (matchesInterpolation(dollarCount)) {
        for (let k = 0; k < dollarCount; k++) out.push(" ");
        out.push("(");
        i += dollarCount + 1;
        stripCode(true);
        continue;
      }
      out.push(content[i] === "\n" ? "\n" : " ");
      i++;
    }
  }

  function stripCode(stopOnCloseBrace: boolean) {
    let braceDepth = 0;
    while (i < content.length) {
      const ch = content[i];
      const next = content[i + 1];
      if (ch === "/" && next === "/") {
        out.push(" ", " ");
        i += 2;
        while (i < content.length && content[i] !== "\n") {
          out.push(" ");
          i++;
        }
        continue;
      }
      if (ch === "/" && next === "*") {
        let depth = 1;
        out.push(" ", " ");
        i += 2;
        while (i < content.length && depth > 0) {
          if (content[i] === "/" && content[i + 1] === "*") {
            depth++;
            out.push(" ", " ");
            i += 2;
          } else if (content[i] === "*" && content[i + 1] === "/") {
            depth--;
            out.push(" ", " ");
            i += 2;
          } else {
            out.push(content[i] === "\n" ? "\n" : " ");
            i++;
          }
        }
        continue;
      }
      if (ch === "$") {
        let dollars = 0;
        while (content[i + dollars] === "$") dollars++;
        if (content[i + dollars] === '"') {
          for (let k = 0; k < dollars; k++) out.push(" ");
          i += dollars;
          const isRaw = content[i + 1] === '"' && content[i + 2] === '"';
          stripStringTemplate(isRaw, dollars);
          continue;
        }
      }
      if (ch === '"') {
        const isRaw = next === '"' && content[i + 2] === '"';
        stripStringTemplate(isRaw, 1);
        continue;
      }
      if (ch === "'") {
        out.push("'");
        i++;
        while (i < content.length) {
          if (content[i] === "\\" && i + 1 < content.length) {
            out.push(" ", " ");
            i += 2;
            continue;
          }
          if (content[i] === "'") {
            out.push("'");
            i++;
            break;
          }
          out.push(content[i] === "\n" ? "\n" : " ");
          i++;
        }
        continue;
      }
      if (ch === "`") {
        // 规范化 Kotlin 反引号包裹的标识符（如 Log.`e` / `Log`.`d`），防止借反引号绕过守卫。
        out.push(" ");
        i++;
        continue;
      }
      if (stopOnCloseBrace) {
        if (ch === "{") braceDepth++;
        else if (ch === "}") {
          if (braceDepth === 0) {
            out.push(")");
            i++;
            return;
          }
          braceDepth--;
        }
      }
      out.push(ch);
      i++;
    }
  }

  stripCode(false);
  return out.join("");
}

interface Token {
  text: string;
  line: number;
}

function tokenizeKotlin(stripped: string): Token[] {
  const tokens: Token[] = [];
  const pattern = /\n|&&|\|\||==|!=|\?\.|\?:|::|[A-Za-z_]\w*|[{}();.,!+\-*/<>:?=&|]/g;
  let line = 1;
  for (const match of stripped.matchAll(pattern)) {
    const text = match[0];
    if (text === "\n") {
      tokens.push({ text, line });
      line++;
    } else {
      tokens.push({ text, line });
    }
  }
  return tokens;
}

function unwrapOuterParens(items: string[]): string[] {
  let start = 0;
  let end = items.length;
  while (end - start >= 2 && items[start] === "(" && items[end - 1] === ")") {
    let depth = 0;
    let wrapsAll = true;
    for (let i = start; i < end - 1; i++) {
      if (items[i] === "(") depth++;
      else if (items[i] === ")") depth--;
      if (depth === 0) {
        wrapsAll = false;
        break;
      }
    }
    if (!wrapsAll) break;
    start++;
    end--;
  }
  return items.slice(start, end);
}

/** 仅认可肯定形式的 debugLogEnabled 合取条件（拒绝取反、|| 弱化与非条件标识符）。 */
function isPositiveDebugGate(rawCond: string[]): boolean {
  const cond = unwrapOuterParens(rawCond.filter((t) => t !== "\n"));
  if (cond.length === 0) return false;
  const clauses: string[][] = [];
  let current: string[] = [];
  let depth = 0;
  for (const tok of cond) {
    if (tok === "(") depth++;
    else if (tok === ")") depth--;
    else if (depth === 0 && tok === "||") return false;
    else if (depth === 0 && tok === "&&") {
      clauses.push(current);
      current = [];
      continue;
    }
    current.push(tok);
  }
  clauses.push(current);
  const positivePattern = /^(?:[A-Za-z_]\w*(?:\.|(?:\?\.)))*debugLogEnabled(?:==true)?$/;
  return clauses.some((clause) => positivePattern.test(unwrapOuterParens(clause).join("")));
}

function nextNonNewline(tokens: Token[], index: number): Token | undefined {
  for (let j = index; j < tokens.length; j++) if (tokens[j].text !== "\n") return tokens[j];
  return undefined;
}

function isLogDebugCall(tokens: Token[], index: number): boolean {
  if (tokens[index]?.text !== "Log") return false;
  const dot = nextNonNewline(tokens, index + 1);
  const dotIdx = dot ? tokens.indexOf(dot, index + 1) : -1;
  const method = dot?.text === "." ? nextNonNewline(tokens, dotIdx + 1) : undefined;
  const methodIdx = method ? tokens.indexOf(method, dotIdx + 1) : -1;
  const open = method?.text === "d" ? nextNonNewline(tokens, methodIdx + 1) : undefined;
  return open?.text === "(";
}

/** 在已登记的调试日志文件中，逐调用点检查每处 Log.d 是否受 debugLogEnabled 肯定条件门控。 */
function findUngatedDebugLogLines(stripped: string): number[] {
  const tokens = tokenizeKotlin(stripped);
  const ungatedLines: number[] = [];
  const blockStack: boolean[] = [];
  let pendingBlockGate: boolean | null = null;
  let singleStmtActive = false;
  let singleStmtStarted = false;
  let singleStmtParenDepth = 0;

  for (let i = 0; i < tokens.length; i++) {
    const tok = tokens[i];
    if (tok.text === "\n") {
      if (singleStmtActive && singleStmtStarted && singleStmtParenDepth === 0) {
        const upcoming = nextNonNewline(tokens, i + 1)?.text;
        if (upcoming !== "." && upcoming !== "?." && upcoming !== "+" && upcoming !== "?:") {
          singleStmtActive = false;
          singleStmtStarted = false;
        }
      }
      continue;
    }

    if (tok.text === "if") {
      const open = nextNonNewline(tokens, i + 1);
      if (open?.text === "(") {
        const openIdx = tokens.indexOf(open, i + 1);
        let depth = 0;
        let closeIdx = -1;
        for (let j = openIdx; j < tokens.length; j++) {
          if (tokens[j].text === "(") depth++;
          else if (tokens[j].text === ")") {
            depth--;
            if (depth === 0) {
              closeIdx = j;
              break;
            }
          }
        }
        if (closeIdx > openIdx) {
          // 条件表达式自身在分支判定前求值，只受外层门控保护，不得被当前 if 自身条件放行。
          const outerGated = blockStack.some(Boolean) || singleStmtActive;
          if (!outerGated) {
            for (let k = openIdx + 1; k < closeIdx; k++) {
              if (isLogDebugCall(tokens, k)) ungatedLines.push(tokens[k].line);
            }
          }
          const gate = isPositiveDebugGate(tokens.slice(openIdx + 1, closeIdx).map((t) => t.text));
          const afterCond = nextNonNewline(tokens, closeIdx + 1);
          if (afterCond?.text === "{") {
            pendingBlockGate = gate;
          } else {
            singleStmtActive = gate;
            singleStmtStarted = false;
            singleStmtParenDepth = 0;
          }
          i = closeIdx;
          continue;
        }
      }
    }

    if (tok.text === "else") {
      pendingBlockGate = null;
      singleStmtActive = false;
      singleStmtStarted = false;
      singleStmtParenDepth = 0;
      continue;
    }

    if (tok.text === "{") {
      blockStack.push(pendingBlockGate ?? false);
      pendingBlockGate = null;
      singleStmtActive = false;
      singleStmtStarted = false;
      singleStmtParenDepth = 0;
      continue;
    }

    if (tok.text === "}") {
      blockStack.pop();
      singleStmtActive = false;
      singleStmtStarted = false;
      singleStmtParenDepth = 0;
      continue;
    }

    if (singleStmtActive) {
      if (tok.text === ";" && singleStmtParenDepth === 0) {
        singleStmtActive = false;
        singleStmtStarted = false;
        continue;
      }
      singleStmtStarted = true;
      if (tok.text === "(") singleStmtParenDepth++;
      else if (tok.text === ")") singleStmtParenDepth = Math.max(0, singleStmtParenDepth - 1);
    }

    if (isLogDebugCall(tokens, i)) {
      const isGated = blockStack.some(Boolean) || singleStmtActive;
      if (!isGated) ungatedLines.push(tok.line);
    }
  }
  return ungatedLines;
}

/** 检测 Robolectric Activity 生命周期 @Test 方法内是否混用 Dispatchers.Unconfined（除非该行显式注明 // unconfined-ok:）。 */
function findRobolectricLifecycleUnconfinedLines(rawContent: string, stripped: string): number[] {
  if (!ROBOLECTRIC_RUNNER.test(stripped) || !UNCONFINED_DISPATCHER.test(stripped)) return [];
  const rawLines = rawContent.split("\n");
  const strippedLines = stripped.split("\n");
  const violationsFound: number[] = [];

  for (let i = 0; i < strippedLines.length; i++) {
    if (!/@\s*Test\b/.test(strippedLines[i])) continue;
    let bodyStartLine = -1;
    let braceDepth = 0;
    let started = false;
    let bodyEndLine = -1;
    for (let j = i; j < strippedLines.length; j++) {
      const line = strippedLines[j];
      for (const ch of line) {
        if (ch === "{") {
          if (!started) {
            started = true;
            bodyStartLine = j;
          }
          braceDepth++;
        } else if (ch === "}" && started) {
          braceDepth--;
          if (braceDepth === 0) {
            bodyEndLine = j;
            break;
          }
        }
      }
      if (bodyEndLine >= 0) break;
      if (!started && j > i + 6) break;
    }
    if (bodyStartLine < 0 || bodyEndLine < bodyStartLine) continue;
    const bodyText = strippedLines.slice(bodyStartLine, bodyEndLine + 1).join("\n");
    if (LIFECYCLE_TEST_SIGNAL.test(bodyText)) {
      for (let lineIdx = bodyStartLine; lineIdx <= bodyEndLine; lineIdx++) {
        if (UNCONFINED_DISPATCHER.test(strippedLines[lineIdx]) && !UNCONFINED_OPT_OUT.test(rawLines[lineIdx] ?? "")) {
          violationsFound.push(lineIdx + 1);
        }
      }
    }
    i = bodyEndLine;
  }
  return violationsFound;
}

export function violations(root: string) {
  const android = join(root, "apps/app");
  const errors: string[] = [];
  const modules = new Set(
    [...readFileSync(join(android, "settings.gradle.kts"), "utf8").matchAll(/include\(":([^"]+)"\)/g)].map((m) => m[1]),
  );
  if (modules.size !== Object.keys(ALLOWED).length || [...modules].some((m) => !Object.hasOwn(ALLOWED, m)))
    errors.push("settings 中的模块与边界规则不一致，请同步维护规则");
  for (const [module, allowed] of Object.entries(ALLOWED)) {
    const directory = join(android, module.replaceAll(":", "/"));
    const build = readFileSync(join(directory, "build.gradle.kts"), "utf8");
    for (const match of build.matchAll(/(\w+)\(project\(":hidden-api-stubs"\)\)/g))
      if (match[1] !== "compileOnly") errors.push(`${module}: 存根只能 compileOnly，禁止进入 APK`);
    for (const match of readFileSync(join(directory, "build.gradle.kts"), "utf8").matchAll(/project\(":([^"]+)"\)/g))
      if (!allowed.includes(match[1])) errors.push(`${module} 不应依赖 :${match[1]}`);
    for (const source of walk(join(directory, "src")).filter((n) => n.endsWith(".kt"))) {
      const parts = relative(join(directory, "src"), source).split(sep);
      const content = readFileSync(source, "utf8");
      const pkg = /^package\s+([\w.]+)/m.exec(content)?.[1];
      const kotlin = parts.indexOf("kotlin");
      if (pkg && kotlin >= 0 && parts.slice(kotlin + 1, -1).join(".") !== pkg)
        errors.push(`${relative(root, source)}: 目录与包名 ${pkg} 不一致`);
      if (
        parts[0].toLowerCase().includes("test") ||
        (["core", "shared"].includes(module) && parts[0] !== "commonMain")
      ) {
        if (parts[0].toLowerCase().includes("test")) {
          const relTest = relative(root, source).replaceAll(sep, "/");
          const strippedTest = stripKotlinCommentsAndStrings(content);
          for (const lineNo of findRobolectricLifecycleUnconfinedLines(content, strippedTest)) {
            errors.push(
              `${relTest}:${lineNo}: Robolectric Activity 生命周期测试禁止使用 Dispatchers.Unconfined 抹平异步取消窗口（请改用真实生产装配 + CountDownLatch/门控流；如确需同步调度请在该行注明 // unconfined-ok: <原因>）`,
            );
          }
        }
        continue;
      }
      const rel = relative(root, source).replaceAll(sep, "/");
      const lines = content.split("\n");
      lines.forEach((line, i) => {
        const imported = /^\s*import\s+([\w.]+)/.exec(line)?.[1];
        if (imported && (FORBIDDEN[module] ?? []).some((prefix) => imported.startsWith(prefix)))
          errors.push(`${rel}:${i + 1}: 越界导入 ${imported}`);
      });
      if (module !== "xposed") {
        const stripped = stripKotlinCommentsAndStrings(content);
        const allowDebugLog = DEBUG_LOG_ALLOWED_FILES.has(rel);
        if (
          ANDROID_LOG_ALIAS.test(stripped) ||
          ANDROID_LOG_MEMBER_IMPORT.test(stripped) ||
          ANDROID_LOG_REF.test(stripped)
        ) {
          errors.push(`${rel}: 禁止对 android.util.Log 使用导入别名、成员导入或函数引用绕过隐私日志守卫`);
        }
        const reportMatches = (pattern: RegExp, message: (lineNo: number) => string) => {
          const globalPattern = new RegExp(pattern.source, "g");
          for (const match of stripped.matchAll(globalPattern)) {
            const lineNo = stripped.slice(0, match.index ?? 0).split("\n").length;
            errors.push(message(lineNo));
          }
        };
        if (!allowDebugLog) {
          reportMatches(
            ANDROID_LOG_USAGE,
            (lineNo) =>
              `${rel}:${lineNo}: App 主进程生产代码禁止直接写入 android.util.Log（请改用 DecisionLogs 或在登记的 debugLogEnabled 门控文件内使用 Log.d）`,
          );
        } else {
          reportMatches(
            NON_DEBUG_LOG_CALL,
            (lineNo) => `${rel}:${lineNo}: 已登记的调试日志文件仅允许受 debugLogEnabled 门控的 Log.d`,
          );
          for (const lineNo of findUngatedDebugLogLines(stripped)) {
            errors.push(
              `${rel}:${lineNo}: 已登记的调试日志文件中每处 Log.d 调用都必须直接受 debugLogEnabled 肯定条件门控`,
            );
          }
        }
      }
    }
  }
  return errors;
}
if (isMain(import.meta.url))
  await cli(() => report(violations(context().root), "架构边界与目录/包名检查通过（10 个 Gradle 模块）"));
