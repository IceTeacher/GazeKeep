import { join } from "node:path";
import { cli, context, run } from "./common.ts";

const VERIFY_TASKS = [
  "verify:docs",
  "verify:agent-assets",
  "verify:architecture",
  "verify:lsposed-repo",
  "lint",
  "test",
];

await cli(() => {
  // 在 Turbo 任务图中运行时，turbo.json 已通过 dependsOn 并行且按缓存调度全部子检查。
  if (process.env.TURBO_HASH) return;
  const { root } = context();
  run(join(root, "node_modules/.bin/turbo"), ["run", ...VERIFY_TASKS, "--filter=@gazekeep/repo-tools"], {
    cwd: root,
  });
});
