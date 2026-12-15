package com.macstadium.orka;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import jetbrains.buildServer.serverSide.BuildStartContext;
import jetbrains.buildServer.serverSide.SBuildAgent;
import jetbrains.buildServer.serverSide.SRunningBuild;

import org.testng.annotations.Test;

@Test
public class EmulatorBuildStartProcessorTest {
    public void when_agent_has_emulators_should_add_them_as_environment_parameters() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markReady("vm-abcde",
                Collections.singletonList(new OrkaEmulator("vm-abcde-emu-1", "pixel", "192.168.64.1", 5555)));
        BuildStartContext context = getContext("vm-abcde");

        new EmulatorBuildStartProcessor(registry).updateParameters(context);

        verify(context).addSharedParameter("env.ORKA_EMULATOR_COUNT", "1");
        verify(context).addSharedParameter("env.ORKA_EMULATOR_ADB", "192.168.64.1:5555");
        verify(context).addSharedParameter("env.ORKA_EMULATOR_1_NAME", "vm-abcde-emu-1");
        verify(context).addSharedParameter("env.ORKA_EMULATOR_PIXEL_ADB", "192.168.64.1:5555");
    }

    public void when_agent_has_no_emulators_should_add_nothing() {
        BuildStartContext context = getContext("vm-abcde");

        new EmulatorBuildStartProcessor(new EmulatorRegistry()).updateParameters(context);

        verify(context, never()).addSharedParameter(anyString(), anyString());
    }

    public void when_agent_is_not_an_orka_agent_should_add_nothing() {
        EmulatorRegistry registry = new EmulatorRegistry();
        registry.markReady("vm-abcde",
                Collections.singletonList(new OrkaEmulator("vm-abcde-emu-1", "pixel", "192.168.64.1", 5555)));
        BuildStartContext context = getContext(null);

        new EmulatorBuildStartProcessor(registry).updateParameters(context);

        verify(context, never()).addSharedParameter(anyString(), anyString());
    }

    private static BuildStartContext getContext(String instanceId) {
        Map<String, String> params = new HashMap<String, String>();
        if (instanceId != null) {
            params.put(CommonConstants.INSTANCE_ID_PARAM_NAME, instanceId);
        }
        SBuildAgent agent = mock(SBuildAgent.class);
        when(agent.getConfigurationParameters()).thenReturn(params);
        SRunningBuild build = mock(SRunningBuild.class);
        when(build.getAgent()).thenReturn(agent);
        BuildStartContext context = mock(BuildStartContext.class);
        when(context.getBuild()).thenReturn(build);
        return context;
    }
}
