package com.macstadium.orka;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.macstadium.orka.client.DeletionResponse;
import com.macstadium.orka.client.DeploymentResponse;
import com.macstadium.orka.client.EmulatorListResponse;
import com.macstadium.orka.client.EmulatorResponse;
import com.macstadium.orka.client.HttpResponse;
import com.macstadium.orka.client.OrkaClient;
import com.macstadium.orka.client.VMResponse;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import jetbrains.buildServer.clouds.CloudInstanceUserData;
import jetbrains.buildServer.serverSide.AgentDescription;

import org.mockito.InOrder;
import org.testng.annotations.Test;

@Test
public class OrkaCloudClientEmulatorTest {
    private static final String IMAGE = "imageId";
    private static final String VM = "vm-abcde";
    private static final String NAMESPACE = "orka-default";
    private static final long MINUTE = TimeUnit.MINUTES.toMillis(1);

    public void when_profile_lists_emulators_should_deploy_them_in_order_before_starting_the_agent()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        stubEmulator(orkaClient, "tablet", VM + "-emu-2", 5557);
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, " pixel , tablet,", null, orkaClient,
                remoteAgent, registry, new long[] { 0 });

        OrkaCloudInstance instance = start(client);

        InOrder order = inOrder(orkaClient, remoteAgent);
        order.verify(orkaClient).deployEmulator(NAMESPACE, VM, "pixel", VM + "-emu-1", 10);
        order.verify(orkaClient).deployEmulator(NAMESPACE, VM, "tablet", VM + "-emu-2", 10);
        order.verify(remoteAgent).startAgent(eq(VM), any(), any(), any(), anyInt(), any(), any(), any(), any(), any());

        List<OrkaEmulator> emulators = registry.getEmulators(VM);
        assertEquals(2, emulators.size());
        assertEquals("192.168.64.1:5555", emulators.get(0).getAdbTarget());
        assertEquals("tablet", emulators.get(1).getConfig());
        assertFalse(registry.isPending(VM));
        assertEquals(jetbrains.buildServer.clouds.InstanceStatus.RUNNING, instance.getStatus());
    }

    public void when_profile_lists_no_emulators_should_not_call_the_emulator_api() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, " , ", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        start(client);

        verify(orkaClient, never()).deployEmulator(any(), any(), any(), any(), any());
        verify(orkaClient, never()).getEmulators(any());
        assertFalse(registry.isKnown(VM));
        assertEquals(1, client.getImages().iterator().next().getInstances().size());
    }

    public void when_running_in_daemon_mode_should_hold_the_agent_until_emulators_are_ready() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        EmulatorRegistry registry = new EmulatorRegistry();
        boolean[] pendingDuringDeploy = { false };
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            pendingDuringDeploy[0] = registry.isPending(VM);
            return emulator(VM + "-emu-1", 5555);
        });
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        start(client);

        assertTrue(pendingDuringDeploy[0]);
        assertFalse(registry.isPending(VM));
        assertEquals(1, registry.getEmulators(VM).size());
    }

    public void when_an_emulator_fails_should_delete_the_vm_and_back_off() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        EmulatorResponse failure = new EmulatorResponse(null, null, null, null, 0, "node has no capacity");
        failure.setHttpResponse(new HttpResponse("", 500, false));
        when(orkaClient.deployEmulator(any(), any(), eq("tablet"), any(), any())).thenReturn(failure);
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        EmulatorRegistry registry = new EmulatorRegistry();
        long[] now = { 0 };
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel,tablet", null, orkaClient,
                remoteAgent, registry, now);
        OrkaCloudImage image = client.findImageById(IMAGE);

        start(client);

        verify(orkaClient).deleteVM(VM, NAMESPACE);
        verify(remoteAgent, never()).startAgent(any(), any(), any(), any(), anyInt(), any(), any(), any(), any(),
                any());
        assertEquals(0, image.getInstances().size());
        assertFalse(registry.isKnown(VM));
        assertNotNull(image.getErrorInfo());
        assertTrue(image.getErrorInfo().getDetailedMessage().contains("node has no capacity"));

        assertFalse(client.canStartNewInstance(image));
        now[0] += MINUTE;
        assertTrue(client.canStartNewInstance(image));
    }

    public void when_emulators_deploy_after_a_failure_should_clear_the_image_error() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any()))
                .thenThrow(new IOException("connection reset")).thenReturn(emulator(VM + "-emu-1", 5555));
        long[] now = { 0 };
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), now);
        OrkaCloudImage image = client.findImageById(IMAGE);

        start(client);
        assertNotNull(image.getErrorInfo());
        now[0] += MINUTE;
        start(client);

        assertNull(image.getErrorInfo());
        assertTrue(client.canStartNewInstance(image));
        assertEquals(1, image.getInstances().size());
    }

    public void when_the_vm_cannot_be_deleted_after_a_failure_should_mark_the_instance_for_termination()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenThrow(new IOException("failed"));
        when(orkaClient.deleteVM(any(), any())).thenThrow(new IOException("unreachable"));
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });

        OrkaCloudInstance instance = start(client);

        assertTrue(instance.isMarkedForTermination());
        assertEquals(jetbrains.buildServer.clouds.InstanceStatus.ERROR, instance.getStatus());
    }

    public void when_an_emulator_has_no_relay_address_should_fail_the_instance() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        EmulatorResponse noRelay = new EmulatorResponse(VM + "-emu-1", VM, "Running", null, 0, null);
        noRelay.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenReturn(noRelay);
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });

        start(client);

        verify(orkaClient).deleteVM(VM, NAMESPACE);
    }

    public void when_emulators_share_the_timeout_should_give_each_deploy_what_is_left() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        long[] now = { 0 };
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            now[0] += 2 * MINUTE + 1;
            return emulator(invocation.getArgument(3), 5555);
        });
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "a,b,c", "5", orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), now);

        start(client);

        // Two deploys of just over two minutes leave under one minute of five, which is rounded up to one.
        verify(orkaClient).deployEmulator(NAMESPACE, VM, "a", VM + "-emu-1", 5);
        verify(orkaClient).deployEmulator(NAMESPACE, VM, "b", VM + "-emu-2", 3);
        verify(orkaClient).deployEmulator(NAMESPACE, VM, "c", VM + "-emu-3", 1);
        verify(orkaClient, never()).deleteVM(any(), any());
    }

    public void when_the_timeout_runs_out_should_not_deploy_the_remaining_emulators() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        long[] now = { 0 };
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            now[0] += 5 * MINUTE;
            return emulator(invocation.getArgument(3), 5555);
        });
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "a,b", "5", orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), now);

        start(client);

        verify(orkaClient, never()).deployEmulator(any(), any(), eq("b"), any(), any());
        verify(orkaClient).deleteVM(VM, NAMESPACE);
    }

    public void when_an_emulator_name_is_too_long_should_fail_before_deploying_any() throws IOException {
        String longVm = "vm-" + new String(new char[56]).replace('\0', 'a');
        OrkaClient orkaClient = getOrkaClientMock(longVm);
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });

        start(client);

        verify(orkaClient, never()).deployEmulator(any(), any(), any(), any(), any());
        verify(orkaClient).deleteVM(longVm, NAMESPACE);
    }

    public void when_terminating_an_instance_should_forget_its_emulators() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        OrkaCloudInstance instance = start(client);

        client.terminateInstance(instance);

        assertFalse(registry.isKnown(VM));
        verify(orkaClient).deleteVM(VM, NAMESPACE);
    }

    public void when_an_agent_reconnects_after_a_restart_should_recover_its_emulators_by_exact_vm_name()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        VMResponse vmResponse = new VMResponse(VM, 22, "host", null);
        vmResponse.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.getVM(any(), any())).thenReturn(vmResponse);
        EmulatorListResponse list = new EmulatorListResponse(Arrays.asList(
                listed(VM + "-emu-2", VM, "192.168.64.1", 5557),
                listed(VM + "-emu-1", VM, "192.168.64.1", 5555),
                listed(VM + "2-emu-1", VM + "2", "192.168.64.1", 5559),
                listed(VM + "-emu-3", VM, null, 0)), null);
        list.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(list);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel,tablet", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        assertNotNull(client.findInstanceByAgent(getAgent(VM)));

        List<OrkaEmulator> emulators = registry.getEmulators(VM);
        assertEquals(2, emulators.size());
        assertEquals("192.168.64.1:5555", emulators.get(0).getAdbTarget());
        assertEquals("pixel", emulators.get(0).getConfig());
        assertEquals("tablet", emulators.get(1).getConfig());
    }

    public void when_recovery_finds_only_some_emulators_should_hold_the_agent_and_finish_on_a_later_check()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubRunningVm(orkaClient);
        when(orkaClient.getEmulators(NAMESPACE))
                .thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555)))
                .thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555),
                        listed(VM + "-emu-2", VM, "192.168.64.1", 5557)));
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel,tablet", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        assertNotNull(client.findInstanceByAgent(getAgent(VM)));
        assertTrue(registry.isPending(VM));
        assertFalse(registry.isReady(VM, 2));
        assertTrue(registry.getEmulators(VM).isEmpty());

        client.checkEmulators();

        assertTrue(registry.isReady(VM, 2));
        verify(orkaClient, never()).deleteVM(any(), any());
    }

    public void when_the_filter_asks_about_an_unknown_agent_should_rebuild_the_instance_and_its_emulators()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubRunningVm(orkaClient);
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555)));
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        OrkaCloudImage image = client.findImageById(IMAGE);
        registry.requestRecovery(VM, IMAGE, null, Arrays.asList("pixel"));
        registry.requestRecovery("vm-other", "another-image", null, Arrays.asList("pixel"));

        client.checkEmulators();

        assertNotNull(image.findInstanceById(VM));
        assertTrue(registry.isReady(VM, 1));
        // A request for another profile's image is left for that profile.
        assertEquals(1, registry.getRecoveryRequests().size());
        assertNull(image.findInstanceById("vm-other"));
    }

    public void when_the_filter_asks_about_an_agent_whose_vm_is_gone_should_not_create_an_instance()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        VMResponse missing = new VMResponse(null, 0, null, "not found");
        missing.setHttpResponse(new HttpResponse("", 404, false));
        when(orkaClient.getVM(any(), any())).thenReturn(missing);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        registry.requestRecovery(VM, IMAGE, null, Arrays.asList("pixel"));

        client.checkEmulators();

        assertNull(client.findImageById(IMAGE).findInstanceById(VM));
        assertFalse(registry.isReady(VM, 1));
        assertEquals(0, registry.getRecoveryRequests().size());
    }

    public void when_recovery_finds_nothing_should_hold_the_agent() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubRunningVm(orkaClient);
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(list());
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        assertNotNull(client.findInstanceByAgent(getAgent(VM)));

        assertTrue(registry.isPending(VM));
        assertFalse(registry.isReady(VM, 1));
    }

    public void when_emulators_are_still_missing_after_the_deploy_timeout_should_terminate_the_instance()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubRunningVm(orkaClient);
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555)));
        EmulatorRegistry registry = new EmulatorRegistry();
        long[] now = { 0 };
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel,tablet", "5", orkaClient,
                mock(RemoteAgent.class), registry, now);
        client.findInstanceByAgent(getAgent(VM));

        now[0] = 5 * MINUTE - 1;
        client.checkEmulators();
        verify(orkaClient, never()).deleteVM(any(), any());

        now[0] = 5 * MINUTE;
        client.checkEmulators();

        verify(orkaClient).deleteVM(VM, NAMESPACE);
        assertFalse(registry.isKnown(VM));
    }

    public void when_the_agent_reports_its_configs_should_recover_with_those_and_not_the_profile()
            throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubRunningVm(orkaClient);
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555)));
        EmulatorRegistry registry = new EmulatorRegistry();
        // The profile was edited after the VM was deployed, and now lists other configs.
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "tablet,phone", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        AgentDescription agent = getAgent(VM);
        agent.getConfigurationParameters().put(CommonConstants.EMULATOR_CONFIGS_PARAM_NAME, "pixel");

        client.findInstanceByAgent(agent);

        assertTrue(registry.isReady(VM, 1));
        assertEquals("pixel", registry.getEmulators(VM).get(0).getConfig());
    }

    public void when_an_emulator_is_gone_should_terminate_the_instance() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        stubEmulator(orkaClient, "tablet", VM + "-emu-2", 5557);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel,tablet", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        OrkaCloudInstance instance = start(client);
        when(orkaClient.getEmulators(NAMESPACE))
                .thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555),
                        listed(VM + "-emu-2", VM, "192.168.64.1", 5557)))
                .thenReturn(list(listed(VM + "-emu-1", VM, "192.168.64.1", 5555)));

        client.checkEmulators();
        verify(orkaClient, never()).deleteVM(any(), any());

        client.checkEmulators();

        verify(orkaClient).deleteVM(VM, NAMESPACE);
        assertFalse(registry.isKnown(VM));
        assertTrue(instance.getErrorInfo().getDetailedMessage().contains(VM + "-emu-2"));
    }

    public void when_an_emulator_is_no_longer_running_should_terminate_the_instance() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });
        start(client);
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(
                list(new EmulatorResponse(VM + "-emu-1", VM, "Failed", "192.168.64.1", 5555, null)));

        client.checkEmulators();

        verify(orkaClient).deleteVM(VM, NAMESPACE);
    }

    public void when_the_emulator_list_cannot_be_read_should_not_terminate_anything() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });
        start(client);
        EmulatorListResponse failed = new EmulatorListResponse(null, "unavailable");
        failed.setHttpResponse(new HttpResponse("", 503, false));
        when(orkaClient.getEmulators(NAMESPACE)).thenReturn(failed).thenThrow(new IOException("unreachable"));

        client.checkEmulators();
        client.checkEmulators();

        verify(orkaClient, never()).deleteVM(any(), any());
        assertTrue(registry.isReady(VM, 1));
    }

    public void when_no_instance_has_emulators_should_not_list_them() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, null, null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });
        start(client);

        client.checkEmulators();

        verify(orkaClient, never()).getEmulators(any());
    }

    public void when_running_in_daemon_mode_should_send_the_emulator_configs_as_vm_metadata() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        stubEmulator(orkaClient, "tablet", VM + "-emu-2", 5557);
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_DAEMON, "pixel, tablet", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), new long[] { 0 });

        start(client);

        org.mockito.ArgumentCaptor<Map<String, String>> metadata = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(orkaClient).deployVM(any(), any(), metadata.capture());
        assertEquals("pixel,tablet", metadata.getValue().get(CommonConstants.EMULATOR_CONFIGS_METADATA_KEY));
    }

    public void when_starting_the_agent_over_ssh_should_pass_it_the_emulator_configs() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        stubEmulator(orkaClient, "pixel", VM + "-emu-1", 5555);
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient, remoteAgent,
                new EmulatorRegistry(), new long[] { 0 });

        start(client);

        verify(remoteAgent).startAgent(eq(VM), any(), any(), any(), anyInt(), any(), any(), any(), any(),
                eq("pixel"));
    }

    public void when_orka_turns_a_deploy_down_should_back_off_for_longer_than_after_a_timeout() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        EmulatorResponse unknown = new EmulatorResponse(null, null, null, null, 0, "config not found");
        unknown.setHttpResponse(new HttpResponse("", 404, false));
        when(orkaClient.deployEmulator(any(), any(), any(), any(), any())).thenReturn(unknown);
        long[] now = { 0 };
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), new EmulatorRegistry(), now);
        OrkaCloudImage image = client.findImageById(IMAGE);

        // Seven failures in a row reach the cap, which is thirty minutes for a failure that cannot fix itself.
        for (int i = 0; i < 7; i++) {
            start(client);
            now[0] += 30 * MINUTE;
        }
        start(client);
        now[0] += 5 * MINUTE;

        assertFalse(client.canStartNewInstance(image));
    }

    public void when_recovery_cannot_list_emulators_should_still_return_the_instance() throws IOException {
        OrkaClient orkaClient = getOrkaClientMock();
        VMResponse vmResponse = new VMResponse(VM, 22, "host", null);
        vmResponse.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.getVM(any(), any())).thenReturn(vmResponse);
        when(orkaClient.getEmulators(any())).thenThrow(new IOException("unreachable"));
        EmulatorRegistry registry = new EmulatorRegistry();
        OrkaCloudClient client = getClient(OrkaConstants.SETUP_MODE_SSH, "pixel", null, orkaClient,
                mock(RemoteAgent.class), registry, new long[] { 0 });

        assertNotNull(client.findInstanceByAgent(getAgent(VM)));
        assertTrue(registry.isPending(VM));
        assertFalse(registry.isReady(VM, 1));
    }

    public void when_parsing_emulator_settings_should_keep_order_and_repeats_and_default_the_timeout() {
        assertEquals(Arrays.asList("b", "a", "b"), OrkaCloudClient.parseEmulatorConfigs(" b, a ,,b "));
        assertTrue(OrkaCloudClient.parseEmulatorConfigs(null).isEmpty());
        assertEquals(10, OrkaCloudClient.parseEmulatorDeployTimeout(null));
        assertEquals(10, OrkaCloudClient.parseEmulatorDeployTimeout("abc"));
        assertEquals(10, OrkaCloudClient.parseEmulatorDeployTimeout("0"));
        assertEquals(25, OrkaCloudClient.parseEmulatorDeployTimeout(" 25 "));
    }

    private static OrkaCloudInstance start(OrkaCloudClient client) {
        CloudInstanceUserData data = mock(CloudInstanceUserData.class);
        when(data.getCustomAgentConfigurationParameters()).thenReturn(new HashMap<String, String>());
        return (OrkaCloudInstance) client.startNewInstance(client.findImageById(IMAGE), data);
    }

    private static OrkaCloudClient getClient(String setupMode, String emulatorConfigs, String timeout,
            OrkaClient orkaClient, RemoteAgent remoteAgent, EmulatorRegistry registry, long[] now) {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        when(executor.submit(any(Runnable.class))).thenAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return CompletableFuture.completedFuture(null);
        });
        return new OrkaCloudClient(Utils.getEmulatorParametersMock(IMAGE, setupMode, emulatorConfigs, timeout),
                orkaClient, executor, remoteAgent, mock(SSHUtil.class), registry, () -> now[0]);
    }

    private static OrkaClient getOrkaClientMock() throws IOException {
        return getOrkaClientMock(VM);
    }

    private static OrkaClient getOrkaClientMock(String vmName) throws IOException {
        OrkaClient orkaClient = mock(OrkaClient.class);
        DeploymentResponse deployment = new DeploymentResponse("10.10.10.1", 8822, vmName, null);
        deployment.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.deployVM(any(), any())).thenReturn(deployment);
        when(orkaClient.deployVM(any(), any(), any())).thenReturn(deployment);
        DeletionResponse deletion = new DeletionResponse("Success");
        deletion.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.deleteVM(any(), any())).thenReturn(deletion);
        return orkaClient;
    }

    private static void stubEmulator(OrkaClient orkaClient, String config, String name, int port)
            throws IOException {
        when(orkaClient.deployEmulator(anyString(), anyString(), eq(config), eq(name), any()))
                .thenReturn(emulator(name, port));
    }

    private static EmulatorResponse emulator(String name, int port) {
        EmulatorResponse response = new EmulatorResponse(name, VM, "Running", "192.168.64.1", port, null);
        response.setHttpResponse(new HttpResponse("", 200, true));
        return response;
    }

    private static EmulatorListResponse list(EmulatorResponse... emulators) {
        EmulatorListResponse list = new EmulatorListResponse(Arrays.asList(emulators), null);
        list.setHttpResponse(new HttpResponse("", 200, true));
        return list;
    }

    private static void stubRunningVm(OrkaClient orkaClient) throws IOException {
        VMResponse vmResponse = new VMResponse(VM, 22, "host", null);
        vmResponse.setHttpResponse(new HttpResponse("", 200, true));
        when(orkaClient.getVM(any(), any())).thenReturn(vmResponse);
    }

    private static EmulatorResponse listed(String name, String vmName, String relayIp, int relayPort) {
        return new EmulatorResponse(name, vmName, "Running", relayIp, relayPort, null);
    }

    private static AgentDescription getAgent(String instanceId) {
        Map<String, String> params = new HashMap<String, String>();
        params.put(OrkaConstants.INSTANCE_ID_PARAM_NAME, instanceId);
        params.put(OrkaConstants.IMAGE_ID_PARAM_NAME, IMAGE);
        AgentDescription agent = mock(AgentDescription.class);
        when(agent.getConfigurationParameters()).thenReturn(params);
        return agent;
    }
}
