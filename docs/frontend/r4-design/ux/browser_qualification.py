"""Advisory offline UX qualification: no RM backend, no production data."""
import json
import os
import pathlib
import re
from playwright.sync_api import sync_playwright, expect

ROOT = "http://127.0.0.1:8090"
PREVIEW = ROOT + "/docs/frontend/r4-design/ux/prototype/index.html"
LAB = ROOT + "/docs/frontend/r4-design/ux/workflow-simulator/index.html"
WAREHOUSE = ROOT + "/docs/frontend/r4-design/ux/workflow-simulator/warehouse-lab.html"
registry = json.loads(pathlib.Path("docs/frontend/r4-design/ux/page-control-design-v3.json").read_text())
ids = [p["pageId"] for p in registry["pages"]]
assert len(ids) == len(set(ids)) == 223
report = {"sha": os.environ.get("GITHUB_SHA", "LOCAL_UNPINNED"), "checks": [], "scope": "OFFLINE_BROWSER_ONLY"}
def record(name):
    report["checks"].append(name)
    print("PASS", name, flush=True)

with sync_playwright() as p:
    options = {"headless": True}
    if os.environ.get("RM_CHROMIUM_EXECUTABLE"):
        options["executable_path"] = os.environ["RM_CHROMIUM_EXECUTABLE"]
    browser = p.chromium.launch(**options)
    try:
        for width, height in [(1440, 900), (390, 844)]:
            page = browser.new_page(viewport={"width": width, "height": height})
            errors, external = [], []
            page.on("pageerror", lambda e: errors.append(str(e)))
            page.on("request", lambda r: external.append(r.url) if not r.url.startswith(ROOT + "/") or "/api/v1/" in r.url else None)
            page.goto(PREVIEW)
            expect(page.locator("#nav a")).to_have_count(223)
            for pid in ids:
                page.evaluate("(id) => { location.hash = id; }", pid)
                expect(page.locator("#title")).to_have_text(re.compile("^" + re.escape(pid) + " ·"))
                assert page.locator("#controls input:not([disabled]), #controls select:not([disabled]), #commands button:not([disabled])").count() == 0, pid
                assert page.evaluate("document.documentElement.scrollWidth <= innerWidth + 2"), pid
            record(f"all 223 views at {width}px; no live controls and no page overflow")
            page.locator("#search").fill("SAL-P03")
            expect(page.locator("#nav a")).to_have_count(1)
            page.locator("#nav a").click()
            expect(page.locator("#title")).to_have_text(re.compile("^SAL-P03"))
            for theme in ["light", "dark", "taupe", "sage"]:
                page.locator("#theme").select_option(theme)
                expect(page.locator("html")).to_have_attribute("data-theme", theme)
            for state in ["loading", "empty", "forbidden", "conflict"]:
                page.locator("#state").select_option(state)
                expect(page.locator("#controls")).to_be_empty()
                expect(page.locator("#commands")).to_be_empty()
            page.locator("#state").select_option("normal")
            expect(page.locator("#controls")).not_to_be_empty()
            assert not errors and not external, (errors, external)
            record(f"search, themes, states, network isolation {width}px")
            page.close()
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors, external = [], []
        page.on("pageerror", lambda e: errors.append(str(e)))
        page.on("request", lambda r: external.append(r.url) if not r.url.startswith(ROOT + "/") or "/api/v1/" in r.url else None)
        page.goto(LAB)
        page.locator("#role").select_option("WAREHOUSE")
        page.locator("#lose").check()
        page.get_by_role("button", name="Отразить приход 10 единиц").click()
        expect(page.locator("#status")).to_contain_text("UNKNOWN_RESPONSE_READ_REQUIRED")
        expect(page.get_by_role("button", name="Отразить приход 10 единиц")).to_be_disabled()
        page.locator("#reread").click()
        page.locator("#replay").click()
        expect(page.locator("#status")).to_contain_text("EXACT_REPLAY_NO_EFFECT")
        expect(page.locator("#metrics .metric").first.locator("strong")).to_have_text("10")
        page.locator("#grant").uncheck()
        page.locator("#replay").click()
        expect(page.locator("#status")).to_contain_text("DENIED")
        expect(page.locator("#metrics .metric").first.locator("strong")).to_have_text("10")
        assert not errors and not external, (errors, external)
        record("mobile Workflow Lab loss/reread/replay/revoked grant")
        page.close()
        for width, height in [(1440, 900), (390, 844)]:
            page = browser.new_page(viewport={"width": width, "height": height})
            errors, external, bad = [], [], []
            page.on("pageerror", lambda e: errors.append(str(e)))
            page.on("request", lambda r: external.append(r.url) if not r.url.startswith(ROOT + "/") or "/api/v1/" in r.url else None)
            page.on("response", lambda r: bad.append(r.url) if r.status >= 400 and not r.url.endswith("favicon.ico") else None)
            page.goto(WAREHOUSE)
            balances = page.locator("#balances .metric")
            expect(balances).to_have_count(4)
            initial = balances.all_text_contents()
            expect(page.locator("#replay")).to_be_disabled()
            page.locator("#transfer").click()
            expect(page.locator("#status")).to_have_text("POSTED")
            expect(balances.nth(0)).to_contain_text("On hand 6 · Reserved 3 · Available 3")
            expect(balances.nth(2)).to_contain_text("On hand 8 · Reserved 2 · Available 6")
            posted = balances.all_text_contents()
            page.locator("#replay").click()
            expect(page.locator("#status")).to_have_text("REPLAY")
            assert balances.all_text_contents() == posted
            record(f"warehouse transfer and exact replay {width}px")
            for scope in ["scopeA", "scopeB"]:
                page.locator("#" + scope).uncheck()
                page.locator("#replay").click()
                expect(page.locator("#status")).to_have_text("DENIED")
                assert balances.all_text_contents() == posted
                page.locator("#" + scope).check()
            page.locator("#tenant").select_option("OTHER")
            page.locator("#replay").click()
            expect(page.locator("#status")).to_have_text("DENIED")
            assert balances.all_text_contents() == posted
            page.locator("#tenant").select_option("DEMO")
            record(f"warehouse revoked scopes and foreign tenant {width}px")
            page.locator("#reset").click()
            expect(page.locator("#status")).to_have_text("RESET")
            expect(page.locator("#replay")).to_be_disabled()
            expect(page.locator("#history")).to_be_empty()
            assert balances.all_text_contents() == initial
            page.locator("#qty").fill("8")
            expect(page.locator("#availability")).to_have_text("INSUFFICIENT_STOCK")
            page.locator("#transfer").click()
            expect(page.locator("#status")).to_have_text("INSUFFICIENT")
            assert balances.all_text_contents() == initial
            page.locator("#qty").fill("0")
            page.locator("#transfer").click()
            expect(page.locator("#status")).to_have_text("INVALID_QUANTITY")
            assert balances.all_text_contents() == initial
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth + 2")
            assert not errors and not external and not bad, (errors, external, bad)
            record(f"warehouse reset, reserve protection, no aggregation, bounds and isolation {width}px")
            page.close()
    finally:
        browser.close()
pathlib.Path("target/rm-ux-browser").mkdir(parents=True, exist_ok=True)
pathlib.Path("target/rm-ux-browser/evidence.json").write_text(json.dumps(report, indent=2))
