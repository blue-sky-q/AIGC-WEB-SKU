"""Optional mobile Web leg of the isolated WeChat workflow test."""
import sys
from playwright.sync_api import sync_playwright

port, room_id = sys.argv[1:]
with sync_playwright() as pw:
    browser = pw.chromium.launch(executable_path="/usr/bin/chromium", args=["--no-sandbox"])
    page = browser.new_page(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
    page.set_default_timeout(12000)
    page.add_init_script(f"localStorage.setItem('room', '{room_id}')")
    page.goto(f"http://127.0.0.1:{port}/")
    page.locator(".selection").wait_for()
    layers = page.locator(".layers button")
    assert layers.count() == 5
    assert layers.nth(2).get_attribute("aria-pressed") == "true"
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    layers.nth(3).tap()
    assert page.get_by_label("左右转向").get_attribute("max")=="180"
    assert page.get_by_label("左右转向").get_attribute("value")=="90" or "90°" in page.locator(".angleRow").inner_text()
    layers.first.tap()
    page.get_by_label("俯仰").fill("8")
    page.locator('[title="旋转 15°"]').tap()
    page.get_by_text("保存草稿", exact=True).tap()
    page.get_by_text("草稿已保存到当前房间").wait_for()
    browser.close()
