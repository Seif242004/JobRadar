import re, urllib.request, urllib.error, time
UA = "JobRadar-source-check/1.0 (+https://github.com/Seif242004/JobRadar)"
def req(url):
    r = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(r, timeout=25) as x: return x.status, x.read().decode("utf-8", "replace"), x.geturl()
    except urllib.error.HTTPError as e: return e.code, "", url
    except Exception as e: return 0, str(e)[:80], url
print("== RAW")
for h in ["opportunities.vodafone.com", "careers.capgemini.com"]:
    s, b, _ = req(f"https://{h}/sitemap.xml"); print(h, repr(b[:700]))
    i = b.find("/job/Cairo"); print(repr(b[i-100:i+300]))
s, p, _ = req("https://careers.capgemini.com/job/Cairo-Data-Scientist/1460944033/"); i = p.find('itemprop="description"'); print("DESC", repr(p[i-200:i+4500]))
j = p.find('itemprop="jobLocation"'); print("LOC", repr(p[j-200:j+900])); k = p.find('itemprop="title"'); print("TITLE", repr(p[k-200:k+300]))
s, b, u = req("https://careers.capgemini.com/job/Cairo-Old/1000000033/"); print("GONE", s, u, len(b), repr(re.sub(r"<[^>]+>", " ", b[b.find('<body'):])[:600]))
print("== HOSTS")
for h in "jobs.atos.net jobs.eviden.com jobs.siemens-energy.com jobs.nestle.com careers.henkel.com jobs.abb.com careers.dhl.com jobs.bosch.com jobs.dell.com careers.teleperformance.com careers.concentrix.com jobs.vodafone.com careers.vodafone.com careers.vodafone.com.eg jobs.deloitte.com jobs.kpmg.com careers.bat.com jobs.bayer.com jobs.basf.com jobs.continental.com jobs.alstom.com careers.fawry.com jobs.lesico.com careers.giza-systems.com careers.gizasystems.com careers.raya.com careers.orascom.com careers.hassanallam.com careers.efghermes.com careers.efgholding.com careers.telecomegypt.com.eg jobs.nokia.com careers.ooredoo.com careers.stc.com.sa careers.etisalat.ae jobs.etisalat.eg careers.beko.com careers.lg.com careers.telusinternational.com careers.majidalfuttaim.com careers.heinekencompany.com careers.theheinekencompany.com careers.pepsico.com jobs.danone.com careers.unilever.com careers.loreal.com jobs.mars.com careers.expeditors.com careers.itworx.com jobs.luxoft.com careers.nagarro.com careers.dxc.com careers.stellantis.com jobs.lear.com careers.yazaki.com careers.leoni.com jobs.sumitomo-electric.com careers.sew-eurodrive.com jobs.sap.com jobs.lafargeholcim.com careers.holcim.com careers.cemex.com careers.linde.com jobs.airliquide.com jobs.totalenergies.com careers.bp.com careers.eni.com careers.technipfmc.com careers.wood.com".split():
    s, b, u = req(f"https://{h}/sitemap.xml"); jobs = re.findall(r"/job/([^<]+)", b)
    if s == 200 and jobs:
        eg = [x for x in jobs if re.search(r"^(New-)?(Cairo|Giza|Egypt|Alexandria|Smart-Village|6th|Nasr|Maadi|El-)|Egypt", x)]
        print(h, s, len(jobs), "egypt", len(eg), eg[:40])
    elif s: print(h, s, len(b))
    time.sleep(.5)
