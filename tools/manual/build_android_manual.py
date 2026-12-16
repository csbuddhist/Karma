#!/usr/bin/env python3
"""Builds the Chinese Android manual from docs/manual/android-zh/ into docs/manual/.

Writes a single self-contained HTML file (images inlined) and prints the same page to PDF
with headless Chrome. Usage: python3 tools/manual/build_android_manual.py [--chrome PATH]
"""

import argparse
import base64
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "docs/manual/android-zh"
OUTPUT = ROOT / "docs/manual/karma-android-manual-zh"
MAC_CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"


def inline_images(html: str) -> str:
    def embed(match: re.Match) -> str:
        data = base64.b64encode((SOURCE / match.group(1)).read_bytes()).decode("ascii")
        return f'src="data:image/webp;base64,{data}"'

    return re.sub(r'src="(images/[\w-]+\.webp)"', embed, html)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    default = shutil.which("google-chrome") or shutil.which("chromium") or MAC_CHROME
    parser.add_argument("--chrome", default=default)
    chrome = parser.parse_args().chrome

    html = OUTPUT.with_suffix(".html")
    html.write_text(inline_images((SOURCE / "manual.html").read_text("utf-8")), "utf-8")
    pdf = OUTPUT.with_suffix(".pdf")
    with tempfile.TemporaryDirectory() as profile:
        subprocess.run(
            [chrome, "--headless", "--disable-gpu", f"--user-data-dir={profile}", "--no-pdf-header-footer",
             "--generate-pdf-document-outline", f"--print-to-pdf={pdf}", html.as_uri()],
            check=True, capture_output=True, timeout=180,
        )
    for path in (html, pdf):
        print(f"{path.relative_to(ROOT)}: {path.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
