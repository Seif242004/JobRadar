package com.jobradar.profile.domain.cv;

import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Texts;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Recognises section headings in English, French, German, Spanish and Arabic, whatever their case,
 * accents, trailing colon or letter-spacing ("E X P E R I E N C E").
 */
public final class SectionHeadings {

    private static final int MAX_HEADING_LENGTH = 45;

    private static final Map<String, HeadingKind> HEADINGS = new HashMap<>();

    static {
        section(BulletSection.EXPERIENCE, "experience", "experiences", "work experience", "professional experience",
                "employment", "employment history", "work history", "career history", "internships",
                "internship experience", "relevant experience", "work and internships", "career experience",
                "practical experience", "internship", "internships and training", "internships and trainings",
                "training and internships", "summer training", "summer internships", "practical training",
                "professional training", "field training", "industrial training", "work experience and internships",
                "work experience and training", "professional background",
                "experience professionnelle", "experiences professionnelles", "berufserfahrung", "erfahrung",
                "experiencia", "experiencia laboral", "experiencia profesional", "الخبرات", "الخبرة",
                "الخبرة العملية", "الخبرات العملية");
        section(BulletSection.PROJECT, "projects", "project", "personal projects", "academic projects",
                "selected projects", "key projects", "side projects", "technical projects", "university projects",
                "projects and research", "graduation project", "graduation projects", "course projects",
                "engineering projects", "projets", "projets personnels", "projekte", "proyectos", "المشاريع",
                "مشاريع");
        section(BulletSection.EDUCATION, "education", "academic background", "education and training",
                "academics", "qualifications", "academic qualifications", "academic history", "academic education",
                "educational background", "educational qualifications", "education and qualifications", "formation", "education et formation", "ausbildung", "bildung",
                "educacion", "formacion", "التعليم", "المؤهلات", "المؤهلات العلمية");
        section(BulletSection.SKILL, "skills", "technical skills", "core skills", "key skills", "skills and tools",
                "technologies", "tech stack", "tools", "tools and technologies", "competencies",
                "core competencies", "skills and competencies", "skills and abilities", "computer skills",
                "software skills", "it skills", "soft skills", "personal skills", "professional skills",
                "interpersonal skills", "technical expertise", "areas of expertise", "tools and software",
                "skills and technologies", "skills and interests", "competences",
                "competences techniques", "kenntnisse", "fahigkeiten", "habilidades", "conocimientos",
                "المهارات", "مهارات", "المهارات التقنية");
        section(BulletSection.AWARD, "awards", "honors", "honours", "awards and honors", "honors and awards",
                "achievements", "accomplishments", "certifications", "certificates", "licenses and certifications",
                "certifications and awards", "courses and certifications", "courses and certificates",
                "certifications and courses", "certificates and courses", "professional certifications",
                "professional certificates", "awards and achievements", "prix", "distinctions", "auszeichnungen",
                "premios", "الجوائز", "الشهادات", "الإنجازات");
        section(BulletSection.OTHER, "volunteering", "volunteer experience", "volunteer work", "leadership",
                "leadership and activities", "activities", "extracurricular activities", "extracurriculars",
                "extra curricular activities", "student activities", "volunteering activities", "publications", "courses",
                "relevant coursework", "coursework", "training", "trainings", "training courses", "courses and training",
                "training and courses", "workshops", "research",
                "benevolat", "activites", "actividades", "الأنشطة", "التطوع");
        put(new HeadingKind.Languages(), "languages", "language skills", "language", "langues", "sprachen",
                "idiomas", "اللغات");
        put(new HeadingKind.Skip(), "summary", "profile", "professional summary", "about", "about me", "objective",
                "career objective", "career summary", "executive summary", "personal profile", "personal statement",
                "personal data", "personal details", "interests", "hobbies", "references", "personal information", "contact",
                "contact information", "contact details", "resume", "curriculum vitae", "profil", "perfil",
                "zusammenfassung", "resumen", "الملخص", "نبذة", "الهوايات");
    }

    private SectionHeadings() {}

    /** The heading kind if the line is a heading and nothing else. */
    public static Optional<HeadingKind> match(String line) {
        if (line == null || line.isBlank() || line.length() > MAX_HEADING_LENGTH) {
            return Optional.empty();
        }
        return Optional.ofNullable(HEADINGS.get(normalize(line)));
    }

    /** Folds case and accents, maps "&" to "and", drops punctuation and joins letter-spaced words. */
    static String normalize(String line) {
        String folded = Texts.fold(line).replace("&", " and ").replaceAll("[^\\p{L}\\p{N}\\s]", " ");
        List<String> tokens = List.of(folded.strip().split("\\s+"));
        boolean letterSpaced = tokens.size() > 2 && tokens.stream().allMatch(t -> t.length() == 1);
        return letterSpaced ? String.join("", tokens) : String.join(" ", tokens);
    }

    private static void section(BulletSection section, String... names) {
        put(new HeadingKind.Section(section), names);
    }

    private static void put(HeadingKind kind, String... names) {
        for (String name : names) {
            HEADINGS.put(normalize(name), kind);
        }
    }
}
