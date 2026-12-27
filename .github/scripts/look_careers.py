#!/usr/bin/env python3
"""Shows how a career page is built: robots.txt verdict, status, job links and structured data. One GET each."""
import json, re, sys, time, urllib.parse
from probe_careers import get, UA, EGYPT
import urllib.robotparser

LOOK = """
https://middleeastjobs.deloitte.com/careersME
https://careers.mastercard.com/us/en/cairo-egypt
https://careers.mastercard.com/us/en/search-results?keywords=Cairo
https://careers.hpe.com/us/en/search-results?keywords=Egypt
https://careers.cisco.com/global/en/search-results?keywords=Egypt
https://careers.gehealthcare.com/global/en/search-results?keywords=Egypt
https://careers.dxc.com/job-search/
https://careers.dxc.com/
https://careers.dxc.com/page-sitemap.xml
https://jobs.apple.com/en-us/search?location=egypt-EGY
https://www.ibm.com/careers/search?field_keyword_05[0]=Egypt
https://enterpriseplatform.dell.com/hcmUI/CandidateExperience/en/sites/careers
https://enterpriseplatform.dell.com/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber=careers,keyword=Cairo,limit=25
https://jobs.nokia.com/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber=CX_1,keyword=Cairo,limit=25
https://iacfgs.fa.ocs.oraclecloud.com/hcmRestApi/resources/latest/recruitingCEJobRequisitions?onlyData=true&expand=requisitionList&finder=findReqs;siteNumber=ExpleoJobs-EN,keyword=Cairo,limit=25
https://careers.expleo.com/en/
https://careers.oracle.com/en
https://careers.honeywell.com/en/sites/Honeywell
https://www.beltoneholding.com/en/careers
https://jobs.concentrix.com/
https://jobs.foundever.com/
https://espace-for-software-development.talentlyft.com/
https://instabug.bamboohr.com/careers/list
https://linkdevelopment.com/careers/opportunities/ai-specialist-egypt/
https://linkdevelopment.com/careers
https://www.gizasystems.com/careers
https://www.fawry.com/careers/
https://www.nagwa.com/en/ca/
https://silverkeytech.com/en/careers
https://www.blink22.com/careers
https://www.orange.eg/en/about/careers
https://www.breadfast.com/careers/
https://khazna.app/careers
https://www.cequens.com/careers
https://www.unifonic.com/en/careers
https://www.avidbeam.com/careers
https://www.banquemisr.com/en/careers
https://aaib.com/careers
https://efgholding.com/careers
https://aman.eg/en/careers/
https://careers.elsewedyelectric.com/
https://www.juhayna.com/careers
https://career.luxoft.com/jobs?country=Egypt
https://careers.techmahindra.com/
https://jobs.ericsson.com/careers/job/563121777109780-ai-architect-cairo-cairo-egypt?domain=ericsson.com
https://pwc.wd3.myworkdayjobs.com/Global_Campus_Careers/job/Cairo---ETIC/ETIC--Cloud-Engineering-Intern_685361WD
https://careers.ey.com/ey/job/Cairo-DevOps-Engineer-Senior-Consultant-Cairo/1391708333/
https://careers.synopsys.com/job/cairo/principal-ai-technical-product-manager-synopsys-icv/44408/97142010960
https://careers.loreal.com/en/job/cairo/e-commerce-winter-internship/3456/47998774592
https://careers.deliveryhero.com/job/account-manager-in-maadi-egypt-jid-12190
https://careers.bcg.com/global/en/job/57627/Forward-Deployed-AI-Engineer-Egypt-BCG-X
https://www.pgcareers.com/mea/en/job/R000154950/Process-Engineer-Manufacturing-Cairo-October-6th-Plants-0-to-3-years-of-experience
https://careers.unilever.com/en/location/egypt-jobs/34155/357994/2
https://jobs.sap.com/en/jobs/744000164520504/project-senior-consultant-cairo/
https://www.jobs.sutherlandglobal.com/egypt
https://jobs.jobvite.com/nagarro
https://api.smartrecruiters.com/v1/companies/Nagarro1/postings?country=eg&limit=50
https://api.smartrecruiters.com/v1/companies/Visa/postings?country=eg&limit=50
https://api.smartrecruiters.com/v1/companies/DeliveryHero/postings?country=eg&limit=50
https://boards-api.greenhouse.io/v1/boards/jumia/jobs
https://www.jumia.com.eg/careers
https://www.workable.com/api/accounts/mozn-ai?details=false
https://www.workable.com/api/accounts/lucidya?details=false
https://www.workable.com/api/accounts/cequens?details=false
https://valeo.wd3.myworkdayjobs.com/valeo_jobs/siteMap.xml
https://mastercard.wd1.myworkdayjobs.com/CorporateCareers/siteMap.xml
https://cisco.wd5.myworkdayjobs.com/Cisco_Careers/siteMap.xml
https://dell.wd1.myworkdayjobs.com/External/siteMap.xml
https://hpe.wd5.myworkdayjobs.com/Jobsathpe/siteMap.xml
https://cadence.wd1.myworkdayjobs.com/External_Careers/siteMap.xml
https://redhat.wd5.myworkdayjobs.com/jobs/siteMap.xml
https://kone.wd3.myworkdayjobs.com/Careers/siteMap.xml
https://lseg.wd3.myworkdayjobs.com/Careers/siteMap.xml
https://accenture.wd103.myworkdayjobs.com/AccentureCareers/siteMap.xml
https://kyndryl.wd5.myworkdayjobs.com/KyndrylProfessionalCareers/siteMap.xml
""".split()
rules = {}
for url in LOOK:
    p = urllib.parse.urlsplit(url); base = f"{p.scheme}://{p.netloc}"
    if base not in rules:
        s, body, _ = get(base + "/robots.txt")
        r = urllib.robotparser.RobotFileParser(); r.parse(body.splitlines() if s == 200 and "<html" not in body[:500].lower() else [])
        rules[base] = (s, r, body)
    s, r, robots = rules[base]
    print(f"\n#### {url}\n  robots {s} {'ok' if r.can_fetch(UA, url) else 'python says no'}")
    if s in (401, 403, 429, 503):
        continue
    dis = [l.strip() for l in robots.splitlines() if re.match(r"\s*(dis)?allow", l, re.I)]
    if len(dis) < 25 and len(robots) < 3000 and "<html" not in robots[:300].lower(): print("  rules:", " | ".join(dis)[:700])
    if not r.can_fetch(UA, url) and "ericsson" not in url: continue
    if "ericsson" in url: print("  not opened"); continue
    st, body, land = get(url); time.sleep(1)
    print(f"  {st} {len(body)//1024} kB {land if land != url else ''}")
    if st != 200: continue
    if body.lstrip()[:1] in "[{":
        eg = [m.start() for m in re.finditer(r"Cairo|Egypt", body)]
        print("  json:", re.sub(r"\s+", " ", body[:500])); print("  Egypt", len(eg), re.sub(r"\s+", " ", body[eg[0]-300:eg[0]+300]) if eg else "")
        continue
    ld = re.findall(r'<script[^>]*ld\+json[^>]*>(.*?)</script>', body, re.S)
    for x in ld:
        if "JobPosting" in x: print("  JobPosting:", re.sub(r"\s+", " ", re.sub(r'"description"\s*:\s*"(?:[^"\\]|\\.)*"', lambda m: f'"description":<{len(m.group(0))}>', x))[:700])
    if "<loc>" in body:
        locs = re.findall(r"<loc>\s*([^<\s]+)", body); eg = [l for l in locs if EGYPT.search(l.lower())]
        print("  locs", len(locs), "egypt", len(eg)); [print("    ", l[:180]) for l in (eg or locs)[:40]]; continue
    m = re.search(r'"totalHits"\s*:\s*(\d+)', body); print("  totalHits", m and m.group(1)) if m else None
    jobs = re.findall(r'\{[^{}]*?"jobSeqNo"[^{}]*?\}', body)
    if jobs: print("  phenom job:", jobs[0][:900])
    links = []
    for a in re.finditer(r'<a\b[^>]*href="([^"#]+)"[^>]*>(.*?)</a>', body, re.S):
        t = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", a.group(2))).strip()
        if re.search(r"job|career|vacan|opening|opportunit|position|detail", a.group(1), re.I): links.append(f"{a.group(1)[:140]} [{t[:60]}]")
    print("  links", len(links)); [print("    ", l) for l in list(dict.fromkeys(links))[:22]]
    eg = [m.start() for m in re.finditer(r"Cairo|Egypt", body)]
    print("  Egypt", len(eg)); [print("    ~", re.sub(r"\s+", " ", body[max(0, i-140):i+100])) for i in eg[:3]]
    for a in set(re.findall(r'https?://[^"\'\s<>]*(?:api|ajax|graphql|rest)[^"\'\s<>]*', body)): print("  api", a[:150]) if len(a) < 150 and re.search("job|career|recruit|vacan", a, re.I) else None
