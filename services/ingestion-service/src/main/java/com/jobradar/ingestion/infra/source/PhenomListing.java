package com.jobradar.ingestion.infra.source;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The search page of a career site on Phenom (Mastercard, ABB, P&G, BCG, Cisco, HPE, DHL and many more).
 * The page draws its list with a script, from data that the server puts in the page itself:
 * {@code "eagerLoadRefineSearch":{"totalHits":2,"data":{"jobs":[{"jobId":..,"title":..,"country":..}]}}}.
 */
final class PhenomListing {

    private static final String DATA = "\"eagerLoadRefineSearch\":";
    private static final String SEARCH = "/search-results";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PhenomListing() {}

    /**
     * @param country keeps the jobs whose country is this one; null keeps all. The search itself also finds
     *                jobs elsewhere that only mention the word
     * @return the address and title of each job, in the page's order; empty when the page is not a Phenom search
     */
    static Map<String, String> jobs(URI page, String body, String country) {
        Map<String, String> found = new LinkedHashMap<>();
        int data = body.indexOf(DATA);
        int search = page.toString().indexOf(SEARCH);
        if (data < 0 || search < 0) {
            return found;
        }
        String site = page.toString().substring(0, search);
        JsonNode results;
        try {
            // Reads one value and stops: the page's script goes on after it.
            results = JSON.readerFor(JsonNode.class).without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(body.substring(data + DATA.length()));
        } catch (JacksonException e) {
            return found;
        }
        for (JsonNode job : results.path("data").path("jobs")) {
            String id = job.path("jobId").asString("");
            String title = job.path("title").asString("").strip();
            if (!id.isEmpty() && !title.isEmpty()
                    && (country == null || country.equalsIgnoreCase(job.path("country").asString("")))) {
                found.put(site + "/job/" + GreenhouseConnector.encode(id), title);
            }
        }
        return found;
    }
}
