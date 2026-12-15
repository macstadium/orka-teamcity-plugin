package com.macstadium.orka;

/**
 * An Android emulator paired with an agent's VM, and the ADB relay address a build reaches it at.
 */
public class OrkaEmulator {
    private final String name;
    private final String config;
    private final String host;
    private final int port;

    public OrkaEmulator(String name, String config, String host, int port) {
        this.name = name;
        this.config = config;
        this.host = host;
        this.port = port;
    }

    public String getName() {
        return this.name;
    }

    public String getConfig() {
        return this.config;
    }

    public String getHost() {
        return this.host;
    }

    public int getPort() {
        return this.port;
    }

    public String getAdbTarget() {
        return this.host + ":" + this.port;
    }
}
