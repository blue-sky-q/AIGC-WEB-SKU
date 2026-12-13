"""Run against a DEMO instance with Spring's preview profile: python tests/preview.py PORT."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
import sys
from playwright.sync_api import sync_playwright

url = 'http://127.0.0.1:' + str(int(sys.argv[1])) + '/'

class Parent(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header('Content-Type', 'text/html')
        self.end_headers()
        self.wfile.write(f'<iframe width="1100" height="720" src="{url}"></iframe>'.encode())

with ThreadingHTTPServer(('127.0.0.1', 0), Parent) as parent, sync_playwright() as pw:
    Thread(target=parent.serve_forever, daemon=True).start()
    browser = pw.chromium.launch(executable_path='/usr/bin/chromium',args=['--no-sandbox'])
    page = browser.new_page()
    page.set_default_timeout(10000)
    errors = []
    page.on('response', lambda res: errors.append(res.status) if res.status >= 400 else None)
    page.goto(f'http://localhost:{parent.server_port}/')
    frame = page.frame_locator('iframe')
    frame.locator('.selection').wait_for()
    assert not errors, errors
    print('Embedded preview opened without failed requests')
    page = browser.new_page()
    page.add_init_script("Object.defineProperty(window,'localStorage',{get(){throw new Error('disabled')}})")
    requests = []
    def deny(route):
        requests.append(route.request.url)
        route.fulfill(status=401, json={'message':'no session'})
    page.route('**/api/v1/workspace', deny)
    page.goto(url)
    page.get_by_role('alert').wait_for()
    assert len(requests) == 1, requests
    page.unroute('**/api/v1/workspace')
    page.get_by_text('重新加载', exact=True).click()
    page.locator('.selection').wait_for()
    print('401 did not trigger automatic reload. Retry opened editor with local storage disabled')
    browser.close()
    parent.shutdown()
