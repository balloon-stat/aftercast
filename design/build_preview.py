#!/usr/bin/env python3
"""prototype.html/css/js からチャット表示用の preview.html を生成します。"""

from pathlib import Path
import re

BASE = Path(__file__).resolve().parent


def main() -> None:
    html = (BASE / "prototype.html").read_text(encoding="utf-8")
    css = (BASE / "prototype.css").read_text(encoding="utf-8")
    js = (BASE / "prototype.js").read_text(encoding="utf-8")

    body_match = re.search(r"<body>(.*)</body>", html, flags=re.DOTALL)
    if not body_match:
        raise SystemExit("prototype.html に body が見つかりません")

    body = body_match.group(1)
    body = body.replace('<script src="prototype.js"></script>', "")
    preview = f"<style>\n{css}\n</style>\n{body}\n<script>\n{js}\n</script>\n"
    (BASE / "preview.html").write_text(preview, encoding="utf-8")
    print(BASE / "preview.html")


if __name__ == "__main__":
    main()
