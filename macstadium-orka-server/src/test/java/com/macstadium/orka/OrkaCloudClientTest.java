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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.macstadium.orka.client.DeletionResponse;
import com.macstadium.orka.client.DeploymentResponse;
import com.macstadium.orka.client.HttpResponse;
import com.macstadium.orka.client.OrkaClient;
import com.macstadium.orka.client.VMResponse;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;

import jetbrains.buildServer.clouds.CloudImage;
import jetbrains.buildServer.clouds.CloudInstanceUserData;
import jetbrains.buildServer.clouds.InstanceStatus;
import jetbrains.buildServer.serverSide.AgentDescription;

import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.testng.annotations.Test;

@Test
public class OrkaCloudClientTest {
    public void when_find_image_by_id_with_correct_id_should_return_image() throws IOException {
        String imageId = "imageId";
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                mock(OrkaClient.class), mock(ScheduledExecutorService.class), mock(RemoteAgent.class),
                mock(SSHUtil.class));

        OrkaCloudImage image = client.findImageById(imageId);
        assertNotNull(image);
    }

    public void when_find_image_by_id_with_wrong_id_should_return_null() throws IOException {
        String imageId = "imageId";
        String anotherId = "anotherId";
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                mock(OrkaClient.class), mock(ScheduledExecutorService.class), mock(RemoteAgent.class),
                mock(SSHUtil.class));

        OrkaCloudImage image = client.findImageById(anotherId);
        assertNull(image);
    }

    public void when_find_instance_by_agent_with_correct_ids_should_return_instance() throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                mock(OrkaClient.class), mock(ScheduledExecutorService.class), mock(RemoteAgent.class),
                mock(SSHUtil.class));

        OrkaCloudImage image = client.findImageById(imageId);
        image.startNewInstance(instanceId);

        AgentDescription agentDescription = this.getAgentDescriptionMock(instanceId, imageId);

        OrkaCloudInstance instance = client.findInstanceByAgent(agentDescription);
        assertNotNull(instance);
    }

    public void when_find_instance_by_agent_with_wrong_image_id_should_return_null() throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                mock(OrkaClient.class), mock(ScheduledExecutorService.class), mock(RemoteAgent.class),
                mock(SSHUtil.class));

        AgentDescription agentDescription = this.getAgentDescriptionMock(instanceId, "wrong-image-id");

        OrkaCloudInstance instance = client.findInstanceByAgent(agentDescription);
        assertNull(instance);
    }

    public void when_find_instance_by_agent_with_no_instance_id_should_return_null() throws IOException {
        String imageId = "imageId";
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                mock(OrkaClient.class), mock(ScheduledExecutorService.class), mock(RemoteAgent.class),
                mock(SSHUtil.class));

        AgentDescription agentDescription = this.getAgentDescriptionMock(null, imageId);

        OrkaCloudInstance instance = client.findInstanceByAgent(agentDescription);
        assertNull(instance);
    }

    @Test
    public void when_find_instance_by_agent_with_correct_ids_no_instance_and_existing_orka_vm_should_create_instance()
            throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";

        OrkaClient orkaClient = mock(OrkaClient.class);
        VMResponse vmInstance = new VMResponse(instanceId, 22, "host", null);
        vmInstance.setHttpResponse(new HttpResponse("instanceId", 200, true));
        when(orkaClient.getVM(any(), any())).thenReturn(vmInstance);

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                mock(ScheduledExecutorService.class), mock(RemoteAgent.class), mock(SSHUtil.class));

        AgentDescription agentDescription = this.getAgentDescriptionMock(instanceId, imageId);
        OrkaCloudInstance instance = client.findInstanceByAgent(agentDescription);
        assertNotNull(instance);
        assertEquals(instanceId, instance.getInstanceId());
        assertEquals(imageId, instance.getImageId());
    }

    public void when_two_profiles_share_a_vm_config_should_match_agent_only_to_its_own_profile() throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        OrkaClient orkaClientA = this.getOrkaClientWithExistingVM(instanceId);
        OrkaClient orkaClientB = this.getOrkaClientWithExistingVM(instanceId);
        OrkaCloudClient clientA = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_SSH, "profile-a"),
                orkaClientA, mock(ScheduledExecutorService.class), mock(RemoteAgent.class), mock(SSHUtil.class));
        OrkaCloudClient clientB = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_SSH, "profile-b"),
                orkaClientB, mock(ScheduledExecutorService.class), mock(RemoteAgent.class), mock(SSHUtil.class));
        clientA.findImageById(imageId).startNewInstance(instanceId);

        AgentDescription agentDescription = this.getAgentDescriptionMock(instanceId, imageId, "profile-a");

        assertNotNull(clientA.findInstanceByAgent(agentDescription));
        assertNull(clientB.findInstanceByAgent(agentDescription));
        verify(orkaClientB, never()).getVM(any(), any());
        assertEquals(0, clientB.findImageById(imageId).getInstances().size());
    }

    public void when_agent_reports_no_profile_id_should_keep_matching_by_image_id() throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_SSH, "profile-b"),
                this.getOrkaClientWithExistingVM(instanceId), mock(ScheduledExecutorService.class),
                mock(RemoteAgent.class), mock(SSHUtil.class));

        AgentDescription agentDescription = this.getAgentDescriptionMock(instanceId, imageId);

        OrkaCloudInstance instance = client.findInstanceByAgent(agentDescription);
        assertNotNull(instance);
        assertEquals(instanceId, instance.getInstanceId());
    }

    public void when_start_new_instance_over_ssh_should_pass_profile_id_to_agent() throws IOException {
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock("imageId", null, OrkaConstants.SETUP_MODE_SSH, "profile-a"),
                orkaClient, this.getScheduledExecutorService(), remoteAgent, mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        verify(remoteAgent).startAgent(any(), eq("imageId"), eq("profile-a"), any(), anyInt(), any(), any(), any(),
                any());
    }

    public void when_start_new_instance_with_daemon_should_send_profile_id_metadata() throws IOException {
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock("imageId", null, OrkaConstants.SETUP_MODE_DAEMON, "profile-a"),
                orkaClient, this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        ArgumentCaptor<Map<String, String>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(orkaClient).deployVM(any(), any(), metadata.capture());
        assertEquals("profile-a", metadata.getValue().get(CommonConstants.PROFILE_ID_METADATA_KEY));
    }

    public void when_start_new_instance_should_return_new_instance() throws IOException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        String host = "10.10.10.1";
        int sshPort = 8822;

        OrkaClient orkaClient = this.getOrkaClientMock(host, sshPort, instanceId);

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(instanceId, instance.getInstanceId());
        assertEquals(imageId, instance.getImageId());
        assertEquals(host, instance.getHost());
        assertEquals(sshPort, instance.getPort());
        assertEquals(InstanceStatus.RUNNING, instance.getStatus());
    }

    public void when_start_new_instance_with_failing_vm_should_terminate_instance()
            throws IOException, InterruptedException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        String host = "10.10.10.1";
        int sshPort = 8822;

        OrkaClient orkaClient = this.getOrkaClientMock(host, sshPort, instanceId);
        SSHUtil sshUtilMock = mock(SSHUtil.class);
        when(sshUtilMock.waitForSSH(anyString(), anyInt(), anyInt(), anyInt())).thenThrow(new IOException("Error"));

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), sshUtilMock);

        client.startNewInstance(this.getImage(client), null);

        assertEquals(0, this.getImage(client).getInstances().size());
    }

    public void when_start_new_instance_with_failing_deploy_should_terminate_instance()
            throws IOException, InterruptedException {
        String imageId = "imageId";
        String instanceId = "instanceId";
        String host = "10.10.10.1";
        int sshPort = 8822;

        OrkaClient orkaClient = this.getOrkaClientMock(host, sshPort, instanceId);
        when(orkaClient.deployVM(any(), any())).thenThrow(new IOException("Error"));
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        assertEquals(0, this.getImage(client).getInstances().size());
    }

    public void when_terminate_instance_should_return_remove_instance() throws IOException {
        String imageId = "imageId";

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId),
                this.getOrkaClientMock("host", 22, "instanceId"), this.getScheduledExecutorService(),
                mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(1, this.getImage(client).getInstances().size());

        client.terminateInstance(instance);

        assertEquals(0, this.getImage(client).getInstances().size());
    }

    public void when_terminate_instance_throws_should_mark_instance() throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        when(orkaClient.deleteVM(any(), any())).thenThrow(new IOException("Error"));
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(1, this.getImage(client).getInstances().size());

        client.terminateInstance(instance);

        assertEquals(1, this.getImage(client).getInstances().size());
        assertTrue("Instance marked for termination", instance.isMarkedForTermination());
    }

    public void when_terminate_instance_and_delete_vm_returns_error_should_mark_instance() throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        DeletionResponse deletionResponse = new DeletionResponse("Error");
        deletionResponse.setHttpResponse(new HttpResponse("imageId", 400, false));
        when(orkaClient.deleteVM(any(), any())).thenReturn(deletionResponse);
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(1, this.getImage(client).getInstances().size());

        client.terminateInstance(instance);

        assertEquals(1, this.getImage(client).getInstances().size());
        assertTrue("Instance marked for termination", instance.isMarkedForTermination());
    }

    public void when_private_host_is_overridden_should_connect_to_public_host() throws IOException {
        String imageId = "imageId";
        String privateHost = "10.10.10.4";
        String publicHost = "100.100.100.4";
        String nodeMappings = String.format("10.10.10.3;100.100.100.3\r%s;%s\r10.10.10.5;100.100.100.5", privateHost,
                publicHost);

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId, nodeMappings),
                this.getOrkaClientMock(privateHost, 22, "instanceId"), this.getScheduledExecutorService(),
                mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(publicHost, instance.getHost());
    }

    public void when_private_host_is_not_overridden_should_connect_to_private_host() throws IOException {
        String imageId = "imageId";
        String privateHost = "10.10.10.4";
        String nodeMappings = "10.10.10.3;100.100.100.3\r10.10.10.5;100.100.100.5";

        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId, nodeMappings),
                this.getOrkaClientMock(privateHost, 22, "instanceId"), this.getScheduledExecutorService(),
                mock(RemoteAgent.class), mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        assertEquals(privateHost, instance.getHost());
    }

    public void when_terminate_instance_over_ssh_should_report_stopping_before_deleting_vm() throws IOException {
        assertReportsStoppingBeforeDelete(OrkaConstants.SETUP_MODE_SSH);
    }

    public void when_terminate_instance_with_daemon_should_report_stopping_before_deleting_vm() throws IOException {
        assertReportsStoppingBeforeDelete(OrkaConstants.SETUP_MODE_DAEMON);
    }

    public void when_start_new_instance_with_daemon_should_skip_ssh_and_send_custom_metadata() throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_DAEMON), orkaClient,
                this.getScheduledExecutorService(), remoteAgent, mock(SSHUtil.class));

        CloudInstanceUserData data = mock(CloudInstanceUserData.class);
        when(data.getCustomAgentConfigurationParameters()).thenReturn(
                Collections.singletonMap(CommonConstants.STARTING_INSTANCE_ID_CONFIG_PARAM, "startingId"));
        when(data.getServerAddress()).thenReturn("https://teamcity.example.com");

        client.startNewInstance(this.getImage(client), data);

        verify(remoteAgent, never()).startAgent(any(), any(), any(), any(), anyInt(), any(), any(), any(), any());
        ArgumentCaptor<Map<String, String>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(orkaClient).deployVM(any(), any(), metadata.capture());
        assertEquals(imageId, metadata.getValue().get(CommonConstants.IMAGE_ID_METADATA_KEY));
        // The starting instance id is what TeamCity matches the registering agent against. Without
        // it the server waits out the whole timeout and kills the instance, with nothing in the log
        // to say the id never travelled.
        assertEquals("startingId", metadata.getValue().get(CommonConstants.STARTING_INSTANCE_ID_METADATA_KEY));
        // What lets one image serve several servers: the image's startup script reads it.
        assertEquals("https://teamcity.example.com",
                metadata.getValue().get(CommonConstants.SERVER_URL_METADATA_KEY));
    }

    public void when_start_new_instance_with_daemon_and_no_user_data_should_omit_starting_instance_id()
            throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_DAEMON), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        ArgumentCaptor<Map<String, String>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(orkaClient).deployVM(any(), any(), metadata.capture());
        // Absent, not the string "null": the agent treats any non-empty value as a real id.
        assertFalse(metadata.getValue().containsKey(CommonConstants.STARTING_INSTANCE_ID_METADATA_KEY));
        // Absent, not the string "null": a startup script would write it out as the server URL.
        assertFalse(metadata.getValue().containsKey(CommonConstants.SERVER_URL_METADATA_KEY));
    }

    public void when_setup_mode_is_unset_should_behave_exactly_like_ssh() throws IOException {
        // A profile saved before daemon mode shipped has no setupMode parameter at all, so
        // getParameter returns null. That must keep using SSH and the two-argument deploy.
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId, null, null),
                orkaClient, this.getScheduledExecutorService(), remoteAgent, mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        verify(orkaClient).deployVM(any(), any());
        verify(orkaClient, never()).deployVM(any(), any(), any());
        verify(remoteAgent).startAgent(any(), any(), any(), any(), anyInt(), any(), any(), any(), any());
    }

    public void when_terminate_instance_with_daemon_should_not_stop_agent_over_ssh() throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        RemoteAgent remoteAgent = mock(RemoteAgent.class);
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, OrkaConstants.SETUP_MODE_DAEMON), orkaClient,
                this.getScheduledExecutorService(), remoteAgent, mock(SSHUtil.class));

        OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);
        client.terminateInstance(instance);

        verify(remoteAgent, never()).stopAgent(any(), anyInt(), any(), any(), any());
    }

    public void when_start_new_instance_over_ssh_should_use_two_argument_deploy() throws IOException {
        // Pins the backward-compatibility promise: an SSH profile's deploy payload must
        // stay byte-identical to before daemon mode existed, not merely accept a null
        // customMetadata on the three-argument overload.
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        OrkaCloudClient client = new OrkaCloudClient(Utils.getCloudClientParametersMock(imageId), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        client.startNewInstance(this.getImage(client), null);

        verify(orkaClient).deployVM(any(), any());
    }

    private void assertReportsStoppingBeforeDelete(String setupMode) throws IOException {
        String imageId = "imageId";
        OrkaClient orkaClient = this.getOrkaClientMock("host", 22, "instanceId");
        OrkaCloudClient client = new OrkaCloudClient(
                Utils.getCloudClientParametersMock(imageId, null, setupMode), orkaClient,
                this.getScheduledExecutorService(), mock(RemoteAgent.class), mock(SSHUtil.class));

        final OrkaCloudInstance instance = (OrkaCloudInstance) client.startNewInstance(this.getImage(client), null);

        final InstanceStatus[] statusWhenDeleting = new InstanceStatus[1];
        final DeletionResponse deletionResponse = new DeletionResponse("Success");
        deletionResponse.setHttpResponse(new HttpResponse("instanceId", 200, true));
        when(orkaClient.deleteVM(any(), any())).thenAnswer(new Answer<DeletionResponse>() {
            @Override
            public DeletionResponse answer(InvocationOnMock invocation) {
                statusWhenDeleting[0] = instance.getStatus();
                return deletionResponse;
            }
        });

        client.terminateInstance(instance);

        assertEquals(InstanceStatus.STOPPING, statusWhenDeleting[0]);
        assertEquals(InstanceStatus.STOPPED, instance.getStatus());
    }

    private CloudImage getImage(OrkaCloudClient client) {
        return client.getImages().stream().findFirst().get();
    }

    private AgentDescription getAgentDescriptionMock(String instanceId, String imageId) {
        return this.getAgentDescriptionMock(instanceId, imageId, null);
    }

    private AgentDescription getAgentDescriptionMock(String instanceId, String imageId, String profileId) {
        Map<String, String> params = new HashMap<String, String>();
        params.put(OrkaConstants.INSTANCE_ID_PARAM_NAME, instanceId);
        params.put(OrkaConstants.IMAGE_ID_PARAM_NAME, imageId);
        params.put(CommonConstants.PROFILE_ID_PARAM_NAME, profileId);

        AgentDescription mock = mock(AgentDescription.class);
        when(mock.getConfigurationParameters()).thenReturn(params);

        return mock;
    }

    private OrkaClient getOrkaClientWithExistingVM(String instanceId) throws IOException {
        OrkaClient orkaClient = mock(OrkaClient.class);
        VMResponse vmResponse = new VMResponse(instanceId, 22, "host", null);
        vmResponse.setHttpResponse(new HttpResponse(instanceId, 200, true));
        when(orkaClient.getVM(any(), any())).thenReturn(vmResponse);
        return orkaClient;
    }

    private OrkaClient getOrkaClientMock(String host, int sshPort, String instanceId) throws IOException {
        OrkaClient orkaClient = mock(OrkaClient.class);
        DeploymentResponse deploymentResponse = new DeploymentResponse(host, sshPort, instanceId,
                null);
        deploymentResponse.setHttpResponse(new HttpResponse("instanceId", 200, true));
        when(orkaClient.deployVM(any(), any())).thenReturn(deploymentResponse);
        when(orkaClient.deployVM(any(), any(), any())).thenReturn(deploymentResponse);
        DeletionResponse deletionResponse = new DeletionResponse("Success");
        deletionResponse.setHttpResponse(new HttpResponse("instanceId", 200, true));
        when(orkaClient.deleteVM(any(), any())).thenReturn(deletionResponse);
        return orkaClient;
    }

    private ScheduledExecutorService getScheduledExecutorService() {
        ScheduledExecutorService scheduledExecutorService = mock(ScheduledExecutorService.class);
        when(scheduledExecutorService.submit(any(Runnable.class))).thenAnswer(new Answer<Future<?>>() {
            @Override
            public Future<?> answer(InvocationOnMock invocation) throws Throwable {
                Object[] args = invocation.getArguments();
                Runnable r = (Runnable) args[0];
                r.run();
                return CompletableFuture.completedFuture(null);
            }
        });

        return scheduledExecutorService;
    }
}
