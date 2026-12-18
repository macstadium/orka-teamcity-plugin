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
 * Keeps builds off an agent that does not have all of its emulators. This matters in daemon mode, where the agent
 * registers by itself, and after a server restart, when the server has to find the emulators again.
 *
 * <p>The agent reports the emulator configs its VM was deployed with. An agent that reports some is held until the
 * registry holds that many emulators for its VM, so a VM the registry does not know is held and not let through.
 * This runs for every build the queue tries to start, so it never calls Orka. For a VM the registry does not know
 * it leaves a request there, which the cloud profile's periodic check answers by looking the emulators up.
 */
public class EmulatorAgentsFilter implements StartingBuildAgentsFilter {
    static final String WAIT_REASON = "Waiting for the agent's Android emulators to be ready";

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
            if (this.isReady(agent)) {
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

    private boolean isReady(SBuildAgent agent) {
        String instanceId = agent.getConfigurationParameters().get(CommonConstants.INSTANCE_ID_PARAM_NAME);
        int expected = EmulatorEnvironment.getExpectedCount(agent.getConfigurationParameters());
        if (expected == 0) {
            // An agent that reports no configs is still held while its own deploy is known to be running.
            return !this.registry.isPending(instanceId);
        }
        if (this.registry.isReady(instanceId, expected)) {
            return true;
        }
        this.registry.requestRecovery(instanceId,
                agent.getConfigurationParameters().get(CommonConstants.IMAGE_ID_PARAM_NAME),
                agent.getConfigurationParameters().get(CommonConstants.PROFILE_ID_PARAM_NAME),
                EmulatorEnvironment.parseConfigs(
                        agent.getConfigurationParameters().get(CommonConstants.EMULATOR_CONFIGS_PARAM_NAME)));
        return false;
    }
}
