"""out/report.html -> out/report.pdf (A4) with Playwright's Chromium, and each page as out/pages/{n}.jpg for the email."""
import os
from playwright.sync_api import sync_playwright

out_dir = os.environ.get("OUT", os.path.join(os.path.dirname(os.path.abspath(__file__)), "out"))
pages_dir = os.path.join(out_dir, "pages")
os.makedirs(pages_dir, exist_ok=True)
for f in os.listdir(pages_dir):
    os.remove(os.path.join(pages_dir, f))
with sync_playwright() as pw:
    browser = pw.chromium.launch()
    page = browser.new_page(viewport={"width": 800, "height": 1200}, device_scale_factor=1.5)
    page.goto("file://" + os.path.join(out_dir, "report.html"))
    page.wait_for_load_state("networkidle")
    page.evaluate("document.fonts.ready")
    page.pdf(path=os.path.join(out_dir, "report.pdf"), format="A4", print_background=True, prefer_css_page_size=True)
    # A4 at 96 dpi is 794 px wide; 1.5x makes ~1190 px pictures, sharp at the email's 600 px on retina screens.
    for i, section in enumerate(page.query_selector_all("section.page"), 1):
        section.screenshot(path=os.path.join(pages_dir, f"{i}.jpg"), type="jpeg", quality=82)
    browser.close()
print(os.path.join(out_dir, "report.pdf"), len(os.listdir(pages_dir)), "pages")
