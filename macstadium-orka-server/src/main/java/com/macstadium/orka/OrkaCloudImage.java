package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.text.StringUtil;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jetbrains.buildServer.clouds.CloudErrorInfo;
import jetbrains.buildServer.clouds.CloudImage;
import jetbrains.buildServer.clouds.CloudInstance;
import jetbrains.buildServer.clouds.QuotaException;
import jetbrains.buildServer.log.Loggers;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class OrkaCloudImage implements CloudImage {
    private static final Logger LOG = Logger.getInstance(Loggers.CLOUD_CATEGORY_ROOT + OrkaConstants.TYPE);
    @NotNull
    private final String id;
    @NotNull
    private final String user;
    @NotNull
    private final String password;
    @NotNull
    private final String namespace;
    private final int agentPoolId;
    private final int instanceLimit;
    @Nullable
    private final String profileId;
    @Nullable
    private volatile CloudErrorInfo errorInfo;
    @NotNull
    private final Map<String, OrkaCloudInstance> instances = new ConcurrentHashMap<String, OrkaCloudInstance>();

    public OrkaCloudImage(@NotNull final String imageId, @NotNull final String namespace, @NotNull final String user,
            @NotNull final String password,
            @NotNull final String agentPoolId, int instanceLimit, @Nullable final String profileId) {
        this.id = imageId;
        this.namespace = namespace;
        this.user = user;
        this.password = password;
        this.agentPoolId = Integer.parseInt(agentPoolId);
        this.instanceLimit = instanceLimit;
        this.profileId = profileId;
    }

    @NotNull
    public String getId() {
        return this.id;
    }

    @NotNull
    public String getName() {
        return this.id;
    }

    @NotNull
    public String getUser() {
        return this.user;
    }

    @NotNull
    public String getPassword() {
        return this.password;
    }

    @NotNull
    public String getNamespace() {
        return this.namespace;
    }

    @Nullable
    public String getProfileId() {
        return this.profileId;
    }

    // Agents started by an older plugin version report no profile id and must keep matching.
    public boolean matchesAgentProfile(@Nullable final String agentProfileId) {
        return StringUtil.isEmpty(agentProfileId) || agentProfileId.equals(this.profileId);
    }

    @NotNull
    public Collection<? extends CloudInstance> getInstances() {
        return Collections.unmodifiableCollection(this.instances.values());
    }

    @Nullable
    public OrkaCloudInstance findInstanceById(@NotNull final String instanceId) {
        LOG.debug("findInstanceById with instanceId: " + instanceId);
        return this.instances.get(instanceId);
    }

    @Nullable
    @Override
    public Integer getAgentPoolId() {
        return this.agentPoolId;
    }

    @Nullable
    public CloudErrorInfo getErrorInfo() {
        return this.errorInfo;
    }

    public void setErrorInfo(@Nullable final CloudErrorInfo errorInfo) {
        this.errorInfo = errorInfo;
    }

    public synchronized boolean canStartNewInstance() {
        return this.instanceLimit == OrkaConstants.UNLIMITED_INSTANCES || this.instanceLimit > this.instances.size();
    }

    @NotNull
    public synchronized OrkaCloudInstance startNewInstance(@NotNull final String instanceId) {
        if (!this.canStartNewInstance()) {
            LOG.debug(String.format("Quota exceeded. Number of instances: %s and limit: %s", this.instances.size(),
                    this.instanceLimit));
            throw new QuotaException("Maximum number of instances already launched." + this.getName());
        }
        LOG.debug(String.format("Starting new instance with id: %s", instanceId));
        final OrkaCloudInstance instance = this.createInstance(instanceId);
        this.instances.put(instanceId, instance);
        return instance;
    }

    // An instance for a VM that is already running, found again through its agent. The limit says how many VMs
    // may be started, and this one exists whether or not it is counted, so it is not turned away. It still takes
    // a place, so no new instance starts while the image is at or over its limit.
    @NotNull
    public synchronized OrkaCloudInstance adoptInstance(@NotNull final String instanceId) {
        LOG.debug(String.format("Adopting running instance with id: %s", instanceId));
        final OrkaCloudInstance instance = this.createInstance(instanceId);
        this.instances.put(instanceId, instance);
        return instance;
    }

    protected OrkaCloudInstance createInstance(String instanceId) {
        return new OrkaCloudInstance(this, instanceId, this.getNamespace());
    }

    public void terminateInstance(String instanceId) {
        LOG.debug(String.format("Terminate instance with id: %s", instanceId));
        this.removeInstance(instanceId);
    }

    void addInstance(OrkaCloudInstance instance) {
        this.instances.put(instance.getInstanceId(), instance);
    }

    void removeInstance(String instanceId) {
        this.instances.remove(instanceId);
    }

    void dispose() {
        this.instances.clear();
    }
}
