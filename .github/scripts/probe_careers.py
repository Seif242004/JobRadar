#!/usr/bin/env python3
"""
Looks at employers' own career sites for ones JobRadar may and can read: robots.txt first, then the
site's own sitemap, a handful of requests per site and no second try after a refusal.

For each site it prints what robots.txt says, how many job addresses the sitemap lists, how many of them
name a place in Egypt, and which hiring system the site runs on.

Run: python3 .github/scripts/probe_careers.py [name-filter]
"""
import concurrent.futures
import gzip
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import urllib.robotparser

UA = "JobRadar-source-check/1.0 (+https://github.com/Seif242004/JobRadar)"
EGYPT = re.compile(r"cairo|egypt|giza|alexandria|smart-village|[/_-]EG[/_-]")
JOB = re.compile(r"/(?:jobs?|job-vi|vacanc|position|requisition|career|opening|pipelinedetail|jobdetail|details?)[/-]", re.I)
SYSTEMS = {
    "workday": r"([a-z0-9-]+\.wd\d+\.myworkdayjobs\.com/[A-Za-z0-9_/-]+)", "smartrecruiters": r"((?:careers|jobs)\.smartrecruiters\.com/[A-Za-z0-9]+)",
    "greenhouse": r"((?:boards|job-boards)(?:\.eu)?\.greenhouse\.io/[a-z0-9]+)", "lever": r"(jobs(?:\.eu)?\.lever\.co/[A-Za-z0-9.-]+)",
    "ashby": r"(jobs\.ashbyhq\.com/[A-Za-z0-9.%-]+)", "workable": r"(apply\.workable\.com/[a-z0-9-]+|[a-z0-9-]+\.workable\.com)",
    "oracle": r"([a-z0-9.-]+\.oraclecloud\.com/hcmUI/CandidateExperience/[a-z]+/sites/[A-Za-z0-9_-]+)", "icims": r"([a-z0-9-]+\.icims\.com)",
    "recruitee": r"([a-z0-9-]+\.recruitee\.com)", "bamboohr": r"([a-z0-9-]+\.bamboohr\.com)", "zoho": r"([a-z0-9-]+\.zohorecruit\.(?:com|eu))",
    "breezy": r"([a-z0-9-]+\.breezy\.hr)", "teamtailor": r"([a-z0-9-]+\.teamtailor\.com)", "taleo": r"([a-z0-9-]+\.taleo\.net)",
    "avature": r"([a-z0-9-]+\.avature\.net)", "successfactors": r"(rmkcdn\.successfactors|jobs2web|career\d*\.successfactors\.[a-z]+)",
    "phenom": r"(cdn\.phenompeople\.com|phApp\.ddo)", "radancy": r"(tbcdn\.talentbrew\.com|tmp\.com)", "eightfold": r"([a-z0-9-]+\.eightfold\.ai)",
    "jazzhr": r"([a-z0-9-]+\.applytojob\.com)", "wuzzuf": r"(wuzzuf\.net/jobs/careers/[A-Za-z0-9-]+)", "careers-page": r"(careers-page\.com/[a-z0-9-]+)",
    "jobylon": r"(jobylon\.com)", "ismartrecruit": r"(ismartrecruit\.com)", "manatal": r"(careers-page\.com)", "pinpoint": r"([a-z0-9-]+\.pinpointhq\.com)",
}

# name|address of the career site. Employers named by the owner first, then those with engineering or
# graduate jobs in Egypt, then the large Egyptian ones.
SITES = """
Deloitte ME|https://middleeastjobs.deloitte.com/careersME
PwC|https://www.pwc.com/m1/en/careers.html
PwC Workday|https://pwc.wd3.myworkdayjobs.com/Global_Experienced_Careers
Capgemini|https://careers.capgemini.com/
DXC|https://careers.dxc.com/
Microsoft|https://careers.microsoft.com/
Microsoft apply|https://apply.careers.microsoft.com/careers
Apple|https://jobs.apple.com/en-us/search?location=egypt-EGY
Siemens|https://jobs.siemens.com/careers
IBM|https://careers.ibm.com/careers
IBM www|https://www.ibm.com/careers/search
Mastercard|https://careers.mastercard.com/us/en
Mastercard Workday|https://mastercard.wd1.myworkdayjobs.com/CorporateCareers
KPMG|https://careers.kpmg.com/
KPMG Egypt|https://kpmg.com/eg/en/home/careers.html
EY|https://careers.ey.com/
Accenture|https://www.accenture.com/us-en/careers
Visa|https://corporate.visa.com/en/jobs/
Dell|https://jobs.dell.com/en
HPE|https://careers.hpe.com/us/en
HP|https://apply.hp.com/careers
Cisco|https://careers.cisco.com/global/en
Oracle|https://careers.oracle.com/en
SAP|https://jobs.sap.com/
Google|https://www.google.com/about/careers/applications/
Intel|https://intel.wd1.myworkdayjobs.com/External
Nokia|https://jobs.nokia.com/
Ericsson|https://jobs.ericsson.com/careers
Huawei|https://career.huawei.com/
Schneider Electric|https://careers.se.com/
ABB|https://careers.abb/global/en
Honeywell|https://careers.honeywell.com/
GE Vernova|https://careers.gevernova.com/
GE HealthCare|https://careers.gehealthcare.com/global/en
Valeo|https://valeo.wd3.myworkdayjobs.com/valeo_jobs
Bosch|https://jobs.bosch.com/en
Continental|https://jobs.continental.com/en
Orange Business|https://careers.orange-business.com/
Orange Jobs|https://orange.jobs/en
Orange Egypt|https://www.orange.eg/en/about/careers
Atos|https://jobs.atos.net/
Eviden|https://jobs.eviden.com/
Expleo|https://careers.expleo.com/
Alten|https://careers.smartrecruiters.com/ALTENEgypt
Luxoft|https://career.luxoft.com/
EPAM|https://careers.epam.com/
GlobalLogic|https://www.globallogic.com/careers/
Nagarro|https://www.nagarro.com/en/careers
Wipro|https://careers.wipro.com/
TCS|https://www.tcs.com/careers
Infosys|https://career.infosys.com/
Cognizant|https://careers.cognizant.com/global-en
Tech Mahindra|https://careers.techmahindra.com/
Sopra HR|https://careers.soprasteria.com/
Teleperformance|https://careers.teleperformance.com/
Teleperformance jobs|https://jobs.teleperformance.com/
Concentrix|https://jobs.concentrix.com/
Foundever|https://jobs.foundever.com/
TTEC|https://www.ttecjobs.com/en
Sutherland|https://jobs.sutherlandglobal.com/
Konecta|https://jobs.konecta.com/
Unilever|https://careers.unilever.com/en
P&G|https://www.pgcareers.com/global/en
Nestle|https://jobs.nestle.com/
PepsiCo|https://www.pepsicojobs.com/main
Coca-Cola HBC|https://careers.coca-colahellenic.com/
Mondelez|https://www.mondelezinternational.com/careers/
Mars|https://careers.mars.com/global/en
Henkel|https://www.henkel.com/careers
Loreal|https://careers.loreal.com/en_US/jobs
Danone|https://careers.danone.com/
Philip Morris|https://join.pmicareers.com/
BAT|https://careers.bat.com/en
JTI|https://jobs.jti.com/
Pfizer|https://pfizer.wd1.myworkdayjobs.com/PfizerCareers
Novartis|https://www.novartis.com/careers
Sanofi|https://jobs.sanofi.com/en
AstraZeneca|https://careers.astrazeneca.com/
GSK|https://jobs.gsk.com/en-gb/jobs
Roche|https://careers.roche.com/global/en
Bayer|https://talent.bayer.com/careers
Merck Group|https://careers.merckgroup.com/global/en
MSD|https://jobs.msd.com/gb/en
Johnson & Johnson|https://www.careers.jnj.com/en
Novo Nordisk|https://careers.novonordisk.com/
Boehringer|https://jobs.boehringer-ingelheim.com/
IQVIA|https://jobs.iqvia.com/en
Shell|https://jobs.shell.com/
BP|https://careers.bp.com/
Eni|https://jobs.eni.com/
SLB|https://careers.slb.com/
Baker Hughes|https://careers.bakerhughes.com/global/en
Halliburton|https://careers.halliburton.com/en
Weatherford|https://careers.weatherford.com/
HSBC|https://mycareer.hsbc.com/en_GB/external
Citi|https://jobs.citi.com/
Standard Chartered|https://jobs.standardchartered.com/
Credit Agricole|https://groupecreditagricole.jobs/en
DHL|https://careers.dhl.com/global/en
Maersk|https://www.maersk.com/careers
CMA CGM|https://jobs.cmacgm-group.com/
Aramex|https://careers.aramex.com/
Synopsys|https://careers.synopsys.com/
Cadence|https://cadence.wd1.myworkdayjobs.com/External_Careers
Nvidia|https://jobs.nvidia.com/careers
AMD|https://careers.amd.com/careers-home
Qualcomm|https://careers.qualcomm.com/careers
Analog Devices|https://analogdevices.wd1.myworkdayjobs.com/External
Infineon|https://jobs.infineon.com/careers
STMicroelectronics|https://stcareers.talent-soft.com/
NXP|https://nxp.wd3.myworkdayjobs.com/careers
Marvell|https://marvell.wd1.myworkdayjobs.com/MarvellCareers
Thales|https://careers.thalesgroup.com/global/en
Alstom|https://jobsearch.alstom.com/
Kyndryl|https://careers.kyndryl.com/
Avaya|https://www.avaya.com/en/about-avaya/careers/
Red Hat|https://redhat.wd5.myworkdayjobs.com/jobs
Broadcom|https://broadcom.wd1.myworkdayjobs.com/External_Career
Salesforce|https://careers.salesforce.com/en/jobs/
ServiceNow|https://careers.servicenow.com/
Publicis Sapient|https://careers.publicissapient.com/
LSEG|https://lseg.wd3.myworkdayjobs.com/Careers
Nielsen|https://careers.nielsen.com/
McKinsey|https://www.mckinsey.com/careers/search-jobs
BCG|https://careers.bcg.com/global/en
Bain|https://www.bain.com/careers/
Emerson|https://hdjq.fa.us2.oraclecloud.com/hcmUI/CandidateExperience/en/sites/CX_1
Rockwell|https://rockwellautomation.wd1.myworkdayjobs.com/External_Rockwell_Automation
Schindler|https://job.schindler.com/
KONE|https://kone.wd3.myworkdayjobs.com/Careers
Otis|https://careers.otis.com/
LG|https://lgecareers.com/
Samsung|https://sec.wd3.myworkdayjobs.com/Samsung_Careers
Uber|https://www.uber.com/us/en/careers/
Talabat|https://careers.deliveryhero.com/
Noon|https://careers.noon.com/
Jumia|https://group.jumia.com/careers
Property Finder|https://www.propertyfinder.com/careers/
dubizzle|https://careers.dubizzlegroup.com/
Majid Al Futtaim|https://www.majidalfuttaim.com/en/careers
Alshaya|https://careers.alshaya.com/
Chalhoub|https://careers.chalhoubgroup.com/
Americana|https://careers.americana-food.com/
Decathlon|https://careers.decathlon.com/
Marriott|https://careers.marriott.com/
Hilton|https://jobs.hilton.com/
Accor|https://careers.accor.com/global/en
AUC|https://www.aucegypt.edu/careers
UNDP|https://jobs.undp.org/
UNICEF|https://jobs.unicef.org/en-us/listing/
e& Egypt|https://www.eand.com.eg/portal/careers
eand group|https://careers.eand.com/
WE Telecom Egypt|https://careers.te.eg/
Telecom Egypt|https://te.eg/careers
Vodafone Egypt|https://web.vodafone.com.eg/en/careers
Fawry|https://fawry.com/careers/
Paymob|https://paymob.com/en/careers
MNT-Halan|https://mnt-halan.com/careers
Swvl|https://www.swvl.com/careers
Breadfast|https://www.breadfast.com/careers/
Rabbit|https://www.rabbitmart.com/eg-en/careers
Khazna|https://khazna.app/careers
Telda|https://telda.app/careers
Lucky|https://thelucky.app/careers
Blnk|https://www.blnk.ai/careers
Instabug Luciq|https://www.luciq.ai/careers
Trella|https://www.trella.app/careers
Yodawy|https://www.yodawy.com/careers
Chefaa|https://chefaa.com/careers
Almentor|https://www.almentor.net/careers
Nagwa|https://www.nagwa.com/en/careers/
Cartona|https://www.cartona.com/careers
Taager|https://taager.com/careers
Flextock|https://www.flextock.com/careers
Mylerz|https://mylerz.net/careers
ExpandCart|https://expandcart.com/en/careers/
Aqarmap|https://aqarmap.com.eg/en/careers
Homzmart|https://homzmart.com/careers
B.TECH|https://btech.com/en/careers
Raya|https://www.rayacorp.com/careers/
Raya IT|https://www.rayait.com/careers
Raya CX|https://www.rayacx.com/careers
Xceed|https://www.xceedcc.com/careers
e-finance|https://www.efinance.com.eg/en/careers
eTax|https://www.etax.com.eg/careers
Link Development|https://linkdevelopment.com/careers
ITWorx|https://www.itworx.com/careers/
Giza Systems|https://www.gizasystems.com/careers
Asset Technology|https://www.assettechnologygroup.com/careers
Alkan|https://www.alkancit.com/careers
Espace|https://espace.com.eg/careers/
BADR|https://badrit.com/careers
Brightskies|https://brightskiesinc.com/careers
Blink22|https://www.blink22.com/careers
Crossworkers|https://www.crossworkers.com/careers/
Trufla|https://trufla.com/careers/
Cegedim Egypt|https://careers.cegedim.com/
Si-Vision|https://www.si-vision.com/careers
Pearl Semiconductor|https://pearlsemi.com/careers
Avidbeam|https://avidbeam.com/careers
WideBot|https://widebot.ai/careers
Cequens|https://www.cequens.com/careers
Unifonic|https://www.unifonic.com/en/careers
Egabi|https://egabi.com/careers
Sprints|https://sprints.ai/careers
iSchool|https://ischooltech.com/careers
Optomatica|https://optomatica.com/careers
Mozn|https://www.mozn.ai/careers
Lucidya|https://lucidya.com/careers
Mobiquity Egypt|https://www.mobica.net/careers
SURE|https://www.sure.com.sa/careers
Pharos|https://www.pharos-solutions.de/careers
Inova|https://inovaeg.com/careers
Silverkey|https://silverkeytech.com/careers
Banque Misr|https://www.banquemisr.com/en/careers
NBE|https://www.nbe.com.eg/NBE/E/careers
CIB|https://www.cibeg.com/en/about-cib/careers
QNB Egypt|https://www.qnb.com.eg/careers
AAIB|https://aaib.com/careers
EG Bank|https://www.eg-bank.com/en/careers
Bank of Alexandria|https://www.alexbank.com/careers
EFG Holding|https://www.efghldg.com/careers
Beltone|https://www.beltoneholding.com/careers
CI Capital|https://www.cicapital.com.eg/careers
Contact|https://contact.eg/careers
Aman|https://aman.eg/careers
Elsewedy Electric|https://careers.elsewedyelectric.com/
Orascom Construction|https://orascom.com/careers/
Hassan Allam|https://careers.hassanallam.com/
Arab Contractors|https://www.arabcont.com/careers
Talaat Moustafa|https://talaatmoustafa.com/careers/
Palm Hills|https://www.palmhillsdevelopments.com/careers
SODIC|https://sodic.com/careers
Emaar Misr|https://www.emaarmisr.com/careers
Mountain View|https://mountainviewegypt.com/careers
Edita|https://www.edita.com.eg/careers
Juhayna|https://www.juhayna.com/careers
Ezz Steel|https://www.ezzsteel.com/careers
Ghabbour GB|https://ghabbourauto.com/careers
Mansour Group|https://www.mansourgroup.com/careers
Al Ahly Capital|https://www.alahlycapital.com/careers
IDH|https://idhcorp.com/careers
Cleopatra Hospitals|https://www.cleopatrahospitals.com/careers
Hikma|https://www.hikma.com/careers
Pharco|https://pharco.org/careers
EVA Pharma|https://www.evapharma.com/careers
""".strip().splitlines()

MAX_CHILDREN = 6


def get(url, limit=12_000_000):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            body = r.read(limit)
            if body[:2] == b"\x1f\x8b":
                body = gzip.decompress(body)
            return r.status, body.decode("utf-8", "replace"), r.geturl()
    except urllib.error.HTTPError as e:
        return e.code, "", url
    except Exception as e:  # a dead address or a timeout: reported, not tried again
        return 0, type(e).__name__, url


def probe(line):
    name, url = line.split("|")
    base = "{0.scheme}://{0.netloc}".format(urllib.parse.urlsplit(url))
    status, robots, _ = get(base + "/robots.txt")
    if status in (401, 403, 429, 503) or status == 0:
        return name, url, f"robots {status} {robots[:20]}", 0, 0, "", [], ""
    rules = urllib.robotparser.RobotFileParser()
    rules.parse(robots.splitlines() if status == 200 and "<html" not in robots[:500].lower() else [])
    allowed = rules.can_fetch(UA, url)
    page_status, page, landed = get(url) if allowed else (0, "", url)
    systems = []
    for system, pattern in SYSTEMS.items():
        hit = re.search(pattern, page)
        if hit:
            systems.append(f"{system}:{hit.group(1)[:70]}")
    maps = [m.strip() for m in re.findall(r"(?im)^\s*sitemap:\s*(\S+)", robots)] if status == 200 else []
    maps = maps[:3] or [base + "/sitemap.xml"]
    urls, note, opened = set(), [], 0
    queue = [m for m in maps if m.startswith("http")]
    while queue and opened < MAX_CHILDREN:
        m = queue.pop(0)
        opened += 1
        s, body, _ = get(m)
        note.append(f"{s}")
        if s != 200:
            continue
        locs = [x.replace("&amp;", "&") for x in re.findall(r"<loc>\s*(?:<!\[CDATA\[)?\s*([^<\]\s]+)", body)]
        if "<sitemapindex" in body[:3000]:
            queue = sorted(locs, key=lambda x: not re.search(r"job|vacan|career|req", x, re.I)) + queue
        else:
            urls.update(locs)
    jobs = {u for u in urls if JOB.search(u)}
    egypt = sorted(u for u in urls if EGYPT.search(u.lower()) or re.search(r"[/_-]EG[/_-]", u))
    text = f"robots {status} {'ok' if allowed else 'NOT ALLOWED'}, page {page_status} {len(page) // 1024} kB"
    if landed.split("?")[0].rstrip("/") != url.split("?")[0].rstrip("/"):
        text += " -> " + landed[:80]
    in_page = len(re.findall(r"cairo|egypt", page, re.I))
    return name, url, text + f", names Egypt {in_page}x", len(jobs), len(egypt), " ".join(systems), egypt[:6], "/".join(note)


def main():
    want = sys.argv[1].lower() if len(sys.argv) > 1 else ""
    sites = [s for s in SITES if want in s.lower()]
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        for r in pool.map(probe, sites):
            print(f"## {r[0]} | {r[1]} | {r[2]} | sitemaps {r[7]} | jobs {r[3]} | egypt {r[4]} | {r[5]}")
            for u in r[6]:
                print("     ", u[:200])


if __name__ == "__main__":
    main()
