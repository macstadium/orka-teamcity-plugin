package com.macstadium.orka;

import java.io.IOException;

/**
 * An emulator that could not be deployed. A permanent failure is one that trying again cannot fix, such as an
 * emulator config that does not exist, and it backs off for longer than one that can pass by itself.
 */
public class EmulatorDeployException extends IOException {
    private static final long serialVersionUID = 1L;

    private final boolean permanent;

    public EmulatorDeployException(String message, boolean permanent) {
        super(message);
        this.permanent = permanent;
    }

    public boolean isPermanent() {
        return this.permanent;
    }
}
