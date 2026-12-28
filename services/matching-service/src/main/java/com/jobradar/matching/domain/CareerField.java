package com.jobradar.matching.domain;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The kinds of work a person can look for. A title can belong to several ("Embedded Software Engineer" is tech
 * and mechatronics) or to none ("Graduate Program"), and only titles are read: descriptions name every
 * department of the employer.
 */
public enum CareerField {
    TECH, FINANCE, BUSINESS, MECHATRONICS;

    /** Words of a tech title. Broad: a person looking for tech work is also shown analyst and product roles. */
    private static final Pattern TECH_TITLE = Pattern.compile(
            "\\b(software|developer|programmer|programming|flutter|android|ios|back[- ]?end|front[- ]?end|full[- ]?stack"
                    + "|python|java|javascript|php|react|angular|node|\\.?net|data|ai|ml|llm|machine learning|deep learning"
                    + "|computer vision|devops|sre|cloud|qa|sqa|sdet|test(er|ing)?|embedded|firmware|game|unity|unreal|web|mobile"
                    + "|it|ict|information (technology|systems?|security)|technology|technical|tech|digital|cyber\\w*|soc"
                    + "|network\\w*|systems? (engineer|admin\\w*|analyst)|security (engineer|analyst|consultant)|database|dba"
                    + "|sap|microsoft|erp|crm|odoo|oracle|salesforce|dynamics|rpa|computer|analyst|analytics|bi|product (manager|owner|designer)"
                    + "|project (manager|coordinator)|scrum|agile|ux|ui|graphic|designer|r&d|research)\\b|مبرمج|برمجيات|مطور");

    private static final Pattern FINANCE_TITLE = Pattern.compile(
            "\\b(financ\\w*|fintech|account(ant|ants|ing)|accounts? (payables?|receivables?|assistant)|bookkeep\\w*|book keeper|audit\\w*|tax"
                    + "|taxation|treasury|payroll|fp&a|(financial|general ledger|gl|cost|budget|credit|investment|equity|pricing) "
                    + "(analyst|accountant|associate|officer|controller?|specialist|management|intern)|controlling|controllership"
                    + "|bank(ing|er)|investments?|equity research|corporate finance|actuar\\w*|underwrit\\w*|insurance|aml|kyc|(?<!cyber )risk (analyst|associate|officer|specialist|management)|risk & assurance"
                    + "|financial crime|valuation|wealth|portfolio (manager|analyst|associate)|(?<!it )asset management|fund|collections?"
                    + "|billing (accountant|analyst|specialist|officer|clerk)|invoic\\w*"
                    + "|trade finance|brokerage)\\b|محاسب|محاسبة|مالية|مراجع حسابات");

    private static final Pattern BUSINESS_TITLE = Pattern.compile(
            "\\b(business(?! continuity)|marketing|sales|commercial|e-?commerce|brand|branding|account (manager|executive|coordinator|management)"
                    + "|key accounts?|accounts? intern|vendor|inventory|stock controller|warehouse|area manager|facilities|customer (success|experience|insights?|service|support|care|onboarding)|partner care|tenant acquisition|retention|fleet|client (relations|services|success)"
                    + "|hr|human (resources|capital)|recruit\\w*|talent acquisition|people (operations|partner|experience)|procurement"
                    + "|purchasing|buyer|sourcing|supply chain|logistics|planner|merchandis\\w*|trade marketing"
                    + "|market (research|insights?|analyst)|social media|content (creator|marketing|specialist|strategist)|copywriter|seo"
                    + "|media (buyer|planner|buying)|public relations|pr|communications?|events?|partnerships?|strateg(y|ic|ist)"
                    + "|management (trainee|consult\\w*|associate)|project (manager|coordinator|management)|pmo"
                    + "|product (manager|owner|management|marketing)|office (manager|coordinator)|growth|category|retail"
                    + "|visiting (junior )?associate)\\b|تسويق|مبيعات|موارد بشرية|مشتريات");

    /** Words that mean business only where the title is not a technical one: "SAP Consultant", "Cloud Operations". */
    private static final Pattern BUSINESS_UNLESS_TECH = Pattern.compile(
            "\\b(consult(ant|ing)|operations?|planning|administrat\\w*|coordinator|support service)\\b");

    private static final Pattern MECHATRONICS_TITLE = Pattern.compile(
            "\\b(mechatronics?|mechanical|electro-?mechanical|electrical|electronics?|power (electronics|systems?|engineer)|robot\\w*"
                    + "|plc|scada|dcs|automation|instrumentation|controls?( system\\w*)? (engineer|engineering|technician|intern)"
                    + "|embedded|firmware|hardware|fpga|vlsi|automotive|hvac|mep|maintenance|manufactur\\w*|production"
                    + "|process engineer\\w*|industrial|cnc|cad|solidworks|autocad|commissioning|field service|field engineer|service engineer"
                    + "|plant|biomedical|quality (control|engineer\\w*|inspector)|reliability engineer|calibration|energy|solar|renewable\\w*"
                    + "|turbine|drives|low current|light current|(low|medium|high) voltage|switchgear|utilities)\\b|ميكانيك|كهرباء|ميكاترونكس");

    /** "Test automation", "RPA" and "marketing automation" have nothing to do with machines. */
    private static final Pattern OFFICE_AUTOMATION = Pattern.compile(
            "\\b(dr|disaster recovery|agents?|ml|test\\w*|qa|sqa|sdet|rpa|devops|cloud|crm|erp|sap|oracle|odoo|marketing|finance|pharmacist|software|web|it|business process|workflow|ai|data|content|media"
                    + "|video|game|support)\\b.*(automation|automotive|production|maintenance|manufacturing)"
                    + "|dr orchestration"
                    + "|automation (test\\w*|qa|anywhere|developer)|automation.*\\b(qa|test\\w*|selenium|crm|rpa)\\b"
                    + "|production support|site reliability");

    /** Work nobody here is looking for, whatever else its title says. */
    static final Pattern NEVER = Pattern.compile(
            "\\b(data entry|call cent(er|re)|contact cent(er|re)|tele-?sales|tele-?marketing|cashier|secretary|receptionist|real estate"
                    + "|property consultant|driver|waiter|barista|chef|cook|teller|promoter|store ?keeper|security guard"
                    + "|teacher|lecturer|pharmacist|nurse|legal|lawyer|paralegal|counsel|messenger"
                    // Piecework for training AI models, sold as a job for any profession.
                    + "|ai trainer|rater|annotators?|data annotation|audiobook|subject matter expert|physicians?)\\b"
                    + "|خدمة عملاء|كول سنتر|تيلي ?سيلز");

    /** A programme or an internship that names no department takes people from every field. */
    private static final Pattern OPEN_TO_ALL = Pattern.compile(
            "\\b(intern(ship)?s?|trainee|graduates?|fresh grad\\w*|early careers?|(summer|winter|talent|campus|student|rotational"
                    + "|leadership|young) (training|programme?|academy|internships?))\\b|تدريب|متدرب|حديث[يي] التخرج");

    /** A builder of systems, whatever the employer's sector: "Backend Engineer - Banking Sector" is no finance role. */
    private static final Pattern BUILDER = Pattern.compile(
            "\\b(developers?|engineer|architect|full[- ]?stack|data|application support|teacher)\\b");

    /** Who works on machines: "HR Manager (manufacturing)" and "Solar Sales Representative" do not. */
    private static final Pattern HANDS_ON = Pattern.compile("\\b(engineer\\w*|engr|technician|technical office|supervisor|mechatronics?)\\b");

    /** What the fields of a title are: empty when it names none. */
    public static Set<CareerField> of(String lowerTitle) {
        EnumSet<CareerField> fields = EnumSet.noneOf(CareerField.class);
        boolean finance = FINANCE_TITLE.matcher(lowerTitle).find() && !BUILDER.matcher(lowerTitle).find();
        // An "Investment Banking Analyst" is no more a tech role than a "Tax Associate" is.
        String forTech = finance ? lowerTitle.replaceAll("\\b(analyst|research)\\b", " ") : lowerTitle;
        boolean tech = TECH_TITLE.matcher(forTech).find();
        boolean business = BUSINESS_TITLE.matcher(lowerTitle).find();
        boolean mechatronics = MECHATRONICS_TITLE.matcher(lowerTitle).find() && !OFFICE_AUTOMATION.matcher(lowerTitle).find()
                && (!(finance || business) || HANDS_ON.matcher(lowerTitle).find());
        if (tech) {
            fields.add(TECH);
        }
        if (finance) {
            fields.add(FINANCE);
        }
        if (business || (!tech && !finance && !mechatronics && BUSINESS_UNLESS_TECH.matcher(lowerTitle).find())) {
            fields.add(BUSINESS);
        }
        if (mechatronics) {
            fields.add(MECHATRONICS);
        }
        return fields;
    }

    /**
     * Whether a title suits someone looking in {@code wanted} fields other than tech, which has rules of its own
     * ({@link EligibilityFilter}). A title that names no field counts only when it is a programme open to all.
     */
    static boolean suits(String lowerTitle, Collection<CareerField> wanted) {
        if (NEVER.matcher(lowerTitle).find()) {
            return false;
        }
        Set<CareerField> fields = of(lowerTitle);
        return fields.isEmpty() ? OPEN_TO_ALL.matcher(lowerTitle).find() : fields.stream().anyMatch(wanted::contains);
    }

    /** The field named so, or null for a name this version does not know. */
    static CareerField parse(String name) {
        for (CareerField field : values()) {
            if (field.name().equalsIgnoreCase(name == null ? "" : name.strip())) {
                return field;
            }
        }
        return null;
    }
}
