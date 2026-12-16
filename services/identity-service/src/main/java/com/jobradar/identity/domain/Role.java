package com.jobradar.identity.domain;

/** What a user may do. Every account has {@link #USER}; operators also hold {@link #ADMIN}. */
public enum Role {
    USER,
    ADMIN
}
