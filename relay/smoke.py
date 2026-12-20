from playwright.sync_api import sync_playwright
with sync_playwright() as p:
 b=p.chromium.launch()
 page=b.new_page()
 page.on("pageerror",lambda e: print(e))
 page.set_default_timeout(6000)
 page.goto('http://127.0.0.1:8080')
 for v in ['Create plan','Approve & test','Release policy','Brownfield','Create plan','Approve & test','Release policy','Shorten URL','Refresh clicks','Roll back','Ambiguous','Create plan']:
  page.get_by_text(v,exact=True).first.click()
 page.get_by_text('CLARIFY',exact=True).wait_for()
 print(page.locator('body').inner_text()[:350])
