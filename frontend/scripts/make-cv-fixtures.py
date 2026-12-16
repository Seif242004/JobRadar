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


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    jake()
    shapes()
    two_column()
    print("wrote", sorted(f.name for f in OUT.glob("*.pdf")))
