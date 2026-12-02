#!/usr/bin/env python3
"""Guard what happens, in order, when the player presses play.

Three regressions this keeps out:

  * the pre-launch app kill ran fire-and-forget next to the heap plan, so the planner
    measured RAM the kill had not freed yet (and the plan could be sized from the old
    numbers). The kill must be waited for, before MemoryTuner.plan, and never on the
    UI thread;
  * the game-process priority boost asked once, before the ":game" process existed, and
    reported that as an error instead of retrying and then skipping;
  * the icon/logo animations kept a cycle running while the game owned the process.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"

errors = []


def read(path: Path) -> str:
    return path.read_text()


def require(text: str, needle: str, what: str) -> None:
    if needle not in text:
        errors.append(f"missing {what}: {needle}")


killer = read(main / "com/endiq/turtlelauncher/feature/shizuku/BackgroundAppKiller.kt")

# ── 1. kill, then wait, then plan the heap ─────────────────────────────────────
require(killer, "fun killOnLaunchIfEnabled(): Thread?", "the kill thread handle")
require(killer, "killOnLaunchIfEnabled()?.join(2_000)", "the bounded wait for the kill")
require(killer, "fun prepareLaunch(): LaunchReport", "the launch-path cleanup")

jre = read(main / "net/endiq/launcher/utils/JREUtils.java")
prepare = jre.find("BackgroundAppKiller.prepareLaunch()")
plan = jre.find("MemoryTuner.plan(")
if prepare < 0 or plan < 0:
    errors.append("JREUtils must call prepareLaunch() and MemoryTuner.plan()")
elif prepare > plan:
    errors.append("prepareLaunch() must run before MemoryTuner.plan()")
else:
    between = jre[prepare:plan]
    if "freeRamMb" in between:
        errors.append("the launch path must use BackgroundAppKiller's own /proc/meminfo read")

# The wait must not sit on the UI thread. The cleanup is called from launchJavaVM(), which
# is the background launch thread (it posts its toasts back with runOnUiThread); the launch
# press handler must not wait on the kill itself.
launch_vm = jre.find("private static void launchJavaVM(")
if launch_vm < 0 or prepare < launch_vm:
    errors.append("prepareLaunch() must be called inside launchJavaVM(), not on the UI thread")
pressed = read(main / "net/endiq/launcher/lifecycle/ContextAwareDoneListener.java")
if "prepareLaunch" in pressed or "killOnLaunchIfEnabled" in pressed:
    errors.append("the play button must not wait on the kill on the UI thread")

# ── 1b. the blocking launch runs off the UI thread ────────────────────────────
launch_game = read(main / "com/endiq/turtlelauncher/launch/LaunchGame.kt")
run_game = launch_game[launch_game.index("fun runGame("):]
run_body = run_game[:run_game.index("private fun getRuntime")]
if "TaskExecutors.getDefault().execute" not in run_body:
    errors.append("runGame must move the blocking launch off the UI thread")
if "checkMemory(activity)" not in run_body:
    errors.append("the RAM dialog must stay on the UI thread, in runGame")
else:
    check_at = run_body.index("checkMemory(activity)")
    dispatch_at = run_body.index("TaskExecutors.getDefault().execute")
    if check_at > dispatch_at:
        errors.append("checkMemory must run before the launch is dispatched")
launch_body = launch_game[launch_game.index("private fun launch("):]
if "checkMemory(activity)" in launch_body[:2000]:
    errors.append("the launch thread must not show the RAM dialog")

# ── 2. the priority boost waits for the game process ─
actions = read(main / "com/endiq/turtlelauncher/feature/shizuku/ShizukuActions.kt")
require(actions, "fun boostGameProcessPriority(waitMs: Long = 0)", "the polling boost")
require(actions, "Thread.sleep(500)", "the 500ms poll step")
require(actions, "/proc/$pid/task", "renice every thread through /proc/<pid>/task")
require(actions, "skipped: ", "the skip status")
require(actions, "fun schedulePriorityBoost()", "the post-launch boost hook")
if 'Result("", "The game process is not running right now"' in actions:
    errors.append("a game that has not started yet must be a skip, not an error")
if "PRIORITY_WAIT_MS = 25_000L" not in actions:
    errors.append("the poll must give up after 20-30s")
if actions.count("findPidsOf(gameProcessName())") < 2:
    errors.append("the PID must be looked up again, never cached across launches")
boost = jre.find("schedulePriorityBoost()")
launch = jre.find("VMLauncher.launchJVM(")
if boost < 0 or launch < 0 or boost > launch:
    errors.append("schedulePriorityBoost() must run before the JVM is handed over")

# ── 3. animation pauses during a game session ─
player = read(main / "com/endiq/anim/AnimPlayer.kt")
require(player, "fun pause()", "AnimPlayer.pause")
require(player, "fun resume()", "AnimPlayer.resume")
require(player, "mAnimatorSet.pause()", "pausing the animator set itself")
require(player, "mAnimatorSet.resume()", "resuming the animator set itself")
require(player, "setOnEnd", "the end callback must survive a pause")

for name in ("AnimatedIcon", "AnimatedLogo"):
    body = read(main / f"com/endiq/turtlelauncher/utils/anim/{name}.kt")
    if "TaskExecutors.isGameSessionActive" not in body:
        errors.append(f"{name} ignores an active game session")

if errors:
    print("Launch-order check FAILED:")
    for error in errors:
        print("  -", error)
    raise SystemExit(1)

print("Launch order OK: kill is waited for before the heap plan")
