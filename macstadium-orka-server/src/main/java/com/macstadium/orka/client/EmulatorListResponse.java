package com.macstadium.orka.client;

import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.List;

public class EmulatorListResponse extends ResponseBase {
    @SerializedName("items")
    private List<EmulatorResponse> emulators;

    public EmulatorListResponse(List<EmulatorResponse> emulators, String message) {
        super(message);
        this.emulators = emulators;
    }

    public List<EmulatorResponse> getEmulators() {
        return this.emulators != null ? Collections.unmodifiableList(this.emulators) : Collections.emptyList();
    }
}
