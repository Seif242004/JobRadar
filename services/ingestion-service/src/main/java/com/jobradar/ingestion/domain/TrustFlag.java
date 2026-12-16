package com.jobradar.ingestion.domain;

/** Signals that a posting may be fake or exploitative. Each lowers the trust score by its configured weight. */
public enum TrustFlag {
    /** Asks the candidate to pay: registration, training or interview fees. */
    PAY_TO_APPLY,
    /** Multi-level marketing language: "be your own boss", "unlimited income". */
    MLM,
    /** The only way to apply is a WhatsApp or Telegram chat. */
    CONTACT_ONLY_WHATSAPP_OR_TELEGRAM,
    /** A named company that collects applications on a free webmail address. */
    FREE_EMAIL_DOMAIN_FOR_COMPANY,
    /** Pay far above the market for the stated experience, or quoted per day or week. */
    UNREALISTIC_PAY,
    /** No employer named, or "Confidential". */
    NO_COMPANY,
    /** A description too short to describe a real job. */
    VAGUE_DESCRIPTION,
    /** Link shorteners, raw IP hosts or punycode look-alike hosts in the apply link or text. */
    SUSPICIOUS_URL,
    /** Added when the score falls below the threshold: the posting is stored and served, but marked. */
    LOW_TRUST
}
