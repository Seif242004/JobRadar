#!/usr/bin/env python3
import json, re
from probe_careers import get
B = "https://jobsapi-internal.m-cloud.io/api/"
for q in ("job?Limit=10&Organization=2492&offset=1&facet[]=primary_country:EG&facet[]=is_internal:DXCJobs&fuzzy=false", "job?Organization=2492&Limit=10&facet%5B%5D=primary_country%3AEG&offset=1", "job?Organization=2492&Limit=10&SearchText=Cairo&offset=1", "job?Organization=2492&Limit=5"):
    s, b, _ = get(B + q); print("DXC", q, s, len(b), re.sub(r'"description":"(?:[^"\\]|\\.)*"', '"description":"..."', b)[:2600])
