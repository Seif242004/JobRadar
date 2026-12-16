package com.jobradar.ingestion.application;

import com.jobradar.ingestion.application.port.SourceConnector;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Finds the connector for a source's {@code type}. */
@Component
public class ConnectorRegistry {

    private final Map<String, SourceConnector> byType;

    public ConnectorRegistry(List<SourceConnector> connectors) {
        this.byType = connectors.stream().collect(Collectors.toUnmodifiableMap(SourceConnector::type, Function.identity()));
    }

    public Optional<SourceConnector> find(String type) {
        return Optional.ofNullable(byType.get(type));
    }
}
