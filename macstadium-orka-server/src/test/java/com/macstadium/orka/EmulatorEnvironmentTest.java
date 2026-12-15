package com.macstadium.orka;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import org.testng.annotations.Test;

@Test
public class EmulatorEnvironmentTest {
    public void when_no_emulators_should_build_nothing() {
        assertTrue(EmulatorEnvironment.build(Collections.<OrkaEmulator>emptyList()).isEmpty());
        assertTrue(EmulatorEnvironment.build(null).isEmpty());
    }

    public void when_two_emulators_should_build_indexed_first_and_alias_variables() {
        Map<String, String> env = EmulatorEnvironment.build(Arrays.asList(
                new OrkaEmulator("vm-emu-1", "pixel8-api36", "192.168.64.1", 5555),
                new OrkaEmulator("vm-emu-2", "tablet.api35", "192.168.64.1", 5557)));

        assertEquals("2", env.get("ORKA_EMULATOR_COUNT"));
        assertEquals("192.168.64.1:5555", env.get("ORKA_EMULATOR_1_ADB"));
        assertEquals("192.168.64.1", env.get("ORKA_EMULATOR_1_ADB_HOST"));
        assertEquals("5555", env.get("ORKA_EMULATOR_1_ADB_PORT"));
        assertEquals("vm-emu-1", env.get("ORKA_EMULATOR_1_NAME"));
        assertEquals("pixel8-api36", env.get("ORKA_EMULATOR_1_CONFIG"));
        assertEquals("192.168.64.1:5557", env.get("ORKA_EMULATOR_2_ADB"));

        assertEquals("192.168.64.1:5555", env.get("ORKA_EMULATOR_ADB"));
        assertEquals("192.168.64.1", env.get("ORKA_EMULATOR_ADB_HOST"));
        assertEquals("5555", env.get("ORKA_EMULATOR_ADB_PORT"));
        assertEquals("192.168.64.1:5555,192.168.64.1:5557", env.get("ORKA_EMULATOR_ADB_TARGETS"));

        assertEquals("192.168.64.1:5555", env.get("ORKA_EMULATOR_PIXEL8_API36_ADB"));
        assertEquals("192.168.64.1:5557", env.get("ORKA_EMULATOR_TABLET_API35_ADB"));
        assertEquals("vm-emu-2", env.get("ORKA_EMULATOR_TABLET_API35_NAME"));
    }

    public void when_config_is_repeated_should_alias_the_first_emulator() {
        Map<String, String> env = EmulatorEnvironment.build(Arrays.asList(
                new OrkaEmulator("vm-emu-1", "pixel", "host", 5555),
                new OrkaEmulator("vm-emu-2", "pixel", "host", 5557)));

        assertEquals("host:5555", env.get("ORKA_EMULATOR_PIXEL_ADB"));
        assertEquals("host:5557", env.get("ORKA_EMULATOR_2_ADB"));
    }

    public void when_two_configs_share_an_alias_should_keep_the_first() {
        Map<String, String> env = EmulatorEnvironment.build(Arrays.asList(
                new OrkaEmulator("vm-emu-1", "android-37.0", "host", 5555),
                new OrkaEmulator("vm-emu-2", "android-37-0", "host", 5557)));

        assertEquals("android-37.0", env.get("ORKA_EMULATOR_ANDROID_37_0_CONFIG"));
    }

    public void when_alias_is_a_number_should_not_overwrite_the_indexed_variables() {
        Map<String, String> env = EmulatorEnvironment.build(Arrays.asList(
                new OrkaEmulator("vm-emu-1", "first", "host", 5555),
                new OrkaEmulator("vm-emu-2", "1", "other", 5557),
                new OrkaEmulator("vm-emu-3", "adb", "other", 5559)));

        assertEquals("host:5555", env.get("ORKA_EMULATOR_1_ADB"));
        assertEquals("first", env.get("ORKA_EMULATOR_1_CONFIG"));
        // A config named "adb" is exported as ORKA_EMULATOR_ADB_ADB and leaves the first emulator's variables alone.
        assertEquals("host", env.get("ORKA_EMULATOR_ADB_HOST"));
        assertEquals("other:5559", env.get("ORKA_EMULATOR_ADB_ADB"));
    }

    public void when_reading_an_emulator_index_should_match_the_whole_vm_name() {
        assertEquals(2, EmulatorEnvironment.getEmulatorIndex("vm-abcde", "vm-abcde-emu-2"));
        assertEquals(-1, EmulatorEnvironment.getEmulatorIndex("vm-abcde", "vm-abcde2-emu-1"));
        assertEquals(-1, EmulatorEnvironment.getEmulatorIndex("vm-abcde", "vm-abcde-emu-x"));
        assertEquals(-1, EmulatorEnvironment.getEmulatorIndex("vm-abcde", "vm-abcde-emu-0"));
        assertEquals(-1, EmulatorEnvironment.getEmulatorIndex("vm-abcde", null));
        assertEquals("vm-abcde-emu-2", EmulatorEnvironment.getEmulatorName("vm-abcde", 2));
    }
}
