package com.triagedeck.learn.api;

import java.util.UUID;

public record LearnKnowledgePointView(UUID id, String code, String name, String description) {
}
