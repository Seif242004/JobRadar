package com.jobradar.tailoring.domain.cv;

import java.util.List;
import java.util.UUID;

/**
 * A CV ready to render. Every string in it was copied from the user's profile (header or bullets);
 * the renderers lay it out and add nothing but the fixed section headings.
 *
 * @param bulletIds the bullets on the CV, in rank order (the order the page-fit step trims from)
 */
public record CvDocument(String name, String headline, List<Contact> contacts, List<CvSection> sections,
        List<UUID> bulletIds) {

    public CvDocument {
        contacts = List.copyOf(contacts);
        sections = List.copyOf(sections);
        bulletIds = List.copyOf(bulletIds);
    }

    /** One item of the contact line; {@code url} makes it a link in the PDF, the text stays readable. */
    public record Contact(String text, String url) {}

    /** A job, project or school: heading on the left, dates on the right, optional sub-heading, bullets. */
    public record Entry(String title, String dates, String subtitle, List<String> bullets) {
        public Entry {
            bullets = List.copyOf(bullets);
        }
    }

    /** A section of the CV; the kinds are closed, so a renderer can handle each exhaustively. */
    public sealed interface CvSection permits EntriesSection, SkillsSection, LinesSection {
        String title();
    }

    /** Headed entries with bullets (Education, Experience, Projects). */
    public record EntriesSection(String title, List<Entry> entries) implements CvSection {
        public EntriesSection {
            entries = List.copyOf(entries);
        }
    }

    /** Rows like "Languages: Java, Python"; the part before the first ": " is printed bold. */
    public record SkillsSection(String title, List<String> rows) implements CvSection {
        public SkillsSection {
            rows = List.copyOf(rows);
        }
    }

    /** Plain lines (Awards, Additional). */
    public record LinesSection(String title, List<String> lines) implements CvSection {
        public LinesSection {
            lines = List.copyOf(lines);
        }
    }
}
