package com.macstadium.orka;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import jetbrains.buildServer.serverSide.SBuildAgent;
import jetbrains.buildServer.serverSide.buildDistribution.AgentsFilterContext;
import jetbrains.buildServer.serverSide.buildDistribution.AgentsFilterResult;

import org.testng.annotations.Test;

@Test
public class EmulatorAgentsFilterTest {
    public void when_no_agent_is_waiting_for_emulators_should_leave_agents_untouched() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markReady("vm-ready", Collections.<OrkaEmulator>emptyList());

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-ready"), getAgent("vm-plain"), getAgent(null)));

        assertNull(result.getFilteredConnectedAgents());
        assertNull(result.getWaitReason());
    }

    public void when_an_agent_is_waiting_for_emulators_should_remove_only_that_agent() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markPending("vm-pending");
        SBuildAgent other = getAgent("vm-plain");

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-pending"), other));

        assertEquals(Collections.singletonList(other), result.getFilteredConnectedAgents());
        assertNull(result.getWaitReason());
    }

    public void when_every_agent_is_waiting_for_emulators_should_give_a_wait_reason() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markPending("vm-pending");

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-pending")));

        assertEquals(0, result.getFilteredConnectedAgents().size());
        assertEquals(EmulatorAgentsFilter.WAIT_REASON, result.getWaitReason().getDescription());
    }

    private static AgentsFilterContext getContext(SBuildAgent... agents) {
        AgentsFilterContext context = mock(AgentsFilterContext.class);
        when(context.getAgentsForStartingBuild()).thenReturn(Arrays.asList(agents));
        return context;
    }

    private static SBuildAgent getAgent(String instanceId) {
        Map<String, String> params = new HashMap<String, String>();
        if (instanceId != null) {
            params.put(CommonConstants.INSTANCE_ID_PARAM_NAME, instanceId);
        }
        SBuildAgent agent = mock(SBuildAgent.class);
        when(agent.getConfigurationParameters()).thenReturn(params);
        return agent;
    }
}
