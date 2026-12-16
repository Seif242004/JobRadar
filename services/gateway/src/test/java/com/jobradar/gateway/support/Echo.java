package com.jobradar.gateway.support;

import java.util.Map;

/** What a stub backend saw, as it echoes it back. */
public record Echo(String service, String method, String path, String query, Map<String, String> headers,
        String body) {

    public String header(String name) {
        return headers.get(name.toLowerCase(java.util.Locale.ROOT));
    }
}
