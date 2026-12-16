#!/usr/bin/env python3
"""Guard the in-game keyboard: Telex trailing-w shapes, symbol page order, slash key.

Telex "moiw" and "nguoiw" used to come out as "moiư" / "nguoiư" because the trailing w
became a new ư instead of shaping the vowel before it. The 1/2 and 2/2 pages also missed
the number row and a few keys from the phone layout. This check reads the replace() chain
out of shapes() and runs it, so the rules are the ones the app ships.
"""
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "TurtleLauncher/src/main/java/com/endiq/turtlelauncher/ui/view/VirtualKeyboardView.kt"
layout = root / "TurtleLauncher/src/main/res/layout/view_virtual_keyboard.xml"
body = src.read_text()

chain = body.split("private fun shapes(source: String): String = source", 1)[1]
chain = chain.split("private fun applyTone", 1)[0]
pairs = re.findall(r'\.replace\("([^"]*)", "([^"]*)"\)', chain)
assert pairs, "shapes() has no replace() chain"


def shape(text: str) -> str:
    for old, new in pairs:
        text = text.replace(old, new)
    return text


assert shape("moiw") == "mơi", shape("moiw")
assert shape("nguoiw") == "ngươi", shape("nguoiw")
assert shape("uoiw") == "ươi", shape("uoiw")
assert shape("tuoiw") == "tươi", shape("tuoiw")
assert shape("moi") == "moi", shape("moi")
assert shape("mois") == "mois"  # the tone key is handled before shapes(), see telexWord
assert shape("ddoong") == "đông", shape("ddoong")

for token in (
    'keys("+×÷=/_<>[]")',
    'keys("!@#₫%^&*()")',
    'keys("°•○●□■♤♡◇♧")',
    'keys("☆▪¤《》¡¿")',
    '0x60.toChar()',
    'val numbers = "1234567890"',
):
    assert token in body, f"symbol page lost {token}"

layout_body = layout.read_text()
assert "@+id/vk_slash" in layout_body and 'android:text="/"' in layout_body, "missing slash key"
assert "binding.vkSlash.setOnClickListener" in body, "slash key is not wired"

print("Virtual keyboard OK: Telex shapes and symbol pages match the phone layout")
