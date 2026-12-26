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
WD = [("valeo","wd3","valeo_jobs"),("pwc","wd3","Global_Campus_Careers"),("pwc","wd3","Global_Experienced_Careers"),("dell","wd1","External"),("hpe","wd5","Jobsathpe"),
 ("vodafone","wd3","Vodafone_Careers"),("nxp","wd3","careers"),("cisco","wd5","External"),("cisco","wd5","Cisco_Careers"),("mastercard","wd1","CorporateCareers"),("salesforce","wd12","External_Career_Site"),
 ("nvidia","wd5","NVIDIAExternalCareerSite"),("intel","wd1","External"),("philips","wd3","jobs-and-careers"),("pfizer","wd1","PfizerCareers"),("sanofi","wd3","SanofiCareers"),
 ("astrazeneca","wd3","Careers"),("equinix","wd1","External"),("globalfoundries","wd1","External"),("honeywell","wd5","Honeywell_Careers"),("thales","wd3","Careers"),("schneiderelectric","wd3","Global"),
 ("baker","wd5","BakerHughes"),("bakerhughes","wd5","BakerHughes"),("slb","wd1","SLB"),("maersk","wd3","Maersk_Careers"),("majidalfuttaim","wd3","MAF_External"),("alshaya","wd3","AlshayaCareers"),("talabat","wd3","talabat"),
 ("deliveryhero","wd3","DeliveryHero"),("careem","wd3","Careem"),("oliverwyman","wd3","OliverWyman"),("accenture","wd3","AccentureCareers"),("kellanova","wd1","KellanovaCareers"),("mars","wd3","External"),("genesys","wd1","Genesys"),("sprinklr","wd1","careers"),("crowdstrike","wd5","crowdstrikecareers"),("logitech","wd5","Logitech"),("motorolasolutions","wd5","Careers"),("ncr","wd1","ext_us"),("fis","wd5","SearchJobs"),("diebold","wd1","Careers")]
print("== WORKDAY")
for t, wd, site in WD:
    u = f"https://{t}.{wd}.myworkdayjobs.com/wday/cxs/{t}/{site}/jobs"
    s, b = req(u, json.dumps({"appliedFacets": {}, "limit": 20, "offset": 0, "searchText": "Egypt"}).encode(), "application/json")
    try:
        d = json.loads(b); jobs = d["jobPostings"]; eg = [j for j in jobs if re.search(r"egypt|cairo|giza|alexandria", (j.get("locationsText") or "") + j.get("externalPath", ""), re.I)]
        print(t, site, s, robots(u), "total", d["total"], "egypt on page", len(eg)); [print("     ", j["title"], "|", j.get("locationsText"), "|", j.get("postedOn"), "|", j["externalPath"]) for j in eg[:8]]
    except Exception as e: print(t, site, s, b[:90].replace("\n", " "))
print("== SUCCESSFACTORS SITES")
for h in ["opportunities.vodafone.com", "careers.capgemini.com", "jobs.orange.com", "careers.ey.com", "jobs.sap.com", "careers.eand.com", "careers.nokia.com", "careers.ericsson.com", "jobs.schaeffler.com", "careers.expleo.com", "careers.te.eg","careers.nbe.com.eg","careers.elsewedy.com","jobs.elsewedyelectric.com","careers.cib.com.eg","jobs.sodic.com"]:
    for path in ["/services/rss/job/?locale=en_US&keywords=(Egypt)", "/services/rss/job/?locale=en_GB&keywords=(Cairo)", "/googlefeed.xml", "/sitemap.xml"]:
        u = f"https://{h}{path}"; s, b = req(u); n = len(re.findall(r"<item>|<url>", b)); eg = len(re.findall(r"egypt|cairo", b, re.I))
        print(h, path, s, robots(u), "items", n, "egypt words", eg, "bytes", len(b))
        if "rss" in path and n: [print("     ", x) for x in re.findall(r"<title>(.*?)</title>", b, re.S)[:9]]; 
        if path.startswith("/services") and n: print(b[:2500].replace("\n", " ")); 
        if s == 0: break
print("== OTHERS")
for n, u in [("microsoft", "https://apply.careers.microsoft.com/api/pcsx/search?domain=microsoft.com&query=&location=Egypt&start=0"), ("microsoft-old", "https://gcsservices.careers.microsoft.com/search/api/v1/search?lc=Egypt&l=en_us&pg=1&pgSz=20&o=Recent&flt=true"),
  ("oracle", "https://eeho.fa.us2.oraclecloud.com/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList.secondaryLocations&finder=findReqs;siteNumber=CX_45001,limit=25,keyword=Egypt,sortBy=POSTING_DATES_DESC"),
  ("ibm", "https://careers.ibm.com/careers/JobSearch?listFilterMode=1&jobRecordsPerPage=20&location=Egypt"), ("siemens-rss", "https://jobs.siemens.com/en_US/externaljobs/SearchJobs/?42414=%5B812104%5D&listFilterMode=1&folderRecordsPerPage=20"),
  ("global.vc", "https://jobs.global.vc/robots.txt"), ("rivora odoo", "https://rivoralabs.odoo.com/jobs"), ("smartrecruiters valeo", "https://api.smartrecruiters.com/v1/companies/Valeo/postings?country=eg"),("sr dh","https://api.smartrecruiters.com/v1/companies/DeliveryHero/postings?country=eg"),("sr talabat","https://api.smartrecruiters.com/v1/companies/Talabat/postings?country=eg"),("sr visa","https://api.smartrecruiters.com/v1/companies/Visa/postings?country=eg"),("sr ey","https://api.smartrecruiters.com/v1/companies/EYGlobalServices/postings?country=eg"),
  ("wk dopay","https://apply.workable.com/api/v1/widget/accounts/dopay-8?details=false"),("wk ssc","https://apply.workable.com/api/v1/widget/accounts/ssc-hr?details=false"),("wk almentor","https://apply.workable.com/api/v1/widget/accounts/almentor?details=false")]:
    s, b = req(u); print(n, s, robots(u), len(b), "egypt", len(re.findall(r"egypt|cairo", b, re.I)), b[:300].replace("\n", " "))
