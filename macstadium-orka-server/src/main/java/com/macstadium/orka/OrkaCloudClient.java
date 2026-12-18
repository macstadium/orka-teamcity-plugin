package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.text.StringUtil;
import com.macstadium.orka.client.DeletionResponse;
import com.macstadium.orka.client.DeploymentResponse;
import com.macstadium.orka.client.EmulatorListResponse;
import com.macstadium.orka.client.EmulatorResponse;
import com.macstadium.orka.client.OrkaClient;
import com.macstadium.orka.client.VMResponse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import jetbrains.buildServer.Used;
import jetbrains.buildServer.clouds.CloudClientEx;
import jetbrains.buildServer.clouds.CloudClientParameters;
import jetbrains.buildServer.clouds.CloudErrorInfo;
import jetbrains.buildServer.clouds.CloudException;
import jetbrains.buildServer.clouds.CloudImage;
import jetbrains.buildServer.clouds.CloudImageParameters;
import jetbrains.buildServer.clouds.CloudInstance;
import jetbrains.buildServer.clouds.CloudInstanceUserData;
import jetbrains.buildServer.clouds.InstanceStatus;
import jetbrains.buildServer.clouds.QuotaException;
import jetbrains.buildServer.log.Loggers;
import jetbrains.buildServer.serverSide.AgentDescription;
import jetbrains.buildServer.serverSide.BuildServerAdapter;
import jetbrains.buildServer.serverSide.executors.ExecutorServices;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class OrkaCloudClient extends BuildServerAdapter implements CloudClientEx {
    private static final Logger LOG = Logger.getInstance(Loggers.CLOUD_CATEGORY_ROOT + OrkaConstants.TYPE);

    private static final int EMULATOR_CHECK_SECONDS = 30;

    @NotNull
    private final List<OrkaCloudImage> images = new ArrayList<OrkaCloudImage>();

    private final String agentDirectory;
    private OrkaClient orkaClient;
    private final ScheduledExecutorService scheduledExecutorService;
    private ScheduledFuture<?> removedFailedInstancesScheduledTask;
    private ScheduledFuture<?> emulatorCheckScheduledTask;
    private CloudErrorInfo errorInfo;
    private final RemoteAgent remoteAgent;
    private final SSHUtil sshUtil;
    private final String setupMode;
    private Map<String, String> nodeMappings;
    private final List<String> emulatorConfigs;
    private final int emulatorDeployTimeout;
    private final EmulatorRegistry emulatorRegistry;
    private final EmulatorBackoff emulatorBackoff;
    private final LongSupplier clock;

    public OrkaCloudClient(@NotNull final CloudClientParameters params, ExecutorServices executorServices,
            @NotNull final EmulatorRegistry emulatorRegistry) {
        this.clock = System::currentTimeMillis;
        this.emulatorConfigs = parseEmulatorConfigs(params.getParameter(OrkaConstants.EMULATOR_CONFIGS));
        this.emulatorDeployTimeout = parseEmulatorDeployTimeout(
                params.getParameter(OrkaConstants.EMULATOR_DEPLOY_TIMEOUT));
        this.emulatorRegistry = emulatorRegistry;
        this.emulatorBackoff = new EmulatorBackoff(this.clock);
        this.initializeOrkaClient(params);
        this.agentDirectory = params.getParameter(OrkaConstants.AGENT_DIRECTORY);
        this.setupMode = params.getParameter(OrkaConstants.SETUP_MODE);
        this.images.add(this.createImage(params));
        this.scheduledExecutorService = executorServices.getNormalExecutorService();
        this.remoteAgent = new RemoteAgent();
        this.sshUtil = new SSHUtil();
        this.nodeMappings = this.getNodeMappings(params.getParameter(OrkaConstants.NODE_MAPPINGS));

        this.initializeBackgroundTasks();
    }

    @Used("Tests")
    public OrkaCloudClient(CloudClientParameters params, OrkaClient client,
            ScheduledExecutorService scheduledExecutorService, RemoteAgent remoteAgent, SSHUtil sshUtil) {
        this(params, client, scheduledExecutorService, remoteAgent, sshUtil, new EmulatorRegistry(),
                System::currentTimeMillis);
    }

    @Used("Tests")
    public OrkaCloudClient(CloudClientParameters params, OrkaClient client,
            ScheduledExecutorService scheduledExecutorService, RemoteAgent remoteAgent, SSHUtil sshUtil,
            EmulatorRegistry emulatorRegistry, LongSupplier clock) {
        this.clock = clock;
        this.emulatorConfigs = parseEmulatorConfigs(params.getParameter(OrkaConstants.EMULATOR_CONFIGS));
        this.emulatorDeployTimeout = parseEmulatorDeployTimeout(
                params.getParameter(OrkaConstants.EMULATOR_DEPLOY_TIMEOUT));
        this.emulatorRegistry = emulatorRegistry;
        this.emulatorBackoff = new EmulatorBackoff(clock);
        this.agentDirectory = params.getParameter(OrkaConstants.AGENT_DIRECTORY);
        this.setupMode = params.getParameter(OrkaConstants.SETUP_MODE);
        this.images.add(this.createImage(params));
        this.scheduledExecutorService = scheduledExecutorService;
        this.orkaClient = client;
        this.remoteAgent = remoteAgent;
        this.sshUtil = sshUtil;
        this.nodeMappings = this.getNodeMappings(params.getParameter(OrkaConstants.NODE_MAPPINGS));
    }

    static List<String> parseEmulatorConfigs(@Nullable String configs) {
        return EmulatorEnvironment.parseConfigs(configs);
    }

    static int parseEmulatorDeployTimeout(@Nullable String timeout) {
        try {
            int minutes = StringUtil.isEmptyOrSpaces(timeout) ? 0 : Integer.parseInt(timeout.trim());
            return minutes > 0 ? minutes : OrkaConstants.DEFAULT_EMULATOR_DEPLOY_TIMEOUT;
        } catch (NumberFormatException notANumber) {
            return OrkaConstants.DEFAULT_EMULATOR_DEPLOY_TIMEOUT;
        }
    }

    private Map<String, String> getNodeMappings(String mappingsData) {
        if (StringUtil.isNotEmpty(mappingsData)) {
            String[] mappings = mappingsData.split("\\r?\\n|\\r");
            return Arrays.stream(mappings).map(m -> m.split(";"))
                    .collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));
        }
        return new HashMap<String, String>();
    }

    private void initializeOrkaClient(CloudClientParameters params) {
        String endpoint = params.getParameter(OrkaConstants.ORKA_ENDPOINT);
        String token = params.getParameter(OrkaConstants.TOKEN);

        LOG.debug(
                String.format("OrkaCloudClient with endpoint: %s, agentDirectory: %s", endpoint, this.agentDirectory));
        try {
            this.orkaClient = new OrkaClient(endpoint, token);
        } catch (IOException e) {
            this.errorInfo = new CloudErrorInfo("Cannot initialize Orka client", e.toString(), e);
        }
    }

    private void initializeBackgroundTasks() {
        RemoveFailedInstancesTask removeFailedInstancesTask = new RemoveFailedInstancesTask(this);
        int initialDelay = 60 * 1000;
        int delay = 5 * initialDelay;
        this.removedFailedInstancesScheduledTask = this.scheduledExecutorService
                .scheduleWithFixedDelay(removeFailedInstancesTask, initialDelay, delay, TimeUnit.MILLISECONDS);
        // Scheduled for every profile, because agents deployed with emulators outlive an edit that removes them
        // from the profile. With no such agent the check returns without calling Orka.
        this.emulatorCheckScheduledTask = this.scheduledExecutorService.scheduleWithFixedDelay(
                this::checkEmulators, EMULATOR_CHECK_SECONDS, EMULATOR_CHECK_SECONDS, TimeUnit.SECONDS);
    }

    private OrkaCloudImage createImage(CloudClientParameters params) {
        String namespace = params.getParameter(OrkaConstants.NAMESPACE);
        String vm = params.getParameter(OrkaConstants.VM_NAME);
        String vmUser = params.getParameter(OrkaConstants.VM_USER);
        String vmPassword = params.getParameter(OrkaConstants.VM_PASSWORD);
        String agentPoolId = params.getParameter(CloudImageParameters.AGENT_POOL_ID_FIELD);
        String instanceLimit = params.getParameter(OrkaConstants.INSTANCE_LIMIT);
        int limit = StringUtil.isEmpty(instanceLimit) ? OrkaConstants.UNLIMITED_INSTANCES
                : Integer.parseInt(instanceLimit);

        LOG.debug(String.format("OrkaCloudClient createImage with vm: %s, user: %s, poolId: %s, instanceLimit: %s", vm,
                vmUser, agentPoolId, instanceLimit));

        return new OrkaCloudImage(vm, namespace, StringUtil.notNullize(vmUser), StringUtil.notNullize(vmPassword),
                agentPoolId, limit, params.getProfileId());
    }

    public boolean isInitialized() {
        return true;
    }

    @Nullable
    public OrkaCloudImage findImageById(@NotNull final String imageId) throws CloudException {
        for (final OrkaCloudImage image : this.images) {
            if (image.getId().equals(imageId)) {
                return image;
            }
        }
        return null;
    }

    @Nullable
    public OrkaCloudInstance findInstanceByAgent(@NotNull final AgentDescription agentDescription) {
        LOG.debug("findInstanceByAgent");
        final OrkaCloudImage image = this.findImage(agentDescription);
        if (image == null) {
            return null;
        }
        final String instanceId = this.findInstanceId(agentDescription);
        LOG.debug(String.format("findInstanceByAgent with instanceId: %s", instanceId));
        if (instanceId == null) {
            return null;
        }

        OrkaCloudInstance existingInstance = image.findInstanceById(instanceId);
        if (existingInstance != null) {
            LOG.debug(String.format("findInstanceByAgent existing instance found"));
            return existingInstance;
        }
        return this.createInstanceFromExistingAgent(image, instanceId, this.findEmulatorConfigs(agentDescription));
    }

    // What the agent says its VM was deployed with wins over the profile, which may have been edited since. An
    // agent that reports nothing is one from before agents reported it, so the profile is all there is to go by.
    private List<String> findEmulatorConfigs(@NotNull final AgentDescription agentDescription) {
        List<String> reported = EmulatorEnvironment.parseConfigs(
                agentDescription.getConfigurationParameters().get(CommonConstants.EMULATOR_CONFIGS_PARAM_NAME));
        return reported.isEmpty() ? this.emulatorConfigs : reported;
    }

    @Nullable
    private OrkaCloudInstance createInstanceFromExistingAgent(OrkaCloudImage image, String instanceId,
            List<String> expectedConfigs) {
        try {
            LOG.debug(String.format("createInstanceFromExistingAgent searching for vm: %s.", image.getName()));

            VMResponse vmResponse = this.getVM(instanceId, image.getNamespace());
            if (vmResponse != null && vmResponse.isSuccessful()) {
                LOG.debug(String.format("createInstanceFromExistingAgent vm found %s.", vmResponse));

                LOG.debug(String.format("createInstanceFromExistingAgent instance found %s.", vmResponse));
                OrkaCloudInstance cloudInstance = image.startNewInstance(instanceId);
                cloudInstance.setStatus(InstanceStatus.RUNNING);
                cloudInstance.setHost(this.getRealHost(vmResponse.getIP()));
                cloudInstance.setPort(vmResponse.getSSH());
                this.recoverEmulators(image, instanceId, expectedConfigs);
                return cloudInstance;
            }

        } catch (IOException | NumberFormatException e) {
            LOG.info(String.format("createInstanceFromExistingAgent error", e));
        }
        LOG.debug("createInstanceFromExistingAgent nothing found.");
        return null;
    }

    @NotNull
    public Collection<? extends CloudImage> getImages() throws CloudException {
        return Collections.unmodifiableList(images);
    }

    @Nullable
    public CloudErrorInfo getErrorInfo() {
        return this.errorInfo;
    }

    public boolean canStartNewInstance(@NotNull final CloudImage image) {
        return !this.emulatorBackoff.isBackingOff() && ((OrkaCloudImage) image).canStartNewInstance();
    }

    @Nullable
    public String generateAgentName(@NotNull final AgentDescription agent) {
        return agent.getConfigurationParameters().get(CommonConstants.INSTANCE_ID_PARAM_NAME);
    }

    @NotNull
    public CloudInstance startNewInstance(@NotNull final CloudImage image, @NotNull final CloudInstanceUserData data)
            throws QuotaException {
        String instanceId = UUID.randomUUID().toString();
        OrkaCloudImage cloudImage = (OrkaCloudImage) image;
        OrkaCloudInstance instance = cloudImage.startNewInstance(instanceId);
        LOG.debug(String.format("startNewInstance with temp id: %s", instanceId));

        this.scheduledExecutorService.submit(() -> this.setUpVM(cloudImage, instance, data));

        return instance;
    }

    private void setUpVM(OrkaCloudImage image, OrkaCloudInstance instance, @NotNull final CloudInstanceUserData data) {
        long startedAt = this.clock.getAsLong();
        try {
            LOG.debug(
                    String.format("setUpVM deploying vm: %s, in namespace: %s", image.getName(), image.getNamespace()));
            Map<String, String> customMetadata = this.isDaemonSetup() ? this.buildCustomMetadata(image, data) : null;
            DeploymentResponse response = this.deployVM(image.getName(), image.getNamespace(), customMetadata);
            if (!response.isSuccessful()) {
                LOG.debug(String.format("setUpVM deployment errors: %s", response.getMessage()));
                image.terminateInstance(instance.getInstanceId());
                return;
            }

            String instanceId = response.getName();
            String host = this.getRealHost(response.getIP());
            int sshPort = response.getSSH();

            LOG.debug(String.format("setUpVM instanceId: %s, host: %s, port: %s", instanceId, host, sshPort));

            instance.setStatus(InstanceStatus.STARTING);
            instance.setInstanceId(instanceId);
            instance.setHost(host);
            instance.setPort(sshPort);

            // Emulators come before the agent, so a cold system image pull is spent while the build is still
            // queued. A daemon-mode agent starts by itself, so the registry holds builds off it until this is done.
            if (!this.emulatorConfigs.isEmpty() && !this.setUpEmulators(image, instance, startedAt)) {
                return;
            }

            if (this.startsAgentOverSsh()) {
                LOG.debug("setUpVM waiting for SSH to be enabled");
                this.waitForVM(host, sshPort);
                this.remoteAgent.startAgent(instanceId, image.getId(), image.getProfileId(), host, sshPort,
                        image.getUser(), image.getPassword(), this.agentDirectory, data,
                        String.join(",", this.emulatorConfigs));
            }
            instance.setStatus(InstanceStatus.RUNNING);
        } catch (IOException | InterruptedException | RuntimeException e) {
            // Runtime exceptions are caught too, because this runs on an executor that drops them, which leaves the
            // instance waiting to start for ever. A token with a line break in it does that.
            LOG.warn("setUpVM error", e);
            instance.setStatus(InstanceStatus.ERROR);
            instance.setErrorInfo(new CloudErrorInfo(e.getMessage(), e.toString(), e));
            this.terminateNonInitilizedInstance(instance);
        }
    }

    // Returns false when an emulator could not be deployed. The VM is deleted then, which also removes any emulator
    // already paired with it, because the VM owns them.
    private boolean setUpEmulators(OrkaCloudImage image, OrkaCloudInstance instance, long startedAt) {
        String vmName = instance.getInstanceId();
        this.emulatorRegistry.markPending(vmName);
        try {
            List<OrkaEmulator> emulators = this.deployEmulators(vmName, image.getNamespace());
            this.emulatorRegistry.markReady(vmName, emulators);
            this.emulatorBackoff.recordSuccess();
            image.setErrorInfo(null);
            return true;
        } catch (IOException | RuntimeException e) {
            LOG.warn(String.format("Android emulators for VM %s failed to deploy: %s", vmName, e.getMessage()));
            boolean permanent = e instanceof EmulatorDeployException && ((EmulatorDeployException) e).isPermanent();
            this.emulatorBackoff.recordFailure(startedAt, e.getMessage(), permanent);
            this.emulatorRegistry.remove(vmName);

            CloudErrorInfo error = new CloudErrorInfo("Android emulators failed to deploy", e.getMessage());
            image.setErrorInfo(error);
            instance.setStatus(InstanceStatus.ERROR);
            instance.setErrorInfo(error);
            this.deleteVMAfterEmulatorFailure(image, instance);
            return false;
        }
    }

    private void deleteVMAfterEmulatorFailure(OrkaCloudImage image, OrkaCloudInstance instance) {
        try {
            DeletionResponse response = this.deleteVM(instance.getInstanceId(), instance.getNamespace());
            if (response.isSuccessful()) {
                image.terminateInstance(instance.getInstanceId());
                return;
            }
            LOG.warn(String.format("Deleting VM %s failed: %s", instance.getInstanceId(), response.getMessage()));
        } catch (IOException e) {
            LOG.warn(String.format("Deleting VM %s failed", instance.getInstanceId()), e);
        }
        // The failed instances task retries the delete.
        instance.setMarkedForTermination(true);
    }

    // Deploys the profile's emulators one at a time, paired with the VM, within one timeout for all of them.
    private List<OrkaEmulator> deployEmulators(String vmName, String namespace) throws IOException {
        // The last name is the longest, so checking it first fails before any emulator is deployed.
        String lastName = EmulatorEnvironment.getEmulatorName(vmName, this.emulatorConfigs.size());
        if (lastName.length() > EmulatorEnvironment.MAX_NAME_LENGTH) {
            throw new EmulatorDeployException(String.format("Emulator name %s is longer than %d characters",
                    lastName, EmulatorEnvironment.MAX_NAME_LENGTH), true);
        }

        List<OrkaEmulator> deployed = new ArrayList<OrkaEmulator>();
        long deadline = this.clock.getAsLong() + TimeUnit.MINUTES.toMillis(this.emulatorDeployTimeout);
        for (int i = 0; i < this.emulatorConfigs.size(); i++) {
            String config = this.emulatorConfigs.get(i);
            String name = EmulatorEnvironment.getEmulatorName(vmName, i + 1);

            long remainingMillis = deadline - this.clock.getAsLong();
            if (remainingMillis <= 0) {
                throw new IOException(String.format(
                        "The %d minute emulator deploy timeout ran out before emulator %s with config %s could be "
                                + "deployed",
                        this.emulatorDeployTimeout, name, config));
            }
            // The API takes whole minutes, so a deploy gets the minutes left rounded up. Rounding down would turn
            // a last half minute into zero, which the API reads as its own default.
            int remainingMinutes = (int) ((remainingMillis + TimeUnit.MINUTES.toMillis(1) - 1)
                    / TimeUnit.MINUTES.toMillis(1));

            LOG.debug(String.format("Deploying emulator %s with config %s for VM %s with %d minutes left", name,
                    config, vmName, remainingMinutes));
            EmulatorResponse response = this.orkaClient.deployEmulator(namespace, vmName, config, name,
                    remainingMinutes);
            if (!response.isSuccessful()) {
                throw new EmulatorDeployException(String.format("Deploying emulator %s with config %s failed: %s",
                        name, config, getErrorMessage(response)), isPermanentFailure(response));
            }
            if (!response.hasRelay()) {
                throw new IOException(String.format("Emulator %s is running but has no ADB relay address", name));
            }

            // The relay address is only routable from the VM, so it is not passed through the node mappings.
            deployed.add(new OrkaEmulator(name, config, response.getRelayIP(), response.getRelayPort()));
        }
        return deployed;
    }

    // A request Orka turned down, such as an unknown config or a cluster without emulators, fails the same way
    // every time. A timeout, a full node or a server error can pass by itself.
    private static boolean isPermanentFailure(EmulatorResponse response) {
        if (response.getHttpResponse() == null) {
            return false;
        }
        int code = response.getHttpResponse().getCode();
        return code >= 400 && code < 500 && code != 408 && code != 429;
    }

    private static String getErrorMessage(EmulatorResponse response) {
        if (StringUtil.isNotEmpty(response.getMessage())) {
            return response.getMessage();
        }
        return response.getHttpResponse() == null ? "no response"
                : String.format("HTTP %d %s", response.getHttpResponse().getCode(),
                        StringUtil.notNullize(response.getHttpResponse().getBody()));
    }

    // The registry is in memory, so after a server restart an agent that is still connected has emulators the
    // server no longer knows about. They are read back from the cluster and matched to the VM by their names. The
    // list does not say which config an emulator came from, so that is taken by index from the configs the agent
    // reports. The VM is ready only when every one of them is found. Until then it is recorded as recovering, which
    // holds builds off its agent, and the periodic check looks again.
    private void recoverEmulators(OrkaCloudImage image, String vmName, List<String> expectedConfigs) {
        if (expectedConfigs.isEmpty() || this.emulatorRegistry.isKnown(vmName)) {
            return;
        }

        // A deploy that was running when the server stopped can still finish, but no longer than its timeout.
        long deadline = this.clock.getAsLong() + TimeUnit.MINUTES.toMillis(this.emulatorDeployTimeout);
        this.emulatorRegistry.markRecovering(vmName, expectedConfigs, deadline);
        try {
            EmulatorListResponse response = this.orkaClient.getEmulators(image.getNamespace());
            if (!response.isSuccessful()) {
                LOG.warn(String.format("Listing emulators to recover those of VM %s failed: %s", vmName,
                        response.getMessage()));
                return;
            }
            this.tryRecover(vmName, expectedConfigs, response.getEmulators());
        } catch (IOException | RuntimeException e) {
            LOG.warn(String.format("Listing emulators to recover those of VM %s failed", vmName), e);
        }
    }

    // Returns how many of the VM's emulators were found, and marks the VM ready when that is all of them.
    private int tryRecover(String vmName, List<String> expectedConfigs, List<EmulatorResponse> listed) {
        Map<Integer, OrkaEmulator> byIndex = new TreeMap<Integer, OrkaEmulator>();
        for (EmulatorResponse emulator : listed) {
            int index = EmulatorEnvironment.getEmulatorIndex(vmName, emulator.getName());
            boolean paired = emulator.getVMName() == null || vmName.equals(emulator.getVMName());
            if (index > 0 && index <= expectedConfigs.size() && paired && emulator.hasRelay()
                    && emulator.isRunning()) {
                byIndex.put(index, new OrkaEmulator(emulator.getName(), expectedConfigs.get(index - 1),
                        emulator.getRelayIP(), emulator.getRelayPort()));
            }
        }

        if (byIndex.size() == expectedConfigs.size()) {
            LOG.info(String.format("Recovered %d emulators for VM %s", byIndex.size(), vmName));
            this.emulatorRegistry.markReady(vmName, new ArrayList<OrkaEmulator>(byIndex.values()));
        }
        return byIndex.size();
    }

    /**
     * Looks at the emulators of every instance that has or should have some. An instance whose emulators were not
     * all found after a restart is tried again, and given up on once its deploy timeout has passed. An instance
     * whose emulator has gone, or is no longer running, is terminated, because Orka does not restart an emulator
     * and every build on that agent would fail. Nothing is concluded from a list that could not be read.
     */
    void checkEmulators() {
        for (OrkaCloudImage image : this.images) {
            try {
                this.checkEmulators(image);
            } catch (IOException | RuntimeException e) {
                LOG.warn(String.format("Checking the emulators of image %s failed", image.getName()), e);
            }
        }
    }

    // Answers the agents filter's requests about agents of this profile whose emulators nothing is known about.
    // The instance is rebuilt from the VM as it would be if TeamCity had asked about the agent, which also starts
    // the recovery of its emulators.
    private void answerRecoveryRequests(OrkaCloudImage image) {
        for (EmulatorRegistry.RecoveryRequest request : this.emulatorRegistry.getRecoveryRequests()) {
            if (!image.getId().equals(request.getImageId()) || !image.matchesAgentProfile(request.getProfileId())) {
                continue;
            }
            this.emulatorRegistry.removeRecoveryRequest(request.getVMName());
            if (image.findInstanceById(request.getVMName()) == null) {
                this.createInstanceFromExistingAgent(image, request.getVMName(), request.getConfigs());
            } else {
                this.recoverEmulators(image, request.getVMName(), request.getConfigs());
            }
        }
    }

    private void checkEmulators(OrkaCloudImage image) throws IOException {
        this.answerRecoveryRequests(image);

        List<OrkaCloudInstance> watched = new ArrayList<OrkaCloudInstance>();
        for (CloudInstance cloudInstance : image.getInstances()) {
            String vmName = cloudInstance.getInstanceId();
            boolean hasEmulators = this.emulatorRegistry.getRecovery(vmName) != null
                    || !this.emulatorRegistry.getEmulators(vmName).isEmpty();
            if (cloudInstance.getStatus() == InstanceStatus.RUNNING && hasEmulators) {
                watched.add((OrkaCloudInstance) cloudInstance);
            }
        }
        if (watched.isEmpty()) {
            return;
        }

        EmulatorListResponse response = this.orkaClient.getEmulators(image.getNamespace());
        if (!response.isSuccessful()) {
            LOG.warn(String.format("Listing emulators to check those of image %s failed: %s", image.getName(),
                    response.getMessage()));
            return;
        }

        for (OrkaCloudInstance instance : watched) {
            String vmName = instance.getInstanceId();
            EmulatorRegistry.Recovery recovery = this.emulatorRegistry.getRecovery(vmName);
            if (recovery != null) {
                int found = this.tryRecover(vmName, recovery.getConfigs(), response.getEmulators());
                if (found < recovery.getConfigs().size() && this.clock.getAsLong() >= recovery.getDeadline()) {
                    this.retireInstance(instance, String.format("Only %d of %d Android emulators were found for "
                            + "VM %s", found, recovery.getConfigs().size(), vmName));
                }
                continue;
            }

            String lost = findLostEmulator(vmName, this.emulatorRegistry.getEmulators(vmName),
                    response.getEmulators());
            if (lost != null) {
                this.retireInstance(instance, String.format("Android emulator %s is no longer running", lost));
            }
        }
    }

    // Returns the name of the first of the VM's emulators that the cluster no longer reports as running.
    @Nullable
    private static String findLostEmulator(String vmName, List<OrkaEmulator> emulators,
            List<EmulatorResponse> listed) {
        for (OrkaEmulator emulator : emulators) {
            boolean running = false;
            for (EmulatorResponse candidate : listed) {
                if (emulator.getName().equals(candidate.getName())
                        && (candidate.getVMName() == null || vmName.equals(candidate.getVMName()))) {
                    running = candidate.isRunning();
                }
            }
            if (!running) {
                return emulator.getName();
            }
        }
        return null;
    }

    // Terminating the instance deletes the VM, and TeamCity starts another when a queued build needs one. A build
    // running on the agent is cut off, which is accepted because its emulator is already gone.
    private void retireInstance(OrkaCloudInstance instance, String reason) {
        LOG.warn(String.format("Terminating instance %s: %s", instance.getInstanceId(), reason));
        instance.setErrorInfo(new CloudErrorInfo("Android emulators are not available", reason));
        this.terminateInstance(instance);
    }

    private void terminateNonInitilizedInstance(@NotNull final OrkaCloudInstance instance) {
        if (StringUtil.isEmpty(instance.getHost()) || instance.getPort() <= 0) {
            LOG.debug(String.format("terminating not initialized instance id: %s", instance.getInstanceId()));

            instance.setStatus(InstanceStatus.STOPPED);
            OrkaCloudImage image = (OrkaCloudImage) instance.getImage();
            image.terminateInstance(instance.getInstanceId());
        } else {
            this.terminateInstance(instance);
        }
    }

    private DeploymentResponse deployVM(String vmName, String namespace, Map<String, String> customMetadata)
            throws IOException {
        return customMetadata == null ? this.orkaClient.deployVM(vmName, namespace)
                : this.orkaClient.deployVM(vmName, namespace, customMetadata);
    }

    private Map<String, String> buildCustomMetadata(OrkaCloudImage image, @Nullable final CloudInstanceUserData data) {
        Map<String, String> customMetadata = new HashMap<String, String>();
        customMetadata.put(CommonConstants.IMAGE_ID_METADATA_KEY, image.getId());
        if (StringUtil.isNotEmpty(image.getProfileId())) {
            customMetadata.put(CommonConstants.PROFILE_ID_METADATA_KEY, image.getProfileId());
        }

        String startingInstanceId = data == null ? null
                : data.getCustomAgentConfigurationParameters().get(CommonConstants.STARTING_INSTANCE_ID_CONFIG_PARAM);
        if (StringUtil.isNotEmpty(startingInstanceId)) {
            customMetadata.put(CommonConstants.STARTING_INSTANCE_ID_METADATA_KEY, startingInstanceId);
        }

        // The agent reports these, which is how the server knows after a restart what the VM should have.
        if (!this.emulatorConfigs.isEmpty()) {
            customMetadata.put(CommonConstants.EMULATOR_CONFIGS_METADATA_KEY, String.join(",", this.emulatorConfigs));
        }

        return customMetadata;
    }

    private boolean isDaemonSetup() {
        return OrkaConstants.SETUP_MODE_DAEMON.equals(this.setupMode);
    }

    private boolean startsAgentOverSsh() {
        return !this.isDaemonSetup();
    }

    DeletionResponse deleteVM(String vmId, String namespace) throws IOException {
        return this.orkaClient.deleteVM(vmId, namespace);
    }

    VMResponse getVM(String vmName, String namespace) throws IOException {
        return this.orkaClient.getVM(vmName, namespace);
    }

    private void waitForVM(String host, int sshPort) throws InterruptedException, IOException {
        int retries = 12;
        int secondsBetweenRetries = 10;
        this.sshUtil.waitForSSH(host, sshPort, retries, secondsBetweenRetries);
    }

    public void restartInstance(@NotNull final CloudInstance instance) {
    }

    public void terminateInstance(@NotNull final CloudInstance instance) {
        OrkaCloudInstance orkaInstance = (OrkaCloudInstance) instance;
        // Deleting the VM removes its emulators, so their addresses stop being handed to builds from here on.
        this.emulatorRegistry.remove(instance.getInstanceId());
        this.scheduledExecutorService.submit(() -> {
            try {
                LOG.debug(String.format("terminateInstance id: %s", instance.getInstanceId()));
                OrkaCloudImage image = (OrkaCloudImage) instance.getImage();

                LOG.debug(String.format("terminateInstance with image id: %s", image.getId()));

                orkaInstance.setStatus(InstanceStatus.SCHEDULED_TO_STOP);

                if (this.startsAgentOverSsh()) {
                    this.remoteAgent.stopAgent(orkaInstance.getHost(), orkaInstance.getPort(), image.getUser(),
                            image.getPassword(), this.agentDirectory);
                }

                LOG.debug("terminateInstance deleting vm");
                orkaInstance.setStatus(InstanceStatus.STOPPING);
                DeletionResponse response = this.deleteVM(instance.getInstanceId(), orkaInstance.getNamespace());
                if (response.isSuccessful()) {
                    orkaInstance.setStatus(InstanceStatus.STOPPED);
                    image.terminateInstance(instance.getInstanceId());
                } else {
                    this.setInstanceForDeletion(orkaInstance,
                            new CloudErrorInfo("Error deleting VM", response.getMessage()));
                }
            } catch (IOException e) {
                LOG.debug("terminateInstance error", e);
                orkaInstance.setStatus(InstanceStatus.ERROR);
                this.setInstanceForDeletion(orkaInstance, new CloudErrorInfo(e.getMessage(), e.toString(), e));
            }
        });
    }

    private void setInstanceForDeletion(OrkaCloudInstance instance, CloudErrorInfo errorInfo) {
        instance.setErrorInfo(errorInfo);
        instance.setMarkedForTermination(true);
    }

    public void dispose() {
        if (this.removedFailedInstancesScheduledTask != null) {
            this.removedFailedInstancesScheduledTask.cancel(false);
        }
        if (this.emulatorCheckScheduledTask != null) {
            this.emulatorCheckScheduledTask.cancel(false);
        }

        for (final OrkaCloudImage image : this.images) {
            image.dispose();
        }
        this.images.clear();
    }

    @Nullable
    private OrkaCloudImage findImage(@NotNull final AgentDescription agentDescription) {
        final Map<String, String> configParams = agentDescription.getConfigurationParameters();
        final String imageId = configParams.get(CommonConstants.IMAGE_ID_PARAM_NAME);
        final String profileId = configParams.get(CommonConstants.PROFILE_ID_PARAM_NAME);
        LOG.debug(String.format("findImage with imageId: %s, profileId: %s", imageId, profileId));
        final OrkaCloudImage image = imageId == null ? null : this.findImageById(imageId);
        return image != null && image.matchesAgentProfile(profileId) ? image : null;
    }

    @Nullable
    private String findInstanceId(@NotNull final AgentDescription agentDescription) {
        return agentDescription.getConfigurationParameters().get(CommonConstants.INSTANCE_ID_PARAM_NAME);
    }

    private String getRealHost(String host) {
        return this.nodeMappings.keySet().stream().filter(k -> k.equalsIgnoreCase(host)).findFirst()
                .map(k -> this.nodeMappings.get(k)).orElse(host);
    }
}
