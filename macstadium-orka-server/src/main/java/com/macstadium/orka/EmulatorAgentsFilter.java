package com.macstadium.orka;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import jetbrains.buildServer.serverSide.SBuildAgent;
import jetbrains.buildServer.serverSide.buildDistribution.AgentsFilterContext;
import jetbrains.buildServer.serverSide.buildDistribution.AgentsFilterResult;
import jetbrains.buildServer.serverSide.buildDistribution.SimpleWaitReason;
import jetbrains.buildServer.serverSide.buildDistribution.StartingBuildAgentsFilter;

import org.jetbrains.annotations.NotNull;

/**
 * Keeps builds off an agent whose emulators are still deploying. This only matters in daemon mode, where the agent
 * registers by itself; over SSH the server starts the agent after the emulators are up.
 */
public class EmulatorAgentsFilter implements StartingBuildAgentsFilter {
    static final String WAIT_REASON = "Waiting for the agent's Android emulators to deploy";

    private final EmulatorRegistry registry;

    public EmulatorAgentsFilter(@NotNull final EmulatorRegistry registry) {
        this.registry = registry;
    }

    @NotNull
    @Override
    public AgentsFilterResult filterAgents(@NotNull final AgentsFilterContext context) {
        AgentsFilterResult result = new AgentsFilterResult();
        Collection<SBuildAgent> agents = context.getAgentsForStartingBuild();

        List<SBuildAgent> ready = new ArrayList<SBuildAgent>();
        for (SBuildAgent agent : agents) {
            String instanceId = agent.getConfigurationParameters().get(CommonConstants.INSTANCE_ID_PARAM_NAME);
            if (!this.registry.isPending(instanceId)) {
                ready.add(agent);
            }
        }

        // An untouched result leaves the agents as they are, so nothing changes for builds without a waiting agent.
        if (ready.size() != agents.size()) {
            result.setFilteredConnectedAgents(ready);
            if (ready.isEmpty()) {
                result.setWaitReason(new SimpleWaitReason(WAIT_REASON));
            }
        }
        return result;
    }
}
