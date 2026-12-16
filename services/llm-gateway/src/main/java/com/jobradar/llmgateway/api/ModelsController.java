package com.jobradar.llmgateway.api;

import com.jobradar.llmgateway.application.ModelCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The provider and model catalog with live availability. Service tokens only (scope internal). */
@RestController
@Tag(name = "models")
class ModelsController {

    private final ModelCatalogService catalog;

    public ModelsController(ModelCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/v1/models")
    @Operation(summary = "Providers, whether each is enabled, circuit state, models, capabilities and prices; routes")
    public ModelCatalogService.Catalog models() {
        return catalog.catalog();
    }
}
