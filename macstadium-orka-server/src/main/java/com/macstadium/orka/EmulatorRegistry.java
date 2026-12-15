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
 */
public class EmulatorRegistry {
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Map<String, List<OrkaEmulator>> ready = new ConcurrentHashMap<String, List<OrkaEmulator>>();

    /** The VM's emulators are still deploying, so no build should start on its agent yet. */
    public void markPending(String vmName) {
        this.pending.add(vmName);
    }

    public void markReady(String vmName, List<OrkaEmulator> emulators) {
        this.ready.put(vmName, Collections.unmodifiableList(new ArrayList<OrkaEmulator>(emulators)));
        this.pending.remove(vmName);
    }

    public void remove(String vmName) {
        this.pending.remove(vmName);
        this.ready.remove(vmName);
    }

    public boolean isPending(String vmName) {
        return vmName != null && this.pending.contains(vmName);
    }

    public boolean isKnown(String vmName) {
        return vmName != null && (this.pending.contains(vmName) || this.ready.containsKey(vmName));
    }

    public List<OrkaEmulator> getEmulators(String vmName) {
        List<OrkaEmulator> emulators = vmName == null ? null : this.ready.get(vmName);
        return emulators != null ? emulators : Collections.<OrkaEmulator>emptyList();
    }
}
