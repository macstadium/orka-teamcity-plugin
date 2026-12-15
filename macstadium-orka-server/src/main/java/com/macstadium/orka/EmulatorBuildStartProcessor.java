package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;

import java.util.Map;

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

        Map<String, String> env = EmulatorEnvironment.build(this.registry.getEmulators(instanceId));
        if (env.isEmpty()) {
            return;
        }

        LOG.debug(String.format("Adding %s emulator variables to the build on instance %s", env.size(), instanceId));
        for (Map.Entry<String, String> variable : env.entrySet()) {
            context.addSharedParameter(ENV_PREFIX + variable.getKey(), variable.getValue());
        }
    }
}
