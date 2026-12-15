package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

import jetbrains.buildServer.clouds.CloudClientFactory;
import jetbrains.buildServer.clouds.CloudClientParameters;
import jetbrains.buildServer.clouds.CloudRegistrar;
import jetbrains.buildServer.clouds.CloudState;
import jetbrains.buildServer.log.Loggers;
import jetbrains.buildServer.serverSide.AgentDescription;
import jetbrains.buildServer.serverSide.InvalidProperty;
import jetbrains.buildServer.serverSide.PropertiesProcessor;
import jetbrains.buildServer.serverSide.executors.ExecutorServices;
import jetbrains.buildServer.web.openapi.PluginDescriptor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class OrkaCloudClientFactory implements CloudClientFactory {
    private static final Logger LOG = Logger.getInstance(Loggers.CLOUD_CATEGORY_ROOT + OrkaConstants.TYPE);
    @NotNull
    private final String jspPath;
    private final ExecutorServices executorServices;
    private final EmulatorRegistry emulatorRegistry;

    public OrkaCloudClientFactory(@NotNull final CloudRegistrar cloudRegistrar,
            @NotNull final PluginDescriptor pluginDescriptor, @NotNull final ExecutorServices executorServices,
            @NotNull final EmulatorRegistry emulatorRegistry) {
        this.emulatorRegistry = emulatorRegistry;
        this.jspPath = pluginDescriptor.getPluginResourcesPath("settings.html");
        this.executorServices = executorServices;
        cloudRegistrar.registerCloudFactory(this);
    }

    @NotNull
    public String getCloudCode() {
        return OrkaConstants.TYPE;
    }

    @NotNull
    public String getDisplayName() {
        return "Orka Cloud";
    }

    @Nullable
    public String getEditProfileUrl() {
        return this.jspPath;
    }

    @NotNull
    public Map<String, String> getInitialParameterValues() {
        return Collections.emptyMap();
    }

    @NotNull
    public PropertiesProcessor getPropertiesProcessor() {
        return new PropertiesProcessor() {
            @NotNull
            public Collection<InvalidProperty> process(@NotNull final Map<String, String> properties) {
                return validateEmulatorDeployTimeout(properties.get(OrkaConstants.EMULATOR_DEPLOY_TIMEOUT));
            }
        };
    }

    static Collection<InvalidProperty> validateEmulatorDeployTimeout(@Nullable String timeout) {
        if (timeout == null || timeout.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            if (Integer.parseInt(timeout.trim()) > 0) {
                return Collections.emptyList();
            }
        } catch (NumberFormatException notANumber) {
            // Reported below.
        }
        return Collections.singletonList(new InvalidProperty(OrkaConstants.EMULATOR_DEPLOY_TIMEOUT,
                "The emulator deploy timeout must be a whole number of minutes greater than zero"));
    }

    public boolean canBeAgentOfType(@NotNull final AgentDescription agentDescription) {
        final Map<String, String> configParams = agentDescription.getConfigurationParameters();
        boolean hasOrkaImageId = configParams.containsKey(CommonConstants.IMAGE_ID_PARAM_NAME);
        boolean hasOrkaInstanceId = configParams.containsKey(CommonConstants.INSTANCE_ID_PARAM_NAME);
        LOG.debug(String.format("canBeAgentOfType with hasOrkaImageId: %s and hasOrkaInstanceId: %s", hasOrkaImageId,
                hasOrkaInstanceId));
        return hasOrkaImageId && hasOrkaInstanceId;
    }

    @NotNull
    public OrkaCloudClient createNewClient(@NotNull final CloudState state,
            @NotNull final CloudClientParameters params) {
        return new OrkaCloudClient(params, executorServices, this.emulatorRegistry);
    }
}
