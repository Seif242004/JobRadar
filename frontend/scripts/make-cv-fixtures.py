"""Builds the sample CV PDFs that the CV import tests read.

Each PDF imitates a common way people make a CV: Jake's one-page LaTeX layout with hyperlinked
contact text, a layout whose bullets are drawn shapes rather than characters, and a two-column
layout with a sidebar. All people and companies are made up.

Run from frontend/: python3 scripts/make-cv-fixtures.py
"""

from pathlib import Path

from reportlab.lib.pagesizes import letter
from reportlab.pdfbase.pdfmetrics import stringWidth
from reportlab.pdfgen import canvas

OUT = Path(__file__).resolve().parent.parent / "src/features/resume/__fixtures__"
W, H = letter
REG, BOLD, ITAL = "Helvetica", "Helvetica-Bold", "Helvetica-Oblique"


class Page:
    def __init__(self, name, left=40, right=W - 40, top=H - 40):
        self.c = canvas.Canvas(str(OUT / name), pagesize=letter, invariant=1)
        self.c.setTitle(name)
        self.left, self.right, self.y = left, right, top

    def text(self, s, x=None, font=REG, size=10, link=None):
        x = self.left if x is None else x
        self.c.setFont(font, size)
        self.c.drawString(x, self.y, s)
        w = stringWidth(s, font, size)
        if link:
            self.c.linkURL(link, (x, self.y - 2, x + w, self.y + size), relative=0, thickness=0)
        return x + w

    def right_text(self, s, font=REG, size=10):
        self.c.setFont(font, size)
        self.c.drawRightString(self.right, self.y, s)

    def down(self, d=13):
        self.y -= d

    def wrap(self, s, x, width, font=REG, size=10):
        """Greedy line wrap; returns the lines."""
        words, lines, cur = s.split(), [], ""
        for w in words:
            nxt = (cur + " " + w).strip()
            if stringWidth(nxt, font, size) > width and cur:
                lines.append(cur)
                cur = w
            else:
                cur = nxt
        lines.append(cur)
        return lines

    def save(self):
        self.c.showPage()
        self.c.save()


def jake():
    p = Page("jake-links.pdf")
    p.c.setFont(BOLD, 22)
    p.c.drawCentredString(W / 2, p.y, "Omar Farouk")
    p.down(18)
    parts = [
        ("+20 111 222 3333", None),
        ("omar.farouk@example.com", "mailto:omar.farouk@example.com"),
        ("LinkedIn", "https://www.linkedin.com/in/omar-farouk-dev"),
        ("GitHub", "https://github.com/omarfarouk-dev"),
        ("Portfolio", "https://omarfarouk.dev"),
    ]
    sep = "  |  "
    total = sum(stringWidth(s, REG, 10) for s, _ in parts) + stringWidth(sep, REG, 10) * (len(parts) - 1)
    x = W / 2 - total / 2
    for i, (s, link) in enumerate(parts):
        x = p.text(s, x, link=link)
        if i < len(parts) - 1:
            x = p.text(sep, x)
    p.down(22)

    def heading(s):
        p.text(s, font=BOLD, size=12)
        p.c.line(p.left, p.y - 3, p.right, p.y - 3)
        p.down(16)

    def bullets(items):
        for b in items:
            lines = p.wrap(b, p.left + 22, p.right - p.left - 22)
            p.text("•", p.left + 10)
            for i, l in enumerate(lines):
                p.text(l, p.left + 22)
                p.down(12)

    heading("Education")
    p.text("Cairo Institute of Technology", font=BOLD)
    p.right_text("Cairo, Egypt")
    p.down()
    p.text("Bachelor of Science in Computer Engineering", font=ITAL)
    p.right_text("Sep. 2022 – Jun. 2027", font=ITAL)
    p.down(18)

    heading("Experience")
    p.text("Backend Engineering Intern", font=BOLD)
    p.right_text("Jul. 2026 – Sep. 2026")
    p.down()
    p.text("Delta Payments", font=ITAL)
    p.right_text("Cairo, Egypt", font=ITAL)
    p.down()
    bullets(
        [
            "Built a Spring Boot settlement service that reconciles 40,000 card transactions a day and replaced a manual spreadsheet process",
            "Cut the median API response time from 900 ms to 140 ms by adding Redis caching and fixing N+1 queries in the merchant dashboard",
        ]
    )
    p.down(4)
    p.text("Student Developer", font=BOLD)
    p.right_text("Oct. 2025 – Present")
    p.down()
    p.text("University Robotics Club", font=ITAL)
    p.right_text("Cairo, Egypt", font=ITAL)
    p.down()
    bullets(["Maintain the ROS 2 navigation stack for a two-wheeled rover used in the regional competition"])
    p.down(6)

    heading("Projects")
    x = p.text("Pathfinder", font=BOLD, link="https://github.com/omarfarouk-dev/pathfinder")
    x = p.text(" | ", x)
    p.text("C++, OpenGL, GLSL", x, font=ITAL)
    p.right_text("Jan. 2026 – Mar. 2026")
    p.down()
    bullets(
        [
            "Wrote a real-time terrain renderer with clipmaps and cascaded shadow maps that keeps 120 fps on a laptop GPU while streaming tiles from disk",
            "Set up continuous integration so every pull request builds on Linux and Windows and runs the GoogleTest suite with sanitizers enabled through GitHub Actions",
        ]
    )
    p.down(4)
    x = p.text("Study Buddy", font=BOLD, link="https://github.com/omarfarouk-dev/study-buddy")
    x = p.text(" | ", x)
    p.text("Python, FastAPI, React", x, font=ITAL)
    p.right_text("Sep. 2025 – Dec. 2025")
    p.down()
    bullets(
        [
            "Built a question answering web app over course slides with retrieval and citations that 300 students used during finals week and rated 4.6 out of 5",
        ]
    )
    p.down(6)

    heading("Technical Skills")
    x = p.text("Languages: ", font=BOLD)
    p.text("Java, C++, Python, TypeScript, SQL", x)
    p.down()
    x = p.text("Frameworks: ", font=BOLD)
    p.text("Spring Boot, React, FastAPI, ROS 2", x)
    p.down()
    x = p.text("Developer Tools: ", font=BOLD)
    p.text("Git, Docker, Kubernetes, GitHub Actions, Linux", x)
    p.save()


def shapes():
    """Bullets drawn as circles, upper-case headings, numeric dates."""
    p = Page("drawn-bullets.pdf", left=50, right=W - 50)
    p.text("LAILA MOSTAFA", font=BOLD, size=20)
    p.down(16)
    x = p.text("Alexandria, Egypt  ·  ")
    x = p.text("laila.m@example.com", x, link="mailto:laila.m@example.com")
    x = p.text("  ·  ", x)
    p.text("github.com/lailam", x, link="https://github.com/lailam")
    p.down(24)

    def heading(s):
        p.text(s, font=BOLD, size=11)
        p.down(15)

    def bullets(items):
        for b in items:
            lines = p.wrap(b, p.left + 14, p.right - p.left - 14)
            p.c.circle(p.left + 5, p.y + 3, 1.6, stroke=0, fill=1)
            for l in lines:
                p.text(l, p.left + 14)
                p.down(12)

    heading("WORK EXPERIENCE")
    p.text("Data Engineering Working Student, Nile Analytics", font=BOLD)
    p.right_text("04/2026 - Present")
    p.down()
    bullets(
        [
            "Moved 30 nightly ETL jobs from cron scripts to Apache Airflow with retries and alerting, so failed loads are fixed before analysts start work",
            "Wrote dbt models and tests for the sales warehouse",
        ]
    )
    p.down(4)
    p.text("Teaching Assistant, Alexandria University", font=BOLD)
    p.right_text("09/2025 - 03/2026")
    p.down()
    bullets(["Ran weekly database labs for 80 students"])
    p.down(8)

    heading("PROJECTS")
    p.text("Transit Delay Predictor", font=BOLD, link="https://github.com/lailam/transit-delays")
    p.right_text("2026")
    p.down()
    bullets(
        [
            "Trained a gradient boosting model on two years of bus GPS data that predicts arrival delays within 3 minutes for 85 percent of trips",
            "Served predictions through a FastAPI endpoint",
        ]
    )
    p.down(4)
    p.text("Kafka Order Pipeline", font=BOLD)
    p.right_text("2025")
    p.down()
    bullets(["Streamed order events through Kafka into PostgreSQL with exactly-once delivery"])
    p.down(8)

    heading("EDUCATION")
    p.text("Alexandria University, BSc Computer Science", font=BOLD)
    p.right_text("2022 - 2026")
    p.down(20)

    heading("SKILLS")
    p.text("Python, SQL, Apache Airflow, Kafka, dbt, PostgreSQL, Docker")
    p.save()


def two_column():
    p = Page("two-column.pdf")
    side_l, side_r = 40, 190
    main_l, main_r = 220, W - 40
    p.text("Karim Adel", font=BOLD, size=22)
    p.down(30)
    top = p.y

    # Sidebar
    p.left, p.right = side_l, side_r
    p.text("CONTACT", font=BOLD, size=11)
    p.down(15)
    p.text("karim.adel@example.com", link="mailto:karim.adel@example.com", size=9)
    p.down(12)
    p.text("+20 122 333 4444", size=9)
    p.down(12)
    p.text("Giza, Egypt", size=9)
    p.down(12)
    p.text("LinkedIn profile", size=9, link="https://linkedin.com/in/karim-adel")
    p.down(22)
    p.text("SKILLS", font=BOLD, size=11)
    p.down(15)
    for s in ["Java, Kotlin", "Spring Boot", "PostgreSQL", "AWS, Terraform"]:
        p.text(s, size=9)
        p.down(12)
    p.down(10)
    p.text("LANGUAGES", font=BOLD, size=11)
    p.down(15)
    p.text("Arabic, English, German", size=9)

    # Main column
    p.left, p.right, p.y = main_l, main_r, top

    def bullets(items):
        for b in items:
            lines = p.wrap(b, p.left + 12, p.right - p.left - 12, size=9.5)
            p.text("•", p.left + 2, size=9.5)
            for l in lines:
                p.text(l, p.left + 12, size=9.5)
                p.down(12)

    p.text("EXPERIENCE", font=BOLD, size=11)
    p.down(15)
    p.text("Software Engineer Intern", font=BOLD)
    p.right_text("Jun 2026 – Aug 2026")
    p.down()
    p.text("Cloudline", font=ITAL)
    p.down()
    bullets(
        [
            "Shipped a Kotlin service that provisions tenant databases on AWS with Terraform, cutting setup from two days to ten minutes",
            "Added load tests that caught a connection pool leak before launch",
        ]
    )
    p.down(8)
    p.text("PROJECTS", font=BOLD, size=11)
    p.down(15)
    p.text("Budget Tracker", font=BOLD, link="https://github.com/karimadel/budget")
    p.right_text("2025")
    p.down()
    bullets(["Android app with offline sync and 1,000 installs on Google Play"])
    p.down(4)
    p.text("Chess Engine", font=BOLD)
    p.right_text("2024")
    p.down()
    bullets(["Alpha-beta search engine in Java that plays at about 1800 Elo"])
    p.down(8)
    p.text("EDUCATION", font=BOLD, size=11)
    p.down(15)
    p.text("Giza Technical University", font=BOLD)
    p.right_text("2021 – 2026")
    p.down()
    p.text("BSc in Computer Science", font=ITAL)
    p.save()


def full(name):
    """A page set as tight as students set it: 10 pt type, small margins, every line taken down to the
    last one, and lines that end close to the right edge, so one more word starts another line."""
    p = Page(name, left=34, right=W - 34, top=H - 36)
    TR, TB, size, step = "Times-Roman", "Times-Bold", 10, 11.6
    p.c.setFont(TB, 17)
    p.c.drawCentredString(W / 2, p.y, "Karim Nabil")
    p.down(12)
    contact = "Mansoura, Egypt | +20 100 555 0000 | karim.nabil@example.com | linkedin.com/in/karim-nabil-dev"
    p.text(contact, W / 2 - stringWidth(contact, TR, 9) / 2, font=TR, size=9)
    p.down(16)

    def heading(s):
        p.text(s, font=TB, size=10.5)
        p.c.line(p.left, p.y - 2.5, p.right, p.y - 2.5)
        p.down(12.2)

    def head(left, right):
        p.text(left, font=TB, size=size)
        p.right_text(right, font=TB, size=size)
        p.down(step)

    def wrapped(s, x, first=""):
        for i, l in enumerate(p.wrap(s, x, p.right - x, font=TR, size=size)):
            if i == 0 and first:
                p.text(first, x - 8, font=TR, size=size)
            p.text(l, x, font=TR, size=size)
            p.down(step)

    def bullets(items):
        for b in items:
            wrapped(b, p.left + 16, "\u2022")
        p.down(2.4)

    def skill(label, items):
        x = p.text(label + ": ", font=TB, size=size)
        lines = p.wrap(items, x, p.right - x, font=TR, size=size)
        p.text(lines[0], x, font=TR, size=size)
        p.down(step)
        for l in lines[1:]:
            p.text(l, p.left, font=TR, size=size)
            p.down(step)

    heading("SUMMARY")
    wrapped(
        "Computer engineering student who builds backend services and the data pipelines behind them. Ran billing and "
        "stock systems used by 40 shops during two internships, and led a team of five through a hospital booking project "
        "from first interviews to launch. Comfortable owning a service end to end, from schema to dashboards on call.",
        p.left,
    )
    p.down(4)
    heading("EDUCATION")
    head("B.Sc. Computer Engineering, Delta University of Technology", "Sep 2022 \u2013 Jun 2027")
    wrapped("GPA 3.5 of 4.0. Courses: databases, operating systems, distributed systems, machine learning, networks.", p.left)
    p.down(4)
    heading("EXPERIENCE")
    for title, dates, items in [
        ("Backend Intern, Lotus Retail Systems", "Jun 2026 \u2013 Sep 2026", [
            "Rebuilt the stock service in Java and Spring Boot with PostgreSQL, so 40 shops see the same count within two seconds instead of the next morning.",
            "Added idempotent order endpoints and a retry queue on RabbitMQ, which ended the double orders that shop managers had reported every week.",
            "Wrote 90 integration tests with JUnit and Testcontainers and ran them in GitHub Actions on every pull request before a release went out.",
            "Profiled the slowest reports with EXPLAIN and added three covering indexes, taking the month-end stock report from four minutes to nine seconds.",
        ]),
        ("Data Engineering Intern, Horizon Clinics", "Jul 2025 \u2013 Sep 2025", [
            "Moved nightly exports from 11 clinics into Airflow with checks on every table, so missing files are noticed the same night and not at month end.",
            "Modelled appointments and invoices in dbt on PostgreSQL, giving the finance team one set of figures in place of six separate spreadsheets.",
            "Built a Power BI dashboard for waiting times that clinic managers open daily, and trained four of them to add their own filters and views.",
        ]),
        ("Teaching Assistant, Delta University of Technology", "Feb 2025 \u2013 Jun 2025", [
            "Ran weekly SQL and data structures labs for 70 students and wrote the automatic grader that marks their homework within a minute of upload.",
            "Kept a list of common mistakes and turned it into six short practice sheets, which later groups used to prepare for the final examination.",
        ]),
    ]:
        head(title, dates)
        bullets(items)
    p.down(1.6)
    heading("PROJECTS")
    for title, dates, items in [
        ("Hospital Booking Platform | Java, Spring Boot, React, PostgreSQL, Docker", "Feb 2026 \u2013 Jun 2026", [
            "Led five students through a booking platform with roles for patients, nurses and doctors, tested with 25 patients at a public hospital.",
            "Designed the slot table with exclusion constraints, so two people can never hold one slot even when both press the button at the same time.",
            "Shipped it in Docker Compose behind Nginx with health checks and nightly backups, and wrote the guide the hospital's own staff now follow.",
        ]),
        ("Bus Arrival Predictor | Python, scikit-learn, FastAPI, Redis", "Oct 2025 \u2013 Jan 2026", [
            "Predicted arrivals on 14 city routes from three months of location data with gradient boosting, off by 2.1 minutes on a normal weekday.",
            "Served predictions through FastAPI with Redis in front of the model, answering 300 requests a second on one small rented virtual machine.",
        ]),
        ("Recipe Search Engine | Go, Elasticsearch, TypeScript", "Mar 2025 \u2013 May 2025", [
            "Indexed 50,000 recipes in Elasticsearch with Arabic and English analyzers, so a search in either language finds the same dishes and spices.",
            "Ranked results by what is already in the kitchen, which 30 testers preferred to plain text search in four out of every five comparisons.",
        ]),
        ("Greenhouse Monitor | C++, ESP32, MQTT, Grafana", "Oct 2024 \u2013 Dec 2024", [
            "Built soil and air sensors on ESP32 boards that report over MQTT every minute and warn the grower by message before the plants run dry.",
            "Ran it for ten weeks in a university greenhouse, where it saved about a fifth of the water against the timer that was used until then.",
        ]),
    ]:
        head(title, dates)
        bullets(items)
    p.down(1.6)
    heading("TECHNICAL SKILLS")
    skill("Languages", "Java, Python, SQL, Go, TypeScript, JavaScript, C++, Bash")
    skill("Backend", "Spring Boot, FastAPI, REST, gRPC, RabbitMQ, Redis, Hibernate, JUnit, Testcontainers, Nginx, OpenAPI, OAuth, Kafka, WebSockets, Maven")
    skill("Data", "PostgreSQL, Elasticsearch, Airflow, dbt, Power BI, pandas, scikit-learn, MongoDB, Excel")
    skill("Cloud", "Docker, GitHub Actions, AWS, Linux, Terraform, Kubernetes, Prometheus, Grafana, Ansible")
    p.down(4)
    heading("LANGUAGES")
    wrapped("Arabic (native), English (fluent), German (basic)", p.left)
    print(name, "last line at", round(p.y + step, 1), "of", H)
    p.save()


def dense(name, variant):
    """A dense one-page CV in the style many LaTeX templates produce: ALL-CAPS bold headings, a
    summary, "Role · Company" heads with the dates or project type right-aligned, en-dash bullets
    that wrap, a team on its own line or after a comma, link text that differs from its address,
    a project heading with its own name, and a Languages row laid out with tab stops."""
    p = Page(name, left=43, right=W - 43, top=H - 46)
    TR, TB = "Times-Roman", "Times-Bold"
    p.c.setFont(TB, 19)
    p.c.drawCentredString(W / 2, p.y, "LAYLA MANSOUR")
    p.down(15)
    parts = [
        ("Alexandria, Egypt", None),
        ("+20 122 333 4444", None),
        ("layla.mansour@example.com", "mailto:layla.mansour@example.com"),
        ("linkedin.com/in/layla-mansour", "https://www.linkedin.com/in/layla-mansour-5a7b9c11/"),
        ("github.com/laylam", "https://github.com/laylam"),
    ]
    sep = " | "
    total = sum(stringWidth(s, TR, 9) for s, _ in parts) + stringWidth(sep, TR, 9) * (len(parts) - 1)
    x = W / 2 - total / 2
    for i, (s, link) in enumerate(parts):
        x = p.text(s, x, font=TR, size=9, link=link)
        if i < len(parts) - 1:
            x = p.text(sep, x, font=TR, size=9)
    p.down(20)

    def heading(s):
        p.text(s, font=TB, size=12)
        p.c.line(p.left, p.y - 3, p.right, p.y - 3)
        p.down(15)

    def head(left, right, link=None):
        p.text(left, font=TB, size=10, link=link)
        p.right_text(right, font=TB, size=10)
        p.down(12)

    def plain(s):
        p.text(s, font=TR, size=10)
        p.down(12)

    def bullets(items):
        for b in items:
            lines = p.wrap(b, p.left + 16, p.right - p.left - 16, font=TR, size=10)
            p.text("\u2013 " + lines[0], p.left + 6, font=TR, size=10)
            p.down(12)
            for l in lines[1:]:
                p.text(l, p.left + 16, font=TR, size=10)
                p.down(12)
        p.down(3)

    def summary(text):
        for l in p.wrap(text, p.left, p.right - p.left, font=TR, size=10):
            plain(l)
        p.down(3)

    def education():
        heading("EDUCATION")
        head("B.Sc. Computer and Systems Engineering · Alexandria University", "2021 \u2013 2026 (Expected)")
        head("American Diploma · Nile Valley School", "Graduated 2021")
        p.down(3)

    def experience(inline_team):
        heading("EXPERIENCE")
        jobs = [
            ("Cloud Engineering Intern", "Orbit Telecom", "Network Automation Team", "Jun 2025 \u2013 Present", [
                "Automated provisioning for 120 virtual routers with Terraform and Ansible, cutting setup from two days to forty minutes per site.",
                "Wrote a Go service that streams interface counters to Prometheus and alerts on packet loss above two percent within thirty seconds.",
            ]),
            ("Data Engineering Intern", "Pharos Health", "Analytics Platform", "Jan 2025 \u2013 Feb 2025", [
                "Moved 14 nightly SQL reports to dbt models with tests, so analysts catch broken joins before the dashboards refresh each morning.",
            ]),
            ("Software Intern", "Delta Logistics", "", "Jul 2024 \u2013 Aug 2024", [
                "Built a Flask API for depot scanners that handles 3,000 parcels an hour and replaced a fragile spreadsheet upload process.",
            ]),
        ]
        for role, company, team, dates, items in jobs:
            org = f"{company}, {team}" if inline_team and team else company
            head(f"{role} · {org}", dates)
            if team and not inline_team:
                plain(team)
            bullets(items)

    def projects(title, items):
        heading(title)
        for name_, tech, kind, link, bl in items:
            head(f"{name_} · {tech}", kind, link=link)
            bullets(bl)

    def skills():
        heading("TECHNICAL SKILLS")
        plain("Languages: Python, Go, Java, SQL, TypeScript")
        plain("Cloud / DevOps: AWS (EC2, S3, Lambda), Terraform, Ansible, Docker, Kubernetes, Prometheus, Grafana,")
        p.text("GitHub Actions, Linux", p.left + 40, font=TR, size=10)
        p.down(12)
        plain("Data: PostgreSQL, dbt, Airflow, pandas, Spark")
        p.down(3)

    def languages():
        heading("LANGUAGES")
        x = p.left
        for s in ["Arabic (Native)", "English (Fluent)", "Spanish (Basic)"]:
            p.text(s, x, font=TR, size=10)
            x += 110
        p.down(12)

    heading("PROFESSIONAL SUMMARY")
    summary(
        "Final-year Computer and Systems Engineering student focused on cloud infrastructure and data pipelines, "
        "with hands-on work in automation and observability. Shipped 9 projects alone and in teams, and currently "
        "a Cloud Engineering Intern at Orbit Telecom after internships at Pharos Health and Delta Logistics."
    )
    education()
    tide = (
        "TideWatch \u2014 Coastal Sensor Dashboard",
        "Go, MQTT, TimescaleDB, React",
        "Personal Project, Live",
        "https://tidewatch.example.dev/#/map",
        [
            "Collects readings from 40 buoys over MQTT and stores two years of data in TimescaleDB with hourly rollups for fast charts.",
            "Serves a React dashboard that 60 fishermen check daily, with storm alerts sent by SMS when wave height passes three metres.",
        ],
    )
    clinic = (
        "Clinic Queue System",
        "MERN Stack · MongoDB, Express, React, Node.js · Scrum",
        "Academic Project",
        None,
        [
            "Built a booking and queue platform for a campus clinic serving 800 students across 4 roles (Students, Nurses, Doctors, Admins), with SMS reminders.",
        ],
    )
    forecast = (
        "Demand Forecasting Pipeline",
        "Python, Airflow, Prophet, PostgreSQL",
        "Academic Project",
        None,
        ["Forecast weekly demand for 300 products with Prophet in an Airflow pipeline, beating the naive baseline by 18 percent."],
    )
    if variant == "a":
        experience(inline_team=False)
        projects("PROJECTS", [tide, clinic])
    else:
        projects("DATA & CLOUD PROJECTS", [tide, clinic, forecast])
        experience(inline_team=True)
    skills()
    languages()
    p.save()


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    jake()
    shapes()
    two_column()
    dense("dense-a.pdf", "a")
    dense("dense-b.pdf", "b")
    full("full-page.pdf")
    print("wrote", sorted(f.name for f in OUT.glob("*.pdf")))
