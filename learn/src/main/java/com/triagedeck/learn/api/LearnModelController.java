package com.triagedeck.learn.api;

import com.triagedeck.platform.model.ModelGateway;
import com.triagedeck.platform.security.RequirePermission;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 可选模型列表（ADR-0050 §0.4）。 */
@RestController
public class LearnModelController {

    private final ModelGateway modelGateway;

    public LearnModelController(ModelGateway modelGateway) {
        this.modelGateway = modelGateway;
    }

    @GetMapping("/api/learn/models")
    @RequirePermission(obj = "learn", act = "read")
    public LearnModelsView models() {
        return new LearnModelsView(modelGateway.defaultModelId(), modelGateway.availableModels());
    }
}
