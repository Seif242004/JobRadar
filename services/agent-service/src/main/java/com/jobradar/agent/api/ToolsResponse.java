package com.jobradar.agent.api;

import com.jobradar.agent.application.view.ToolView;
import java.util.List;

record ToolsResponse(List<ToolView> items) {}
