package com.macstadium.orka;

import jetbrains.buildServer.agent.Constants;
import jetbrains.buildServer.clouds.CloudImageParameters;

import org.jetbrains.annotations.NotNull;

public class OrkaConstants {
    @NotNull
    public static final String TYPE = "orka";
    @NotNull
    public static final String IMAGES_PROFILE_SETTING = "images";
    @NotNull
    public static final String IMAGE_ID_PARAM_NAME = "cloud.orka.image.id";
    @NotNull
    public static final String INSTANCE_ID_PARAM_NAME = "cloud.orka.instance.id";
    @NotNull
    public static final String ORKA_ENDPOINT = "cloud.orka.endpoint";
    @NotNull
    public static final String VM_NAME = "cloud.orka.vm.name";
    @NotNull
    public static final String NAMESPACE = "cloud.orka.namespace";
    @NotNull
    public static final String TOKEN = Constants.SECURE_PROPERTY_PREFIX + "cloud.orka.token";
    @NotNull
    public static final String VM_USER = "cloud.orka.vm.user";
    @NotNull
    public static final String VM_PASSWORD = Constants.SECURE_PROPERTY_PREFIX + "cloud.orka.vm.password";
    @NotNull
    public static final String AGENT_DIRECTORY = "cloud.orka.vm.agent.directory";
    @NotNull
    public static final String INSTANCE_LIMIT = "cloud.orka.vm.limit";
    @NotNull
    public static final String NODE_MAPPINGS = "cloud.orka.node.mappings";
    @NotNull
    public static final String SETUP_MODE = "cloud.orka.vm.setup.mode";
    @NotNull
    public static final String SETUP_MODE_SSH = "ssh";
    @NotNull
    public static final String SETUP_MODE_DAEMON = "daemon";
    @NotNull
    public static final String EMULATOR_CONFIGS = "cloud.orka.emulator.configs";
    @NotNull
    public static final String EMULATOR_DEPLOY_TIMEOUT = "cloud.orka.emulator.deploy.timeout";
    public static final int DEFAULT_EMULATOR_DEPLOY_TIMEOUT = 10;
    @NotNull
    public static final int UNLIMITED_INSTANCES = -1;

    public String getOrkaEndpoint() {
        return ORKA_ENDPOINT;
    }

    public String getVmName() {
        return VM_NAME;
    }

    public String getVmUser() {
        return VM_USER;
    }

    public String getVmPassword() {
        return VM_PASSWORD;
    }

    public String getAgentPoolId() {
        return CloudImageParameters.AGENT_POOL_ID_FIELD;
    }

    public String getAgentDirectory() {
        return AGENT_DIRECTORY;
    }

    public String getInstanceLimit() {
        return INSTANCE_LIMIT;
    }

    public String getNodeMappings() {
        return NODE_MAPPINGS;
    }

    public String getSetupMode() {
        return SETUP_MODE;
    }

    public String getSetupModeSsh() {
        return SETUP_MODE_SSH;
    }

    public String getSetupModeDaemon() {
        return SETUP_MODE_DAEMON;
    }

    public String getEmulatorConfigs() {
        return EMULATOR_CONFIGS;
    }

    public String getEmulatorDeployTimeout() {
        return EMULATOR_DEPLOY_TIMEOUT;
    }

    public String getNamespace() {
        return NAMESPACE;
    }

    public String getToken() {
        return TOKEN;
    }
}
