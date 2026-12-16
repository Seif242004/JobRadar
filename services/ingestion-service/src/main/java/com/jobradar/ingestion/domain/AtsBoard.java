package com.jobradar.ingestion.domain;

/**
 * A company job board on an ATS.
 *
 * @param atsType    greenhouse, lever, ashby, workable, smartrecruiters, recruitee, breezy, personio or workday
 * @param boardToken the board's public identifier on that ATS
 */
public record AtsBoard(String atsType, String boardToken) {}
