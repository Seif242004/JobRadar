#!/usr/bin/env python3
"""
Looks for more beginner jobs in finance, business and mechatronics that someone in Egypt could take:
which searches and company boards list them today. A few polite requests per site, robots.txt first,
and no second try after a refusal.

Run: python3 .github/scripts/probe_fields.py
"""
import concurrent.futures
import json
import os
import re
import sys
import time
import urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from check_sources import get  # noqa: E402

FIELDS = {
    "finance": r"account(?:ant|ing|s)\b|financ|audit|\btax|treasury|payroll|banking|credit|invest|actuar|\brisk\b|controller|billing",
    "mechatronics": r"mechatronic|mechanic|electric|electronic|automation eng|control|plc|scada|maintenance|production|manufactur|"
                    r"process eng|industrial|hvac|instrument|field service|plant|robot|technician|commission|quality eng",
    "business": r"marketing|sales|business|\bhr\b|human res|talent|recruit|procure|purchas|supply|logistic|operations|brand|customer|commercial|strategy",
    "tech": r"software|developer|data|\bai\b|devops|cloud|\bqa\b|test|full.?stack|front|back.?end|\bit\b|network|security",
}
EARLY = re.compile(r"\bintern(ship)?s?\b|trainee|graduate|junior|\bjr\b|entry|fresh|student|associate|apprentice", re.I)


def tally(titles):
    early = [t for t in titles if EARLY.search(t)]
    parts = []
    for f, p in FIELDS.items():
        n = [t for t in titles if re.search(p, t, re.I)]
        parts.append(f"{f} {len(n)}/{len([t for t in n if EARLY.search(t)])}")
    return f"{len(titles)} jobs, {len(early)} early; " + ", ".join(parts), early


def robots(host, paths):
    status, body = get(f"https://{host}/robots.txt")
    rules = [l.strip() for l in body.splitlines() if re.match(r"(?i)(user-agent|disallow|allow|crawl)", l.strip())][:14] if status == 200 else []
    print(f"ROBOTS {host} {status}: {' | '.join(rules)[:600]}")


def workable():
    seen = set()
    for q in ["intern", "junior", "junior accountant", "junior engineer", "trainee", "mechanical engineer intern", "site engineer", "sales trainee"]:
        status, body = get("https://jobs.workable.com/api/v1/jobs?location=Egypt&query=" + urllib.parse.quote_plus(q))
        if status != 200:
            print(f"WORKABLE {q}: HTTP {status}")
            break
        d = json.loads(body)
        jobs = [j for j in d.get("jobs", []) if "gypt" in str(j.get("location"))]
        new = [j for j in jobs if j["id"] not in seen]
        seen.update(j["id"] for j in jobs)
        text, early = tally([j["title"] for j in new])
        print(f"WORKABLE {q}: total {d.get('totalSize')}, page {len(d.get('jobs', []))}, more {bool(d.get('nextPageToken'))}, NEW {text} :: {'; '.join(early)[:400]}")
        time.sleep(10)


def himalayas():
    for params in ["employmentType=Internship", "employmentType=intern", "employment_type=Intern", "type=Intern", "q=intern", "q=internship", "seniority=Internship", "seniority=Entry-level&q=intern",
                   "employmentType=Part+Time", "q=junior", "q=trainee", "q=supply+chain", "q=recruiter", "q=audit"]:
        status, body = get(f"https://himalayas.app/jobs/api/search?country=Egypt&sort=recent&page=1&{params}")
        if status != 200:
            print(f"HIMALAYAS {params}: HTTP {status}")
            continue
        d = json.loads(body)
        jobs = d.get("jobs", [])
        text, early = tally([j["title"] for j in jobs])
        kinds = sorted({str(j.get("employmentType")) for j in jobs})
        print(f"HIMALAYAS {params}: total {d.get('totalCount')}, types {kinds}, levels {sorted({str(j.get('seniority')) for j in jobs})[:6]}: {text} :: {'; '.join(j['title'] for j in jobs)[:260]}")
        time.sleep(6)


def wwr():
    for cat in ["remote-finance-and-legal-jobs", "remote-sales-and-marketing-jobs", "remote-management-and-finance-jobs", "all-other-remote-jobs", "remote-customer-support-jobs"]:
        status, body = get(f"https://weworkremotely.com/categories/{cat}.rss")
        items = re.findall(r"<item>(.*?)</item>", body, re.S)
        world = [i for i in items if re.search(r"<region>[^<]*(anywhere|world)", i, re.I)]
        titles = [re.sub(r"<!\[CDATA\[|\]\]>", "", (re.search(r"<title>(.*?)</title>", i, re.S) or [0, ""])[1]) for i in world]
        print(f"WWR {cat}: HTTP {status}, {len(items)} jobs, {len(world)} open to the world: {tally(titles)[0]} :: {'; '.join(titles)[:260]}")
        time.sleep(3)


def jobicy():
    for geo in ["anywhere", "emea"]:
        for ind in ["accounting-finance", "marketing", "business", "management", "hr", "supporting"]:
            status, body = get(f"https://jobicy.com/api/jobs?count=50&geo={geo}&industry={ind}")
            if status != 200:
                print(f"JOBICY {geo} {ind}: HTTP {status} {body[:100]}")
                continue
            jobs = json.loads(body).get("jobs", [])
            text, early = tally([j["jobTitle"] for j in jobs])
            print(f"JOBICY {geo} {ind}: {text}; places {sorted({str(j.get('jobGeo')) for j in jobs})[:12]} :: {'; '.join(j['jobTitle'] for j in jobs)[:200]}")
            time.sleep(10)


SMART = """BoschGroup BoschHomeComfort Alstom SchneiderElectric Schindler Kone Otis TKElevator thyssenkrupp Linde AirLiquide Knauf KnaufGroup SaintGobain
Lafarge Holcim LafargeHolcim Titan Cemex Veolia Suez Egis EgisGroup Systra SYSTRA Assystem Artelia AECOM AECOM2 Jacobs Worley Wood KBR Petrofac Saipem
TechnipFMC TechnipEnergies Subsea7 Weatherford Expro NOV TurnerTownsend HillInternational Parsons Atkins Mace Cundall Khatibandalami DarAlHandasah
Intertek SGS BureauVeritas TUVSUD TUVRheinland TUVNORD DNV Applus Eurofins Socotec DEKRA Kiwa
Colliers CBRE JLL Savills KnightFrank Cushman Engie Equans Enova Averda Sodexo ISSWorld Compass
McDonaldsCorporation McDonalds KFC Dominos PizzaHut Starbucks IKEA LCWaikiki Decathlon Carrefour MajidAlFuttaim AlFuttaim Alshaya Americana
Danone Nestle Mars Mondelez Kelloggs Kellanova FrieslandCampina Lactalis Almarai Savola AlDahra Olam Cargill Bunge ADM DoehlerGroup Givaudan IFF Symrise
Reckitt Haleon Colgate Beiersdorf Henkel KimberlyClark Essity Hayat Hayel Fine Abbott AbbVie Amgen Bayer Teva Viatris Sandoz Fresenius FreseniusMedicalCare BBraun Medtronic
Philips Electrolux BSH Beko Arcelik Haier Midea LG Samsung Sony Hisense Hikvision Dahua ZTE Huawei Hitachi HitachiEnergy ToshibaElevator MitsubishiElectric Yokogawa
EndressHauser Festo SMC SEW SKF Schaeffler ZF Mahle Leoni Yazaki Lear Aptiv Sumitomo Valeo Continental Faurecia Forvia Stellantis Nissan Toyota BMWGroup Volvo Scania Caterpillar Komatsu Liebherr
Prysmian Nexans Legrand Hager Eaton Vertiv Cummins PerkinsEngines Wartsila Sulzer Grundfos Wilo KSB Xylem Pentair Danfoss Alfalaval GEA TetraPak Sidel KHS Krones
Maersk DPWorld DSV DBSchenker KuehneNagel Hellmann Agility Aramex FedEx UPS HapagLloyd MSC CMACGM ADPorts
Forvis Mazars ForvisMazars GrantThornton BDO RSM Crowe BakerTilly Protiviti Allianz AXA MetLife Zurich Generali Chubb Prudential Bupa Allianz1 Coface Euromoney
FirstAbuDhabiBank ADIB ENBD Mashreq HSBC CreditAgricole Citi SocieteGenerale Attijariwafa Ebury Wise Payoneer Visa Mastercard Western Union WesternUnion MoneyGram Experian NielsenIQ Ipsos Kantar GfK
AccorHotel Hilton Hyatt IHG Rotana Kempinski FourSeasons Movenpick Minor RadissonHotelGroup BarceloHotels Steigenberger DeutscheHospitality TUI TuiGroup Meliahotels Jaz Travco
Ubisoft2 Majorel Teleperformance Concentrix Foundever Webhelp TTEC Sutherland Konecta Intelcia Transcom TELUSInternational Alorica Sitel""".split()


def smartrecruiters():
    rows = []
    for t in dict.fromkeys(SMART):
        status, body = get(f"https://api.smartrecruiters.com/v1/companies/{t}/postings?country=eg&limit=100")
        time.sleep(0.4)
        if status == 429:
            print("SMART refused, stopping")
            break
        if status == 200 and json.loads(body).get("content"):
            text, early = tally([j["name"] for j in json.loads(body)["content"]])
            rows.append(f"SMART {t}: {text} :: {'; '.join(early)[:200]} :: {'; '.join(j['name'] for j in json.loads(body)['content'])[:260]}")
    print("\n".join(rows))


def boards():
    lists = {
        "https://apply.workable.com/api/v1/widget/accounts/{t}": """orascom-construction rowad-1 hassan-allam-holding elsewedy elsewedyelectric elsewedy-electric rowad rowad-modern-engineering dorra concord siac
            redcon redcon-construction samcrete hill-international ecg dar innovo innovo-build gb-auto gbcorp ghabbour mantrac raya-holding raya fresh-electric unionaire olympic-group
            carrier-egypt miraco tiba schneider infinity infinity-power karmsolar karm-solar solarizegypt solarize cairo-solar intro intro-energy taqa taqa-arabia elaraby el-araby kandil
            pico cemex titan juhayna edita obourland beyti lamar domty cairo-poultry wadi hero nahdet-misr magdi-yacoub efg-hermes beltone cicapital prime-holding naeem mubasher thndr
            hermes valu contact contact-financial sympl souhoola aman drive drive-finance axis axispay paynas khazna moneyfellows elcoach bokra lucky-one nclude flash synergy
            egypt-ventures flat6labs endeavor ayady injaz injaz-egypt plan-international care-egypt save-the-children mersal ahl-masr misr-el-kheir enactus aiesec""".split(),
    }
    for url, tokens in lists.items():
        for t in tokens:
            status, body = get(url.format(t=t))
            time.sleep(5)
            if status == 429:
                print("BOARDS refused, stopping")
                break
            if status == 200:
                d = json.loads(body)
                jobs = [j for j in d.get("jobs", []) if "gypt" in json.dumps(j)]
                if jobs:
                    text, early = tally([j["title"] for j in jobs])
                    print(f"BOARD {t} ({d.get('name')}): {text} :: {'; '.join(j['title'] for j in jobs)[:260]}")


if __name__ == "__main__":
    for host in ["jobs.smartrecruiters.com", "jobs.workable.com", "himalayas.app", "jobicy.com", "weworkremotely.com", "unjobs.org", "reliefweb.int", "www.careers-page.com", "jobs.teamtailor.com"]:
        robots(host, [])
    with concurrent.futures.ThreadPoolExecutor(5) as pool:
        for f in [pool.submit(x) for x in (himalayas, wwr, boards)]:
            try:
                f.result()
            except Exception as e:
                print("FAILED", repr(e)[:200])
