"""myCloud-web 开发用静态服务器：带 no-cache 头，改完 CSS 刷新即生效。

用法（在仓库根目录执行）：
    python scripts/serve_nocache.py myCloud-web 5500

说明：
    python -m http.server 不会发送 Cache-Control/ETag，
    浏览器会按启发式缓存复用旧 CSS，导致“改了样式看不到变化”。
    这里统一加 no-store，保证每次刷新都拿到最新文件。
"""
import functools
import http.server
import os
import sys
import time
import urllib.parse

# 访问日志统一写到 <仓库>/logs/serve_access.log（logs/ 已在 .gitignore 中）
_REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOG_DIR = os.path.join(_REPO_ROOT, "logs")
try:
    os.makedirs(LOG_DIR, exist_ok=True)
except OSError:
    LOG_DIR = os.path.dirname(os.path.abspath(__file__))
LOG_PATH = os.path.join(LOG_DIR, "serve_access.log")
# 每次启动生成一个新版本号：页面地址会被重定向到 ?t=<stamp>，保证绕过浏览器旧缓存
STAMP = time.strftime("%Y%m%d%H%M%S")


class NoCacheHandler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
        self.send_header("Pragma", "no-cache")
        self.send_header("Expires", "0")
        super().end_headers()

    def log_message(self, fmt, *args):
        pass

    def log_request(self, code="-", size="-"):
        try:
            with open(LOG_PATH, "a", encoding="utf-8") as f:
                f.write("%s %-8s %s -> %s\n" % (time.strftime("%H:%M:%S"), code, self.path, size))
        except OSError:
            pass

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        query = urllib.parse.parse_qs(parsed.query)
        # 页面请求若没带版本参数，重定向到带版本号的地址：
        # 浏览器缓存按完整 URL 区分，这样每次导航都会重新拉取 HTML 与其中引用的 CSS
        if parsed.path.endswith("/"):
            # 根路径默认进首页（游客可浏览）；登录页是 index.html，从顶栏「登录」进入
            target = parsed.path + "home.html"
        else:
            target = parsed.path
        if target.endswith(".html") and "t" not in query:
            self.send_response(302)
            self.send_header("Location", target + "?t=" + STAMP)
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            return
        super().do_GET()


def main():
    directory = sys.argv[1] if len(sys.argv) > 1 else os.getcwd()
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 5500
    handler = functools.partial(NoCacheHandler, directory=directory)
    server = http.server.ThreadingHTTPServer(("0.0.0.0", port), handler)
    print("Serving %s on http://127.0.0.1:%d (no-cache)" % (directory, port), flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
