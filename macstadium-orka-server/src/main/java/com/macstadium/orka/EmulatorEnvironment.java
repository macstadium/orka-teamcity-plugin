package com.macstadium.orka;

import com.intellij.openapi.diagnostic.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jetbrains.buildServer.log.Loggers;

/**
 * Builds the environment variables that tell a build where its emulators are. The names follow the job contract
 * shared with the Jenkins, GitHub Actions and Buildkite integrations.
 */
public final class EmulatorEnvironment {
    private static final Logger LOG = Logger.getInstance(Loggers.CLOUD_CATEGORY_ROOT + OrkaConstants.TYPE);
    private static final String PREFIX = "ORKA_EMULATOR_";

    // Emulator names are kept to the length Orka allows for the VM names they extend.
    public static final int MAX_NAME_LENGTH = 63;
    private static final String NAME_INFIX = "-emu-";
    public static final String COUNT = PREFIX + "COUNT";

    private EmulatorEnvironment() {
    }

    /**
     * Splits a comma-separated list of emulator config names. Order is kept, because it decides each emulator's
     * index, and so are repeats, which ask for two emulators of one config.
     */
    public static List<String> parseConfigs(String configs) {
        List<String> result = new ArrayList<String>();
        if (configs != null) {
            for (String config : configs.split(",")) {
                if (!config.trim().isEmpty()) {
                    result.add(config.trim());
                }
            }
        }
        return result;
    }

    /** How many emulators an agent says its VM was deployed with, from the configs it reports. */
    public static int getExpectedCount(Map<String, String> agentParameters) {
        return parseConfigs(agentParameters.get(CommonConstants.EMULATOR_CONFIGS_PARAM_NAME)).size();
    }

    public static String getEmulatorName(String vmName, int index) {
        return vmName + NAME_INFIX + index;
    }

    /**
     * Returns the 1-based index an emulator name carries for the given VM, or -1 when the name does not belong to
     * that VM. The match is on the whole VM name, so vm-abcde never claims the emulators of vm-abcde2.
     */
    public static int getEmulatorIndex(String vmName, String emulatorName) {
        String prefix = vmName + NAME_INFIX;
        if (emulatorName == null || !emulatorName.startsWith(prefix)) {
            return -1;
        }
        try {
            int index = Integer.parseInt(emulatorName.substring(prefix.length()));
            return index > 0 ? index : -1;
        } catch (NumberFormatException notAnIndex) {
            return -1;
        }
    }

    public static Map<String, String> build(List<OrkaEmulator> emulators) {
        Map<String, String> env = new LinkedHashMap<String, String>();
        if (emulators == null || emulators.isEmpty()) {
            return env;
        }

        env.put(COUNT, String.valueOf(emulators.size()));

        List<String> targets = new ArrayList<String>();
        for (int i = 0; i < emulators.size(); i++) {
            OrkaEmulator emulator = emulators.get(i);
            putEmulator(env, PREFIX + (i + 1) + "_", emulator);
            targets.add(emulator.getAdbTarget());
        }

        OrkaEmulator first = emulators.get(0);
        env.put(PREFIX + "ADB", first.getAdbTarget());
        env.put(PREFIX + "ADB_HOST", first.getHost());
        env.put(PREFIX + "ADB_PORT", String.valueOf(first.getPort()));
        env.put(PREFIX + "ADB_TARGETS", String.join(",", targets));

        // An alias points to the first emulator with its config. Two configs that sanitize to the same alias keep
        // the first one's. An alias that is empty, all digits, or would overwrite a variable set above is skipped.
        Map<String, String> aliasOwners = new HashMap<String, String>();
        for (OrkaEmulator emulator : emulators) {
            String alias = toAlias(emulator.getConfig());
            String owner = aliasOwners.get(alias);
            if (owner != null) {
                if (!owner.equals(emulator.getConfig())) {
                    LOG.warn(String.format("Not exporting %s%s_* for emulator config '%s': the alias is already "
                            + "used by emulator config '%s'", PREFIX, alias, emulator.getConfig(), owner));
                }
                continue;
            }

            Map<String, String> aliased = new LinkedHashMap<String, String>();
            putEmulator(aliased, PREFIX + alias + "_", emulator);
            if (alias.matches("\\d*") || !Collections.disjoint(env.keySet(), aliased.keySet())) {
                LOG.warn(String.format("Not exporting %s%s_* for emulator config '%s': the alias would shadow "
                        + "another variable", PREFIX, alias, emulator.getConfig()));
                continue;
            }
            aliasOwners.put(alias, emulator.getConfig());
            env.putAll(aliased);
        }

        return env;
    }

    static String toAlias(String config) {
        return config == null ? "" : config.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
    }

    private static void putEmulator(Map<String, String> env, String prefix, OrkaEmulator emulator) {
        env.put(prefix + "ADB", emulator.getAdbTarget());
        env.put(prefix + "ADB_HOST", emulator.getHost());
        env.put(prefix + "ADB_PORT", String.valueOf(emulator.getPort()));
        env.put(prefix + "NAME", emulator.getName());
        env.put(prefix + "CONFIG", emulator.getConfig());
    }
}
