#!/usr/bin/env python3
import json, re, time, html
from probe_careers import get
def show(b, pat, a=300, z=700, n=2):
    for m in list(re.finditer(pat, b))[:n]: print("   ~", re.sub(r"\s+", " ", b[max(0, m.start()-a):m.start()+z]))
def ld(b):
    for x in re.findall(r'<script[^>]*ld\+json[^>]*>(.*?)</script>', b, re.S):
        if "JobPosting" in x: return re.sub(r"\s+", " ", re.sub(r'"description"\s*:\s*"(?:[^"\\]|\\.)*"', lambda m: f'"description":<{len(m.group(0))}>', x))[:900]
def text(b): return re.sub(r"\s+", " ", html.unescape(re.sub(r"<(script|style)[^>]*>.*?</\1>|<[^>]+>", " ", b, flags=re.S)))
s, b, _ = get("https://careers.dxc.com/job-search-results/"); print("DXC", s); show(b, r"jobsapi", 1500, 1500, 2); show(b, r"companies(?:%2F|\\?/)", 200, 300, 3)
print("m-cloud robots", get("https://jobsapi-internal.m-cloud.io/robots.txt")[:2], get("https://jobsapi-google.m-cloud.io/robots.txt")[:2])
s, b, _ = get("https://careers.dxc.com/wp-json/"); print("wp-json", s, len(b))
s, b, _ = get("https://linkdevelopment.com/careers/opportunities/"); print("LINK", s, len(b), text(b)[:1500]); print(sorted(set(re.findall(r"/careers/opportunities/[a-z0-9-]+/?", b)))[:80])
s, b, _ = get("https://linkdevelopment.com/careers/opportunities/frontend-engineer-egypt/"); t = text(b); print("LINKJOB", s, t[:300], "...", t[2000:4200]); print(re.findall(r"<h1.*?</h1>", b, re.S)[:3], re.findall(r'"date(?:Published|Modified)":"[^"]+', b)[:3])
s, b, _ = get("https://careers.nagwa.com/en/289184919702/"); print("NAGWA", s, ld(b), text(b)[:1200]); print(re.findall(r"<h1.*?</h1>|<title.*?</title>", b, re.S)[:3])
s, b, _ = get("https://espace-for-software-development.talentlyft.com/jobs/internship-program-cjC8"); print("ESPACE", s, ld(b), text(b)[:1500]); print(re.findall(r"<h1.*?</h1>|<title.*?</title>", b, re.S)[:3])
s, b, _ = get("https://jobs.ericsson.com/careers/job/563121777597840-charging-support-engineer-smart-village-cairo-egypt?domain=ericsson.com"); print("ERICSSON", s, len(b), ld(b), re.findall(r"<title.*?</title>", b, re.S)[:2])
s, b, _ = get("https://www.blink22.com/careers/software-engineering-intern/"); print("BLINK", s, text(b)[600:3200]); print(re.findall(r"<h1.*?</h1>|<title.*?</title>", b, re.S)[:3])
s, b, _ = get("https://www.avidbeam.com/careers"); show(b, r'allJobs', 0, 3500, 1)
for q in ("&from=10", "&from=10&s=1"):
    s, b, _ = get("https://careers.abb/global/en/search-results?keywords=Egypt" + q); i = b.find('"eagerLoadRefineSearch":')
    try: d, _ = json.JSONDecoder().raw_decode(b[i + 24:]); print("ABB", q, d.get("totalHits"), [j["title"] for j in d["data"]["jobs"]])
    except Exception as e: print("ABB", q, s, e)
for host, site in [("fa-evmr-saasfaprod1.fa.ocs.oraclecloud.com", "CX_1"), ("ibqbjb.fa.ocs.oraclecloud.com", "CX_1"), ("ibqbjb.fa.ocs.oraclecloud.com", "Honeywell"), ("hdjq.fa.us2.oraclecloud.com", "CX_1"), ("fa-epwu-saasfaprod1.fa.ocs.oraclecloud.com", "CX_1"), ("fa-esco-saasfaprod1.fa.ocs.oraclecloud.com", "CX_1"), ("ejwl.fa.us2.oraclecloud.com", "CX")]:
    r = get(f"https://{host}/robots.txt"); time.sleep(1)
    s, b, _ = get(f"https://{host}/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber={site},keyword=Egypt,limit=50,sortBy=POSTING_DATES_DESC")
    try: it = json.loads(b)["items"][0]; L = it["requisitionList"]; print("ORACLE", host, site, "robots", r[0], it.get("TotalJobsCount")); [print("    ", j["Id"], j["Title"], "|", j["PrimaryLocation"], j.get("PrimaryLocationCountry")) for j in L[:40]]
    except Exception as e: print("ORACLE", host, site, "robots", r[0], r[1][:80], s, str(e)[:80])
for t in ("SAPITBusinessSysteme", "SAP", "Visa", "Nagarro1", "DeliveryHero", "ALTENEgypt", "Alten", "Expleo", "SGS", "AccorHotel", "NielsenIQ", "PublicisGroupe", "Devoteam", "Ubisoft2", "BoschGroup", "Sutherland", "Continental", "Experian"):
    s, b, _ = get(f"https://api.smartrecruiters.com/v1/companies/{t}/postings?country=eg&limit=50"); time.sleep(0.5)
    try: d = json.loads(b); print("SMART", t, d["totalFound"], [j["name"] for j in d["content"]][:12])
    except Exception as e: print("SMART", t, s)
s, b, _ = get("https://kpmg.com/eg/en/careers/job-search.html"); print("KPMG", s, text(b)[3000:4200]); show(b, r"https?://[a-z0-9.]*(?:taleo|oraclecloud|workday|smartrecruit|successfactors|icims|greenhouse)[^\"' ]*", 100, 200, 3)
for t in ("mozn-ai", "lucidya", "cequens"):
    s, b, _ = get(f"https://apply.workable.com/api/v1/widget/accounts/{t}?details=false")
    try: print("WORKABLE", t, [(j["title"], j.get("country")) for j in json.loads(b)["jobs"]])
    except Exception as e: print("WORKABLE", t, s)
s, b, _ = get("https://boards-api.greenhouse.io/v1/boards/jumia/jobs"); print("JUMIA", [(j["title"], j["location"]["name"]) for j in json.loads(b)["jobs"]])
