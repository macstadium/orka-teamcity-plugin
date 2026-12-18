package com.macstadium.orka.client;

import com.intellij.openapi.util.text.StringUtil;

public class EmulatorResponse extends ResponseBase {
    private String name;

    private String vmName;

    private String status;

    private String relayIP;

    private int relayPort;

    public EmulatorResponse(String name, String vmName, String status, String relayIP, int relayPort,
            String message) {
        super(message);
        this.name = name;
        this.vmName = vmName;
        this.status = status;
        this.relayIP = relayIP;
        this.relayPort = relayPort;
    }

    public String getName() {
        return this.name;
    }

    public String getVMName() {
        return this.vmName;
    }

    public String getStatus() {
        return this.status;
    }

    public String getRelayIP() {
        return this.relayIP;
    }

    public int getRelayPort() {
        return this.relayPort;
    }

    // An emulator that is still deploying has no relay address yet.
    public boolean hasRelay() {
        return StringUtil.isNotEmpty(this.relayIP) && this.relayPort > 0;
    }

    // The list keeps an emulator whose process has gone, so its status is what tells a live one from a dead one.
    public boolean isRunning() {
        return StringUtil.isEmpty(this.status) || "Running".equalsIgnoreCase(this.status);
    }

    @Override
    public String toString() {
        return "EmulatorResponse [Name=" + name + ", VM=" + vmName + ", Status=" + status + ", RelayIP=" + relayIP
                + ", RelayPort=" + relayPort + "]";
    }
}
