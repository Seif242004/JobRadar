package com.jobradar.ingestion.domain;

/** The pure part of the pipeline: normalise, detect the apply channel, score trust. */
public final class PostingPreparer {

    private final TrustScorer trustScorer;
    private final int maxDescriptionChars;

    public PostingPreparer(TrustScorer trustScorer, int maxDescriptionChars) {
        this.trustScorer = trustScorer;
        this.maxDescriptionChars = maxDescriptionChars;
    }

    public PreparedPosting prepare(RawPosting raw) {
        String title = singleLine(raw.title());
        if (title == null) {
            throw new IllegalArgumentException("a posting needs a title");
        }
        String company = singleLine(raw.companyName());
        String location = singleLine(raw.location());
        String description = HtmlText.blankToNull(raw.description());
        if (description != null && description.length() > maxDescriptionChars) {
            // Matching and embeddings need the start of a posting; the rest is boilerplate in practice.
            description = description.substring(0, maxDescriptionChars);
        }
        ApplyTarget apply = ApplyChannelDetector.detect(raw.channelHint(), raw.applyUrl(), description);
        Level level = PostingNormalizer.level(title);
        TrustAssessment trust = trustScorer.assess(new TrustScorer.Input(
                company, title, description, apply.applyUrl(), apply.applyEmail(), level));
        return new PreparedPosting(
                raw.source(),
                raw.externalId(),
                company,
                company == null ? null : PostingNormalizer.companyKey(company),
                title,
                location,
                PostingNormalizer.remotePolicy(raw.remotePolicy(), title, location),
                level,
                PostingNormalizer.jobType(raw.jobTypeHint(), title),
                description,
                apply,
                PostingNormalizer.contentHash(company, title, location),
                raw.postedAt(),
                raw.deadline(),
                trust);
    }

    /** One line, with the "&amp" that some boards leave in a title read as the "&" it stands for. */
    private static String singleLine(String value) {
        return value == null ? null : HtmlText.blankToNull(value.replaceAll("\\s+", " ").replaceAll("&amp;?(?= |$)", "&"));
    }
}
