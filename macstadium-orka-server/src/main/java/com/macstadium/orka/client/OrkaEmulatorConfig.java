package com.macstadium.orka.client;

public class OrkaEmulatorConfig {
    private String name;

    private String platform;

    private String imageType;

    private String deviceProfile;

    public OrkaEmulatorConfig(String name, String platform, String imageType, String deviceProfile) {
        this.name = name;
        this.platform = platform;
        this.imageType = imageType;
        this.deviceProfile = deviceProfile;
    }

    public String getName() {
        return this.name;
    }

    public String getPlatform() {
        return this.platform;
    }

    public String getImageType() {
        return this.imageType;
    }

    public String getDeviceProfile() {
        return this.deviceProfile;
    }
}
