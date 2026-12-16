package com.jobradar.profile.domain;

/**
 * Print details of a bullet group (one job or project): its dates and sub-heading. Bullets only carry
 * the group name; tailoring needs these to render the group's heading line.
 */
public record GroupDetail(String name, String dates, String subtitle) {}
