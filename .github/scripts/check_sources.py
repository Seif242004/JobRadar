#!/usr/bin/env python3
"""
Live check of every seeded job source: one polite GET each, no retries past one, no evasion.

For each source it reports whether the endpoint answered, whether the answer still has the shape
the connector parses, and how many jobs it lists. Public boards (Wuzzuf, Bayt) are checked against
their robots.txt first and are only fetched when robots.txt allows the listing page. Writes a
Markdown table to $GITHUB_STEP_SUMMARY (when set) and the raw results to source-check.json.

Run: python3 .github/scripts/check_sources.py [--jsearch]
(--jsearch makes one real JSearch request with $JSEARCH_API_KEY to confirm the key works.)
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import urllib.robotparser

UA = "JobRadar-source-check/1.0 (+https://github.com/Seif242004/JobRadar)"
TIMEOUT = 30


def get(url, headers=None):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except Exception as e:  # network error: report, never retry with tricks
        return 0, str(e)


def count_json(path):
    """Builds a checker that parses JSON and counts the list at `path` (dot-separated; '' = root)."""

    def check(body):
        data = json.loads(body)
        for part in [p for p in path.split(".") if p]:
            data = data[part]
        if not isinstance(data, list):
            raise ValueError(f"expected a list at '{path}'")
        return len(data)

    return check


def count_greenhouse(body):
    return len(json.loads(body)["jobs"])


def count_links(pattern):
    rx = re.compile(pattern)

    def check(body):
        links = set(m.group(0) for m in rx.finditer(body))
        return len(links)

    return check


def robots_allows(url):
    base = re.match(r"^(https://[^/]+)", url).group(1)
    status, body = get(base + "/robots.txt")
    if status != 200:
        return status == 404, f"robots.txt answered {status}"
    rp = urllib.robotparser.RobotFileParser()
    rp.parse(body.splitlines())
    ok = rp.can_fetch(UA, url)
    return ok, "allowed by robots.txt" if ok else "disallowed by robots.txt"


CHALLENGE = ("cf-challenge", "captcha", "Just a moment...", "Access denied", "px-captcha")

SOURCES = [
    ("remotive:all", "https://remotive.com/api/remote-jobs?limit=20", count_json("jobs"), False),
    ("himalayas:egypt", "https://himalayas.app/jobs/api/search?country=Egypt&page=1", count_json("jobs"), False),
    ("workable:egypt", "https://jobs.workable.com/api/v1/jobs?location=Egypt", count_json("jobs"), False),
    ("workable:uae", "https://jobs.workable.com/api/v1/jobs?location=United%20Arab%20Emirates", count_json("jobs"), False),
    ("greenhouse:gitlab", "https://boards-api.greenhouse.io/v1/boards/gitlab/jobs", count_greenhouse, False),
    ("greenhouse:canonical", "https://boards-api.greenhouse.io/v1/boards/canonical/jobs", count_greenhouse, False),
    ("lever:bosta", "https://api.lever.co/v0/postings/Bosta?mode=json", count_json(""), False),
    ("ashby:thndr", "https://api.ashbyhq.com/posting-api/job-board/thndr", count_json("jobs"), False),
    ("workable-board:foodics", "https://apply.workable.com/api/v1/widget/accounts/foodics?details=true", count_json("jobs"), False),
    ("workable-board:moneyfellows", "https://apply.workable.com/api/v1/widget/accounts/moneyfellows?details=true", count_json("jobs"), False),
    ("greenhouse:careem", "https://boards-api.greenhouse.io/v1/boards/careem/jobs", count_greenhouse, False),
    ("greenhouse:tamara", "https://boards-api.greenhouse.io/v1/boards/tamara/jobs", count_greenhouse, False),
    ("workable-board:robusta", "https://apply.workable.com/api/v1/widget/accounts/robusta?details=true", count_json("jobs"), False),
    ("lever:sylndr", "https://api.lever.co/v0/postings/sylndr?mode=json", count_json(""), False),
    ("workable-board:finaira", "https://apply.workable.com/api/v1/widget/accounts/finaira?details=true", count_json("jobs"), False),
    ("workable-board:integrant", "https://apply.workable.com/api/v1/widget/accounts/integrant?details=true", count_json("jobs"), False),
    ("recruitee:synapseanalytics", "https://synapseanalytics.recruitee.com/api/offers/", count_json("offers"), False),
    ("recruitee:siwaresystems", "https://siwaresystems.recruitee.com/api/offers/", count_json("offers"), False),
    # Added 2026-12-19.
    ("workable-board:vezeeta", "https://apply.workable.com/api/v1/widget/accounts/vezeeta?details=true", count_json("jobs"), False),
    ("workable-board:flapkap", "https://apply.workable.com/api/v1/widget/accounts/flapkap?details=true", count_json("jobs"), False),
    ("workable-board:rubikal", "https://apply.workable.com/api/v1/widget/accounts/rubikal?details=true", count_json("jobs"), False),
    ("workable-board:tagaddod", "https://apply.workable.com/api/v1/widget/accounts/tagaddod?details=true", count_json("jobs"), False),
    ("workable-board:mondia-group", "https://apply.workable.com/api/v1/widget/accounts/mondia-group?details=true", count_json("jobs"), False),
    ("workable-board:valleysoft-1", "https://apply.workable.com/api/v1/widget/accounts/valleysoft-1?details=true", count_json("jobs"), False),
    ("workable-board:lamdax", "https://apply.workable.com/api/v1/widget/accounts/lamdax?details=true", count_json("jobs"), False),
    ("recruitee:elmenus", "https://elmenus.recruitee.com/api/offers/", count_json("offers"), False),
    ("lever:econstruct", "https://api.lever.co/v0/postings/econstruct?mode=json", count_json(""), False),
    ("greenhouse:interviewengineering", "https://boards-api.greenhouse.io/v1/boards/interviewengineering/jobs", count_greenhouse, False),
    ("workable-board:workmotion", "https://apply.workable.com/api/v1/widget/accounts/workmotion?details=true", count_json("jobs"), False),
    ("workable-board:atheer-act", "https://apply.workable.com/api/v1/widget/accounts/atheer-act?details=true", count_json("jobs"), False),
    ("lever:soum", "https://api.lever.co/v0/postings/soum?mode=json", count_json(""), False),
    ("smartrecruiters:valu", "https://api.smartrecruiters.com/v1/companies/valu1/postings", count_json("content"), False),
    ("greenhouse:ziina", "https://boards-api.eu.greenhouse.io/v1/boards/ziina/jobs", count_greenhouse, False),
    ("greenhouse:cobblestoneenergy4", "https://boards-api.greenhouse.io/v1/boards/cobblestoneenergy4/jobs", count_greenhouse, False),
    ("greenhouse:n26", "https://boards-api.greenhouse.io/v1/boards/n26/jobs", count_greenhouse, False),
    ("greenhouse:celonis", "https://boards-api.greenhouse.io/v1/boards/celonis/jobs", count_greenhouse, False),
    ("greenhouse:hellofresh", "https://boards-api.greenhouse.io/v1/boards/hellofresh/jobs", count_greenhouse, False),
    ("ashby:getyourguide", "https://api.ashbyhq.com/posting-api/job-board/getyourguide", count_json("jobs"), False),
    ("arbeitnow:germany-tech", "https://www.arbeitnow.com/api/job-board-api?page=1", count_json("data"), False),
    ("jobicy:remote-tech", "https://jobicy.com/api/jobs?count=20&geo=anywhere&industry=engineering", count_json("jobs"), False),
    ("remoteok:remote-tech", "https://remoteok.com/api", count_json(""), False),
    ("wuzzuf:egypt-tech", "https://wuzzuf.net/a/IT-Software-Development-Jobs-in-Egypt",
     count_links(r"https://wuzzuf\.net/jobs/p/[A-Za-z0-9]+-[^\"'?#\s<]*|/jobs/p/[A-Za-z0-9]+-[^\"'?#\s<]*"), True),
    ("bayt:egypt-uae-tech", "https://www.bayt.com/en/egypt/jobs/",
     count_links(r"/en/[a-z-]+/jobs/[a-z0-9-]+-\d+/"), True),
    ("wuzzuf:egypt-internships", "https://wuzzuf.net/a/Software-Developer-Internship-Jobs-in-Egypt",
     count_links(r"https://wuzzuf\.net/jobs/p/[A-Za-z0-9]+-[^\"'?#\s<]*|/jobs/p/[A-Za-z0-9]+-[^\"'?#\s<]*"), True),
]


# Company boards worth adding: Egypt, Gulf and student-friendly employers on public ATS APIs.
# `--candidates` tries each token on each ATS and lists the ones that answer with jobs.
CANDIDATES = [
    "instabug", "swvl", "vezeeta", "paymob", "breadfast", "halan", "valu", "rabbit", "elmenus",
    "careem", "talabat", "noon", "tabby", "tamara", "sary", "nana", "trella", "khazna", "milestone",
    "valeo", "siemens", "dell", "ibm", "microsoft", "deliveryhero", "zalando", "n26", "celonis",
    "personio", "trade-republic", "getyourguide", "hellofresh", "gitlab", "datadog", "cloudflare",
    "stripe", "figma", "anyvision", "robusta", "andela", "toptal", "brightskies", "sumerge",
    "econstruct", "soum", "talent3600", "bravo", "swypex", "mylo", "valu-egypt", "fawry", "raya",
    "dsquares", "andalusia", "trufla", "orange", "vodafone",
]
ATS = {
    "greenhouse": ("https://boards-api.greenhouse.io/v1/boards/{t}/jobs", count_greenhouse),
    "lever": ("https://api.lever.co/v0/postings/{t}?mode=json", count_json("")),
    "ashby": ("https://api.ashbyhq.com/posting-api/job-board/{t}", count_json("jobs")),
    "workable-board": ("https://apply.workable.com/api/v1/widget/accounts/{t}", count_json("jobs")),
    "recruitee": ("https://{t}.recruitee.com/api/offers/", count_json("offers")),
}
STUDENT = re.compile(r"\b(?:intern|internship|werkstudent|working student|graduate|trainee)\b", re.I)


def candidates():
    lines = ["| ATS | Token | Jobs | Student-type jobs |", "|---|---|---|---|"]
    for token in CANDIDATES:
        for ats, (pattern, check) in ATS.items():
            status, body = get(pattern.format(t=token))
            if status != 200:
                continue
            try:
                n = check(body)
            except Exception:
                continue
            if n:
                students = len(STUDENT.findall(body))
                lines.append(f"| {ats} | {token} | {n} | {students} |")
            time.sleep(0.5)
    table = "\n".join(lines)
    print(table)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write("## Candidate company boards\n\n" + table + "\n")
    return 0


def api_message(body, key):
    """The API's own one-line error ("message" field) for the run summary; never the rest of the body."""
    try:
        msg = str(json.loads(body).get("message", "")).replace(key, "***")
    except Exception:
        return ""
    msg = re.sub(r"\s+", " ", msg).strip()[:120]
    return f" ({msg})" if msg else ""


def check_jsearch(live):
    """JSearch costs one request of a 200-a-month free quota, so it is only called when asked."""
    row = {"source": "jsearch:* (Google for Jobs)", "jobs": None}
    key = os.environ.get("JSEARCH_API_KEY", "").strip()
    if not key:
        return {**row, "status": "info", "note": "not checked: no JSEARCH_API_KEY secret"}
    if not live:
        return {**row, "status": "info", "note": "key set; run with 'Test the JSearch key' to check it (uses 1 request)"}
    host = "jsearch.p.rapidapi.com"
    # /search was retired in late 2026 (404 "Endpoint '/search' does not exist"); /search-v2 has no page.
    url = f"https://{host}/search-v2?query=software%20engineer%20in%20Egypt&num_pages=1&country=eg&date_posted=month"
    status, body = get(url, {"X-RapidAPI-Key": key, "X-RapidAPI-Host": host})
    row["http"] = status
    why = api_message(body, key)
    if status in (401, 403):
        return {**row, "status": "down", "note": f"HTTP {status}: key rejected, or not subscribed to JSearch's Basic plan{why}"}
    if status == 429:
        return {**row, "status": "down", "note": f"HTTP 429: this month's free requests are used up{why}"}
    if status != 200:
        return {**row, "status": "down", "note": f"HTTP {status}{why}"}
    try:
        data = json.loads(body)["data"]
        n = len(data if isinstance(data, list) else data["jobs"])
    except Exception as e:
        return {**row, "status": "changed", "note": f"shape changed: {e}"}
    return {**row, "status": "ok" if n else "empty", "jobs": n, "note": "key works (used 1 request)"}


def main():
    if "--candidates" in sys.argv:
        return candidates()
    results = []
    for key, url, check, public_board in SOURCES:
        row = {"source": key, "url": url}
        if public_board:
            ok, why = robots_allows(url)
            row["robots"] = why
            if not ok:
                row.update(status="skipped", jobs=None, note=why)
                results.append(row)
                continue
        status, body = get(url)
        row["http"] = status
        if status != 200:
            # Status 0 is a network error (name lookup, TLS, timeout): its first words say which.
            why = f": {body[:80]}" if status == 0 else ""
            row.update(status="down", jobs=None, note=f"HTTP {status}{why}")
        elif public_board and any(m.lower() in body.lower() for m in CHALLENGE):
            row.update(status="blocked", jobs=None, note="human check or block page: the connector pauses")
        else:
            try:
                n = check(body)
                row.update(status="ok" if n > 0 else "empty", jobs=n, note="" if n else "no jobs listed right now")
            except Exception as e:
                row.update(status="changed", jobs=None, note=f"shape changed: {e}")
        results.append(row)
        time.sleep(2)  # be polite between hosts
    results.append(check_jsearch("--jsearch" in sys.argv))

    with open("source-check.json", "w") as f:
        json.dump(results, f, indent=2)
    lines = ["| Source | Result | Jobs | Note |", "|---|---|---|---|"]
    for r in results:
        lines.append(f"| {r['source']} | {r['status']} | {'' if r['jobs'] is None else r['jobs']} | {r.get('note', '')} |")
    table = "\n".join(lines)
    print(table)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a") as f:
            f.write("## Live source check\n\n" + table + "\n")
    # Fail only when an API source changed shape: that is a parser to fix. Down or blocked is data.
    return 1 if any(r["status"] == "changed" and not r["source"].startswith(("wuzzuf", "bayt")) for r in results) else 0


if __name__ == "__main__":
    sys.exit(main())
