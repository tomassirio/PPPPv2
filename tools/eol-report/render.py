"""out/report.html -> out/report.pdf (A4) with Playwright's Chromium."""
import os
from playwright.sync_api import sync_playwright

out_dir = os.environ.get("OUT", os.path.join(os.path.dirname(os.path.abspath(__file__)), "out"))
with sync_playwright() as pw:
    browser = pw.chromium.launch()
    page = browser.new_page()
    page.goto("file://" + os.path.join(out_dir, "report.html"))
    page.wait_for_load_state("networkidle")
    page.evaluate("document.fonts.ready")
    page.pdf(path=os.path.join(out_dir, "report.pdf"), format="A4", print_background=True, prefer_css_page_size=True)
    browser.close()
print(os.path.join(out_dir, "report.pdf"))
