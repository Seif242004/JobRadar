package com.jobradar.ingestion.domain;

import com.jobradar.contracts.events.ApplyChannel;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides how a posting is applied to: an ATS form, a Google Form, an e-mail address or a plain web
 * page.
 *
 * <p>The apply URL decides first (an ATS host or a Google Form is unambiguous). Only when the URL is
 * a generic page (a job board, a careers site) may the description override it: a Google Form link
 * wins over an e-mail address, and an address counts only when an application cue ("send your CV",
 * "apply", "email") sits close to it; no-reply, support and privacy mailboxes never count. v1 let the
 * text override ATS links too, which turned Greenhouse postings with a "contact us" address into
 * e-mail postings; v2 keeps the ATS channel and records the address only as secondary information.
 */
public final class ApplyChannelDetector {

    /** Hosts (and their subdomains) of applicant tracking systems whose pages are application forms. */
    static final List<String> ATS_HOSTS = List.of(
            "greenhouse.io", "lever.co", "workable.com", "ashbyhq.com", "smartrecruiters.com", "recruitee.com",
            "bamboohr.com", "teamtailor.com", "myworkdayjobs.com", "comeet.com", "comeet.co", "breezy.hr",
            "jobvite.com", "icims.com", "taleo.net", "successfactors.com", "successfactors.eu", "personio.de",
            "personio.com", "zohorecruit.com", "applytojob.com", "pinpointhq.com", "jazzhr.com", "rippling-ats.com");

    private static final Pattern FORM = Pattern.compile(
            "https?://(?:docs\\.google\\.com/forms/[^\\s<>\"')\\]]+|forms\\.gle/[A-Za-z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+'-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern CUE = Pattern.compile(
            "send|email|e-mail|mail|apply|application|submit|forward|cv|resume|contact|reach|ارسل|أرسل|السيرة",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern IGNORED_LOCAL = Pattern.compile(
            "(?:no-?reply|do-?not-?reply|support|privacy|abuse|unsubscribe|postmaster|webmaster)", Pattern.CASE_INSENSITIVE);
    /** Characters before and after an address that may hold the application cue. */
    private static final int WINDOW = 80;

    /** An apply method found in a posting's text. */
    public record TextMethod(ApplyChannel channel, String target) {}

    private ApplyChannelDetector() {}

    public static ApplyTarget detect(ApplyChannel hint, String rawApplyUrl, String description) {
        String url = PostingNormalizer.applyUrl(rawApplyUrl);
        String email = null;
        if (url != null && !PostingNormalizer.isHttpUrl(url)) {
            email = emailOf(url);
            url = null;
        }
        Optional<TextMethod> fromText = fromText(description);
        String textEmail = fromText.filter(m -> m.channel() == ApplyChannel.EMAIL).map(TextMethod::target).orElse(null);

        if (email != null) {
            return new ApplyTarget(ApplyChannel.EMAIL, null, email, null);
        }
        ApplyChannel fromUrl = classify(url, hint);
        if (fromUrl == ApplyChannel.ATS || fromUrl == ApplyChannel.GOOGLE_FORM) {
            return new ApplyTarget(fromUrl, url, textEmail, url);
        }
        if (fromText.isPresent() && fromText.get().channel() == ApplyChannel.GOOGLE_FORM) {
            return new ApplyTarget(ApplyChannel.GOOGLE_FORM, PostingNormalizer.applyUrl(fromText.get().target()), null, url);
        }
        if (textEmail != null) {
            return new ApplyTarget(ApplyChannel.EMAIL, url, textEmail, url);
        }
        return new ApplyTarget(fromUrl, url, null, url);
    }

    /** The channel a URL alone implies. A source's ATS hint covers ATS forms on company domains. */
    static ApplyChannel classify(String url, ApplyChannel hint) {
        if (url == null) {
            return ApplyChannel.UNKNOWN;
        }
        if (FORM.matcher(url).lookingAt()) {
            return ApplyChannel.GOOGLE_FORM;
        }
        String host = host(url);
        if (host != null && ATS_HOSTS.stream().anyMatch(ats -> host.equals(ats) || host.endsWith("." + ats))) {
            return ApplyChannel.ATS;
        }
        return hint == ApplyChannel.ATS ? ApplyChannel.ATS : ApplyChannel.WEB;
    }

    /** A Google Form link, else an e-mail address next to an application cue; empty when the text names neither. */
    public static Optional<TextMethod> fromText(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher form = FORM.matcher(text);
        if (form.find()) {
            return Optional.of(new TextMethod(ApplyChannel.GOOGLE_FORM, form.group()));
        }
        Matcher email = EMAIL.matcher(text);
        while (email.find()) {
            String address = email.group();
            String local = address.substring(0, address.indexOf('@'));
            if (IGNORED_LOCAL.matcher(local).find() || address.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpg|gif|svg)$")) {
                continue;
            }
            int from = Math.max(0, email.start() - WINDOW);
            int to = Math.min(text.length(), email.end() + WINDOW);
            String around = text.substring(from, email.start()) + " " + text.substring(email.end(), to);
            if (CUE.matcher(around).find()) {
                return Optional.of(new TextMethod(ApplyChannel.EMAIL, address.toLowerCase(Locale.ROOT)));
            }
        }
        return Optional.empty();
    }

    private static String emailOf(String value) {
        String address = value.toLowerCase(Locale.ROOT).replaceFirst("^mailto:", "");
        int query = address.indexOf('?');
        if (query >= 0) {
            address = address.substring(0, query);
        }
        return EMAIL.matcher(address).matches() ? address : null;
    }

    static String host(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
