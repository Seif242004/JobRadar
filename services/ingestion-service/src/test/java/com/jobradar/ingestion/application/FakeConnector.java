package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceConnector;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** A connector whose answer each test sets. */
class FakeConnector implements SourceConnector {

    private final String type;
    private final boolean complete;
    boolean configured = true;
    Function<SourceDefinition, List<RawPosting>> answer = s -> List.of();
    final List<String> fetched = new ArrayList<>();

    FakeConnector(String type, boolean complete) {
        this.type = type;
        this.complete = complete;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public boolean completeListing() {
        return complete;
    }

    @Override
    public boolean configured() {
        return configured;
    }

    @Override
    public List<RawPosting> fetch(SourceDefinition source) {
        fetched.add(source.key());
        return answer.apply(source);
    }
}
