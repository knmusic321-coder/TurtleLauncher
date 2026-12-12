#!/usr/bin/env python3
"""Guard the home-screen server card and the Game Mode switch.

Regressions this keeps out:

  * the server card disappearing from the home screen, or losing its address field and
    clear button (the address is typed, so it must stay removable);
  * the ping dropping the status handshake or one of the parsed fields, which would show a
    server as offline on real hardware while the code still "looks" wired;
  * the Game Mode setting coming back on by default, which would change how the game is
    scheduled without the user asking for it.
"""
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"
res = root / "TurtleLauncher/src/main/res"
manifest = root / "TurtleLauncher/src/main/AndroidManifest.xml"

errors = []


def read(path: Path) -> str:
    return path.read_text()


def require(text: str, needle: str, what: str) -> None:
    if needle not in text:
        errors.append(f"missing {what}: {needle}")


# ── 1. the ping speaks the protocol ─────────────────────────────────────────
ping = read(main / "com/endiq/turtlelauncher/feature/serverinfo/MinecraftServerPing.java")
require(ping, "writeVarInt(handshake, 0x00)", "the handshake packet")
require(ping, "writeVarInt(handshake, 1)", "the status next-state")
require(ping, "writeVarInt(out, 0x00)", "the status request")
for field in ('"description"', '"version"', '"players"', '"sample"', '"modinfo"',
              '"enforcesSecureChat"'):
    require(ping, field, f"the parsed status field {field}")
require(ping, "socket.close()", "the socket closed on every path")

# ── 2. the card is on the home screen and can be cleared ────────────────────
home = read(res / "layout/fragment_launcher.xml")
require(home, 'android:id="@+id/server_info_card"', "the card in the home layout")
require(home, 'app:layout_constraintStart_toStartOf="parent"', "the card on the left")
require(home, 'app:layout_constraintTop_toTopOf="parent"', "the card at the top")
card = read(res / "layout/view_server_info_card.xml")
require(card, 'android:id="@+id/server_info_rows"', "the stacked address rows")
require(card, 'android:id="@+id/server_info_add"', "the + button adding a row")
row = read(res / "layout/view_server_info_row.xml")
for view in ("server_info_input", "server_info_refresh", "server_info_clear",
             "server_info_motd", "server_info_facts"):
    require(row, f'android:id="@+id/{view}"', f"the card part {view}")

card_code = read(main / "com/endiq/turtlelauncher/ui/subassembly/serverinfo/ServerInfoCard.kt")
require(card_code, "MinecraftServerPing.ping(", "the card asking the ping for a status")
require(card_code, "TaskExecutors.getDefault().execute", "the ping off the UI thread")
require(card_code, "TaskExecutors.runInUIThread", "the answer back on the UI thread")
require(card_code, "AllSettings.serverInfoAddress.put(", "the address saved")
require(card_code, "R.layout.view_server_info_row", "a row inflated inside the card")
require(card_code, "R.id.server_info_add", "the + button wired")
if "requireActivity" in card_code or "finish()" in card_code:
    errors.append("the card must not own an activity of its own")

# ── 3. Game Mode is declared and off by default ─────────────────────────────
ET.parse(res / "xml/game_mode_config.xml")
config = read(res / "xml/game_mode_config.xml")
require(config, 'supportsPerformanceGameMode="true"', "performance mode support")
require(config, 'supportsBatteryGameMode="true"', "battery mode support")
require(read(manifest), 'android:name="android.game_mode_config"', "the manifest meta-data")
require(read(manifest), 'android:appCategory="game"', "the game category")

settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
require(settings, 'BooleanSettingUnit("gameModeApi", false)', "the Game Mode switch, off by default")
require(settings, 'StringSettingUnit("serverInfoAddress", "")', "the saved server address")

optimization = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/OptimizationSettingsFragment.kt")
require(optimization, "AllSettings.gameModeApi", "the switch bound in Optimization Settings")
require(read(res / "layout/settings_fragment_optimization.xml"), 'android:id="@+id/gameModeApi"',
        "the switch row on the Optimization page")
require(read(main / "com/endiq/turtlelauncher/launch/GameScheduling.kt"),
        "GameManager.GAME_MODE_BATTERY", "the mode read back at launch")

# ── 4. the translated keys exist in English too ─────────────────────────────
english = read(res / "values/strings.xml")
for key in ("server_info_hint", "server_info_offline", "server_info_facts", "server_info_add",
            "setting_game_mode_title", "setting_game_mode_desc"):
    require(english, f'name="{key}"', f"the English string {key}")

if errors:
    print("Server card / Game Mode check failed:")
    for error in errors:
        print(f"  - {error}")
    raise SystemExit(1)

print("Server card and Game Mode API are wired through the home screen and Optimization Settings.")
