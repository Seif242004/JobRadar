import json, re, urllib.request, urllib.error, urllib.robotparser, sys
sys.path.insert(0, '.github/scripts')
UA = "JobRadar-source-check/1.0 (+https://github.com/Seif242004/JobRadar)"
def req(url, data=None, ctype=None):
    h = {"User-Agent": UA, "Accept": "application/json, text/xml, */*"}
    if ctype: h["Content-Type"] = ctype
    r = urllib.request.Request(url, data=data, headers=h, method="POST" if data else "GET")
    try:
        with urllib.request.urlopen(r, timeout=30) as x: return x.status, x.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e: return e.code, e.read().decode("utf-8", "replace")[:200]
    except Exception as e: return 0, str(e)[:200]
def robots(url):
    m = re.match(r"(https://[^/]+)", url); s, b = req(m[1] + "/robots.txt")
    if s >= 500 or s == 0: return f"robots {s}"
    if s >= 400: return "robots none"
    p = urllib.robotparser.RobotFileParser(); p.parse(b.splitlines()); return "robots ok" if p.can_fetch("JobRadarBot", url) else "ROBOTS DISALLOW"

import time
print("== SITEMAPS")
for h in ["opportunities.vodafone.com", "careers.capgemini.com", "careers.ey.com"]:
    s, b = req(f"https://{h}/robots.txt"); print(h, "ROBOTS", b[:900].replace("\n", " / "))
    s, b = req(f"https://{h}/sitemap.xml")
    e = [x for x in re.findall(r"<url>(.*?)</url>", b, re.S) if re.search(r"/job/(Cairo|Giza|Egypt|Alexandria|New-Cairo|Smart|Maadi|6th|Nasr)|-EG|Egypt|Cairo", x)]
    print(h, s, len(e)); [print("   ", re.sub(r"\s+", " ", x)[:260]) for x in e]
    print("prefixes", sorted({m for m in re.findall(r"/job/([A-Za-z]+)-", b)})[:0])
    if e:
        u = re.search(r"<loc>(.*?)</loc>", e[0])[1]; time.sleep(3); s, p = req(u); print("PAGE", u, s, robots(u), len(p))
        print("LD", len(re.findall("application/ld.json", p)), "ITEMPROP", sorted(set(re.findall(r'itemprop="([^"]+)"', p))))
        for k in re.findall(r"<[^>]*itemprop=[^>]*>[^<]{0,200}", p)[:25]: print("   IP", re.sub(r"\s+", " ", k)[:320])
        i = p.find('class="jobdescription"'); print("DESC", i, re.sub(r"\s+", " ", p[i-300:i+1200]))
print("== ORACLE")
for n, base, site in [("oracle", "https://eeho.fa.us2.oraclecloud.com", "CX_45001")]:
    u = f"{base}/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList.secondaryLocations,flexFieldsFacet.values&finder=findReqs;siteNumber={site},facetsList=LOCATIONS%3BWORK_LOCATIONS%3BTITLES%3BCATEGORIES,limit=100,keyword=Egypt,sortBy=POSTING_DATES_DESC"
    s, b = req(u); print(n, s, robots(u), len(b))
    try:
        d = json.loads(b)["items"][0]; print("total", d["TotalJobsCount"], [k for k in d.keys()][:40])
        for j in d["requisitionList"]:
            if re.search("egypt|cairo", json.dumps(j), re.I): print("   ", j["Id"], j["Title"], "|", j["PrimaryLocation"], "|", [x.get("Name") for x in j.get("secondaryLocations", [])][:4], j["PostedDate"], j.get("WorkplaceType"))
        print(json.dumps(d["requisitionList"][0])[:1800]); print("LOC", [x for x in d.get("locationsFacet", []) if re.search("egypt|cairo", json.dumps(x), re.I)][:6])
        jid = d["requisitionList"][0]["Id"]; time.sleep(2)
        s, b = req(f"{base}/hcmRestApi/resources/latest/recruitingCEJobRequisitionDetails?expand=all&onlyData=true&finder=ById;Id=%22{jid}%22,siteNumber={site}"); print("DETAIL", s, b[:3000])
    except Exception as e: print("ERR", e, b[:300])
print("== WORKABLE BOARDS")
for t in ["dopay-8", "ssc-hr"]:
    s, b = req(f"https://apply.workable.com/api/v1/widget/accounts/{t}?details=false")
    try: [print("  ", t, j["title"], "|", j.get("city"), j.get("country"), j.get("published_on")) for j in json.loads(b)["jobs"][:60]]
    except Exception as e: print(t, s, b[:100])
print("== WORKDAY, ONE EVERY 9 S")
for t, wd, site in [("valeo","wd3","valeo_jobs"),("pwc","wd3","Global_Experienced_Careers"),("pwc","wd3","Global_Campus_Careers"),("nxp","wd3","careers"),("mastercard","wd1","CorporateCareers"),("philips","wd3","jobs-and-careers"),("equinix","wd1","External"),("honeywell","wd5","Honeywell_Careers"),("thales","wd3","Careers"),("slb","wd1","SLB"),("deliveryhero","wd3","DeliveryHero"),("mars","wd3","External"),("diebold","wd1","Careers"),("pfizer","wd1","PfizerCareers"),("astrazeneca","wd3","Careers"),("sanofi","wd3","SanofiCareers"),("hpe","wd5","Jobsathpe"),("cisco","wd5","Cisco_Careers"),("genesys","wd1","Genesys")]:
    time.sleep(9); u = f"https://{t}.{wd}.myworkdayjobs.com/wday/cxs/{t}/{site}/jobs"
    s, b = req(u, json.dumps({"appliedFacets": {}, "limit": 20, "offset": 0, "searchText": "Egypt"}).encode(), "application/json")
    try:
        d = json.loads(b); jobs = d["jobPostings"]; eg = [j for j in jobs if re.search(r"egypt|cairo|giza|alexandria", (j.get("locationsText") or "") + j.get("externalPath", ""), re.I)]
        print(t, site, s, "total", d["total"], "egypt", len(eg)); [print("     ", j["title"], "|", j.get("locationsText"), "|", j.get("postedOn")) for j in eg[:20]]
        if t == "valeo" and eg:
            time.sleep(3); s, p = req(f"https://{t}.{wd}.myworkdayjobs.com/wday/cxs/{t}/{site}{eg[0]['externalPath']}"); print("DETAIL", s, p[:1500])
    except Exception as e: print(t, site, s, b[:90].replace("\n", " "))
