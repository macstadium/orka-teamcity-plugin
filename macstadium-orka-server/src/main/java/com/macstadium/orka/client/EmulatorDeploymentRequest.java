package com.macstadium.orka.client;

public class EmulatorDeploymentRequest {
    private String vmName;
    private String config;
    private String name;
    private Integer timeout;

    public EmulatorDeploymentRequest(String vmName, String config, String name, Integer timeout) {
        this.vmName = vmName;
        this.config = config;
        this.name = name;
        this.timeout = timeout != null && timeout > 0 ? timeout : null;
    }
}
