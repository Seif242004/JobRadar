package com.jobradar.ingestion.domain;

import java.net.URI;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scam and fake-job detection, inspired by job boards that hide fraudulent listings. Every rule is a
 * transparent text heuristic with a configurable weight: the score starts at 1.0 and each flag
 * subtracts its weight. Low-trust postings are still stored (the user can see why they are marked);
 * matching reads the score over the internal API and can demote them.
 *
 * <p>Rules look at English and Egyptian Arabic phrasing, because that is where the postings come
 * from. Phrases that are usually reassuring ("no fees", "بدون رسوم") are not counted as fees.
 */
public final class TrustScorer {

    private static final Pattern PAY_TO_APPLY = Pattern.compile(
            "(?iu)registration fees?|training fees?|application fees?|processing fees?|interview fees?|placement fees?"
                    + "|pay (?:a |the )?(?:small |one[- ]time )?fees?|pay (?:for|before) (?:the |your )?(?:interview|training|course|kit|visa)"
                    + "|(?:refundable )?security deposit|deposit (?:is )?required|send (?:the )?money"
                    + "|رسوم|ادفع|يدفع|دفع مبلغ|مقابل مادي|تأمين مسترد|مصاريف (?:تدريب|تسجيل|ملف)");
    private static final Pattern FEE_NEGATION = Pattern.compile(
            "(?iu)(?:^|[\\s,.(])(?:no|without|zero|free of|never|not|don'?t|بدون|بلا|لا|مجانا|مجاناً|غير)\\s+(?:\\S+\\s+){0,2}$");

    private static final Pattern MLM = Pattern.compile(
            "(?iu)network marketing|multi[- ]level marketing|\\bmlm\\b|be your own boss|unlimited (?:income|earnings?|earning potential)"
                    + "|financial freedom|recruit (?:your )?(?:friends|family|team members)|pyramid|passive income|downline"
                    + "|تسويق شبكي|التسويق الشبكي|دخل غير محدود|كن مدير نفسك|ربح غير محدود");

    private static final Pattern MESSENGER = Pattern.compile(
            "(?iu)whats ?app|wa\\.me/|telegram|t\\.me/|واتس|واتساب|تليجرام|تيليجرام|تلجرام");
    private static final Set<String> MESSENGER_HOSTS = Set.of("wa.me", "api.whatsapp.com", "chat.whatsapp.com", "t.me", "telegram.me");

    private static final Set<String> FREE_MAIL = Set.of(
            "gmail.com", "googlemail.com", "yahoo.com", "yahoo.co.uk", "hotmail.com", "outlook.com", "live.com", "msn.com",
            "icloud.com", "aol.com", "mail.com", "yandex.com", "protonmail.com", "proton.me", "gmx.com", "zoho.com");

    private static final Pattern CONFIDENTIAL = Pattern.compile(
            "(?iu)^(?:confidential|company confidential|undisclosed|private|n/?a|سري|شركة كبرى|شركة كبيرة)$");

    private static final Set<String> SHORTENERS = Set.of(
            "bit.ly", "tinyurl.com", "goo.gl", "t.co", "ow.ly", "is.gd", "buff.ly", "cutt.ly", "rebrand.ly", "shorturl.at",
            "rb.gy", "tiny.cc", "s.id", "shorte.st", "adf.ly", "bit.do", "v.gd", "lnkd.in");
    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"')\\]]+");
    private static final Pattern BARE_SHORT_LINK = Pattern.compile(
            "(?i)(?<![\\w.])(bit\\.ly|tinyurl\\.com|cutt\\.ly|rb\\.gy|shorturl\\.at|tiny\\.cc|is\\.gd)/\\w+");
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(?:\\.\\d{1,3}){3}$");

    private static final Pattern NO_EXPERIENCE = Pattern.compile(
            "(?iu)no (?:prior |previous )?experience|without experience|zero experience|no qualifications? (?:needed|required)"
                    + "|experience not required|بدون خبرة|لا يشترط(?: وجود)? خبرة|بدون مؤهل");
    private static final Pattern QUICK_MONEY = Pattern.compile(
            "(?iu)easy money|get rich|make money fast|earn money from home|quick cash|ربح سريع|اربح من البيت|اربح من المنزل");
    private static final Pattern MONEY = Pattern.compile(
            "(?iu)(?:(?<cur1>us\\$|\\$|usd|egp|e£|l\\.e\\.?|€|eur|£|gbp|aed|sar)\\s?(?<num1>\\d{1,3}(?:[,.\\s]\\d{3})+|\\d+(?:\\.\\d+)?)\\s?(?<k1>k\\b)?"
                    + "|(?<num2>\\d{1,3}(?:[,.\\s]\\d{3})+|\\d+(?:\\.\\d+)?)\\s?(?<k2>k\\b)?\\s?(?<cur2>usd|dollars?|egp|l\\.e\\.?|pounds?|جنيه|ج\\.م|eur|euros?|aed|dirhams?|sar|riyals?|\\$))"
                    + "(?<tail>[^\\n]{0,25})");
    private static final Pattern PER_HOUR = Pattern.compile("(?iu)(?:per|an|/|a)\\s?(?:hour|hr)\\b|hourly|في الساعة");
    private static final Pattern PER_DAY = Pattern.compile("(?iu)(?:per|a|/|each|every)\\s?day\\b|daily|يوميا|يومياً|في اليوم");
    private static final Pattern PER_WEEK = Pattern.compile("(?iu)(?:per|a|/|each|every)\\s?week\\b|weekly|اسبوعيا|أسبوعيا|في الاسبوع");
    private static final Pattern PER_YEAR = Pattern.compile("(?iu)(?:per|a|/)\\s?(?:year|annum)\\b|yearly|annual|سنويا");

    private final TrustWeights weights;

    public TrustScorer(TrustWeights weights) {
        this.weights = weights;
    }

    /** What the scorer looks at. Any field may be null. */
    public record Input(String companyName, String title, String description, String applyUrl, String applyEmail,
            Level level) {}

    public TrustAssessment assess(Input input) {
        String text = (nullToEmpty(input.title()) + "\n" + nullToEmpty(input.description())).strip();
        Set<TrustFlag> flags = EnumSet.noneOf(TrustFlag.class);

        if (paysToApply(text)) {
            flags.add(TrustFlag.PAY_TO_APPLY);
        }
        if (MLM.matcher(text).find()) {
            flags.add(TrustFlag.MLM);
        }
        if (contactOnlyByMessenger(text, input.applyUrl(), input.applyEmail())) {
            flags.add(TrustFlag.CONTACT_ONLY_WHATSAPP_OR_TELEGRAM);
        }
        boolean noCompany = noCompany(input.companyName());
        if (noCompany) {
            flags.add(TrustFlag.NO_COMPANY);
        } else if (freeMail(input.applyEmail())) {
            flags.add(TrustFlag.FREE_EMAIL_DOMAIN_FOR_COMPANY);
        }
        if (unrealisticPay(text, input.level())) {
            flags.add(TrustFlag.UNREALISTIC_PAY);
        }
        if (input.description() != null && input.description().strip().length() < weights.minDescriptionChars()) {
            flags.add(TrustFlag.VAGUE_DESCRIPTION);
        }
        if (suspiciousUrl(input.applyUrl(), input.description())) {
            flags.add(TrustFlag.SUSPICIOUS_URL);
        }

        double score = 1.0;
        for (TrustFlag flag : flags) {
            score -= weights.weight(flag);
        }
        score = Math.round(Math.max(0.0, Math.min(1.0, score)) * 100) / 100.0;
        if (weights.isLowTrust(score, flags)) {
            flags.add(TrustFlag.LOW_TRUST);
        }
        return new TrustAssessment(score, new ArrayList<>(flags));
    }

    static boolean paysToApply(String text) {
        Matcher matcher = PAY_TO_APPLY.matcher(text);
        while (matcher.find()) {
            String before = text.substring(Math.max(0, matcher.start() - 20), matcher.start());
            if (!FEE_NEGATION.matcher(before).find()) {
                return true;
            }
        }
        return false;
    }

    static boolean contactOnlyByMessenger(String text, String applyUrl, String applyEmail) {
        String host = host(applyUrl);
        if (host != null && MESSENGER_HOSTS.contains(host)) {
            return true;
        }
        boolean otherWayToApply = (host != null) || (applyEmail != null && !applyEmail.isBlank());
        return !otherWayToApply && MESSENGER.matcher(text).find();
    }

    static boolean noCompany(String companyName) {
        return companyName == null || companyName.isBlank() || CONFIDENTIAL.matcher(companyName.strip()).matches();
    }

    static boolean freeMail(String email) {
        if (email == null || email.indexOf('@') < 0) {
            return false;
        }
        return FREE_MAIL.contains(email.substring(email.indexOf('@') + 1).toLowerCase(Locale.ROOT).strip());
    }

    boolean unrealisticPay(String text, Level level) {
        boolean noExperience = level == Level.INTERN || NO_EXPERIENCE.matcher(text).find();
        boolean quickMoney = QUICK_MONEY.matcher(text).find();
        Matcher money = MONEY.matcher(text);
        while (money.find()) {
            Double monthlyUsd = monthlyUsd(money);
            if (monthlyUsd == null) {
                continue;
            }
            String tail = money.group("tail");
            boolean perDayOrWeek = PER_DAY.matcher(tail).find() || PER_WEEK.matcher(tail).find();
            if (noExperience && monthlyUsd >= weights.unrealisticMonthlyUsd()) {
                return true;
            }
            // "Earn $300 a day from home": pay quoted per day or week is a classic lure on its own.
            if (perDayOrWeek && monthlyUsd >= 2 * weights.unrealisticMonthlyUsd()) {
                return true;
            }
            if (quickMoney && monthlyUsd >= weights.unrealisticMonthlyUsd() / 2) {
                return true;
            }
        }
        return false;
    }

    /** USD-equivalent monthly amount of one money mention; null when it cannot be read. Rates are rough on purpose. */
    static Double monthlyUsd(Matcher money) {
        String number = money.group("num1") != null ? money.group("num1") : money.group("num2");
        String currency = (money.group("cur1") != null ? money.group("cur1") : money.group("cur2")).toLowerCase(Locale.ROOT);
        boolean thousands = money.group("k1") != null || money.group("k2") != null;
        double amount;
        try {
            String digits = number.matches("\\d{1,3}(?:[,.\\s]\\d{3})+") ? number.replaceAll("[,.\\s]", "") : number;
            amount = Double.parseDouble(digits);
        } catch (NumberFormatException e) {
            return null;
        }
        if (thousands) {
            amount *= 1000;
        }
        double toUsd = switch (currency) {
            case "egp", "e£", "l.e", "l.e.", "pound", "pounds", "جنيه", "ج.م" -> 0.02;
            case "€", "eur", "euro", "euros" -> 1.08;
            case "£", "gbp" -> 1.27;
            case "aed", "dirham", "dirhams", "sar", "riyal", "riyals" -> 0.27;
            default -> 1.0;
        };
        String tail = money.group("tail");
        double perMonth;
        if (PER_HOUR.matcher(tail).find()) {
            perMonth = 160;
        } else if (PER_DAY.matcher(tail).find()) {
            perMonth = 22;
        } else if (PER_WEEK.matcher(tail).find()) {
            perMonth = 4.33;
        } else if (PER_YEAR.matcher(tail).find()) {
            perMonth = 1.0 / 12;
        } else {
            perMonth = 1;
        }
        return amount * toUsd * perMonth;
    }

    static boolean suspiciousUrl(String applyUrl, String description) {
        List<String> urls = new ArrayList<>();
        if (applyUrl != null) {
            urls.add(applyUrl);
        }
        if (description != null) {
            Matcher matcher = URL.matcher(description);
            while (matcher.find()) {
                urls.add(matcher.group());
            }
            if (BARE_SHORT_LINK.matcher(description).find()) {
                return true;
            }
        }
        for (String url : urls) {
            String host = host(url);
            if (host == null) {
                continue;
            }
            if (SHORTENERS.contains(host) || IPV4.matcher(host).matches() || host.startsWith("[")
                    || host.contains("xn--")) {
                return true;
            }
        }
        return false;
    }

    private static String host(String url) {
        if (url == null || !PostingNormalizer.isHttpUrl(url.strip())) {
            return null;
        }
        try {
            String host = URI.create(url.strip()).getHost();
            if (host == null) {
                // URI drops hosts it cannot parse (for example IPv6 without brackets); read the authority instead.
                String authority = URI.create(url.strip()).getRawAuthority();
                return authority == null ? null : authority.toLowerCase(Locale.ROOT);
            }
            return host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
