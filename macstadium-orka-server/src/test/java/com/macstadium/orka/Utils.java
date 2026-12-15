package com.macstadium.orka;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import jetbrains.buildServer.clouds.CloudClientParameters;
import jetbrains.buildServer.clouds.CloudImageParameters;

import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

public class Utils {
    public static CloudClientParameters getCloudClientParametersMock(String imageId) {
        return getCloudClientParametersMock(imageId, null);
    }

    public static CloudClientParameters getCloudClientParametersMock(String imageId, String nodeMappings) {
        return getCloudClientParametersMock(imageId, nodeMappings, OrkaConstants.SETUP_MODE_SSH);
    }

    public static CloudClientParameters getCloudClientParametersMock(String imageId, String nodeMappings,
            String setupMode) {
        return getCloudClientParametersMock(imageId, nodeMappings, setupMode, null);
    }

    public static CloudClientParameters getCloudClientParametersMock(String imageId, String nodeMappings,
            String setupMode, String profileId) {
        return getCloudClientParametersMock(imageId, nodeMappings, setupMode, profileId,
                new HashMap<String, String>());
    }

    public static CloudClientParameters getEmulatorParametersMock(String imageId, String setupMode,
            String emulatorConfigs, String emulatorDeployTimeout) {
        Map<String, String> extra = new HashMap<String, String>();
        extra.put(OrkaConstants.EMULATOR_CONFIGS, emulatorConfigs);
        extra.put(OrkaConstants.EMULATOR_DEPLOY_TIMEOUT, emulatorDeployTimeout);
        return getCloudClientParametersMock(imageId, null, setupMode, null, extra);
    }

    public static CloudClientParameters getCloudClientParametersMock(String imageId, String nodeMappings,
            String setupMode, String profileId, Map<String, String> extra) {
        final Map<String, String> params = new HashMap<String, String>(extra);
        params.put(OrkaConstants.SETUP_MODE, setupMode);
        params.put(OrkaConstants.AGENT_DIRECTORY, "dir");
        params.put(OrkaConstants.ORKA_ENDPOINT, "endpoint");
        params.put(OrkaConstants.TOKEN, "token");
        params.put(OrkaConstants.VM_NAME, imageId);
        params.put(OrkaConstants.VM_USER, "vm_user");
        params.put(OrkaConstants.VM_PASSWORD, "vm_pass");
        params.put(CloudImageParameters.AGENT_POOL_ID_FIELD, "100");
        params.put(OrkaConstants.INSTANCE_LIMIT, "100");
        params.put(OrkaConstants.NODE_MAPPINGS, nodeMappings);
        params.put(OrkaConstants.NAMESPACE, "orka-default");

        CloudClientParameters mock = mock(CloudClientParameters.class);
        when(mock.getParameter(anyString())).thenAnswer(new Answer<String>() {
            @Override
            public String answer(InvocationOnMock invocation) throws Throwable {
                Object[] args = invocation.getArguments();
                return params.get(args[0]);
            }
        });
        when(mock.getProfileId()).thenReturn(profileId);

        return mock;
    }
}
