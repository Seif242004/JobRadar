#!/usr/bin/env python3
import re, urllib.request, time
from probe_careers import get
for wait in (0, 60, 120):
    time.sleep(wait)
    s, b, _ = get("https://pwc.wd3.myworkdayjobs.com/Global_Experienced_Careers/siteMap.xml")
    if s == 200: break
urls = [u for u in re.findall(r"<loc>([^<]+)</loc>", b) if "/job/Cairo" in u][:2]
print("PWC", s, urls)
class No(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a): return None
op = urllib.request.build_opener(No)
for u in urls:
    for accept in ("text/html,application/xhtml+xml,application/xml", "text/html"):
        time.sleep(8)
        try:
            r = op.open(urllib.request.Request(u, headers={"User-Agent": "JobRadar/1.0 (personal job search; respects robots.txt)", "Accept": accept}), timeout=30); body = r.read().decode("utf-8", "replace"); print("PWC", accept, r.status, len(body), "JobPosting" in body, body[:200].replace("\n", " ")); i = body.find("JobPosting"); print("PWCBODY", body[max(0, i-600):i+1500].replace("\n", " "))
        except urllib.error.HTTPError as e: print("PWC", accept, e.code, dict(e.headers), e.read()[:200])
