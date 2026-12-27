#!/usr/bin/env python3
"""Second look: which tech jobs in Egypt each career site lists, and how its pages carry the job. One GET each."""
import json, re, sys, time, html, urllib.parse, urllib.robotparser
from probe_careers import get, UA
rules = {}
def ok(url):
    p = urllib.parse.urlsplit(url); base = f"{p.scheme}://{p.netloc}"
    if base not in rules:
        s, b, _ = get(base + "/robots.txt"); r = urllib.robotparser.RobotFileParser()
        r.parse([re.sub(r"\$$", "$", l) for l in b.splitlines()] if s == 200 and "<html" not in b[:500].lower() else [])
        rules[base] = (s, r)
        if s in (403, 429, 503, 401): print("  robots", s, base)
    return rules[base][0] not in (0, 401, 403, 429, 503) and rules[base][1].can_fetch(UA, url)
def page(url):
    if not ok(url): print("  not allowed or refused", url); return 0, "", url
    time.sleep(0.7); return get(url)
def ld(body):
    for x in re.findall(r'<script[^>]*ld\+json[^>]*>(.*?)</script>', body, re.S):
        if "JobPosting" in x: return re.sub(r"\s+", " ", re.sub(r'"description"\s*:\s*"(?:[^"\\]|\\.)*"', lambda m: f'"description":<{len(m.group(0))}>', x))[:420]
    return None
SENIOR = re.compile(r"\b(senior|sr|lead|leader|head|manager|director|principal|architect|sme|expert|vp|partner)\b", re.I)
TECH = re.compile(r"software|developer|engineer|devops|data|\bai\b|machine-learning|cloud|security|java|python|angular|technical|\bit\b|intern|trainee|graduate|student|digital|analyst|automation|network|qa|test", re.I)
PLACE = re.compile(r"cairo|egypt|giza|alexandria(?!-(?:va|la|louisiana|virginia|in-corp))|maadi|smart-village", re.I)

print("==== PHENOM")
PH = """careers.mastercard.com/us/en careers.hpe.com/us/en careers.cisco.com/global/en careers.gehealthcare.com/global/en careers.bcg.com/global/en
www.pgcareers.com/mea/en careers.abb/global/en careers.thalesgroup.com/global/en careers.dhl.com/global/en careers.roche.com/global/en jobs.gsk.com/gb/en
jobs.msd.com/gb/en careers.merckgroup.com/global/en careers.bakerhughes.com/global/en join.pmicareers.com/gb/en careers.mars.com/mea/en careers.se.com/global/en careers.honeywell.com/us/en""".split()
first = 0
for h in PH:
    s, b, _ = page(f"https://{h}/search-results?keywords=Egypt")
    i = b.find('"eagerLoadRefineSearch":')
    if s != 200 or i < 0: print("##", h, s, "no job data"); continue
    try: d, _ = json.JSONDecoder().raw_decode(b[i + len('"eagerLoadRefineSearch":'):])
    except Exception as e: print("##", h, "parse", e); continue
    jobs = ((d.get("data") or {}).get("jobs")) or []
    print("##", h, "total", d.get("totalHits"), "given", len(jobs))
    for j in jobs: print("   ", j.get("title"), "|", j.get("country"), "|", j.get("city"), "|", j.get("jobId"), j.get("jobSeqNo"), j.get("postedDate"))
    if jobs and first < 6:
        first += 1
        if first == 1: print("   KEYS", json.dumps({k: (v if len(str(v)) < 160 else str(v)[:160]) for k, v in jobs[0].items()})[:2500])
        for k in ("jobSeqNo", "jobId"):
            s2, b2, land = page(f"https://{h}/job/{jobs[0].get(k)}"); print("   job page by", k, s2, land[:130], ld(b2))

print("==== ORACLE")
for host, site in [("iacfgs.fa.ocs.oraclecloud.com", "Expleo"), ("iacfgs.fa.ocs.oraclecloud.com", "CX_1"), ("enterpriseplatform.dell.com", "careers"), ("jobs.nokia.com", "CX_1"), ("careers.honeywell.com", "Honeywell"), ("careers.oracle.com", "jobsearch"), ("eeho.fa.us2.oraclecloud.com", "CX_45001")]:
    for kw in ("Egypt",):
        s, b, land = page(f"https://{host}/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber={site},keyword={kw},limit=50,sortBy=POSTING_DATES_DESC")
        try: it = json.loads(b)["items"][0]
        except Exception as e: print("##", host, site, s, land[:90], str(e)[:80]); 
        else:
            L = it.get("requisitionList") or []
            print("##", host, site, "total", it.get("TotalJobsCount"), "given", len(L))
            for j in L[:30]: print("   ", j.get("Id"), j.get("Title"), "|", j.get("PrimaryLocation"), "|", j.get("PostedDate"))
            if L:
                print("   KEYS", json.dumps(L[0])[:900])
                s, b, _ = page(f'https://{host}/hcmRestApi/resources/latest/recruitingCEJobRequisitionDetails?expand=all&onlyData=true&finder=ById;Id=%22{L[0]["Id"]}%22,siteNumber={site}')
                print("   DETAIL", s, re.sub(r"\s+", " ", b)[:1800])
for h in ("https://jobs.nokia.com/en/sites/CX_1", "https://careers.honeywell.com/en/sites/Honeywell", "https://careers.oracle.com/en/sites/jobsearch", "https://www.beltoneholding.com/en/careers", "https://orascom.com/careers/"):
    s, b, _ = page(h); print("   base", h, s, set(re.findall(r"https?://[a-z0-9.-]+oraclecloud\.com[^\"'\s<>\\]*", b)), re.findall(r'(?:siteNumber|site-number|apiBaseUrl|siteCode)["\']?\s*[:=]\s*["\']([^"\']+)', b)[:6])

print("==== SITEMAPS")
MAPS = """EY|https://careers.ey.com/sitemap.xml
Atos|https://jobs.atos.net/sitemap.xml
Aramex|https://careers.aramex.com/sitemap.xml
CMA CGM|https://jobs.cmacgm-group.com/sitemap.xml
Standard Chartered|https://jobs.standardchartered.com/sitemap.xml
Foundever|https://jobs.foundever.com/sitemap.xml
Boehringer|https://jobs.boehringer-ingelheim.com/sitemap.xml
Alstom|https://jobsearch.alstom.com/sitemap.xml
Schindler|https://job.schindler.com/sitemap.xml
JTI|https://jobs.jti.com/sitemap.xml
Ericsson|https://jobs.ericsson.com/careers/sitemap.xml?domain=ericsson.com
Synopsys|https://careers.synopsys.com/sitemap.xml
Citi|https://jobs.citi.com/sitemap.xml
Sanofi|https://jobs.sanofi.com/sitemap.xml
AstraZeneca|https://careers.astrazeneca.com/sitemap.xml
LOreal|https://careers.loreal.com/sitemap.xml
Halliburton|https://careers.halliburton.com/sitemap.xml
Unilever|https://careers.unilever.com/sitemap.xml
TTEC|https://www.ttecjobs.com/sitemap.xml
Sutherland|https://www.jobs.sutherlandglobal.com/sitemap.xml
Delivery Hero|https://careers.deliveryhero.com/sitemap.xml
SAP|https://jobs.sap.com/sitemap.xml
JnJ|https://www.careers.jnj.com/sitemap.xml
Cognizant|https://careers.cognizant.com/sitemap.xml
Link Development|https://linkdevelopment.com/sitemap_index.xml
Blink22|https://www.blink22.com/sitemap.xml
AvidBeam|https://www.avidbeam.com/sitemap.xml
Luxoft|https://career.luxoft.com/sitemap.xml
PwC campus|https://pwc.wd3.myworkdayjobs.com/Global_Campus_Careers/siteMap.xml
PwC experienced|https://pwc.wd3.myworkdayjobs.com/Global_Experienced_Careers/siteMap.xml
Cisco|https://cisco.wd5.myworkdayjobs.com/Cisco_Careers/siteMap.xml
Nagwa|https://careers.nagwa.com/sitemap.xml
SilverKey|https://careers.silverkeytech.com/sitemap.xml
Juhayna|https://jobs.juhayna.com/sitemap.xml
Pulse|https://www.pulse-careers.com/sitemap.xml
Espace|https://espace-for-software-development.talentlyft.com/sitemap.xml""".splitlines()
for line in MAPS:
    name, u = line.split("|"); s0, rb, _ = get("{0.scheme}://{0.netloc}/robots.txt".format(urllib.parse.urlsplit(u)))
    listed = re.findall(r"(?im)^\s*sitemap:\s*(\S+)", rb) if s0 == 200 else []
    q = ([u] if ("siteMap" in u or not listed) else listed)[:3]; urls = {}; n = 0
    while q and n < 7:
        m = q.pop(0); n += 1; s, b, _ = get(m); time.sleep(0.5)
        if s != 200: print("  ", name, m[:100], s); continue
        locs = [html.unescape(x) for x in re.findall(r"<loc>\s*(?:<!\[CDATA\[)?\s*([^<\]\s]+)", b)]
        if "<sitemapindex" in b[:4000]: q = sorted(locs, key=lambda x: not re.search(r"job|vacan|career|opportun", x, re.I)) + q
        else: urls.update(dict.fromkeys(locs))
    eg = [x for x in urls if PLACE.search(x) and re.search("job|career|opportun|vacan", x, re.I)]
    fit = [x for x in eg if TECH.search(re.sub(r"[-_/%]", " ", x.split("/job")[-1])) and not SENIOR.search(re.sub(r"[-_/%]", " ", x))]
    print(f"## {name} maps {n} urls {len(urls)} egypt {len(eg)} tech-below-senior {len(fit)} | from {(listed or [u])[0]}")
    for x in (fit or eg)[:14]: print("    ", urllib.parse.unquote(x)[:190])
    if not eg:
        for x in [x for x in urls if re.search("job|career|vacan|opening", x, re.I)][:5]: print("     e.g.", x[:150])
    one = (fit or eg)[:1]
    if one and name not in ("Capgemini",):
        s, b, land = page(one[0]); t = re.sub(r"<(script|style)[^>]*>.*?</\1>|<[^>]+>", " ", b, flags=re.S)
        print("     PAGE", s, len(b) // 1024, "kB text", len(re.sub(r"\s+", " ", t)), "ld:", ld(b), "| itemprop:", len(re.findall("itemprop=", b)))

print("==== PAGES")
for u in """https://middleeastjobs.deloitte.com/careersME/PipelineDetail/Egypt-Manager-Audit-Assurance-Office-Management-Egypt/265644
https://middleeastjobs.deloitte.com/careersME/SearchJobs/Egypt?pipelineRecordsPerPage=50
https://career.luxoft.com/jobs/junior-validation-test-engineer-27605
https://www.blink22.com/careers/software-engineering-intern/
https://www.avidbeam.com/careers
https://careers.nagwa.com/
https://careers.silverkeytech.com/careers
https://www.pulse-careers.com/
https://www.fawry.com/jobs/
https://jobs.juhayna.com/
https://aa010.taleo.net/careersection/swd_external/jobsearch.ftl?lang=en&portal=8116760768
https://group.jumia.com/careers?location=egypt
https://jobsapi-internal.m-cloud.io/api/job/search
https://kpmg.com/eg/en/careers.html
https://jobs.apple.com/en-us/search?location=egypt-EGY
https://www.breadfast.com/careers/
https://aaib.com/careers
https://espace-for-software-development.talentlyft.com/""".split():
    s, b, land = page(u); t = re.sub(r"\s+", " ", html.unescape(re.sub(r"<(script|style)[^>]*>.*?</\1>|<[^>]+>", " ", b, flags=re.S)))
    print("##", u, s, len(b) // 1024, "kB", land[:120] if land != u else "", "ld:", ld(b))
    k = max(0, t.lower().find("result")) if "apple" in u else 0
    print("   TEXT", t[k:k + 700])
    L = [f"{a[:130]} [{re.sub(r'<[^>]+>|\s+', ' ', x).strip()[:60]}]" for a, x in re.findall(r'<a\b[^>]*href="([^"#]+)"[^>]*>(.*?)</a>', b, re.S) if re.search(r"job|career|vacan|opening|opportunit|position|detail", a, re.I)]
    for x in list(dict.fromkeys(L))[:16]: print("     ", re.sub(r"\s+", " ", x))
