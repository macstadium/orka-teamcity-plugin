package com.macstadium.orka;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the server knows about the emulators of each agent VM, keyed by VM name. One registry is shared by every
 * Orka cloud profile, the build start processor and the agents filter, so it outlives the cloud clients TeamCity
 * recreates when a profile is edited. It is in memory only: after a server restart it is refilled from the Orka API
 * as agents reconnect.
 *
 * <p>A VM the registry does not know is not ready. An agent that expects emulators is held until the registry holds
 * all of them, so a lost record delays a build and never starts one without its emulators.
 */
public class EmulatorRegistry {
    /** A VM whose emulators the server is looking for on the cluster, after it lost its own record of them. */
    public static class Recovery {
        private final List<String> configs;
        private final long deadline;

        Recovery(List<String> configs, long deadline) {
            this.configs = Collections.unmodifiableList(new ArrayList<String>(configs));
            this.deadline = deadline;
        }

        /** The emulator configs the VM was deployed with, in order. */
        public List<String> getConfigs() {
            return this.configs;
        }

        /** When to give up on the VM if its emulators are still not all there, in clock milliseconds. */
        public long getDeadline() {
            return this.deadline;
        }
    }

    /** An agent the filter is holding because nothing is known about its VM's emulators. */
    public static class RecoveryRequest {
        private final String vmName;
        private final String imageId;
        private final String profileId;
        private final List<String> configs;

        RecoveryRequest(String vmName, String imageId, String profileId, List<String> configs) {
            this.vmName = vmName;
            this.imageId = imageId;
            this.profileId = profileId;
            this.configs = Collections.unmodifiableList(new ArrayList<String>(configs));
        }

        public String getVMName() {
            return this.vmName;
        }

        public String getImageId() {
            return this.imageId;
        }

        public String getProfileId() {
            return this.profileId;
        }

        public List<String> getConfigs() {
            return this.configs;
        }
    }

    private final Map<String, RecoveryRequest> requests = new ConcurrentHashMap<String, RecoveryRequest>();
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Map<String, Recovery> recovering = new ConcurrentHashMap<String, Recovery>();
    private final Map<String, List<OrkaEmulator>> ready = new ConcurrentHashMap<String, List<OrkaEmulator>>();

    /** The VM's emulators are being deployed by this server right now. */
    public void markPending(String vmName) {
        this.pending.add(vmName);
    }

    /** The VM should have emulators, but not all of them were found. An earlier deadline is kept. */
    public void markRecovering(String vmName, List<String> configs, long deadline) {
        this.recovering.putIfAbsent(vmName, new Recovery(configs, deadline));
    }

    /**
     * Asks for the emulators of a VM nothing is known about to be looked up. The agents filter calls this for an
     * agent it holds, because TeamCity does not always ask the cloud profile about a reconnected agent by itself,
     * and the agent would then be held for ever. The profile's periodic check picks the request up.
     */
    public void requestRecovery(String vmName, String imageId, String profileId, List<String> configs) {
        if (vmName != null && imageId != null && !this.isKnown(vmName)) {
            this.requests.putIfAbsent(vmName, new RecoveryRequest(vmName, imageId, profileId, configs));
        }
    }

    public List<RecoveryRequest> getRecoveryRequests() {
        return new ArrayList<RecoveryRequest>(this.requests.values());
    }

    public void removeRecoveryRequest(String vmName) {
        this.requests.remove(vmName);
    }

    public void markReady(String vmName, List<OrkaEmulator> emulators) {
        this.ready.put(vmName, Collections.unmodifiableList(new ArrayList<OrkaEmulator>(emulators)));
        this.pending.remove(vmName);
        this.recovering.remove(vmName);
    }

    public void remove(String vmName) {
        this.requests.remove(vmName);
        this.pending.remove(vmName);
        this.recovering.remove(vmName);
        this.ready.remove(vmName);
    }

    public boolean isPending(String vmName) {
        return vmName != null && (this.pending.contains(vmName) || this.recovering.containsKey(vmName));
    }

    public Recovery getRecovery(String vmName) {
        return vmName == null ? null : this.recovering.get(vmName);
    }

    public boolean isKnown(String vmName) {
        return vmName != null && (this.isPending(vmName) || this.ready.containsKey(vmName));
    }

    /** True only when every one of the emulators the VM should have is known. */
    public boolean isReady(String vmName, int expectedCount) {
        return !this.isPending(vmName) && this.getEmulators(vmName).size() == expectedCount;
    }

    public List<OrkaEmulator> getEmulators(String vmName) {
        List<OrkaEmulator> emulators = vmName == null ? null : this.ready.get(vmName);
        return emulators != null ? emulators : Collections.<OrkaEmulator>emptyList();
    }
}
