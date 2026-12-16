package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.domain.Attempt;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.Usage;
import java.util.List;

/** The gateway's answer to {@code POST /v1/chat} (and the {@code done} event of a stream). */
public record ChatResult(String id, String provider, String model, ChatMessage message, FinishReason finishReason,
        Usage usage, List<Attempt> attempts, boolean cached) {}
