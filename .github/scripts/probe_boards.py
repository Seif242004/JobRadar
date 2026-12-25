#!/usr/bin/env python3
"""
Looks for job boards worth adding: one polite GET per board.

For every company board it reports the jobs listed, how many are tech roles, and how many of those a
student in Egypt could take: in Egypt, or remote and open to the region or the world.

Run: python3 .github/scripts/probe_boards.py
"""
import concurrent.futures
import json
import os
import re
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from check_sources import get  # noqa: E402

EGYPT = re.compile(r"\b(egypt|cairo|giza|alexandria|maadi|new cairo|smart village|EG)\b", re.I)
OPEN = re.compile(r"\b(worldwide|anywhere|global(?:ly)?|emea|mena|middle east|africa)\b", re.I)
TECH = re.compile(r"software|developer|engineer|backend|back-end|frontend|front-end|full.?stack|data|devops|java\b|"
                  r"python|machine learning|\bai\b|\bml\b|cloud|\bqa\b|mobile|android|\bios\b|programm|security|sre\b", re.I)
STUDENT = re.compile(r"\bintern(ship)?s?\b|trainee|graduate|junior|entry.level|working student|werkstudent|\bearly career", re.I)

GREENHOUSE = """automatticcareers remotecom mozilla wikimedia elastic grafanalabs hashicorp discord 1password
duckduckgo sourcegraph clipboardhealth scaleai labelbox speechmatics deepmind anthropic databricks mongodb cloudflare
datadog stripe coinbase figma twilio okta reddit airbnb dropbox asana doctolib sumup sumupbooks adyen bolt wolt
contentful commercetools personio traderepublicbank flixbus scout24 taxfix wayfair zscaler
careem tabby tabbyai noon swvl instabug luciq paymob breadfast halan trella rabbit khazna nagwa sumerge almentor
thndr dopay capiter homzmart kashier telda lucky yodawy chefaa sideup brimore maxab wasoko gamaleya
algolia toptal turing andela g-research canva axiomspace nethermind chainlinklabs consensys kraken okx bybit
fluxon xm moniepoint paystack flutterwave jumia chipper sokowatch kuda yassir opay wave""".split()
LEVER = """binance mistral welocalize metabase voodoo spotify swile qonto palantir nium ninjavan
instabug swvl paymob breadfast halan trella rabbit khazna nagwa almentor thndr dopay telda kashier yodawy homzmart
capiter taager flextock grinta convertedin synapse intella widebot cartona appgain robustastudio pharos blnk
zammit sideup kiwitech tabby hala lean lucidya mozn unifonic foodics sary salla zid tap ajar nana nejree
anghami toters property-finder propertyfinder bayut dubizzle wego fetchr kitopi huspy sarwa""".split()
ASHBY = """deel supabase posthog zapier n8n cohere mercor langfuse langchain huggingface replit cursor openai perplexity
elevenlabs lovable linear ramp notion vercel render neon modal baseten together deepl blackforestlabs helsing
aleph-alpha parloa sierra decagon harvey synthesia photoroom dust poolside h-company nabla alan
instabug luciq swvl paymob breadfast halan trella khazna nagwa telda sylndr rabbit bosta grinta cartona convertedin
micro1 turing andela crossover docker sentry clickhouse tinybird temporal airbyte prefect dagster
tabby tamara ziina hala lean huspy pluto mozn lucidya thmanyah wahed wayflyer remote oyster multiplier rippling""".split()
RECRUITEE = """instabug sumerge robusta brightskies elmenus nagwa almentor swypex paymob khazna trella synapse
xina digified convertedin cegedim appsfactory hostinger bunq channable sendcloud mollie""".split()
SMARTRECRUITERS = """DeliveryHero Visa SopraSteria1 ServiceNow Experian Devoteam Eurofins Ubisoft2 PublicisGroupe
Continental SGS WesternDigital NielsenIQ Nielsen AccorHotel Majorel Talabat Instabug Nagwa Orange Atos Capgemini Alten
AKKODIS Expleo Segula Valeo Veolia Schneider Alstom Bosch SiemensGamesa Teleperformance Konecta Sitel Foundever
Concentrix IQVIA Sprinklr Canva Wise Endava Luxoft EPAM Intertek Ingrammicro Etisalat Vodafone Raya
SEITech ITWorx Integrant Jumia Kpmg PwC Deloitte Avaya""".split()

def jobs_of(ats, body):
    """(title, where) of every job in a board's answer."""
    d = json.loads(body)
    if ats == "greenhouse":
        return [(j["title"], (j.get("location") or {}).get("name", "")) for j in d["jobs"]]
    if ats == "lever":
        return [(j["text"], " ".join([str((j.get("categories") or {}).get("location")), str((j.get("categories") or {}).get("allLocations")),
                                      str(j.get("country")), str(j.get("workplaceType"))])) for j in d]
    if ats == "ashby":
        return [(j["title"], " ".join([str(j.get("location")), str([s.get("location") for s in j.get("secondaryLocations") or []]),
                                       "remote" if j.get("isRemote") else ""])) for j in d["jobs"]]
    if ats == "recruitee":
        return [(j["title"], " ".join([str(j.get("location")), str(j.get("country_code")), "remote" if j.get("remote") else ""])) for j in d["offers"]]
    if ats == "smartrecruiters":
        return [(j["name"], json.dumps(j.get("location"))) for j in d["content"]]
    raise ValueError(ats)


URLS = {
    "greenhouse": "https://boards-api.greenhouse.io/v1/boards/{t}/jobs",
    "lever": "https://api.lever.co/v0/postings/{t}?mode=json",
    "ashby": "https://api.ashbyhq.com/posting-api/job-board/{t}",
    "recruitee": "https://{t}.recruitee.com/api/offers/",
    "smartrecruiters": "https://api.smartrecruiters.com/v1/companies/{t}/postings?country=eg&limit=100",
}


def board(ats, token):
    status, body = get(URLS[ats].format(t=token))
    time.sleep(0.3)
    if status != 200:
        return None
    try:
        jobs = jobs_of(ats, body)
    except Exception as e:
        return (ats, token, 0, 0, 0, 0, 0, len(body), f"shape: {e}"[:60])
    if not jobs:
        return None
    tech = [j for j in jobs if TECH.search(j[0])]
    egypt = [j for j in tech if ats == "smartrecruiters" or EGYPT.search(j[1])]
    region = [j for j in tech if j not in egypt and OPEN.search(j[1])]
    student = [j for j in egypt + region if STUDENT.search(j[0])]
    return (ats, token, len(jobs), len(tech), len(egypt), len(region), len(student), len(body),
            "; ".join(t for t, _ in (student + egypt + region)[:3])[:150])


def ats_boards():
    rows = []
    lists = {"greenhouse": GREENHOUSE, "lever": LEVER, "ashby": ASHBY, "recruitee": RECRUITEE, "smartrecruiters": SMARTRECRUITERS}
    # One worker per ATS: hosts are asked one request at a time.
    with concurrent.futures.ThreadPoolExecutor(5) as pool:
        for result in pool.map(lambda kv: [board(kv[0], t) for t in dict.fromkeys(kv[1])], lists.items()):
            rows += [r for r in result if r]
    rows.sort(key=lambda r: (-(r[4] * 3 + r[5] + r[6] * 3), r[0], r[1]))
    print("| ATS | Board | Jobs | Tech | Tech in Egypt | Tech open to the region | Of those, junior or intern | List kB | Examples |")
    print("|---|---|---|---|---|---|---|---|---|")
    for r in rows:
        print(f"| {r[0]} | {r[1]} | {r[2]} | {r[3]} | {r[4]} | {r[5]} | {r[6]} | {r[7] // 1024} | {r[8].replace('|', '/')} |")


if __name__ == "__main__":
    ats_boards()
