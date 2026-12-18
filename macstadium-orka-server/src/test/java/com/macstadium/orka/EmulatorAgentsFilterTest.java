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

    public void when_an_agent_expects_emulators_the_registry_does_not_know_should_hold_it() {
        AgentsFilterResult result = new EmulatorAgentsFilter(new EmulatorRegistry())
                .filterAgents(getContext(getAgent("vm-unknown", "pixel,tablet")));

        assertEquals(0, result.getFilteredConnectedAgents().size());
        assertEquals(EmulatorAgentsFilter.WAIT_REASON, result.getWaitReason().getDescription());
    }

    public void when_holding_an_agent_the_registry_does_not_know_should_ask_for_its_emulators_to_be_recovered() {
        EmulatorRegistry registry = new EmulatorRegistry();

        new EmulatorAgentsFilter(registry).filterAgents(getContext(getAgent("vm-unknown", "pixel,tablet")));

        assertEquals(1, registry.getRecoveryRequests().size());
        assertEquals("vm-unknown", registry.getRecoveryRequests().get(0).getVMName());
        assertEquals(Arrays.asList("pixel", "tablet"), registry.getRecoveryRequests().get(0).getConfigs());
    }

    public void when_holding_an_agent_whose_emulators_are_deploying_should_not_ask_for_recovery() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markPending("vm-pending");

        new EmulatorAgentsFilter(registry).filterAgents(getContext(getAgent("vm-pending", "pixel")));

        assertEquals(0, registry.getRecoveryRequests().size());
    }

    public void when_an_agent_has_fewer_emulators_than_it_expects_should_hold_it() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markReady("vm-partial",
                Collections.singletonList(new OrkaEmulator("vm-partial-emu-1", "pixel", "192.168.64.1", 5555)));

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-partial", "pixel,tablet")));

        assertEquals(0, result.getFilteredConnectedAgents().size());
    }

    public void when_an_agent_has_every_emulator_it_expects_should_leave_it() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markReady("vm-full",
                Collections.singletonList(new OrkaEmulator("vm-full-emu-1", "pixel", "192.168.64.1", 5555)));

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-full", "pixel")));

        assertNull(result.getFilteredConnectedAgents());
    }

    public void when_an_agent_is_being_recovered_should_hold_it() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markRecovering("vm-recovering", Collections.singletonList("pixel"), 1000);

        AgentsFilterResult result = new EmulatorAgentsFilter(registry)
                .filterAgents(getContext(getAgent("vm-recovering", "pixel")));

        assertEquals(0, result.getFilteredConnectedAgents().size());
    }

    private static AgentsFilterContext getContext(SBuildAgent... agents) {
        AgentsFilterContext context = mock(AgentsFilterContext.class);
        when(context.getAgentsForStartingBuild()).thenReturn(Arrays.asList(agents));
        return context;
    }

    private static SBuildAgent getAgent(String instanceId) {
        return getAgent(instanceId, null);
    }

    private static SBuildAgent getAgent(String instanceId, String emulatorConfigs) {
        Map<String, String> params = new HashMap<String, String>();
        if (emulatorConfigs != null) {
            params.put(CommonConstants.EMULATOR_CONFIGS_PARAM_NAME, emulatorConfigs);
            params.put(CommonConstants.IMAGE_ID_PARAM_NAME, "imageId");
        }
        if (instanceId != null) {
            params.put(CommonConstants.INSTANCE_ID_PARAM_NAME, instanceId);
        }
        SBuildAgent agent = mock(SBuildAgent.class);
        when(agent.getConfigurationParameters()).thenReturn(params);
        return agent;
    }
}
