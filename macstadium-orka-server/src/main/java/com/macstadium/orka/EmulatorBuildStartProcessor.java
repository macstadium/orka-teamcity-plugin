package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;

import java.util.List;
import java.util.Map;

import jetbrains.buildServer.BuildProblemData;
import jetbrains.buildServer.log.Loggers;
import jetbrains.buildServer.serverSide.BuildStartContext;
import jetbrains.buildServer.serverSide.BuildStartContextProcessor;
import jetbrains.buildServer.serverSide.SBuildAgent;

import org.jetbrains.annotations.NotNull;

/**
 * Hands a build the ADB relay addresses of its agent's emulators as environment variables. The server does this at
 * build start, and not the agent at registration, because a daemon-mode agent starts before its emulators exist.
 */
public class EmulatorBuildStartProcessor implements BuildStartContextProcessor {
    private static final Logger LOG = Logger.getInstance(Loggers.CLOUD_CATEGORY_ROOT + OrkaConstants.TYPE);
    private static final String ENV_PREFIX = "env.";
    static final String PROBLEM_TYPE = "orkaEmulatorsMissing";

    private final EmulatorRegistry registry;

    public EmulatorBuildStartProcessor(@NotNull final EmulatorRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void updateParameters(@NotNull final BuildStartContext context) {
        SBuildAgent agent = context.getBuild().getAgent();
        String instanceId = agent == null ? null
                : agent.getConfigurationParameters().get(CommonConstants.INSTANCE_ID_PARAM_NAME);
        if (instanceId == null) {
            return;
        }

        int expected = EmulatorEnvironment.getExpectedCount(agent.getConfigurationParameters());
        List<OrkaEmulator> emulators = this.registry.getEmulators(instanceId);
        if (expected > 0 && !this.registry.isReady(instanceId, expected)) {
            // The agents filter keeps builds off such an agent, so this is the backstop for a build that got
            // through anyway. It says what is wrong here, and not a few steps later as a failed adb connect.
            String description = String.format(
                    "Orka agent %s was deployed with %d Android emulators, but %d are known to the server. "
                            + "The ORKA_EMULATOR variables are not set for this build.",
                    instanceId, expected, emulators.size());
            LOG.warn(description);
            context.addSharedParameter(ENV_PREFIX + EmulatorEnvironment.COUNT, "0");
            context.getBuild().addBuildProblem(
                    BuildProblemData.createBuildProblem(PROBLEM_TYPE, PROBLEM_TYPE, description));
            return;
        }

        Map<String, String> env = EmulatorEnvironment.build(emulators);
        if (env.isEmpty()) {
            return;
        }

        LOG.debug(String.format("Adding %s emulator variables to the build on instance %s", env.size(), instanceId));
        for (Map.Entry<String, String> variable : env.entrySet()) {
            context.addSharedParameter(ENV_PREFIX + variable.getKey(), variable.getValue());
        }
    }
}
